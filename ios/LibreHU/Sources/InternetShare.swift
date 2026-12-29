import Foundation
import Network
import UIKit

/// The only servers this iPhone reaches for the head unit: those LibreHU Apps updates from (as `RelayHosts` on Android).
enum RelayHosts {
    static func allowed(_ host: String, _ port: UInt16) -> Bool {
        guard port == 443, host.utf8.count <= 253 else { return false }
        let h = host.lowercased(), files = ".githubusercontent.com"
        if ["github.com", "api.github.com", "librehu.github.io"].contains(h) { return true }
        // Files of the releases and of the repositories: one name in front of this one.
        guard h.hasSuffix(files) else { return false }
        let name = h.dropLast(files.count)
        return !name.isEmpty && name.unicodeScalars.allSatisfy { ("a"..."z").contains($0) || ("0"..."9").contains($0) || $0 == "-" }
    }
}

/// This iPhone's Internet for the updates of the head unit's LibreHU apps, inside the encrypted channel: the head unit
/// opens streams, this end connects each one to an allowed server and copies the bytes. What passes is HTTPS between the
/// head unit and the server. Frames as in `protocol/BridgeRelay.kt`: `R`, the kind (`O` open, `A` accepted, `D` data,
/// `W` bytes read, `C` closed), the stream's number (4 bytes, big-endian), the data.
/// Everything here runs on `queue`, so nothing waits and nothing is locked.
final class BridgeRelay {
    static let mark: UInt8 = 0x52
    fileprivate static let chunk = 16 * 1024
    fileprivate static let window = 256 * 1024
    private static let maxStreams = 24

    static func isRelay(_ frame: Data) -> Bool { frame.first == mark }

    fileprivate let queue = DispatchQueue(label: "librehu-relay")
    private let send: (Data, @escaping (Error?) -> Void) -> Void
    /// The first stream opened (true), or the last one closed (false).
    private let onUse: (Bool) -> Void
    private let onBytes: (Int) -> Void
    private var streams: [UInt32: RelayStream] = [:]
    private var ended = false

    init(send: @escaping (Data, @escaping (Error?) -> Void) -> Void, onUse: @escaping (Bool) -> Void, onBytes: @escaping (Int) -> Void) {
        self.send = send
        self.onUse = onUse
        self.onBytes = onBytes
    }

    /// A binary frame of the head unit.
    func receive(_ frame: Data) { queue.async { self.handle([UInt8](frame)) } }

    /// The link is lost, or the person takes the Internet back.
    func close() {
        queue.async {
            self.ended = true
            for s in Array(self.streams.values) { s.stop() }
        }
    }

    private func handle(_ f: [UInt8]) {
        guard f.count >= 6, f[0] == Self.mark, !ended else { return }
        let id = Self.number(f[2..<6])
        let data = f[6...]
        switch f[1] {
        case UInt8(ascii: "O"):
            guard streams[id] == nil else { return }
            let target = String(decoding: data, as: UTF8.self)
            guard let colon = target.lastIndex(of: ":"), let port = UInt16(target[target.index(after: colon)...]) else { return tell("C", id, Data("bad address".utf8)) }
            let host = String(target[..<colon])
            guard RelayHosts.allowed(host, port) else { return tell("C", id, Data("not allowed".utf8)) }
            guard streams.count < Self.maxStreams else { return tell("C", id, Data("busy".utf8)) }
            let s = RelayStream(self, id, host: host, port: port)
            streams[id] = s
            if streams.count == 1 { onUse(true) }
            s.start()
        case UInt8(ascii: "D"): streams[id]?.arrived(Data(data))
        case UInt8(ascii: "W"): if data.count == 4 { streams[id]?.granted(Int(Self.number(data))) }
        case UInt8(ascii: "C"): streams[id]?.stop()
        default: break
        }
    }

    private static func number(_ b: ArraySlice<UInt8>) -> UInt32 { b.reduce(0) { ($0 << 8) | UInt32($1) } }

    fileprivate func tell(_ kind: Unicode.Scalar, _ id: UInt32, _ data: Data = Data(), done: @escaping (Error?) -> Void = { _ in }) {
        var f = Data(capacity: data.count + 6)
        f.append(Self.mark)
        f.append(UInt8(ascii: kind))
        withUnsafeBytes(of: id.bigEndian) { f.append(contentsOf: $0) }
        f.append(data)
        send(f, done)
    }

    fileprivate func passed(_ n: Int) { onBytes(n) }

    fileprivate func remove(_ id: UInt32) {
        if streams.removeValue(forKey: id) != nil, streams.isEmpty { onUse(false) }
    }
}

/// One connection to a server, on the relay's queue.
private final class RelayStream {
    /// Kept until `stop`, which takes this stream out of the relay's list.
    private let relay: BridgeRelay
    private let id: UInt32
    private let host: String
    private let port: UInt16
    private var connection: NWConnection?
    private var up = false
    private var over = false
    /// Bytes that may still be sent to the head unit.
    private var credit = BridgeRelay.window
    private var reading = false
    /// Bytes of the head unit the server has not taken yet, and those taken and not told.
    private var held = 0
    private var taken = 0

    init(_ relay: BridgeRelay, _ id: UInt32, host: String, port: UInt16) {
        self.relay = relay
        self.id = id
        self.host = host
        self.port = port
    }

    func start() { connect(cellular: false) }

    /// The network in use first; without an answer in 4 seconds, the mobile data: the head unit's own Wi-Fi leads nowhere.
    private func connect(cellular: Bool) {
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        let p = NWParameters(tls: nil, tcp: tcp)
        if cellular { p.requiredInterfaceType = .cellular }
        let c = NWConnection(host: NWEndpoint.Host(host), port: NWEndpoint.Port(rawValue: port)!, using: p)
        connection = c
        let failed = { [weak self, weak c] in
            guard let self, let c, self.connection === c, !self.up, !self.over else { return }
            c.stateUpdateHandler = nil
            c.cancel()
            if cellular { self.close("this phone has no Internet now") } else { self.connect(cellular: true) }
        }
        c.stateUpdateHandler = { [weak self, weak c] state in
            guard let self, let c, self.connection === c, !self.over else { return }
            switch state {
            case .ready:
                guard !self.up else { return }
                self.up = true
                self.relay.tell("A", self.id)
                self.read()
            case .failed:
                if self.up { self.close("") } else { failed() }
            case .waiting where !cellular:
                failed()
            default:
                break
            }
        }
        c.start(queue: relay.queue)
        // Less than the time the head unit waits for a connection, both tries together.
        relay.queue.asyncAfter(deadline: .now() + (cellular ? 8 : 4), execute: failed)
    }

    /// The next bytes of the server, when the head unit has room for them and the last ones have left.
    private func read() {
        guard up, !over, !reading, credit > 0, let c = connection else { return }
        reading = true
        c.receive(minimumIncompleteLength: 1, maximumLength: min(credit, BridgeRelay.chunk)) { [weak self] data, _, complete, error in
            guard let self, !self.over else { return }
            guard let data, !data.isEmpty else {
                self.reading = false
                if complete || error != nil { self.close("") } else { self.read() }
                return
            }
            self.credit -= data.count
            self.relay.passed(data.count)
            self.relay.tell("D", self.id, data) { [weak self] _ in
                guard let self else { return }
                self.relay.queue.async { [weak self] in
                    guard let self else { return }
                    self.reading = false
                    if complete { self.close("") } else { self.read() }
                }
            }
        }
    }

    func granted(_ n: Int) {
        credit = min(BridgeRelay.window, credit + max(0, min(n, BridgeRelay.window)))
        read()
    }

    func arrived(_ data: Data) {
        guard up, !over, let c = connection else { return }
        held += data.count
        guard held <= BridgeRelay.window else { return close("window exceeded") }
        relay.passed(data.count)
        c.send(content: data, completion: .contentProcessed { [weak self] error in
            guard let self, !self.over else { return }
            if error != nil { return self.close("") }
            self.held -= data.count
            self.taken += data.count
            if self.taken >= BridgeRelay.window / 4 {
                var n = Data()
                withUnsafeBytes(of: UInt32(self.taken).bigEndian) { n.append(contentsOf: $0) }
                self.taken = 0
                self.relay.tell("W", self.id, n)
            }
        })
    }

    private func close(_ why: String) {
        if over { return }
        relay.tell("C", id, Data(why.utf8))
        stop()
    }

    /// Ends without telling the head unit (it closed, or the link is gone).
    func stop() {
        if over { return }
        over = true
        connection?.stateUpdateHandler = nil
        connection?.cancel()
        connection = nil
        relay.remove(id)
    }
}

/// Whether this iPhone gives its Internet for the head unit's updates (the person's choice), and what passes now.
@MainActor
final class InternetShare: ObservableObject {
    static let shared = InternetShare()
    private static let key = "internet_updates"

    @Published private(set) var on = UserDefaults.standard.object(forKey: InternetShare.key) as? Bool ?? true
    /// The head unit downloads through this iPhone; still true for a moment after, between two files.
    @Published private(set) var using = false
    @Published private(set) var passed = 0
    private var users = 0
    private var idle: Task<Void, Never>?
    private var count = 0
    private var shown = Date.distantPast

    func set(_ on: Bool) {
        UserDefaults.standard.set(on, forKey: Self.key)
        self.on = on
        BridgeClient.shared.shareInternet(on)
    }

    func relay(_ ch: BridgeChannel) -> BridgeRelay {
        BridgeRelay(
            send: { [weak ch] d, done in if let ch { ch.sendBinary(d, done: done) } else { done(nil) } },
            onUse: { used in Task { @MainActor in InternetShare.shared.used(used) } },
            onBytes: { n in Task { @MainActor in InternetShare.shared.add(n) } }
        )
    }

    private func used(_ on: Bool) {
        users += on ? 1 : -1
        idle?.cancel()
        if users > 0 {
            if !using {
                count = 0
                passed = 0
            }
            using = true
            // iOS cuts the link of an app that is no longer on the screen.
            UIApplication.shared.isIdleTimerDisabled = true
        } else {
            idle = Task {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                if Task.isCancelled { return }
                using = false
                UIApplication.shared.isIdleTimerDisabled = BridgeClient.shared.screenFrame != nil
            }
        }
    }

    /// Shown twice a second at most.
    private func add(_ n: Int) {
        count += n
        if Date().timeIntervalSince(shown) > 0.5 {
            shown = Date()
            passed = count
        }
    }
}

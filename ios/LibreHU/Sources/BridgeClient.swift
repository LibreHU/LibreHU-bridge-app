import Foundation
import UIKit

enum LinkState: Equatable {
    case idle
    case connecting(String)
    case connected(String)
    case failed(String)
}

/// What the head unit's service offers (`hello`).
struct UnitInfo {
    var name = ""
    var api = 0
    var bridge = 1
    var features: Set<String> = []
    var root = false
    var rootFiles = false
    func has(_ f: String) -> Bool { features.contains(f) }
}

/// The link to one head unit over Wi-Fi: its addresses (then the iPhone hotspot's subnet), the encrypted channel, the
/// phone's authentication, then requests and the `values` events. iOS apps cannot open a Bluetooth serial link
/// (RFCOMM) to an accessory without Apple's MFi programme: Wi-Fi only (the iPhone's hotspot works).
@MainActor
final class BridgeClient: ObservableObject {
    static let shared = BridgeClient()

    @Published private(set) var state: LinkState = .idle
    @Published private(set) var values: [String: Any] = [:]
    @Published private(set) var info = UnitInfo()
    @Published private(set) var unit: HeadUnit?

    /// The shared screen's video frames and `screen` events, while ScreenView shows it.
    var screenFrame: ((Data) -> Void)?
    var screenEvent: (([String: Any]) -> Void)?

    private var channel: BridgeChannel?
    /// This iPhone's Internet for the head unit's updates; nil while it is not offered.
    private var relay: BridgeRelay?
    private var pending: [Int: CheckedContinuation<[String: Any], Error>] = [:]
    private var nextId = 1
    /// The connection asked for last: an older one that ends later changes nothing.
    private var attempt = 0

    /// Connected to a head unit.
    var online: Bool {
        if case .connected = state { return true }
        return false
    }

    private var phoneName: String { String(UIDevice.current.name.prefix(64)) }

    /// Addresses to try: the known ones, then the iPhone hotspot's (172.20.10.2–14) when the phone is the hotspot.
    private func candidates(_ ips: [String]) -> [String] {
        ips + (2...14).map { "172.20.10.\($0)" }.filter { !ips.contains($0) }
    }

    private func open(_ ips: [String], port: Int) async throws -> (TcpStream, String) {
        for ip in ips {
            if let s = try? await TcpStream.open(host: ip, port: port, timeout: ips.firstIndex(of: ip)! < 3 ? 3 : 0.6) { return (s, ip) }
        }
        throw BridgeError(String(localized: "error_unreachable"))
    }

    /// Ends the link there is, then starts a new attempt.
    private func begin(_ name: String) -> Int {
        disconnect()
        state = .connecting(name)
        return attempt
    }

    /// The handshake, the phone's authentication and the head unit's answer to it, within 15 seconds: something that
    /// listens on this port without answering must not hold the app on "Connecting".
    private func authenticate(_ stream: TcpStream, pinned: String, _ hello: (BridgeChannel) -> [String: Any]) async throws -> (BridgeChannel, [String: Any]) {
        let limit: TimeInterval = 15
        let start = Date()
        let timer = Task {
            try await Task.sleep(nanoseconds: UInt64(limit * 1_000_000_000))
            stream.close()
        }
        defer { timer.cancel() }
        do {
            let ch = try await BridgeChannel.connect(stream, pinned: pinned)
            try await ch.send(hello(ch))
            let r = try await ch.receive()
            guard r["ok"] as? Bool == true else { throw BridgeError(r["e"] as? String ?? "refused") }
            return (ch, r)
        } catch {
            stream.close()
            if Date().timeIntervalSince(start) >= limit { throw BridgeError("timeout") }
            throw error
        }
    }

    /// Pairs with the head unit of a scanned QR code.
    func pair(_ code: PairingCode) async throws -> HeadUnit {
        let mine = begin(code.name)
        do {
            let (stream, ip) = try await open(candidates(code.ips), port: code.port)
            let (ch, r) = try await authenticate(stream, pinned: code.fingerprint) { ch in
                ["mode": "qr", "name": phoneName, "proof": BridgeCrypto.b64(BridgeCrypto.hmac(key: code.token, data: ch.transcript))]
            }
            guard mine == attempt, let id = r["id"] as? String, let cred = r["credential"] as? String else {
                ch.close()
                throw BridgeError(mine == attempt ? "refused" : "cancelled")
            }
            let u = HeadUnit(fingerprint: code.fingerprint, name: r["unit"] as? String ?? code.name, deviceId: id, ips: [ip] + code.ips.filter { $0 != ip }, port: code.port)
            Units.shared.save(u, credential: try BridgeCrypto.unb64(cred))
            started(ch, u, via: ip)
            return u
        } catch {
            if mine == attempt { state = .failed(error.shown) }
            throw error
        }
    }

    /// Connects to a paired head unit (nothing when already connected to it).
    func connect(_ u: HeadUnit) async -> Bool {
        if case .connected = state, unit?.fingerprint == u.fingerprint, channel != nil { return true }
        let mine = begin(u.name)
        do {
            guard let cred = Units.shared.credential(u.fingerprint) else { throw BridgeError("bad credential") }
            let (stream, ip) = try await open(candidates(u.ips), port: u.port)
            let (ch, r) = try await authenticate(stream, pinned: u.fingerprint) { ch in
                ["mode": "cred", "id": u.deviceId, "name": phoneName, "proof": BridgeCrypto.b64(BridgeCrypto.hmac(key: cred, data: ch.transcript))]
            }
            guard mine == attempt else {
                ch.close()
                return false
            }
            var known = u
            known.name = r["unit"] as? String ?? u.name
            if known.ips.first != ip { known.ips = [ip] + u.ips.filter { $0 != ip } }
            Units.shared.save(known)
            started(ch, known, via: ip)
            return true
        } catch {
            if mine == attempt { state = .failed(error.shown) }
            return false
        }
    }

    private func started(_ ch: BridgeChannel, _ u: HeadUnit, via: String) {
        channel = ch
        unit = u
        state = .connected("Wi-Fi \(via)")
        Task { await readLoop(ch) }
        Task {
            try? await ch.send(["id": 0, "m": "subscribe"])
            shareInternet(InternetShare.shared.on)
            let hello: Any
            do { hello = try await call("hello") } catch {
                // Not a word in 15 seconds just after the handshake: a dead link, not a head unit without functions.
                if channel === ch, (error as? BridgeError)?.message == "timeout" {
                    close()
                    state = .failed(error.shown)
                }
                return
            }
            if channel === ch, let o = hello as? [String: Any] {
                info = UnitInfo(
                    name: o["unit"] as? String ?? "",
                    api: o["api"] as? Int ?? 0,
                    bridge: max(1, o["bridge"] as? Int ?? 1),
                    features: Set(o["features"] as? [String] ?? []),
                    root: o["root"] as? Bool ?? false,
                    rootFiles: o["rootFiles"] as? Bool ?? false
                )
            }
        }
    }

    /// Offers this iPhone's Internet to the head unit, or takes it back. A LibreHU-service that does not know it answers
    /// with an error, which nobody waits for.
    func shareInternet(_ on: Bool) {
        guard let ch = channel, on != (relay != nil) else { return }
        relay?.close()
        relay = on ? InternetShare.shared.relay(ch) : nil
        Task { try? await ch.send(["id": 0, "m": "relay.offer", "p": ["on": on]]) }
    }

    private func readLoop(_ ch: BridgeChannel) async {
        do {
            while channel === ch {
                let f = try await ch.receiveAny()
                guard case let .json(m) = f else {
                    if case let .binary(d) = f { if BridgeRelay.isRelay(d) { relay?.receive(d) } else { screenFrame?(d) } }
                    continue
                }
                if let ev = m["ev"] as? String {
                    if ev == "values" { values = m["d"] as? [String: Any] ?? [:] }
                    if ev == "screen", let d = m["d"] as? [String: Any] { screenEvent?(d) }
                    continue
                }
                guard let id = m["id"] as? Int, let c = pending.removeValue(forKey: id) else { continue }
                c.resume(returning: m)
            }
        } catch {
            if channel === ch {
                let updating = InternetShare.shared.using
                close()
                state = .failed(error.shown)
                if updating, let unit { findAgain(unit) }
            }
        }
    }

    /// The link was cut while the head unit downloaded through this iPhone: LibreHU-service is being replaced by its own
    /// update. Found again without a touch, so that the downloads go on (the head unit waits 90 seconds for it).
    private func findAgain(_ u: HeadUnit) {
        Task {
            for _ in 0..<12 {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                if case .connecting = state { continue }
                guard case .failed = state, unit?.fingerprint == u.fingerprint else { return }
                if await connect(u) { return }
            }
        }
    }

    /// One request; throws the head unit's error. A head unit that could not do it answers `false` (open an app,
    /// restart, files, Android settings): an error too, never a success.
    func call(_ method: String, _ params: [String: Any] = [:], timeout: TimeInterval = 15) async throws -> Any {
        guard let ch = channel else { throw BridgeError(String(localized: "err_not_connected")) }
        let id = nextId
        nextId += 1
        let reply: [String: Any] = try await withCheckedThrowingContinuation { cont in
            pending[id] = cont
            Task {
                do {
                    try await ch.send(["id": id, "m": method, "p": params])
                } catch {
                    if let c = pending.removeValue(forKey: id) { c.resume(throwing: error) }
                }
            }
            Task {
                try? await Task.sleep(nanoseconds: UInt64(timeout * 1_000_000_000))
                if let c = pending.removeValue(forKey: id) { c.resume(throwing: BridgeError("timeout")) }
            }
        }
        if let e = reply["e"] { throw BridgeError(e as? String ?? "error") }
        let result = reply["r"] ?? true
        if let n = result as? NSNumber, CFGetTypeID(n) == CFBooleanGetTypeID(), !n.boolValue { throw BridgeError("failed") }
        return result
    }

    /// A request the head unit does not answer (`screen.touch`…), sent at once in the order asked.
    func post(_ method: String, _ params: [String: Any] = [:]) {
        channel?.post(["m": method, "p": params])
    }

    /// Removes a paired head unit here, and this iPhone there when it is connected.
    func forget(_ u: HeadUnit) async {
        if online, unit?.fingerprint == u.fingerprint {
            _ = try? await call("forget", timeout: 5)
            disconnect()
        }
        Units.shared.remove(u.fingerprint)
    }

    func disconnect() {
        attempt += 1
        close()
        state = .idle
    }

    private func close() {
        relay?.close()
        relay = nil
        channel?.close()
        channel = nil
        for (_, c) in pending { c.resume(throwing: BridgeError("closed")) }
        pending.removeAll()
        values = [:]
        info = UnitInfo()
    }
}

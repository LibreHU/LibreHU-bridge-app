import Foundation

/// Files copied between the head unit and the iPhone, in pieces; a copy that stops half-way is an error, never a file
/// that looks complete.
@MainActor
enum Copies {
    private static let chunk = 512 * 1024

    /// The head unit's `path` as a file of the iPhone, to be shared; `progress` from 0 to 1.
    static func download(_ path: String, progress: (Double) -> Void) async throws -> URL {
        let url = try newFile((path as NSString).lastPathComponent)
        do {
            let h = try FileHandle(forWritingTo: url)
            defer { try? h.close() }
            var offset = 0
            while true {
                let r = try await BridgeClient.shared.call("fs.read", ["path": path, "offset": offset, "length": chunk], timeout: 60)
                guard let o = r as? [String: Any], let data = Data(base64Encoded: o.s("data")) else { throw BridgeError("cannot read \(path)") }
                try h.write(contentsOf: data)
                offset += data.count
                let size = o.i("size")
                progress(min(Double(offset) / Double(max(1, size)), 1))
                if o.b("eof") { break }
                if data.isEmpty {
                    if offset < size { throw BridgeError("cannot read \(path)") }
                    break
                }
            }
            return url
        } catch {
            try? FileManager.default.removeItem(at: url)
            throw error
        }
    }

    /// Writes the iPhone's file `url` to the head unit's `path` under a temporary name, put in place at the end: the
    /// file that was there stays as it was when the copy stops half-way.
    static func upload(_ url: URL, to path: String, progress: (Double) -> Void) async throws {
        let client = BridgeClient.shared
        let part = path + ".part"
        do {
            let h = try FileHandle(forReadingFrom: url)
            defer { try? h.close() }
            let size = (try FileManager.default.attributesOfItem(atPath: url.path)[.size] as? NSNumber)?.intValue ?? 0
            var offset = 0
            while true {
                let piece = try h.read(upToCount: chunk / 2) ?? Data()
                if piece.isEmpty && offset > 0 { break }
                _ = try await client.call("fs.write", ["path": part, "offset": offset, "data": piece.base64EncodedString()], timeout: 60)
                offset += piece.count
                progress(size > 0 ? min(Double(offset) / Double(size), 1) : 0)
                if piece.isEmpty { break }
            }
            _ = try await client.call("fs.rename", ["from": part, "to": path], timeout: 30)
        } catch {
            _ = try? await client.call("fs.delete", ["path": part], timeout: 5)
            throw error
        }
    }

    /// A name free among `taken`: "photo.jpg" gives "photo (1).jpg".
    static func freeName(_ name: String, _ taken: [String]) -> String {
        let ext = (name as NSString).pathExtension
        let base = ext.isEmpty ? name : (name as NSString).deletingPathExtension
        var n = 1
        while true {
            let s = ext.isEmpty ? "\(base) (\(n))" : "\(base) (\(n)).\(ext)"
            if !taken.contains(where: { $0.caseInsensitiveCompare(s) == .orderedSame }) { return s }
            n += 1
        }
    }

    /// An empty file in the folder of the copies to share; the previous copy is removed.
    private static func newFile(_ name: String) throws -> URL {
        let fm = FileManager.default
        let dir = fm.temporaryDirectory.appendingPathComponent("share", isDirectory: true)
        try? fm.removeItem(at: dir)
        try fm.createDirectory(at: dir, withIntermediateDirectories: true)
        let url = dir.appendingPathComponent(name)
        guard fm.createFile(atPath: url.path, contents: nil) else { throw BridgeError("failed") }
        return url
    }
}

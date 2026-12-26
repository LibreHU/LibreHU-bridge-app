import Foundation
import Network
import SwiftUI

/// The head unit and the channel say their errors in English: here in the iPhone's language, in terms the person can
/// act on, as on Android (`LinkError.kt`).
enum LinkError {
    static func text(_ message: String) -> String {
        let m = message.trimmingCharacters(in: .whitespacesAndNewlines)
        switch m {
        case "", "failed", "error": return String(localized: "err_failed")
        case "timeout": return String(localized: "err_no_answer")
        case "closed", "short read", "cancelled", "frame not authentic", "not a JSON object": return String(localized: "err_lost")
        case "bad credential": return String(localized: "err_pair_again")
        case "this is not the paired head unit", "bad signature": return String(localized: "err_other_unit")
        case "unknown log", "unknown mode": return String(localized: "err_old_service")
        case "no page", "no item": return String(localized: "err_app_silent")
        case "root needed": return String(localized: "err_root")
        case "bad path": return String(localized: "err_file")
        case "bad setting", "namespace", "unknown key": return String(localized: "err_bad_value")
        default: break
        }
        if m.hasPrefix("unknown phone") { return String(localized: "err_pair_again") }
        if m.contains("QR code") { return String(localized: "err_qr_expired") }
        if m.hasPrefix("refused") { return String(localized: "err_refused") }
        if m.hasPrefix("unknown method") { return String(localized: "err_old_service") }
        if m.hasSuffix("does not answer") { return String(localized: "err_app_silent") }
        if m.hasPrefix("outside the storage") { return String(localized: "err_root") }
        if ["read", "write", "delete", "create", "rename", "list", "open"].contains(where: { m.hasPrefix("cannot \($0) ") }) {
            return String(localized: "err_file")
        }
        return m
    }
}

extension Error {
    /// What to show for this error.
    var shown: String {
        if let e = self as? BridgeError { return LinkError.text(e.message) }
        if self is NWError { return String(localized: "err_lost") }
        return localizedDescription
    }

    /// The link was cut while the head unit was answering (it restarts…).
    var isLinkLost: Bool { self is NWError || (self as? BridgeError)?.message == "closed" }
}

/// An error in a list, with a button that tries again.
struct ErrorRow: View {
    let message: String
    let retry: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(message, systemImage: "exclamationmark.triangle").foregroundStyle(.red)
            Button("retry", action: retry).buttonStyle(.bordered)
        }
    }
}

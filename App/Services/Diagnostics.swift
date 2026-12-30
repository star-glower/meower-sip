import Foundation
import MeowerCore
import Observation
import UIKit

/// The last few hundred engine messages, with credentials and long numbers removed.
@MainActor @Observable
final class Diagnostics {
    private(set) var lines: [String] = []

    func add(_ line: String) {
        let text = line.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacing(#/\x1B\[[0-9;]*m/#, with: "")
        guard !text.isEmpty else { return }
        let time = Date.now.formatted(date: .omitted, time: .standard)
        lines.append("\(time)  \(Redaction.clean(text))")
        if lines.count > 500 { lines.removeFirst(lines.count - 500) }
    }

    func clear() { lines = [] }

    /// What the share button sends. The server name is left out on purpose.
    func report(transport: String) -> String {
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"
        let header = "Meower SIP \(version) (\(build)), iOS \(UIDevice.current.systemVersion), \(transport)"
        return ([header] + lines).joined(separator: "\n")
    }
}

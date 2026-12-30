import Foundation

/// Licence files are wrapped for wide screens. This joins their lines back into paragraphs.
public enum LicenseText {
    public static func reflow(_ text: String) -> String {
        var paragraphs: [String] = []
        var current = ""
        for raw in text.split(separator: "\n", omittingEmptySubsequences: false) {
            let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            // A blank line or the start of a list item ends the paragraph.
            if line.isEmpty || startsListItem(line) {
                if !current.isEmpty { paragraphs.append(current) }
                current = line
            } else {
                current += current.isEmpty ? line : " " + line
            }
        }
        if !current.isEmpty { paragraphs.append(current) }
        return paragraphs.joined(separator: "\n\n")
    }

    /// "- text", "1. text", "(a) text"
    private static func startsListItem(_ line: String) -> Bool {
        let marker = line.prefix { $0 != " " }
        if marker == "-" { return true }
        if marker.count <= 3, marker.hasSuffix("."), marker.dropLast().allSatisfy(\.isNumber), marker.count > 1 { return true }
        return marker.count == 3 && marker.hasPrefix("(") && marker.hasSuffix(")")
    }
}

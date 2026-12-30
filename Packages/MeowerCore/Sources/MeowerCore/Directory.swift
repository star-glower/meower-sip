import Foundation

public enum DirectoryAddress {
    public static let defaultPath = "/meower/meower-directory.php"

    /// "pbx.example.org" becomes "https://pbx.example.org/meower/meower-directory.php".
    /// A full address is used as written. Returns nil for anything else.
    public static func url(from input: String, defaultPath: String = defaultPath) -> URL? {
        var text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !text.contains(" ") else { return nil }
        if !text.contains("://") { text = "https://" + text }
        guard var parts = URLComponents(string: text),
              let scheme = parts.scheme?.lowercased(), ["https", "http"].contains(scheme),
              let host = parts.host, !host.isEmpty,
              parts.user == nil, parts.password == nil
        else { return nil }
        if parts.path.isEmpty || parts.path == "/" { parts.path = defaultPath }
        return parts.url
    }
}

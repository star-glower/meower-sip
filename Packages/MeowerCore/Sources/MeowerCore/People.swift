import Foundation

public enum DialString {
    /// Keeps only what can be dialled. "sip:110@host" becomes "110", "+49 (30) 12-34" becomes "+49301234".
    public static func clean(_ input: String) -> String {
        var text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        for scheme in ["sips:", "sip:", "tel:"] where text.lowercased().hasPrefix(scheme) {
            text.removeFirst(scheme.count)
            if let at = text.firstIndex(of: "@") { text = String(text[..<at]) }
            break
        }
        return String(text.filter { "0123456789*#+".contains($0) }.prefix(40))
    }
}

public struct Contact: Codable, Identifiable, Equatable, Sendable {
    public enum Source: String, Codable, Sendable { case manual, directory }

    public var id: UUID
    public var name: String
    public var number: String
    public var isFavorite: Bool
    public var source: Source

    public init(id: UUID = UUID(), name: String, number: String, isFavorite: Bool = false, source: Source = .manual) {
        self.id = id
        self.name = name
        self.number = number
        self.isFavorite = isFavorite
        self.source = source
    }
}

/// The server's extension list, as written by companion/meower-directory.php.
public struct DirectoryPayload: Decodable, Sendable {
    public struct User: Decodable, Sendable {
        public var `extension`: String
        public var name: String?

        public init(extension number: String, name: String?) {
            self.extension = number
            self.name = name
        }
    }

    public var version: Int
    public var users: [User]
}

public enum ContactBook {
    /// Replaces the synced entries with a fresh list and keeps everything the user made.
    /// An entry the user added by hand wins over a synced one with the same number.
    public static func merge(
        directory users: [DirectoryPayload.User],
        into contacts: [Contact],
        ownNumber: String
    ) -> [Contact] {
        let manual = contacts.filter { $0.source == .manual }
        let previous = Dictionary(
            contacts.filter { $0.source == .directory }.map { ($0.number, $0) },
            uniquingKeysWith: { first, _ in first }
        )
        var seen = Set(manual.map(\.number))
        seen.insert(ownNumber)

        var synced: [Contact] = []
        for user in users.prefix(2000) {
            let number = user.extension.trimmingCharacters(in: .whitespacesAndNewlines)
            guard SIPAccount.isValidUsername(number), !seen.contains(number) else { continue }
            seen.insert(number)
            var name = (user.name ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if name == number { name = "" }
            synced.append(Contact(
                id: previous[number]?.id ?? UUID(),
                name: String(name.prefix(80)),
                number: number,
                isFavorite: previous[number]?.isFavorite ?? false,
                source: .directory
            ))
        }
        return manual + synced
    }

    /// Name for display, or nil when only the number is known.
    public static func name(for number: String, in contacts: [Contact]) -> String? {
        contacts.first { $0.number == number && !$0.name.isEmpty }?.name
    }

    public static func sorted(_ contacts: [Contact]) -> [Contact] {
        contacts.sorted {
            let a = $0.name.isEmpty ? $0.number : $0.name
            let b = $1.name.isEmpty ? $1.number : $1.name
            return a.compare(b, options: [.caseInsensitive, .numeric]) == .orderedAscending
        }
    }

    public static func search(_ query: String, in contacts: [Contact]) -> [Contact] {
        let text = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return sorted(contacts) }
        return sorted(contacts.filter {
            $0.number.contains(text) || $0.name.range(of: text, options: [.caseInsensitive, .diacriticInsensitive]) != nil
        })
    }
}

public struct Suggestion: Identifiable, Equatable, Sendable {
    public var number: String
    public var name: String?
    public var id: String { number }
}

public enum Suggestions {
    /// 3CX-style: typing "1" offers every known number starting with 1.
    /// An exact match comes first, then recently called numbers, then numeric order.
    public static func matching(
        _ input: String,
        contacts: [Contact],
        history: [CallRecord],
        limit: Int = 3
    ) -> [Suggestion] {
        guard !input.isEmpty else { return [] }

        var lastUse: [String: Date] = [:]
        for record in history {
            lastUse[record.number] = max(lastUse[record.number] ?? .distantPast, record.date)
        }

        var found: [String: String?] = [:]
        for contact in contacts where contact.number.hasPrefix(input) {
            if found[contact.number] == nil || !contact.name.isEmpty {
                found[contact.number] = contact.name.isEmpty ? nil : contact.name
            }
        }
        for record in history where record.number.hasPrefix(input) && found[record.number] == nil {
            found[record.number] = record.name
        }

        let ordered = found.keys.sorted { a, b in
            if (a == input) != (b == input) { return a == input }
            let dateA = lastUse[a] ?? .distantPast
            let dateB = lastUse[b] ?? .distantPast
            if dateA != dateB { return dateA > dateB }
            return a.compare(b, options: .numeric) == .orderedAscending
        }
        return ordered.prefix(limit).map { Suggestion(number: $0, name: found[$0] ?? nil) }
    }
}

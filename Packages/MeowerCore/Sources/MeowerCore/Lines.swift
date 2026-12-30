import Foundation

/// What another extension is doing, as far as the server says.
public enum LineState: String, Sendable, Equatable {
    case free, ringing, busy, offline
}

/// The "Ask reason" button: the server entry in companion/screening/meower-screen.conf.
public enum AskReason {
    /// Watched like an extension. An answer means the server can do it.
    public static let line = "*275"

    /// Where a phone hands a ringing call so its caller is asked and the phone rings again.
    public static func destination(for extensionNumber: String) -> String { line + extensionNumber }
}

public enum LineWatch {
    /// The server is asked about each one separately, so the list is kept short.
    public static let limit = 60

    /// Which extensions to follow: favourites first, then the ones called lately, then the rest.
    /// Only internal extensions have a state; outside numbers are left out.
    public static func numbers(contacts: [Contact], history: [CallRecord], ownNumber: String) -> [String] {
        let sorted = ContactBook.sorted(contacts)
        let ordered = sorted.filter(\.isFavorite).map(\.number)
            + history.map(\.number)
            + sorted.map(\.number)

        var seen: Set<String> = [ownNumber]
        var result: [String] = []
        for number in ordered where isExtension(number) && !seen.contains(number) {
            seen.insert(number)
            result.append(number)
            if result.count == limit { break }
        }
        return result
    }

    private static func isExtension(_ number: String) -> Bool {
        (2...6).contains(number.count) && number.allSatisfy { $0.isASCII && $0.isNumber }
    }
}

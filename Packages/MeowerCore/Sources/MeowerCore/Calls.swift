import Foundation

public struct CallRecord: Codable, Identifiable, Equatable, Sendable {
    public enum Direction: String, Codable, Sendable { case incoming, outgoing }
    public enum Outcome: String, Codable, Sendable { case answered, missed, declined, unanswered, failed }

    public var id: UUID
    public var number: String
    public var name: String?
    public var direction: Direction
    public var outcome: Outcome
    public var date: Date
    public var duration: TimeInterval

    public init(
        id: UUID = UUID(),
        number: String,
        name: String?,
        direction: Direction,
        outcome: Outcome,
        date: Date,
        duration: TimeInterval = 0
    ) {
        self.id = id
        self.number = number
        self.name = name
        self.direction = direction
        self.outcome = outcome
        self.date = date
        self.duration = duration
    }
}

public enum CallHistory {
    public static let limit = 200

    public static func adding(_ record: CallRecord, to history: [CallRecord]) -> [CallRecord] {
        Array(([record] + history).prefix(limit))
    }
}

public enum CallDuration {
    /// 0:07, 12:30, 1:02:05
    public static func text(_ seconds: TimeInterval) -> String {
        let total = max(0, Int(seconds))
        let (hours, minutes, rest) = (total / 3600, total / 60 % 60, total % 60)
        let tail = (rest < 10 ? "0" : "") + String(rest)
        guard hours > 0 else { return "\(minutes):\(tail)" }
        return "\(hours):" + (minutes < 10 ? "0" : "") + "\(minutes):\(tail)"
    }
}

/// What a call is for. The server features in companion/ say so with a mark before the caller's name.
public enum CallPurpose: Sendable, Equatable {
    case ordinary
    /// The caller recorded why they are calling; it is played when the call is answered.
    case screening
    /// Someone is leaving a voicemail, and answering only listens.
    case liveVoicemail

    /// Splits the name the server sent into the purpose and the caller's own name.
    public static func read(_ serverName: String) -> (purpose: CallPurpose, name: String) {
        for (mark, purpose) in [("[meower-screen]", CallPurpose.screening), ("[meower-live]", .liveVoicemail)]
        where serverName.hasPrefix(mark) {
            return (purpose, serverName.dropFirst(mark.count).trimmingCharacters(in: .whitespaces))
        }
        return (.ordinary, serverName)
    }
}

/// Why a call ended without (or during) a conversation, in terms a person understands.
public enum CallFailure: String, Sendable {
    case busy, declined, notFound, unavailable, noAnswer, incompatible, forbidden, server, network

    /// nil means an ordinary hang-up.
    public init?(sipCode: Int, reason: String) {
        switch sipCode {
        case 486, 600: self = .busy
        case 603: self = .declined
        case 404, 484, 604: self = .notFound
        case 480, 410: self = .unavailable
        case 408: self = .noAnswer
        case 488, 606: self = .incompatible
        case 401, 403, 407: self = .forbidden
        case 500...599: self = .server
        case 487: return nil
        case 300...699: self = .unavailable
        default:
            let text = reason.lowercased()
            let networkWords = ["timed out", "refused", "unreachable", "no route", "reset by peer", "broken pipe"]
            // "Connection reset by ..." is also how the engine words a normal hang-up.
            if text.contains("connection reset by user") { return nil }
            if networkWords.contains(where: text.contains) { self = .network } else { return nil }
        }
    }
}

/// Why registration did not work, so the app can say what to change.
public enum RegistrationProblem: String, Sendable, Equatable {
    case credentials, unknownExtension, certificate, unreachable, timeout, other

    public init(reason: String, transport: SIPTransport) {
        let text = reason.lowercased()
        let code = Int(text.prefix(while: \.isNumber)) ?? 0
        switch code {
        case 401, 403, 407: self = .credentials
        case 404: self = .unknownExtension
        case 408, 503: self = .timeout
        default:
            if text.contains("certificate") || (transport == .tls && text.contains("protocol error")) {
                self = .certificate
            } else if text.contains("timed out") {
                self = .timeout
            } else if ["refused", "unreachable", "no route", "host is down", "not known", "no address",
                       "reset by peer", "can't assign", "destination address", "no such"].contains(where: text.contains) {
                self = .unreachable
            } else {
                self = .other
            }
        }
    }

    /// Retrying a wrong password gets the phone's address blocked by fail2ban on FreePBX.
    public var stopsRetrying: Bool { self == .credentials || self == .unknownExtension }
}

public enum Redaction {
    /// Makes an engine log line safe to share: no credentials, and long numbers keep two digits.
    public static func clean(_ line: String) -> String {
        let lower = line.lowercased()
        if ["authorization", "authenticate", "password", "auth_pass", "crypto:", "a=crypto"]
            .contains(where: lower.contains) {
            return "[line with credentials removed]"
        }

        var result = ""
        var digits = ""
        func flush() {
            // IP address parts and extensions are short; anything longer may be a phone number.
            result += digits.count >= 5 ? String(repeating: "•", count: digits.count - 2) + digits.suffix(2) : digits
            digits = ""
        }
        for character in line {
            if character.isASCII && character.isNumber {
                digits.append(character)
            } else {
                flush()
                result.append(character)
            }
        }
        flush()
        return result
    }
}

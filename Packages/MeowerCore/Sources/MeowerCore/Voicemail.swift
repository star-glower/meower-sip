import Foundation

/// One message in the mailbox, as written by companion/meower-voicemail.php.
public struct VoicemailMessage: Decodable, Identifiable, Equatable, Sendable {
    public var id: String
    /// "INBOX" until heard, then "Old".
    public var folder: String
    public var from: String
    public var name: String?
    /// Seconds since 1970.
    public var date: TimeInterval
    public var seconds: Int

    public var isNew: Bool { folder == "INBOX" }

    public init(id: String, folder: String, from: String, name: String?, date: TimeInterval, seconds: Int) {
        self.id = id
        self.folder = folder
        self.from = from
        self.name = name
        self.date = date
        self.seconds = seconds
    }
}

public struct VoicemailPayload: Decodable, Sendable {
    public var version: Int
    public var messages: [VoicemailMessage]
}

public enum VoicemailAddress {
    public static let path = "/meower/meower-voicemail.php"

    /// Takes a server name or the address of either Meower script.
    public static func url(from input: String) -> URL? {
        guard let url = DirectoryAddress.url(from: input, defaultPath: path),
              var parts = URLComponents(url: url, resolvingAgainstBaseURL: false)
        else { return nil }
        if parts.path.hasSuffix("/meower-directory.php") {
            parts.path = parts.path.replacingOccurrences(of: "meower-directory.php", with: "meower-voicemail.php")
        }
        return parts.url
    }
}

public enum Waveform {
    /// The loudness of a recording in "count" slices, each 0...1, for drawing it.
    /// Empty when the file is not 16-bit PCM.
    public static func peaks(wav: Data, count: Int) -> [Float] {
        let bytes = [UInt8](wav)
        func tag(_ at: Int) -> String { String(decoding: bytes[at..<at + 4], as: UTF8.self) }
        func number(_ at: Int, _ length: Int) -> Int {
            (0..<length).reduce(0) { $0 | Int(bytes[at + $1]) << (8 * $1) }
        }
        guard count > 0, bytes.count > 12, tag(0) == "RIFF", tag(8) == "WAVE" else { return [] }

        var offset = 12
        var isPCM16 = false
        while offset + 8 <= bytes.count {
            let size = number(offset + 4, 4)
            let start = offset + 8
            if tag(offset) == "fmt ", start + 16 <= bytes.count {
                isPCM16 = number(start, 2) == 1 && number(start + 14, 2) == 16
            } else if tag(offset) == "data" {
                guard isPCM16 else { return [] }
                let samples = (min(start + size, bytes.count) - start) / 2
                guard samples > 0 else { return [] }
                var peaks = [Int](repeating: 0, count: count)
                for index in 0..<samples {
                    let value = Int(Int16(bitPattern: UInt16(number(start + index * 2, 2))))
                    let slice = index * count / samples
                    peaks[slice] = max(peaks[slice], abs(value))
                }
                // A floor, so that a silent message does not look like shouting.
                let top = Float(max(peaks.max() ?? 0, 2000))
                return peaks.map { Float($0) / top }
            }
            offset = start + size + size % 2
        }
        return []
    }
}

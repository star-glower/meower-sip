import Foundation

public enum SIPTransport: String, Codable, CaseIterable, Sendable, Identifiable {
    case tls, tcp, udp
    public var id: String { rawValue }
}

public enum AudioEncryption: Int, Codable, Sendable {
    case off = 0
    case whenPossible = 1
    case required = 2
}

/// One FreePBX extension. The password is not part of it; it lives in the Keychain.
public struct SIPAccount: Codable, Hashable, Sendable {
    public var server: String
    public var port: Int?
    public var username: String
    public var authUsername: String
    public var transport: SIPTransport
    public var requireEncryptedAudio: Bool
    public var verifyCertificate: Bool
    public var voicemailNumber: String

    public init(
        server: String = "",
        port: Int? = nil,
        username: String = "",
        authUsername: String = "",
        transport: SIPTransport = .tls,
        requireEncryptedAudio: Bool = false,
        verifyCertificate: Bool = true,
        voicemailNumber: String = "*97"
    ) {
        self.server = server
        self.port = port
        self.username = username
        self.authUsername = authUsername
        self.transport = transport
        self.requireEncryptedAudio = requireEncryptedAudio
        self.verifyCertificate = verifyCertificate
        self.voicemailNumber = voicemailNumber
    }

    /// Audio keys travel inside the signalling, so encrypting audio is only
    /// meaningful when the signalling itself is encrypted.
    public var audioEncryption: AudioEncryption {
        guard transport == .tls else { return .off }
        return requireEncryptedAudio ? .required : .whenPossible
    }

    /// Accepts what people paste: "sip:pbx.example.org:5061", "https://pbx/admin", " 10.0.0.2 ".
    public static func parseServer(_ input: String) -> (host: String, port: Int?)? {
        var text = input.trimmingCharacters(in: .whitespacesAndNewlines)
        for scheme in ["sips:", "sip:", "https://", "http://"] where text.lowercased().hasPrefix(scheme) {
            text.removeFirst(scheme.count)
            break
        }
        if let end = text.firstIndex(where: { "/;?".contains($0) }) {
            text = String(text[..<end])
        }
        if let at = text.lastIndex(of: "@") {
            text = String(text[text.index(after: at)...])
        }

        var port: Int?
        if text.hasPrefix("[") {
            // [2001:db8::1]:5061
            guard let close = text.firstIndex(of: "]") else { return nil }
            let rest = text[text.index(after: close)...]
            if rest.hasPrefix(":") {
                guard let value = validPort(rest.dropFirst()) else { return nil }
                port = value
            } else if !rest.isEmpty {
                return nil
            }
            text = String(text[text.index(after: text.startIndex)..<close])
        } else if text.filter({ $0 == ":" }).count == 1, let colon = text.firstIndex(of: ":") {
            guard let value = validPort(text[text.index(after: colon)...]) else { return nil }
            port = value
            text = String(text[..<colon])
        }

        let isIPv6 = text.contains(":")
        let allowed = isIPv6 ? "0123456789abcdefABCDEF:." : "-._"
        guard !text.isEmpty, text.count < 254,
              text.allSatisfy({ isIPv6 ? allowed.contains($0) : $0.isLetter || $0.isNumber || allowed.contains($0) })
        else { return nil }
        return (text, port)
    }

    private static func validPort(_ text: some StringProtocol) -> Int? {
        guard let value = Int(text), (1...65535).contains(value) else { return nil }
        return value
    }

    public static func isValidUsername(_ name: String) -> Bool {
        !name.isEmpty && name.count < 64
            && name.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || "._+-*#".contains($0)) }
    }
}

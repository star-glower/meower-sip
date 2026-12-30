import Foundation

/// The code shown by "Set up phone" on the FreePBX page:
/// meower://setup?v=1&server=…&port=…&transport=…&extension=…&secret=…&directory=…&voicemail=…
/// It only fills in the form. Nothing connects before the person says so.
public struct SetupLink: Equatable, Sendable, Identifiable {
    public var account: SIPAccount
    public var password: String
    /// Access keys for the server scripts, present when those features are switched on.
    public var directoryKey: String?
    public var voicemailKey: String?

    public var id: String { "\(account.username)@\(account.server)" }

    public init?(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.count < 2000, let parts = URLComponents(string: text),
              parts.scheme?.lowercased() == "meower", parts.host?.lowercased() == "setup"
        else { return nil }

        let fields = Dictionary(
            (parts.queryItems ?? []).map { ($0.name, $0.value ?? "") }, uniquingKeysWith: { first, _ in first }
        )
        guard fields["v"] == "1",
              let server = fields["server"].flatMap(SIPAccount.parseServer),
              let username = fields["extension"], SIPAccount.isValidUsername(username),
              let secret = fields["secret"], !secret.isEmpty, secret.count < 256,
              let transport = SIPTransport(rawValue: fields["transport"] ?? "tls")
        else { return nil }

        var port = server.port
        if let typed = fields["port"] {
            guard let value = Int(typed), (1...65535).contains(value) else { return nil }
            port = value
        }
        // The usual port is left out, so the form looks as if typed by hand.
        if port == (transport == .tls ? 5061 : 5060) { port = nil }

        account = SIPAccount(server: server.host, port: port, username: username, transport: transport)
        password = secret
        directoryKey = Self.key(fields["directory"])
        voicemailKey = Self.key(fields["voicemail"])
    }

    private static func key(_ text: String?) -> String? {
        guard let text, (16...128).contains(text.count),
              text.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber) })
        else { return nil }
        return text
    }
}

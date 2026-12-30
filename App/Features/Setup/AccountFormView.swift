import MeowerCore
import SwiftUI

/// Enter or change the extension. "Connect" tries it for real before anything is saved.
struct AccountFormView: View {
    /// From a scanned setup code: fills in the form, and switches on the server features with it.
    var link: SetupLink?

    @Environment(Store.self) private var store
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang

    @State private var server = ""
    @State private var username = ""
    @State private var password = ""
    @State private var transport = SIPTransport.tls
    @State private var port = ""
    @State private var authUsername = ""
    @State private var requireEncryptedAudio = false
    @State private var verifyCertificate = true
    @State private var voicemailNumber = "*97"
    @State private var showAdvanced = false
    @State private var candidate: SIPAccount?
    @State private var loaded = false

    var body: some View {
        Form {
            Section {
                TextField(lang("account.server"), text: $server, prompt: Text("pbx.example.org"))
                    .keyboardType(.URL)
                    .textContentType(.URL)
                TextField(lang("account.extension"), text: $username, prompt: Text(lang("account.extension")))
                    .keyboardType(.numbersAndPunctuation)
                SecureField(lang("account.password"), text: $password)
                    .textContentType(.password)
            } header: {
                if link != nil {
                    Text(lang("account.fromCode"))
                        .font(.subheadline)
                        .textCase(nil)
                }
            } footer: {
                if link != nil, !store.isDemo, let saved = store.account?.username {
                    Text(String(format: lang("account.replaces"), saved))
                } else if link == nil {
                    Text(lang("account.hint"))
                }
            }

            Section {
                Picker(lang("account.security"), selection: $transport) {
                    Text(lang("account.security.tls")).tag(SIPTransport.tls)
                    Text("TCP").tag(SIPTransport.tcp)
                    Text("UDP").tag(SIPTransport.udp)
                }
            } footer: {
                Text(transport == .tls ? lang("account.security.tlsHint") : lang("account.security.clearHint"))
            }

            Section {
                DisclosureGroup(lang("account.advanced"), isExpanded: $showAdvanced) {
                    LabeledContent(lang("account.port")) {
                        TextField(transport == .tls ? "5061" : "5060", text: $port)
                            .keyboardType(.numberPad)
                            .multilineTextAlignment(.trailing)
                    }
                    LabeledContent(lang("account.authUsername")) {
                        TextField(username, text: $authUsername)
                            .multilineTextAlignment(.trailing)
                    }
                    LabeledContent(lang("account.voicemailNumber")) {
                        TextField("*97", text: $voicemailNumber)
                            .keyboardType(.numbersAndPunctuation)
                            .multilineTextAlignment(.trailing)
                    }
                    if transport == .tls {
                        Toggle(lang("account.requireEncryptedAudio"), isOn: $requireEncryptedAudio)
                        Toggle(lang("account.verifyCertificate"), isOn: $verifyCertificate)
                    }
                }
            }
        }
        .readableWidth()
        .ambient()
        .autocorrectionDisabled()
        .textInputAutocapitalization(.never)
        .navigationTitle(lang("account.title"))
        .safeAreaBar(edge: .bottom) {
            Button {
                candidate = account
            } label: {
                Text(lang("account.connect")).font(.headline).frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            .disabled(account == nil || password.isEmpty)
            .frame(maxWidth: 440)
            .padding(.horizontal, 24)
            .padding(.bottom, 8)
        }
        .navigationDestination(item: $candidate) { account in
            ConnectionCheckView(account: account, password: password, link: link) { changed in
                transport = changed.transport
                port = changed.port.map(String.init) ?? ""
                verifyCertificate = changed.verifyCertificate
                candidate = changed
            }
            .id(account)
        }
        .onAppear(perform: load)
        .onChange(of: candidate) { _, now in
            // Back from a trial that did not work: return to the saved account.
            if now == nil, phone.status != .ready {
                Task { await phone.connect() }
            }
        }
    }

    private var account: SIPAccount? {
        let extensionNumber = username.trimmingCharacters(in: .whitespaces)
        let login = authUsername.trimmingCharacters(in: .whitespaces)
        guard let parsed = SIPAccount.parseServer(server),
              SIPAccount.isValidUsername(extensionNumber),
              login.isEmpty || SIPAccount.isValidUsername(login)
        else { return nil }
        let typedPort = Int(port).flatMap { (1...65535).contains($0) ? $0 : nil }
        guard port.isEmpty || typedPort != nil else { return nil }
        return SIPAccount(
            server: parsed.host,
            port: typedPort ?? parsed.port,
            username: extensionNumber,
            authUsername: login,
            transport: transport,
            requireEncryptedAudio: requireEncryptedAudio,
            verifyCertificate: verifyCertificate,
            voicemailNumber: DialString.clean(voicemailNumber)
        )
    }

    private func load() {
        guard !loaded else { return }
        loaded = true
        guard let saved = link?.account ?? (store.isDemo ? nil : store.account) else { return }
        server = saved.server
        username = saved.username
        password = link?.password ?? store.password ?? ""
        transport = saved.transport
        port = saved.port.map(String.init) ?? ""
        authUsername = saved.authUsername
        requireEncryptedAudio = saved.requireEncryptedAudio
        verifyCertificate = saved.verifyCertificate
        voicemailNumber = saved.voicemailNumber
    }
}

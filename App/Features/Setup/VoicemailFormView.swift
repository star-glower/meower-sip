import SwiftUI

/// Where to read the messages from. See the README's "Voicemail list".
struct VoicemailFormView: View {
    @Environment(Store.self) private var store
    @Environment(VoicemailBox.self) private var box
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss

    @State private var address = ""
    @State private var token = ""
    @State private var isBusy = false
    @State private var loaded = false

    static let guide = URL(string: "https://github.com/star-glower/meower-sip/blob/main/README.md#voicemail-list")!

    var body: some View {
        Form {
            Section {
                TextField(lang("directory.address"), text: $address, prompt: Text("pbx.example.org"))
                    .keyboardType(.URL)
                SecureField(lang("directory.token"), text: $token)
            } footer: {
                Text(lang("voicemail.setup.hint"))
            }
            Section {
                Link(lang("directory.guide"), destination: Self.guide)
            }
            if let failure = box.failure {
                Section {
                    Label(lang.voicemailText(for: failure), systemImage: "exclamationmark.triangle.fill")
                        .foregroundStyle(.orange)
                }
            }
            if !store.voicemailAddress.isEmpty {
                Section {
                    Button(lang("voicemail.setup.remove"), role: .destructive) {
                        store.removeVoicemail()
                        dismiss()
                    }
                }
            }
        }
        .readableWidth()
        .ambient()
        .autocorrectionDisabled()
        .textInputAutocapitalization(.never)
        .navigationTitle(lang("voicemail.setup.title"))
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaBar(edge: .bottom) {
            Button {
                Task { await connect() }
            } label: {
                Group {
                    if isBusy { ProgressView() } else { Text(lang("voicemail.setup.save")).font(.headline) }
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            .disabled(isBusy || address.isEmpty || token.isEmpty)
            .frame(maxWidth: 440)
            .padding(.horizontal, 24)
            .padding(.bottom, 8)
        }
        .onAppear {
            guard !loaded else { return }
            loaded = true
            let known = store.voicemailAddress.isEmpty ? store.directoryAddress : store.voicemailAddress
            address = known.isEmpty ? (store.account?.server ?? "") : known
            token = store.voicemailToken ?? ""
        }
    }

    private func connect() async {
        isBusy = true
        defer { isBusy = false }
        store.saveVoicemail(address: address, token: token.trimmingCharacters(in: .whitespacesAndNewlines))
        await box.refresh()
        if box.failure == nil { dismiss() }
    }
}

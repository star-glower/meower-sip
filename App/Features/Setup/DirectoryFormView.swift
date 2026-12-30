import SwiftUI

/// Where to read the extension list from. See the README's "Company directory".
struct DirectoryFormView: View {
    /// Set during setup: called after a successful sync or when skipped.
    var onDone: (() -> Void)?

    @Environment(AppModel.self) private var model
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss

    @State private var address = ""
    @State private var token = ""
    @State private var failure: DirectorySync.Failure?
    @State private var isBusy = false
    @State private var loaded = false

    private let guide = URL(string: "https://github.com/star-glower/meower-sip/blob/main/README.md#company-directory")!

    var body: some View {
        Form {
            Section {
                TextField(lang("directory.address"), text: $address, prompt: Text("pbx.example.org"))
                    .keyboardType(.URL)
                SecureField(lang("directory.token"), text: $token)
            } footer: {
                Text(lang("directory.hint"))
            }
            Section {
                Link(lang("directory.guide"), destination: guide)
            }
            if let failure {
                Section {
                    Label(lang.text(for: failure), systemImage: "exclamationmark.triangle.fill")
                        .foregroundStyle(.orange)
                }
            }
        }
        .readableWidth()
        .ambient()
        .autocorrectionDisabled()
        .textInputAutocapitalization(.never)
        .navigationTitle(lang("directory.title"))
        .safeAreaBar(edge: .bottom) {
            VStack(spacing: 10) {
                Button {
                    Task { await sync() }
                } label: {
                    Group {
                        if isBusy { ProgressView() } else { Text(lang("directory.sync")).font(.headline) }
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent)
                .disabled(isBusy || address.isEmpty || token.isEmpty)
                if let onDone {
                    Button(lang("directory.skip"), action: onDone)
                        .buttonStyle(.glass)
                }
            }
            .controlSize(.large)
            .frame(maxWidth: 440)
            .padding(.horizontal, 24)
            .padding(.bottom, 8)
        }
        .onAppear {
            guard !loaded else { return }
            loaded = true
            address = store.directoryAddress.isEmpty ? (store.account?.server ?? "") : store.directoryAddress
            token = store.directoryToken ?? ""
        }
    }

    private func sync() async {
        isBusy = true
        defer { isBusy = false }
        store.saveDirectory(address: address, token: token.trimmingCharacters(in: .whitespacesAndNewlines))
        failure = await model.syncDirectory()
        guard failure == nil else { return }
        if let onDone { onDone() } else { dismiss() }
    }
}

import SwiftUI

/// Ends first-run setup, or closes the sheet it was opened in from Settings.
struct CloseSetup {
    let action: @MainActor () -> Void
    @MainActor func callAsFunction() { action() }
}

extension EnvironmentValues {
    @Entry var closeSetup = CloseSetup {}
}

/// First launch: welcome, then the extension, then optionally the directory.
struct SetupView: View {
    @Environment(Store.self) private var store
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang
    @Environment(\.closeSetup) private var closeSetup
    @AppStorage("language") private var language: AppLanguage = .system
    @State private var showAccount = false
    @State private var showScanner = false

    var body: some View {
        NavigationStack {
            welcome
                .sheet(isPresented: $showScanner) { ScanView() }
                .navigationDestination(isPresented: $showAccount) {
                    AccountFormView()
                }
        }
    }

    private var welcome: some View {
        VStack(spacing: 16) {
            Spacer()
            PawMark(size: 120)
            Text("Meower SIP")
                .font(.system(.largeTitle, design: .rounded).bold())
            Text(lang("setup.welcome"))
                .font(.title3)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            Spacer()
            GlassEffectContainer(spacing: 12) {
                VStack(spacing: 12) {
                    Button {
                        showScanner = true
                    } label: {
                        Label(lang("setup.scan"), systemImage: "qrcode.viewfinder")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.glassProminent)
                    Button {
                        showAccount = true
                    } label: {
                        Text(lang("setup.connect")).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.glass)
                    Button {
                        store.enterDemo()
                        closeSetup()
                        Task { await phone.connect() }
                    } label: {
                        Text(lang("setup.demo")).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.glass)
                }
                .controlSize(.large)
            }
            Text(lang("settings.emergency"))
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        // On an iPad the buttons stay near the logo instead of sinking to the far end.
        .frame(maxWidth: 440, maxHeight: 760)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { AmbientBackground() }
        .toolbar {
            Menu {
                Picker(lang("settings.language"), selection: $language) {
                    ForEach(AppLanguage.allCases) { option in
                        Text(option.nativeName ?? lang("settings.language.system")).tag(option)
                    }
                }
            } label: {
                Label(lang("settings.language"), systemImage: "globe")
            }
        }
    }
}

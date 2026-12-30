import SwiftUI

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang
    @AppStorage("language") private var language: AppLanguage = .system
    @AppStorage("appearance") private var appearance: AppAppearance = .system

    @State private var showAccount = false
    @State private var showDirectory = false
    @State private var showScanner = false
    @State private var confirmRemove = false
    #if DEBUG
    /// For the screenshot of that page ("-about YES").
    @State private var showAbout = UserDefaults.standard.bool(forKey: "about")
    #endif

    /// The server features, each with the part of the README that sets it up.
    private var guides: [(title: String, icon: String, anchor: String)] {
        [
            (lang("settings.guide.page"), "switch.2", "#the-freepbx-page"),
            (lang("settings.guide.alerts"), "bell.badge", "#ringing-when-the-app-is-closed"),
            (lang("live.title"), "waveform", "#live-voicemail"),
            (lang("settings.guide.screening"), "person.fill.questionmark", "#ask-reason-for-calling"),
            (lang("voicemail.setup.title"), "recordingtape", "#voicemail-list"),
            (lang("directory.title"), "person.2", "#company-directory"),
        ]
    }

    var body: some View {
        NavigationStack {
            Form {
                if store.isDemo { demoSection } else { accountSections }

                Section {
                    ForEach(guides, id: \.anchor) { guide in
                        WebRow(title: guide.title, icon: guide.icon,
                               address: AboutView.project + "/blob/main/README.md" + guide.anchor)
                    }
                } header: {
                    Text(lang("settings.server"))
                } footer: {
                    Text(lang("settings.server.hint"))
                }

                Section {
                    Picker(lang("settings.language"), selection: $language) {
                        ForEach(AppLanguage.allCases) { option in
                            Text(option.nativeName ?? lang("settings.language.system")).tag(option)
                        }
                    }
                    Picker(lang("settings.appearance"), selection: $appearance) {
                        ForEach(AppAppearance.allCases) { option in
                            Text(title(for: option)).tag(option)
                        }
                    }
                }

                Section(lang("settings.about")) {
                    NavigationLink(lang("about.title")) { AboutView() }
                    NavigationLink(lang("settings.diagnostics")) { DiagnosticsView() }
                    LabeledContent(lang("settings.version"), value: AboutView.version)
                }

                Section {
                    if !store.isDemo {
                        Button(lang("settings.remove"), role: .destructive) { confirmRemove = true }
                    }
                } footer: {
                    Text(lang("settings.emergency"))
                }
            }
            .readableWidth()
            .ambient()
            .tabTitle(lang("tab.settings"))
            .sheet(isPresented: $showScanner) { ScanView() }
            .sheet(isPresented: $showAccount) {
                NavigationStack {
                    AccountFormView()
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button(lang("common.cancel")) { showAccount = false }
                            }
                        }
                }
                .environment(\.closeSetup, CloseSetup { showAccount = false })
                .onDisappear { Task { if phone.status != .ready { await phone.connect() } } }
            }
            .sheet(isPresented: $showDirectory) {
                NavigationStack {
                    DirectoryFormView()
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button(lang("common.cancel")) { showDirectory = false }
                            }
                        }
                }
            }
            .confirmationDialog(lang("settings.remove"), isPresented: $confirmRemove, titleVisibility: .visible) {
                Button(lang("settings.remove"), role: .destructive) {
                    Task {
                        await phone.disconnect()
                        store.removeAccount()
                        model.isOnboarding = true
                    }
                }
            } message: {
                Text(lang("settings.removeHint"))
            }
            #if DEBUG
            .navigationDestination(isPresented: $showAbout) { AboutView() }
            #endif
        }
    }

    @ViewBuilder private var accountSections: some View {
        @Bindable var store = store
        Section(lang("settings.account")) {
            LabeledContent(lang("account.extension"), value: store.account?.username ?? "")
            LabeledContent(lang("account.server"), value: store.account?.server ?? "")
            LabeledContent(lang("settings.status")) { StatusPill() }
            Button(lang("settings.editAccount")) { showAccount = true }
            Button(lang("setup.scan")) { showScanner = true }
            Toggle(lang("settings.recents"), isOn: $store.showsCallsInPhoneApp)
        }
        Section(lang("directory.title")) {
            if store.directoryAddress.isEmpty {
                Button(lang("check.addDirectory")) { showDirectory = true }
            } else {
                if let last = store.lastSync {
                    LabeledContent(lang("directory.updated")) {
                        Text(last, format: .relative(presentation: .named))
                    }
                }
                Button(lang("common.edit")) { showDirectory = true }
                Button(lang("directory.remove"), role: .destructive) { store.removeDirectory() }
            }
        }
    }

    private var demoSection: some View {
        Section {
            Button { phone.simulateIncoming() } label: {
                ActionLabel(lang("demo.incoming"), "phone.arrow.down.left")
            }
            Button { phone.simulateIncoming(.screening) } label: {
                ActionLabel(lang("demo.screened"), "person.fill.questionmark")
            }
            Button { phone.simulateIncoming(.liveVoicemail) } label: {
                ActionLabel(lang("demo.live"), "waveform")
            }
            Button(lang("demo.leave"), role: .destructive) {
                Task {
                    await phone.disconnect()
                    store.leaveDemo()
                    model.isOnboarding = !store.isSetUp
                    await phone.connect()
                }
            }
        } footer: {
            Text(lang("demo.hint"))
        }
    }

    private func title(for option: AppAppearance) -> String {
        switch option {
        case .system: lang("settings.appearance.system")
        case .light: lang("settings.appearance.light")
        case .dark: lang("settings.appearance.dark")
        }
    }
}

/// What the engine said, with secrets removed, for finding out why something failed.
private struct DiagnosticsView: View {
    @Environment(Diagnostics.self) private var diagnostics
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 4) {
                ForEach(Array(diagnostics.lines.enumerated()), id: \.offset) { _, line in
                    Text(line).font(.caption2.monospaced()).textSelection(.enabled)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding()
        }
        .defaultScrollAnchor(.bottom)
        .ambient()
        .navigationTitle(lang("settings.diagnostics"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ShareLink(item: diagnostics.report(transport: store.account?.transport.rawValue ?? "-"))
            Button(lang("calls.clear"), systemImage: "trash") { diagnostics.clear() }
        }
    }
}

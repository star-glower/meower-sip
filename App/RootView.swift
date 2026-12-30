import MeowerCore
import SwiftUI

/// Setup on first launch, otherwise the tabs. A call covers everything.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang
    @Environment(\.horizontalSizeClass) private var sizeClass
    @State private var tab = AppTab.initial

    var body: some View {
        @Bindable var model = model
        Group {
            if model.isOnboarding {
                SetupView()
            } else {
                tabs
            }
        }
        .environment(\.closeSetup, CloseSetup { model.isOnboarding = false })
        .sheet(item: $model.setupLink) { link in
            setup(from: link)
        }
        .fullScreenCover(isPresented: .constant(phone.call != nil)) {
            InCallView()
                .phoneAlerts(active: true)
        }
        .phoneAlerts(active: phone.call == nil)
        .onOpenURL { url in
            // "meower://wake" only has to open the app, which has happened by now.
            guard phone.call == nil, let link = SetupLink(url.absoluteString) else { return }
            model.setupLink = link
        }
    }

    /// The scanned code fills in the form; connecting stays the person's decision.
    private func setup(from link: SetupLink) -> some View {
        NavigationStack {
            AccountFormView(link: link)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(lang("common.cancel")) { model.setupLink = nil }
                    }
                }
        }
        .environment(\.closeSetup, CloseSetup {
            model.setupLink = nil
            model.isOnboarding = false
        })
        .onDisappear { Task { if phone.status != .ready { await phone.connect() } } }
    }

    private var tabs: some View {
        TabView(selection: $tab) {
            Tab(lang("tab.calls"), systemImage: "phone.fill", value: AppTab.calls) {
                CallsView()
            }
            Tab(lang("tab.people"), systemImage: "person.2.fill", value: AppTab.people) {
                PeopleView()
            }
            // With room for it, the keypad sits next to the calls instead.
            if sizeClass != .regular {
                Tab(lang("tab.keypad"), systemImage: "circle.grid.3x3.fill", value: AppTab.keypad) {
                    KeypadView()
                }
            }
            Tab(lang("tab.voicemail"), systemImage: "recordingtape", value: AppTab.voicemail) {
                VoicemailView()
            }
            .badge(phone.voicemailCount)
            Tab(lang("tab.settings"), systemImage: "gearshape.fill", value: AppTab.settings) {
                SettingsView()
            }
        }
        .tabViewStyle(.sidebarAdaptable)
        .tabBarMinimizeBehavior(.onScrollDown)
        .onChange(of: sizeClass) { _, size in
            if size == .regular, tab == .keypad { tab = .calls }
        }
    }
}

enum AppTab: String {
    case calls, people, keypad, voicemail, settings

    /// Screenshots start on the screen they want to show ("-tab people").
    static var initial: AppTab {
        #if DEBUG
        if let name = UserDefaults.standard.string(forKey: "tab"), let tab = AppTab(rawValue: name) { return tab }
        #endif
        return .calls
    }
}

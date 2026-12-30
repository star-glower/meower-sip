import SwiftUI

/// Setup on first launch, otherwise the five tabs. A call covers everything.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang

    var body: some View {
        Group {
            if model.isOnboarding {
                SetupView()
                    .environment(\.closeSetup, CloseSetup { model.isOnboarding = false })
            } else {
                tabs
            }
        }
        .fullScreenCover(isPresented: .constant(phone.call != nil)) {
            InCallView()
                .phoneAlerts(active: true)
        }
        .phoneAlerts(active: phone.call == nil)
    }

    private var tabs: some View {
        TabView {
            Tab(lang("tab.calls"), systemImage: "phone.fill") {
                CallsView()
            }
            Tab(lang("tab.people"), systemImage: "person.2.fill") {
                PeopleView()
            }
            Tab(lang("tab.keypad"), systemImage: "circle.grid.3x3.fill") {
                KeypadView()
            }
            Tab(lang("tab.voicemail"), systemImage: "recordingtape") {
                VoicemailView()
            }
            .badge(phone.voicemailCount)
            Tab(lang("tab.settings"), systemImage: "gearshape.fill") {
                SettingsView()
            }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
    }
}

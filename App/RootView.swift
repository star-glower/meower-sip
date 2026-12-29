import SwiftUI

/// The five tabs. The system tab bar provides the Liquid Glass look.
struct RootView: View {
    @Environment(\.appLanguage) private var lang

    var body: some View {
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
            Tab(lang("tab.settings"), systemImage: "gearshape.fill") {
                SettingsView()
            }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
    }
}

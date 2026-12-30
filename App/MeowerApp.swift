import SwiftUI

@main
struct MeowerApp: App {
    @AppStorage("language") private var language: AppLanguage = .system
    @AppStorage("appearance") private var appearance: AppAppearance = .system
    @Environment(\.scenePhase) private var scenePhase
    @State private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(model.store)
                .environment(model.phone)
                .environment(model.voicemail)
                .environment(model.diagnostics)
                .environment(\.appLanguage, language)
                .environment(\.locale, language.locale)
                .preferredColorScheme(appearance.colorScheme)
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            switch phase {
            case .active:
                model.phone.becameActive()
                Task { await model.syncDirectoryIfOld() }
            case .background:
                model.phone.enteredBackground()
            default:
                break
            }
        }
    }
}

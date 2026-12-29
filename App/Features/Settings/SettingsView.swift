import SwiftUI

struct SettingsView: View {
    @Environment(\.appLanguage) private var lang
    @AppStorage("language") private var language: AppLanguage = .system
    @AppStorage("appearance") private var appearance: AppAppearance = .system

    private let sourceURL = URL(string: "https://github.com/star-glower/meower-sip")!

    private var version: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    var body: some View {
        NavigationStack {
            Form {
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
                    LabeledContent(lang("settings.version"), value: version)
                    Link(lang("settings.source"), destination: sourceURL)
                }
                Section {} footer: {
                    Text(lang("settings.emergency"))
                }
            }
            .navigationTitle(lang("tab.settings"))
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

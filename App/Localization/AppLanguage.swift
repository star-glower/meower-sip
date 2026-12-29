import SwiftUI

/// The language chosen inside the app. It takes effect at once, without a restart.
enum AppLanguage: String, CaseIterable, Identifiable {
    case system
    case english = "en"
    case german = "de"
    case russian = "ru"
    case romanian = "ro"
    case moldovan = "ro-MD"

    var id: String { rawValue }

    /// Each language is listed under its own name, so these are never translated.
    var nativeName: String? {
        switch self {
        case .system: nil
        case .english: "English"
        case .german: "Deutsch"
        case .russian: "Русский"
        case .romanian: "Română"
        case .moldovan: "Română (Moldova)"
        }
    }

    var locale: Locale {
        self == .system ? .autoupdatingCurrent : Locale(identifier: rawValue)
    }

    private var bundle: Bundle {
        guard self != .system,
              let path = Bundle.main.path(forResource: rawValue, ofType: "lproj"),
              let bundle = Bundle(path: path)
        else { return .main }
        return bundle
    }

    /// Looks up a key from Localizable.xcstrings: `lang("tab.calls")`.
    func callAsFunction(_ key: String) -> String {
        bundle.localizedString(forKey: key, value: nil, table: nil)
    }
}

extension EnvironmentValues {
    @Entry var appLanguage: AppLanguage = .system
}

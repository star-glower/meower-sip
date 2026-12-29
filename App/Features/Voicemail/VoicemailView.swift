import SwiftUI

struct VoicemailView: View {
    @Environment(\.appLanguage) private var lang

    var body: some View {
        NavigationStack {
            ContentUnavailableView(
                lang("voicemail.empty.title"),
                systemImage: "recordingtape",
                description: Text(lang("voicemail.empty.message"))
            )
            .navigationTitle(lang("tab.voicemail"))
        }
    }
}

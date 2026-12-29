import SwiftUI

struct CallsView: View {
    @Environment(\.appLanguage) private var lang

    var body: some View {
        NavigationStack {
            ContentUnavailableView(
                lang("calls.empty.title"),
                systemImage: "phone",
                description: Text(lang("calls.empty.message"))
            )
            .navigationTitle(lang("tab.calls"))
        }
    }
}

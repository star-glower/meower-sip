import SwiftUI

struct PeopleView: View {
    @Environment(\.appLanguage) private var lang

    var body: some View {
        NavigationStack {
            ContentUnavailableView(
                lang("people.empty.title"),
                systemImage: "person.2",
                description: Text(lang("people.empty.message"))
            )
            .navigationTitle(lang("tab.people"))
        }
    }
}

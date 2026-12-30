import MeowerCore
import SwiftUI

struct ContactRow: View {
    var contact: Contact
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang

    var body: some View {
        let line = phone.lines[contact.number]
        HStack(spacing: 12) {
            Avatar(name: contact.name, number: contact.number, line: line)
            VStack(alignment: .leading, spacing: 2) {
                Text(contact.name.isEmpty ? contact.number : contact.name).font(.body.weight(.medium)).lineLimit(1)
                if let detail = detail(line) {
                    Text(detail).font(.footnote.monospacedDigit()).foregroundStyle(.secondary).lineLimit(1)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }

    /// "110 · Busy", or just one of the two.
    private func detail(_ line: LineState?) -> String? {
        let parts = [contact.name.isEmpty ? nil : contact.number, line.map { lang.text(for: $0) }]
        let text = parts.compactMap(\.self).joined(separator: " · ")
        return text.isEmpty ? nil : text
    }
}

/// The server's directory and the user's own contacts.
struct PeopleView: View {
    @Environment(AppModel.self) private var model
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang

    @State private var query = ""
    @State private var editing: Contact?
    @State private var syncFailure: DirectorySync.Failure?

    private var found: [Contact] { ContactBook.search(query, in: store.contacts) }

    var body: some View {
        NavigationStack {
            Group {
                if store.contacts.isEmpty {
                    ContentUnavailableView {
                        Label(lang("people.empty.title"), systemImage: "person.2")
                    } description: {
                        Text(lang("people.empty.message"))
                    } actions: {
                        Button(lang("people.add")) { editing = Contact(name: "", number: "") }
                            .buttonStyle(.glassProminent)
                    }
                } else {
                    list
                }
            }
            .background { AmbientBackground() }
            .tabTitle(lang("tab.people"))
            .toolbar {
                Button(lang("people.add"), systemImage: "plus") { editing = Contact(name: "", number: "") }
            }
            .sheet(item: $editing) { contact in
                ContactEditor(contact: contact)
            }
        }
    }

    private var list: some View {
        List {
            if let syncFailure {
                Label(lang.text(for: syncFailure), systemImage: "exclamationmark.triangle.fill")
                    .foregroundStyle(.orange)
            }
            section(lang("people.favorites"), found.filter(\.isFavorite))
            section(lang("people.directory"), found.filter { $0.source == .directory && !$0.isFavorite })
            section(lang("people.mine"), found.filter { $0.source == .manual && !$0.isFavorite })
        }
        .readableWidth()
        .scrollContentBackground(.hidden)
        // Searching is the point of this list, so the field does not hide until you scroll.
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: lang("people.search"))
        .refreshable {
            syncFailure = await model.syncDirectory()
        }
    }

    @ViewBuilder private func section(_ title: String, _ contacts: [Contact]) -> some View {
        if !contacts.isEmpty {
            Section(title) {
                ForEach(contacts) { contact in
                    Button {
                        phone.place(contact.number)
                    } label: {
                        ContactRow(contact: contact)
                    }
                    .tint(.primary)
                    .swipeActions(edge: .leading) {
                        Button(lang("people.favorite"), systemImage: contact.isFavorite ? "star.slash" : "star") {
                            store.toggleFavorite(contact)
                        }
                        .tint(.orange)
                    }
                    .swipeActions(edge: .trailing) {
                        if contact.source == .manual {
                            Button(lang("common.delete"), role: .destructive) { store.delete(contact) }
                            Button(lang("common.edit")) { editing = contact }
                        }
                    }
                    .contextMenu {
                        Button(lang("people.favorite"), systemImage: "star") { store.toggleFavorite(contact) }
                        if contact.source == .manual {
                            Button(lang("common.edit"), systemImage: "pencil") { editing = contact }
                        }
                    }
                }
            }
        }
    }
}

private struct ContactEditor: View {
    @State var contact: Contact
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                TextField(lang("contact.name"), text: $contact.name)
                TextField(lang("keypad.number"), text: $contact.number)
                    .keyboardType(.phonePad)
                Toggle(lang("people.favorite"), isOn: $contact.isFavorite)
            }
            .navigationTitle(lang("tab.people"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(lang("common.cancel")) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(lang("common.save")) {
                        var saved = contact
                        saved.name = saved.name.trimmingCharacters(in: .whitespaces)
                        saved.number = DialString.clean(saved.number)
                        store.upsert(saved)
                        dismiss()
                    }
                    .disabled(DialString.clean(contact.number).isEmpty)
                }
            }
        }
        .presentationDetents([.medium])
    }
}

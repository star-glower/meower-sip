import MeowerCore
import SwiftUI

/// Favourites on top, then recent calls: launching the app and one tap makes a call.
struct CallsView: View {
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang
    @Environment(\.horizontalSizeClass) private var sizeClass
    @State private var confirmClear = false
    @State private var number = ""

    /// A tablet has room for the keypad next to the calls, like a desk phone.
    private var showsKeypad: Bool { sizeClass == .regular }

    private var favorites: [Contact] {
        ContactBook.sorted(store.contacts.filter(\.isFavorite))
    }

    var body: some View {
        NavigationStack {
            HStack(spacing: 0) {
                calls
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                if showsKeypad {
                    Divider()
                    Dialer(number: $number)
                        .frame(width: 390)
                }
            }
            .background { AmbientBackground() }
            .navigationTitle(lang("tab.calls"))
            .navigationBarTitleDisplayMode(showsKeypad ? .inline : .automatic)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    StatusPill()
                }
                if !store.history.isEmpty {
                    ToolbarItem(placement: showsKeypad ? .topBarLeading : .topBarTrailing) {
                        Button(lang("calls.clear"), systemImage: "trash") { confirmClear = true }
                    }
                }
                if showsKeypad {
                    ToolbarItem(placement: .topBarTrailing) {
                        PasteNumberButton(number: $number)
                    }
                    .sharedBackgroundVisibility(.hidden)
                }
            }
            .confirmationDialog(lang("calls.clear"), isPresented: $confirmClear, titleVisibility: .visible) {
                Button(lang("calls.clear"), role: .destructive) { store.clearHistory() }
            }
        }
    }

    @ViewBuilder private var calls: some View {
        if store.history.isEmpty, favorites.isEmpty, problem == nil {
            ContentUnavailableView(
                lang("calls.empty.title"),
                systemImage: "phone",
                description: Text(lang("calls.empty.message") + "\n\n" + lang("calls.openOnly"))
            )
        } else {
            list
        }
    }

    private var problem: RegistrationProblem? {
        if case .failed(let problem) = phone.status { problem } else { nil }
    }

    private var list: some View {
        List {
            if let problem {
                Section {
                    VStack(alignment: .leading, spacing: 6) {
                        Label(lang.title(for: problem), systemImage: "exclamationmark.triangle.fill")
                            .font(.headline)
                            .foregroundStyle(.orange)
                        Text(lang.advice(for: problem)).font(.subheadline)
                    }
                    Button(lang("check.retry")) { Task { await phone.connect() } }
                }
            }
            if !favorites.isEmpty {
                Section(lang("people.favorites")) {
                    ScrollView(.horizontal) {
                        HStack(spacing: 14) {
                            ForEach(favorites) { contact in
                                favorite(contact)
                            }
                        }
                        .padding(.vertical, 4)
                    }
                    .scrollIndicators(.hidden)
                }
            }
            Section {
                ForEach(store.history) { record in
                    Button {
                        phone.place(record.number)
                    } label: {
                        row(record)
                    }
                    .tint(.primary)
                    .swipeActions {
                        Button(lang("common.delete"), role: .destructive) { store.delete(record) }
                    }
                }
            } header: {
                if !store.history.isEmpty { Text(lang("calls.recent")) }
            } footer: {
                Text(lang("calls.openOnly"))
            }
        }
        .scrollContentBackground(.hidden)
    }

    private func favorite(_ contact: Contact) -> some View {
        Button {
            phone.place(contact.number)
        } label: {
            VStack(spacing: 6) {
                Avatar(name: contact.name, number: contact.number, size: 58, line: phone.lines[contact.number])
                Text(contact.name.split(separator: " ").first.map(String.init) ?? contact.number)
                    .font(.caption)
                    .lineLimit(1)
            }
            .frame(width: 68)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(lang("keypad.call") + " " + (contact.name.isEmpty ? contact.number : contact.name))
        .accessibilityValue(phone.lines[contact.number].map { lang.text(for: $0) } ?? "")
    }

    private func row(_ record: CallRecord) -> some View {
        let name = store.name(for: record.number) ?? record.name
        return HStack(spacing: 12) {
            Avatar(name: name, number: record.number, line: phone.lines[record.number])
            VStack(alignment: .leading, spacing: 2) {
                Text(name ?? record.number)
                    .font(.body.weight(.medium))
                    .foregroundStyle(record.outcome == .missed ? Color.red : Color.primary)
                    .lineLimit(1)
                HStack(spacing: 4) {
                    Image(systemName: record.direction == .incoming ? "arrow.down.left" : "arrow.up.right")
                        .imageScale(.small)
                        .accessibilityHidden(true)
                    Text(detail(record)).lineLimit(1)
                }
                .font(.footnote)
                .foregroundStyle(.secondary)
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            Spacer()
            Text(record.date, format: .relative(presentation: .named))
                .font(.footnote)
                .foregroundStyle(.secondary)
        }
    }

    private func detail(_ record: CallRecord) -> String {
        let outcome = switch record.outcome {
        case .answered: CallDuration.text(record.duration)
        case .missed: lang("calls.missed")
        case .declined: lang("calls.declined")
        case .unanswered: lang("calls.unanswered")
        case .failed: lang("calls.failed")
        }
        return "\(record.number) · \(outcome)"
    }
}

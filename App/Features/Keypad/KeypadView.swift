import MeowerCore
import SwiftUI
import UIKit

private struct KeypadKey: Identifiable {
    let digit: String
    var letters = ""
    var id: String { digit }

    static let rows: [[KeypadKey]] = [
        [.init(digit: "1"), .init(digit: "2", letters: "ABC"), .init(digit: "3", letters: "DEF")],
        [.init(digit: "4", letters: "GHI"), .init(digit: "5", letters: "JKL"), .init(digit: "6", letters: "MNO")],
        [.init(digit: "7", letters: "PQRS"), .init(digit: "8", letters: "TUV"), .init(digit: "9", letters: "WXYZ")],
        [.init(digit: "*"), .init(digit: "0", letters: "+"), .init(digit: "#")],
    ]
}

/// The twelve glass keys, used for dialling and for tones during a call.
struct DialPad: View {
    var keySize: CGFloat = 76
    /// Holding 0 types "+" while dialling; tones have no "+".
    var offersPlus = true
    var tap: (String) -> Void
    @State private var presses = 0

    var body: some View {
        GlassEffectContainer(spacing: 14) {
            Grid(horizontalSpacing: 22, verticalSpacing: 14) {
                ForEach(KeypadKey.rows.indices, id: \.self) { row in
                    GridRow {
                        ForEach(KeypadKey.rows[row]) { key in
                            button(key)
                        }
                    }
                }
            }
        }
        .sensoryFeedback(.selection, trigger: presses)
    }

    private func button(_ key: KeypadKey) -> some View {
        VStack(spacing: 0) {
            Text(key.digit).font(.system(size: 32, weight: .regular, design: .rounded))
            Text(key.letters).font(.system(size: 10, weight: .semibold)).frame(height: 12)
        }
        .frame(width: keySize, height: keySize)
        .contentShape(.circle)
        .glassEffect(.regular.interactive(), in: .circle)
        // One or the other, never both: holding 0 gives "+" without also typing "0".
        .gesture(
            LongPressGesture(minimumDuration: 0.6)
                .exclusively(before: TapGesture())
                .onEnded { gesture in
                    switch gesture {
                    case .first: press(key.digit == "0" && offersPlus ? "+" : key.digit)
                    case .second: press(key.digit)
                    }
                }
        )
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(key.digit)
        .accessibilityAddTraits([.isButton, .isKeyboardKey])
        .accessibilityAction { press(key.digit) }
    }

    private func press(_ digit: String) {
        presses += 1
        tap(digit)
    }
}

/// The keypad as its own tab, on a phone.
struct KeypadView: View {
    @Environment(\.appLanguage) private var lang
    @State private var number = ""

    var body: some View {
        NavigationStack {
            Dialer(number: $number)
                .background { AmbientBackground() }
                .navigationTitle(lang("tab.keypad"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        StatusPill()
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        PasteNumberButton(number: $number)
                    }
                    .sharedBackgroundVisibility(.hidden)
                }
        }
    }
}

/// One round button: the system's paste control draws its own shape,
/// so a toolbar must not put a second capsule around it.
struct PasteNumberButton: View {
    @Binding var number: String

    var body: some View {
        PasteButton(payloadType: String.self) { strings in
            Task { @MainActor in
                number += DialString.clean(strings.joined())
            }
        }
        .labelStyle(.iconOnly)
        .buttonBorderShape(.circle)
    }
}

/// Dial pad with suggestions. The number is kept as text, so leading zeros, * and # survive.
struct Dialer: View {
    @Binding var number: String
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang

    private let keySize: CGFloat = 76

    private var suggestions: [Suggestion] {
        Suggestions.matching(number, contacts: store.contacts, history: store.history)
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                suggestionList
                numberField
                DialPad(keySize: keySize) { number += $0 }
                actions
            }
            .padding()
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.bottom)
        .scrollBounceBehavior(.basedOnSize)
    }

    /// Always takes the same height, so the keys never jump while typing.
    private var suggestionList: some View {
        VStack(spacing: 2) {
            ForEach(suggestions) { suggestion in
                HStack(spacing: 12) {
                    Button {
                        number = suggestion.number
                    } label: {
                        HStack(spacing: 12) {
                            Avatar(name: suggestion.name, number: suggestion.number, size: 32,
                                   line: phone.lines[suggestion.number])
                            highlighted(suggestion.number)
                                .font(.body.monospacedDigit())
                            Text(suggestion.name ?? "")
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                            Spacer()
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityValue(phone.lines[suggestion.number].map { lang.text(for: $0) } ?? "")
                    Button {
                        number = ""
                        phone.place(suggestion.number)
                    } label: {
                        Image(systemName: "phone.fill").foregroundStyle(.green).frame(width: 44, height: 40)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(lang("keypad.call") + " " + suggestion.number)
                }
                .frame(height: 42)
            }
        }
        .frame(maxWidth: 340)
        .frame(height: 130, alignment: .bottom)
    }

    /// The digits already typed stand out.
    private func highlighted(_ full: String) -> Text {
        let head = Text(number).bold().foregroundStyle(.tint)
        let tail = Text(String(full.dropFirst(number.count)))
        return Text("\(head)\(tail)")
    }

    private var numberField: some View {
        Text(number.isEmpty ? " " : number)
            .font(.system(.largeTitle, design: .rounded).monospacedDigit())
            .lineLimit(1)
            .truncationMode(.head)
            .frame(maxWidth: .infinity, minHeight: 44)
            .contentShape(.rect)
            .contextMenu {
                if !number.isEmpty {
                    Button(lang("common.copy"), systemImage: "doc.on.doc") {
                        UIPasteboard.general.string = number
                    }
                }
            }
            .accessibilityLabel(lang("keypad.number"))
            .accessibilityValue(number)
    }

    private var actions: some View {
        HStack(spacing: 22) {
            Color.clear.frame(width: keySize, height: 1)

            Button {
                if number.isEmpty {
                    // Like a desk phone: call with an empty field brings back the last number.
                    number = store.history.first { $0.direction == .outgoing }?.number ?? ""
                } else {
                    phone.place(number)
                    number = ""
                }
            } label: {
                Image(systemName: "phone.fill")
                    .font(.title)
                    .frame(width: keySize - 24, height: keySize - 24)
            }
            .buttonStyle(.glassProminent)
            .buttonBorderShape(.circle)
            .tint(.green)
            .accessibilityLabel(lang("keypad.call"))

            Image(systemName: "delete.left")
                .font(.title2)
                .frame(width: keySize, height: keySize)
                .contentShape(.circle)
                .onTapGesture {
                    if !number.isEmpty { number.removeLast() }
                }
                .onLongPressGesture { number = "" }
                .opacity(number.isEmpty ? 0 : 1)
                .accessibilityAddTraits(.isButton)
                .accessibilityLabel(lang("keypad.delete"))
        }
    }
}

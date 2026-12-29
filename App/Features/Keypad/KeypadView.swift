import SwiftUI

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

/// Dial pad. The number is kept as text, so leading zeros, * and # survive.
struct KeypadView: View {
    @Environment(\.appLanguage) private var lang
    @State private var number = ""

    private static let allowed = Set("0123456789*#+")
    private let keySize: CGFloat = 76

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 20) {
                    numberField
                    keys
                    actions
                    Text(lang("keypad.preview"))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                }
                .padding()
                .frame(maxWidth: .infinity)
            }
            .defaultScrollAnchor(.center)
            .scrollBounceBehavior(.basedOnSize)
            .navigationTitle(lang("tab.keypad"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                PasteButton(payloadType: String.self) { strings in
                    Task { @MainActor in
                        number += strings.joined(separator: "").filter { Self.allowed.contains($0) }
                    }
                }
            }
        }
    }

    private var numberField: some View {
        Text(number.isEmpty ? " " : number)
            .font(.system(.largeTitle, design: .rounded).monospacedDigit())
            .lineLimit(1)
            .truncationMode(.head)
            .textSelection(.enabled)
            .accessibilityLabel(lang("keypad.number"))
            .accessibilityValue(number)
    }

    private var keys: some View {
        GlassEffectContainer(spacing: 14) {
            Grid(horizontalSpacing: 22, verticalSpacing: 14) {
                ForEach(KeypadKey.rows.indices, id: \.self) { row in
                    GridRow {
                        ForEach(KeypadKey.rows[row]) { key in
                            keyButton(key)
                        }
                    }
                }
            }
        }
    }

    private func keyButton(_ key: KeypadKey) -> some View {
        Button {
            number += key.digit
        } label: {
            VStack(spacing: 0) {
                Text(key.digit).font(.system(size: 32, weight: .regular, design: .rounded))
                Text(key.letters).font(.system(size: 10, weight: .semibold)).frame(height: 12)
            }
            .frame(width: keySize, height: keySize)
            .contentShape(.circle)
        }
        .buttonStyle(.plain)
        .glassEffect(.regular.interactive(), in: .circle)
        .accessibilityLabel(key.digit)
    }

    private var actions: some View {
        HStack(spacing: 22) {
            Color.clear.frame(width: keySize, height: 1)

            Button {} label: {
                Image(systemName: "phone.fill")
                    .font(.title)
                    .frame(width: keySize - 24, height: keySize - 24)
            }
            .buttonStyle(.glassProminent)
            .buttonBorderShape(.circle)
            .tint(.green)
            .disabled(true)
            .accessibilityLabel(lang("keypad.call"))

            Button {
                if !number.isEmpty { number.removeLast() }
            } label: {
                Image(systemName: "delete.left")
                    .font(.title2)
                    .frame(width: keySize, height: keySize)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain)
            .opacity(number.isEmpty ? 0 : 1)
            .disabled(number.isEmpty)
            .accessibilityLabel(lang("keypad.delete"))
        }
    }
}

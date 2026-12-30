import SwiftUI

/// The server reports how many messages wait; listening happens on a call to the mailbox.
struct VoicemailView: View {
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang

    var body: some View {
        NavigationStack {
            VStack(spacing: 14) {
                Spacer()
                Image(systemName: "recordingtape")
                    .font(.system(size: 64))
                    .foregroundStyle(.tint)
                if phone.voicemailCount > 0 {
                    Text("\(phone.voicemailCount)")
                        .font(.system(size: 72, weight: .bold, design: .rounded))
                        .contentTransition(.numericText())
                    Text(lang("voicemail.new"))
                        .font(.title3)
                } else {
                    Text(lang("voicemail.empty.title"))
                        .font(.title2.bold())
                }
                Text(lang("voicemail.empty.message"))
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                Spacer()
                if let number = store.account?.voicemailNumber, !number.isEmpty {
                    Button {
                        phone.place(number)
                    } label: {
                        Label(String(format: lang("voicemail.call"), number), systemImage: "phone.fill")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.glassProminent)
                    .controlSize(.large)
                }
            }
            .padding(24)
            .navigationTitle(lang("tab.voicemail"))
        }
    }
}

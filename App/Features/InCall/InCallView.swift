import MeowerCore
import SwiftUI

/// The screen during a call. Apple's own call screen covers the Lock Screen and Dynamic Island.
struct InCallView: View {
    @Environment(PhoneController.self) private var phone
    @Environment(\.appLanguage) private var lang
    @Environment(\.horizontalSizeClass) private var sizeClass

    @State private var showKeypad = false
    @State private var showTransfer = false
    /// Kept so the screen does not go blank while it slides away.
    @State private var shown: ActiveCall?

    var body: some View {
        ZStack {
            background
            if let call = phone.call ?? shown {
                content(call)
            }
        }
        .onChange(of: phone.call, initial: true) { _, call in
            if let call { shown = call }
            if call?.connectedSince == nil {
                showKeypad = false
                showTransfer = false
            }
        }
        .sheet(isPresented: $showKeypad) {
            ToneKeypad()
                .presentationDetents([.medium, .large])
        }
        .sheet(isPresented: $showTransfer) {
            TransferSheet()
        }
        // The call screen is always dark, like the system's.
        .preferredColorScheme(.dark)
    }

    private var background: some View {
        LinearGradient(
            colors: [Color(red: 0.24, green: 0.13, blue: 0.07), Color(red: 0.06, green: 0.05, blue: 0.07)],
            startPoint: .top,
            endPoint: .bottom
        )
        .ignoresSafeArea()
    }

    @ViewBuilder private func content(_ call: ActiveCall) -> some View {
        HStack(spacing: 24) {
            Group {
                if let second = call.consult, !call.isOver {
                    consulting(call, second)
                } else {
                    single(call)
                }
            }
            .frame(maxWidth: 480)
            if showsPad(call) { pad }
        }
        .frame(maxWidth: .infinity)
        .animation(.smooth, value: showsPad(call))
    }

    /// On a tablet the tones are always at hand, so there is nothing to open.
    private func showsPad(_ call: ActiveCall) -> Bool {
        sizeClass == .regular && call.connectedSince != nil && call.purpose == .ordinary && !call.isAskingReason
    }

    private var pad: some View {
        VStack(spacing: 22) {
            Text(lang("call.pad")).font(.headline).foregroundStyle(.secondary)
            DialPad(offersPlus: false) { digit in
                if let character = digit.first { phone.send(digit: character) }
            }
        }
        .padding(32)
        .transition(.move(edge: .trailing).combined(with: .opacity))
    }

    private func single(_ call: ActiveCall) -> some View {
        VStack(spacing: 10) {
            if call.isSecure {
                Label(lang("call.encrypted"), systemImage: "lock.fill")
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(.secondary)
            }
            Spacer(minLength: 12)
            portrait(call)
            Text(call.title)
                .font(.system(.largeTitle, design: .rounded).weight(.semibold))
                .multilineTextAlignment(.center)
                .lineLimit(2)
            // A withheld number arrives as "Anonymous" twice.
            if let name = call.name, name.lowercased() != call.number.lowercased() {
                Text(call.number).font(.title3).foregroundStyle(.secondary)
            }
            status(call)
                .font(.title3.monospacedDigit())
                .foregroundStyle(.secondary)
            Spacer(minLength: 12)
            if call.phase == .incoming {
                if phone.canAskReason, call.purpose == .ordinary { askReasonButton }
                incomingButtons(call)
            } else if call.isAskingReason {
                // Nothing to press while the server takes over.
                RoundButton(title: lang("call.end"), icon: "phone.down.fill", tint: .red) { phone.hangUp() }
                    .opacity(call.isOver ? 0 : 1)
            } else if call.purpose == .liveVoicemail {
                listeningControls(call)
            } else if call.purpose == .screening, call.connectedSince != nil {
                screeningControls(call)
            } else {
                controls(call)
            }
        }
        .padding(.horizontal, 28)
        .padding(.vertical, 20)
    }

    private func portrait(_ call: ActiveCall) -> some View {
        let waiting = call.phase == .ringing || call.phase == .incoming
        return ZStack {
            if waiting { RingingRings() }
            Avatar(name: call.name, number: call.number, size: 120)
        }
        .frame(height: 180)
    }

    @ViewBuilder private func status(_ call: ActiveCall) -> some View {
        if call.isAskingReason, call.phase != .incoming {
            Text(lang("ask.asking")).multilineTextAlignment(.center)
        } else if call.isTransferring, !call.isOver {
            Text(lang("call.transferring"))
        } else {
            switch call.phase {
            case .dialing: Text(lang("call.calling"))
            case .ringing: Text(lang("call.ringing"))
            case .incoming:
                switch call.purpose {
                case .ordinary: Text(lang("call.incoming"))
                case .screening: Text(lang("screen.incoming")).multilineTextAlignment(.center)
                case .liveVoicemail: Text(lang("live.incoming"))
                }
            case .connecting: Text(lang("call.connecting"))
            case .connected(let since):
                if call.purpose == .liveVoicemail {
                    Label(lang("live.listening"), systemImage: "mic.slash.fill")
                } else if call.purpose == .screening {
                    Text(lang("screen.playing")).multilineTextAlignment(.center)
                } else if call.isOnHold {
                    Text(lang("call.onHold"))
                } else {
                    TimelineView(.periodic(from: since, by: 1)) { context in
                        Text(CallDuration.text(context.date.timeIntervalSince(since)))
                    }
                }
            case .ended(let failure): Text(lang.text(for: failure))
            }
        }
    }

    /// Asking a colleague: who is waiting stays in view at the top.
    private func consulting(_ call: ActiveCall, _ second: Consultation) -> some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                Avatar(name: call.name, number: call.number, size: 40)
                    .saturation(0.3)
                Text(String(format: lang("consult.waiting"), call.title))
                    .font(.subheadline.weight(.medium))
                    .lineLimit(2)
                Image(systemName: "pause.fill").foregroundStyle(.secondary)
            }
            .padding(.vertical, 10)
            .padding(.horizontal, 16)
            .glassEffect(.regular, in: .capsule)
            .accessibilityElement(children: .combine)

            Spacer(minLength: 12)
            ZStack {
                if second.connectedSince == nil { RingingRings() }
                Avatar(name: second.name, number: second.number, size: 120)
            }
            .frame(height: 180)
            Text(second.title)
                .font(.system(.largeTitle, design: .rounded).weight(.semibold))
                .multilineTextAlignment(.center)
                .lineLimit(2)
            if second.name != nil {
                Text(second.number).font(.title3).foregroundStyle(.secondary)
            }
            Group {
                if call.isTransferring {
                    Text(lang("call.transferring"))
                } else if let since = second.connectedSince {
                    TimelineView(.periodic(from: since, by: 1)) { context in
                        Text(CallDuration.text(context.date.timeIntervalSince(since)))
                    }
                } else {
                    Text(second.isRinging ? lang("call.ringing") : lang("call.calling"))
                }
            }
            .font(.title3.monospacedDigit())
            .foregroundStyle(.secondary)
            Spacer(minLength: 12)

            GlassEffectContainer(spacing: 16) {
                HStack(spacing: 24) {
                    RoundButton(title: lang("call.mute"), icon: "mic.slash.fill", isOn: call.isMuted) {
                        phone.toggleMute()
                    }
                    if sizeClass != .regular {
                        RoundButton(title: lang("tab.keypad"), icon: "circle.grid.3x3.fill") { showKeypad = true }
                            .disabled(second.connectedSince == nil)
                    }
                    RoundButton(title: lang("call.speaker"), icon: "speaker.wave.3.fill", isOn: call.isSpeaker) {
                        phone.toggleSpeaker()
                    }
                }
            }
            .padding(.bottom, 18)
            GlassEffectContainer(spacing: 16) {
                HStack(spacing: 40) {
                    RoundButton(title: lang("consult.back"), icon: "arrow.uturn.backward", tint: .red) {
                        phone.cancelConsult()
                    }
                    RoundButton(title: lang("consult.handOver"), icon: "arrow.triangle.merge", tint: .green) {
                        phone.handOver()
                    }
                    .disabled(second.connectedSince == nil)
                    .opacity(second.connectedSince == nil ? 0.4 : 1)
                }
            }
            .disabled(call.isTransferring)
        }
        .padding(.horizontal, 28)
        .padding(.vertical, 20)
    }

    /// Like the system's own: have the caller say why before you take the call.
    private var askReasonButton: some View {
        Button {
            phone.askReason()
        } label: {
            Label(lang("ask.button"), systemImage: "person.fill.questionmark")
                .font(.subheadline.weight(.semibold))
                .padding(.horizontal, 6)
                .padding(.vertical, 4)
        }
        .buttonStyle(.glass)
        .controlSize(.large)
        .padding(.bottom, 14)
    }

    private func incomingButtons(_ call: ActiveCall) -> some View {
        let live = call.purpose == .liveVoicemail
        return HStack {
            RoundButton(title: live ? lang("live.ignore") : lang("call.decline"), icon: "phone.down.fill", tint: .red) {
                phone.hangUp()
            }
            Spacer()
            RoundButton(title: live ? lang("live.listen") : lang("call.answer"), icon: live ? "ear.fill" : "phone.fill",
                        tint: .green) {
                phone.answer()
            }
        }
        .padding(.horizontal, 20)
    }

    /// Live voicemail: hear the message being left, and step in if it matters.
    private func listeningControls(_ call: ActiveCall) -> some View {
        GlassEffectContainer(spacing: 16) {
            HStack(spacing: 24) {
                RoundButton(title: lang("live.stop"), icon: "xmark", tint: .red) { phone.hangUp() }
                RoundButton(title: lang("call.speaker"), icon: "speaker.wave.3.fill", isOn: call.isSpeaker) {
                    phone.toggleSpeaker()
                }
                RoundButton(title: lang("live.pickUp"), icon: "phone.fill", tint: .green) { phone.send(digit: "1") }
                    .disabled(call.connectedSince == nil)
            }
        }
        .disabled(call.isOver)
    }

    /// Ask Reason for Calling: the recording is playing; choose while it does.
    private func screeningControls(_ call: ActiveCall) -> some View {
        GlassEffectContainer(spacing: 16) {
            HStack(spacing: 24) {
                RoundButton(title: lang("call.decline"), icon: "phone.down.fill", tint: .red) { phone.send(digit: "3") }
                RoundButton(title: lang("screen.voicemail"), icon: "recordingtape") { phone.send(digit: "2") }
                RoundButton(title: lang("screen.accept"), icon: "phone.fill", tint: .green) { phone.send(digit: "1") }
            }
        }
        .disabled(call.isOver)
    }

    private func controls(_ call: ActiveCall) -> some View {
        let connected = call.connectedSince != nil
        return VStack(spacing: 30) {
            GlassEffectContainer(spacing: 16) {
                Grid(horizontalSpacing: 24, verticalSpacing: 18) {
                    GridRow {
                        RoundButton(title: lang("call.mute"), icon: "mic.slash.fill", isOn: call.isMuted) {
                            phone.toggleMute()
                        }
                        // On a tablet the tones are next to this.
                        if sizeClass != .regular {
                            RoundButton(title: lang("tab.keypad"), icon: "circle.grid.3x3.fill") { showKeypad = true }
                                .disabled(!connected)
                        }
                        RoundButton(title: lang("call.speaker"), icon: "speaker.wave.3.fill", isOn: call.isSpeaker) {
                            phone.toggleSpeaker()
                        }
                    }
                    GridRow {
                        RoundButton(title: lang("call.hold"), icon: "pause.fill", isOn: call.isOnHold) {
                            phone.toggleHold()
                        }
                        .disabled(!connected)
                        RoundButton(title: lang("call.transfer"), icon: "arrow.turn.up.right") { showTransfer = true }
                            .disabled(!connected || call.isTransferring)
                    }
                }
            }
            RoundButton(title: lang("call.end"), icon: "phone.down.fill", tint: .red) { phone.hangUp() }
        }
        .disabled(call.isOver)
    }
}

/// A large round glass button with its name underneath.
private struct RoundButton: View {
    var title: String
    var icon: String
    var tint: Color?
    var isOn = false
    var action: () -> Void

    var body: some View {
        VStack(spacing: 6) {
            Button(action: action) {
                Image(systemName: icon)
                    .font(.title)
                    .foregroundStyle(isOn ? Color.black : Color.white)
                    .frame(width: 74, height: 74)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain)
            .glassEffect(glass.interactive(), in: .circle)
            .accessibilityLabel(title)
            .accessibilityAddTraits(isOn ? .isSelected : [])
            Text(title).font(.caption).lineLimit(1).accessibilityHidden(true)
        }
        .frame(width: 90)
    }

    private var glass: Glass {
        if let tint { return .regular.tint(tint) }
        return isOn ? .regular.tint(.white) : .regular
    }
}

/// Rings spreading out from the avatar while a call is waiting.
private struct RingingRings: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(.animation(paused: reduceMotion)) { context in
            let time = context.date.timeIntervalSinceReferenceDate / 2.4
            ZStack {
                ForEach(0..<3, id: \.self) { index in
                    let progress = (time + Double(index) / 3).truncatingRemainder(dividingBy: 1)
                    Circle()
                        .stroke(.tint, lineWidth: 1.5)
                        .frame(width: 120, height: 120)
                        .scaleEffect(1 + progress * 0.6)
                        .opacity((1 - progress) * 0.6)
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// Tones for menus ("press 1 for sales").
private struct ToneKeypad: View {
    @Environment(PhoneController.self) private var phone
    @State private var typed = ""

    var body: some View {
        VStack(spacing: 18) {
            Text(typed.isEmpty ? " " : typed)
                .font(.system(.title, design: .rounded).monospacedDigit())
                .lineLimit(1)
                .truncationMode(.head)
                .padding(.horizontal)
            DialPad(keySize: 68, offersPlus: false) { digit in
                typed += digit
                digit.forEach { phone.send(digit: $0) }
            }
        }
        .padding(.top, 24)
    }
}

private struct TransferSheet: View {
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(\.appLanguage) private var lang
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @AppStorage("askBeforeTransfer") private var askFirst = true

    var body: some View {
        NavigationStack {
            List {
                Picker(lang("call.transfer"), selection: $askFirst) {
                    Text(lang("transfer.askFirst")).tag(true)
                    Text(lang("transfer.now")).tag(false)
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)

                let typed = DialString.clean(query)
                if !typed.isEmpty, !store.contacts.contains(where: { $0.number == typed }) {
                    Button { transfer(to: typed) } label: {
                        Label(String(format: lang("transfer.toNumber"), typed), systemImage: "arrow.turn.up.right")
                    }
                }
                ForEach(ContactBook.search(query, in: store.contacts)) { contact in
                    Button { transfer(to: contact.number) } label: {
                        ContactRow(contact: contact)
                    }
                    .tint(.primary)
                }
            }
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always),
                        prompt: lang("transfer.prompt"))
            .navigationTitle(lang("call.transfer"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(lang("common.cancel")) { dismiss() }
                }
            }
        }
    }

    private func transfer(to number: String) {
        if askFirst {
            phone.consult(number)
        } else {
            phone.transfer(to: number)
        }
        dismiss()
    }
}

import MeowerCore
import SwiftUI

/// With the server script: the messages themselves. Without it: how many wait,
/// and a call to the mailbox.
struct VoicemailView: View {
    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(VoicemailBox.self) private var box
    @Environment(\.appLanguage) private var lang

    @State private var open: String?
    @State private var deleting: VoicemailMessage?
    @State private var showSetup = false

    private var mailboxNumber: String? {
        guard let number = store.account?.voicemailNumber, !number.isEmpty else { return nil }
        return number
    }

    var body: some View {
        NavigationStack {
            Group {
                if box.isSetUp { list } else { count }
            }
            .background { AmbientBackground() }
            .tabTitle(lang("tab.voicemail"))
            .toolbar {
                if box.isSetUp {
                    if !store.isDemo {
                        ToolbarItem(placement: .topBarLeading) {
                            Button(lang("voicemail.setup.title"), systemImage: "slider.horizontal.3") {
                                showSetup = true
                            }
                        }
                    }
                    if let number = mailboxNumber {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button(String(format: lang("voicemail.call"), number), systemImage: "phone.fill") {
                                phone.place(number)
                            }
                        }
                    }
                }
            }
            .sheet(isPresented: $showSetup) {
                NavigationStack {
                    VoicemailFormView()
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button(lang("common.cancel")) { showSetup = false }
                            }
                        }
                }
            }
        }
        // The server's count changes when a message arrives or is heard elsewhere.
        .task(id: phone.voicemailCount) { await box.refresh() }
    }

    private var list: some View {
        List {
            if let failure = box.failure {
                Section {
                    Label(lang.voicemailText(for: failure), systemImage: "exclamationmark.triangle.fill")
                        .foregroundStyle(.orange)
                    Button(lang("check.retry")) { Task { await box.refresh() } }
                }
            }
            ForEach(box.messages) { message in
                VoicemailRow(message: message, isOpen: open == message.id, toggle: { toggle(message) }) {
                    deleting = message
                }
                .swipeActions(allowsFullSwipe: false) {
                    // Swiping would fight with dragging through an open recording.
                    if open != message.id {
                        Button(lang("common.delete")) { deleting = message }.tint(.red)
                    }
                }
            }
        }
        .readableWidth()
        .scrollContentBackground(.hidden)
        .overlay {
            if box.messages.isEmpty, box.failure == nil {
                if box.isLoading {
                    ProgressView()
                } else {
                    ContentUnavailableView(lang("voicemail.none"), systemImage: "recordingtape")
                }
            }
        }
        .refreshable { await box.refresh() }
        .confirmationDialog(
            lang("voicemail.delete.title"), isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            titleVisibility: .visible, presenting: deleting
        ) { message in
            Button(lang("common.delete"), role: .destructive) {
                Task { await box.delete(message) }
            }
        } message: { _ in
            Text(lang("voicemail.delete.hint"))
        }
    }

    private func toggle(_ message: VoicemailMessage) {
        withAnimation(.snappy) { open = open == message.id ? nil : message.id }
        if open == nil, box.player.current == message.id { box.player.stop() }
    }

    private var count: some View {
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
            if let number = mailboxNumber {
                Button {
                    phone.place(number)
                } label: {
                    Label(String(format: lang("voicemail.call"), number), systemImage: "phone.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent)
            }
            Button {
                showSetup = true
            } label: {
                Text(lang("voicemail.setup.button")).frame(maxWidth: .infinity)
            }
            .buttonStyle(.glass)
        }
        .controlSize(.large)
        .frame(maxWidth: 440)
        .padding(24)
        .frame(maxWidth: .infinity)
    }
}

/// One message; tapping it opens the player underneath.
private struct VoicemailRow: View {
    let message: VoicemailMessage
    let isOpen: Bool
    let toggle: () -> Void
    let delete: () -> Void

    @Environment(PhoneController.self) private var phone
    @Environment(Store.self) private var store
    @Environment(VoicemailBox.self) private var box
    @Environment(\.appLanguage) private var lang
    @Environment(\.locale) private var locale

    private var name: String? {
        store.name(for: message.from) ?? message.name.flatMap { $0.isEmpty || $0 == message.from ? nil : $0 }
    }

    private var title: String {
        name ?? (message.from.isEmpty ? lang("voicemail.unknown") : message.from)
    }

    var body: some View {
        VStack(spacing: 14) {
            Button(action: toggle) { header }
                .buttonStyle(.plain)
            if isOpen { player }
        }
        .padding(.vertical, 4)
    }

    private var header: some View {
        HStack(spacing: 10) {
            Circle()
                .fill(.tint)
                .frame(width: 9, height: 9)
                .opacity(message.isNew ? 1 : 0)
                .accessibilityLabel(lang("voicemail.isNew"))
                .accessibilityHidden(!message.isNew)
            Avatar(name: name, number: message.from, line: phone.lines[message.from])
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.body.weight(message.isNew ? .semibold : .regular))
                    .lineLimit(1)
                Text(name == nil || message.from.isEmpty
                    ? CallDuration.text(TimeInterval(message.seconds))
                    : "\(message.from) · \(CallDuration.text(TimeInterval(message.seconds)))")
                    .font(.footnote.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            Spacer(minLength: 8)
            Text(Date(timeIntervalSince1970: message.date).formatted(
                .relative(presentation: .named).locale(locale)))
                .font(.footnote)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.trailing)
        }
        .contentShape(.rect)
    }

    private var player: some View {
        let isCurrent = box.player.current == message.id
        let isPlaying = isCurrent && box.player.isPlaying
        return VStack(spacing: 12) {
            TimelineView(.animation(paused: !isPlaying)) { _ in
                // Read so that dragging while paused redraws too.
                let _ = box.player.moves
                let progress = isCurrent ? box.player.progress : 0
                VStack(spacing: 4) {
                    WaveformBar(peaks: box.waveforms[message.id] ?? [], progress: progress) { fraction in
                        if isCurrent { box.player.seek(to: fraction) }
                    }
                    HStack {
                        Text(CallDuration.text(isCurrent ? box.player.time : 0))
                        Spacer()
                        Text(CallDuration.text(TimeInterval(message.seconds)))
                    }
                    .font(.caption2.monospacedDigit())
                    .foregroundStyle(.secondary)
                }
            }
            GlassEffectContainer(spacing: 12) {
                HStack(spacing: 12) {
                    Button {
                        Task { await box.togglePlayback(message) }
                    } label: {
                        Label(isPlaying ? lang("voicemail.pause") : lang("voicemail.play"),
                              systemImage: isPlaying ? "pause.fill" : "play.fill")
                            .frame(maxWidth: .infinity, minHeight: 28)
                    }
                    .buttonStyle(.glassProminent)
                    if !message.from.isEmpty {
                        Button {
                            box.player.stop()
                            phone.place(message.from)
                        } label: {
                            Label(lang("voicemail.callBack"), systemImage: "phone.fill")
                                .labelStyle(.iconOnly)
                                .frame(width: 36, height: 28)
                        }
                        .buttonStyle(.glass)
                    }
                    Button(action: delete) {
                        Label(lang("common.delete"), systemImage: "trash")
                            .labelStyle(.iconOnly)
                            .foregroundStyle(.red)
                            .frame(width: 36, height: 28)
                    }
                    .buttonStyle(.glass)
                }
            }
        }
        .task { await box.load(message) }
    }
}

/// The recording's loudness as bars; drag across it to move through the message.
private struct WaveformBar: View {
    let peaks: [Float]
    let progress: Double
    let seek: (Double) -> Void

    @Environment(\.appLanguage) private var lang

    var body: some View {
        GeometryReader { geometry in
            Canvas { context, size in
                // Level bars until the recording is here, or if its shape is unknown.
                let values = peaks.isEmpty ? [Float](repeating: 0.12, count: 48) : peaks
                let step = size.width / CGFloat(values.count)
                for (index, peak) in values.enumerated() {
                    let height = max(3, CGFloat(peak) * size.height)
                    let bar = CGRect(x: CGFloat(index) * step + step * 0.2, y: (size.height - height) / 2,
                                     width: step * 0.6, height: height)
                    let played = Double(index) / Double(values.count) < progress
                    context.fill(Path(roundedRect: bar, cornerRadius: step * 0.3),
                                 with: .style(played ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary)))
                }
            }
            .contentShape(.rect)
            .highPriorityGesture(DragGesture(minimumDistance: 0).onChanged { value in
                seek(value.location.x / max(geometry.size.width, 1))
            })
        }
        .frame(height: 44)
        .accessibilityElement()
        .accessibilityLabel(lang("voicemail.position"))
        .accessibilityValue("\(Int(progress * 100)) %")
        .accessibilityAdjustableAction { direction in
            seek(progress + (direction == .increment ? 0.1 : -0.1))
        }
    }
}

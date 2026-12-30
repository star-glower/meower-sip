import Foundation
import MeowerCore
import Observation
import UIKit

struct ActiveCall: Identifiable, Equatable {
    enum Phase: Equatable {
        case dialing
        case ringing
        case incoming
        case connecting
        case connected(since: Date)
        case ended(CallFailure?)
    }

    let id = UUID()
    var engineID: Int32?
    var number: String
    var name: String?
    var direction: CallRecord.Direction
    var phase: Phase
    var purpose = CallPurpose.ordinary
    /// A screened call that was sent to voicemail or declined.
    var wasTurnedAway = false
    var isMuted = false
    var isOnHold = false
    var isSpeaker = false
    var isSecure = false
    var isTransferring = false
    /// The "Ask reason" button was pressed: the server asks the caller, then rings again.
    var isAskingReason = false
    var startedAt = Date.now
    /// Set while asking a colleague, with the first person on hold.
    var consult: Consultation?

    var title: String { name ?? (number.isEmpty ? "?" : number) }
    var isOver: Bool { if case .ended = phase { true } else { false } }
    var connectedSince: Date? { if case .connected(let since) = phase { since } else { nil } }
}

/// The second call, made before handing the first one over.
struct Consultation: Equatable {
    var engineID: Int32
    var number: String
    var name: String?
    var isRinging = false
    var connectedSince: Date?

    var title: String { name ?? number }
}

/// A one-off message for the person, shown as an alert.
enum PhoneNotice: String, Identifiable {
    case microphone, notConnected, transferFailed, colleagueUnavailable, askReasonFailed
    var id: String { rawValue }
}

/// Owns the engine and the one active call, and keeps the system call screen in step.
@MainActor @Observable
final class PhoneController {
    enum Status: Equatable {
        case off
        case connecting
        case ready
        case failed(RegistrationProblem)
    }

    private(set) var status: Status = .off
    private(set) var call: ActiveCall? {
        didSet { if oldValue == nil, call != nil { onCallStarted?() } }
    }
    /// Lets other sound, such as a voicemail being played, get out of the way.
    @ObservationIgnored var onCallStarted: (@MainActor () -> Void)?
    private(set) var voicemailCount = 0
    /// What other extensions are doing. Missing means the server has not said.
    private(set) var lines: [String: LineState] = [:]
    /// True once the server has shown that it can ask callers why they call.
    var canAskReason: Bool { lines[AskReason.line] != nil }
    private(set) var lastRegistrationError = ""
    var notice: PhoneNotice?

    @ObservationIgnored private let store: Store
    @ObservationIgnored private let diagnostics: Diagnostics
    @ObservationIgnored private let audio = CallAudio()
    @ObservationIgnored private let system = SystemCalls()
    @ObservationIgnored private var engine: any PhoneEngine = SIPEngine()
    @ObservationIgnored private var isRunning = false
    @ObservationIgnored private var isInBackground = false
    /// False when iOS would not show its call screen; the app then runs the audio itself.
    @ObservationIgnored private var usesSystemScreen = false
    @ObservationIgnored private var hasEarlyMedia = false
    @ObservationIgnored private var check: CheckedContinuation<RegistrationProblem?, Never>?
    /// True while the setup screens are trying an account; they then handle failures themselves.
    @ObservationIgnored private var isChecking = false
    /// Counts connection attempts, so an old one never tears down a newer one.
    @ObservationIgnored private var generation = 0
    @ObservationIgnored private var connectionWork: Task<Void, Never>?

    init(store: Store, diagnostics: Diagnostics) {
        self.store = store
        self.diagnostics = diagnostics
        wireSystemScreen()
        audio.onResume = { [weak self] in self?.engine.restartAudio() }
        audio.onSpeakerChange = { [weak self] speaker in self?.call?.isSpeaker = speaker }
        store.contactsChanged = { [weak self] in self?.watchLines() }
    }

    private var hasLiveCall: Bool { call.map { !$0.isOver } ?? false }

    // MARK: Connection

    /// Connects with the saved account, unless already connected or in a call.
    func connect() async {
        guard !hasLiveCall, let account = store.account else { return }
        if store.isDemo {
            await run(DemoEngine(), account: account, password: "")
        } else if let password = store.password {
            await run(SIPEngine(), account: account, password: password)
        } else {
            status = .failed(.credentials)
        }
    }

    /// Used by the setup screens: tries an account and says what is wrong with it.
    func check(account: SIPAccount, password: String) async -> RegistrationProblem? {
        resolveCheck(.other)
        isChecking = true
        defer { isChecking = false }
        let mine = await run(SIPEngine(), account: account, password: password)
        guard mine == generation, isRunning else { return .other }
        // The answer may already be in.
        if status == .ready { return nil }
        if case .failed(let problem) = status {
            await disconnect()
            return problem
        }
        let timeout = Task {
            try? await Task.sleep(for: .seconds(20))
            if !Task.isCancelled { resolveCheck(.timeout) }
        }
        defer { timeout.cancel() }
        let problem = await withCheckedContinuation { check = $0 }
        if problem != nil, mine == generation { await disconnect() }
        return problem
    }

    private func resolveCheck(_ problem: RegistrationProblem?) {
        check?.resume(returning: problem)
        check = nil
    }

    /// Returns the number of this attempt.
    @discardableResult
    private func run(_ newEngine: any PhoneEngine, account: SIPAccount, password: String) async -> Int {
        generation += 1
        let mine = generation
        await inOrder { [self] in
            await stopEngine()
            guard mine == generation else { return }
            engine = newEngine
            engine.onEvent = { [weak self] event in
                if mine == self?.generation { self?.handle(event) }
            }
            status = .connecting
            system.setIncludesCallsInRecents(store.showsCallsInPhoneApp)
            isRunning = true
            if await !engine.start(account: account, password: password), mine == generation {
                isRunning = false
                status = .failed(.other)
            } else if mine == generation {
                watchLines()
            }
        }
        return mine
    }

    func disconnect() async {
        generation += 1
        resolveCheck(.other)
        await inOrder { [self] in await stopEngine() }
    }

    private func stopEngine() async {
        isRunning = false
        status = .off
        voicemailCount = 0
        lines = [:]
        engine.onEvent = nil
        await engine.stop()
    }

    private func inOrder(_ work: @escaping @MainActor () async -> Void) async {
        let previous = connectionWork
        let task = Task {
            await previous?.value
            await work()
        }
        connectionWork = task
        await task.value
    }

    private func watchLines() {
        guard isRunning else { return }
        let numbers = [AskReason.line] + LineWatch.numbers(
            contacts: store.contacts, history: store.history, ownNumber: store.account?.username ?? ""
        ).prefix(LineWatch.limit - 1)
        lines = lines.filter { numbers.contains($0.key) }
        engine.watch(numbers)
    }

    // MARK: App lifecycle

    func becameActive() {
        isInBackground = false
        switch status {
        case .off, .failed(.unreachable), .failed(.timeout), .failed(.other):
            Task { await connect() }
        default:
            break
        }
    }

    /// iOS would suspend the app anyway, so unregister and let the server send callers on.
    func enteredBackground() {
        isInBackground = true
        guard !hasLiveCall, isRunning else { return }
        let task = UIApplication.shared.beginBackgroundTask()
        Task {
            await disconnect()
            UIApplication.shared.endBackgroundTask(task)
        }
    }

    // MARK: Call actions

    func place(_ input: String) {
        let number = DialString.clean(input)
        guard !number.isEmpty, !hasLiveCall else { return }
        guard status == .ready else {
            notice = .notConnected
            return
        }
        Task {
            if !store.isDemo {
                guard await CallAudio.requestMicrophone() else {
                    notice = .microphone
                    return
                }
            }
            guard !hasLiveCall else { return }
            let new = ActiveCall(
                number: number, name: store.name(for: number), direction: .outgoing, phase: .dialing
            )
            call = new
            hasEarlyMedia = false
            usesSystemScreen = !store.isDemo
            if usesSystemScreen {
                audio.configure()
                system.requestStart(new.id, number: number, name: new.name) { [weak self] in
                    guard let self, self.call?.id == new.id else { return }
                    self.usesSystemScreen = false
                    self.audio.activate()
                    _ = self.dial(new.id)
                }
            } else {
                _ = dial(new.id)
            }
        }
    }

    func answer() { answer(askingReason: false) }

    /// Picks up with the mic off and hands the call to the server, which asks the caller
    /// and rings again with what they said.
    func askReason() {
        guard canAskReason, call?.purpose == .ordinary else { return }
        answer(askingReason: true)
    }

    private func answer(askingReason: Bool) {
        guard let call, call.phase == .incoming else { return }
        Task {
            if !store.isDemo {
                guard await CallAudio.requestMicrophone() else {
                    notice = .microphone
                    return
                }
            }
            if askingReason, self.call?.id == call.id, let id = call.engineID {
                self.call?.isAskingReason = true
                engine.setMute(id, true)
            }
            if usesSystemScreen {
                system.requestAnswer(call.id) { [weak self] in
                    guard let self else { return }
                    self.usesSystemScreen = false
                    self.audio.activate()
                    _ = self.accept(call.id)
                }
            } else {
                _ = accept(call.id)
            }
        }
    }

    func hangUp() {
        guard let call, !call.isOver else { return }
        if usesSystemScreen {
            system.requestEnd(call.id) { [weak self] in self?.end(call.id) }
        } else {
            end(call.id)
        }
    }

    func toggleMute() {
        guard let call, !call.isOver else { return }
        let mute = !call.isMuted
        if usesSystemScreen {
            system.requestMute(call.id, mute) { [weak self] in self?.setMute(call.id, mute) }
        } else {
            setMute(call.id, mute)
        }
    }

    func toggleHold() {
        guard let call, call.connectedSince != nil else { return }
        let hold = !call.isOnHold
        if usesSystemScreen {
            system.requestHold(call.id, hold) { [weak self] in self?.setHold(call.id, hold) }
        } else {
            setHold(call.id, hold)
        }
    }

    func toggleSpeaker() {
        guard let call, !call.isOver else { return }
        self.call?.isSpeaker = !call.isSpeaker
        audio.setSpeaker(!call.isSpeaker)
        audio.setProximity(call.isSpeaker)
    }

    /// Also reached from the keypad of Apple's call screen, so the server features react there too.
    func send(digit: Character) {
        guard let current = call, let id = current.engineID, current.connectedSince != nil else { return }
        engine.sendDigit(current.consult?.engineID ?? id, digit)
        guard current.consult == nil else { return }
        switch current.purpose {
        case .liveVoicemail where digit == "1":
            call?.purpose = .ordinary
            if current.isMuted { toggleMute() }
        case .screening where "123".contains(digit):
            call?.purpose = .ordinary
            call?.wasTurnedAway = digit != "1"
        default:
            break
        }
    }

    /// The mic stays off while only listening. The server does not pass it on either,
    /// but this also holds if a caller's name merely imitates the server's mark.
    private func startPurpose(_ uuid: UUID) {
        guard let current = call, current.id == uuid else { return }
        switch current.purpose {
        case .liveVoicemail:
            if !current.isMuted { toggleMute() }
        case .screening:
            // By now the server has connected the call, so the choice is no longer offered.
            Task {
                try? await Task.sleep(for: .seconds(15))
                if call?.id == uuid, call?.purpose == .screening { call?.purpose = .ordinary }
            }
        case .ordinary:
            break
        }
    }

    /// Asks a colleague first: the caller waits, and nothing is handed over yet.
    func consult(_ input: String) {
        let number = DialString.clean(input)
        guard !number.isEmpty, let current = call, let id = current.engineID, current.connectedSince != nil,
              current.consult == nil, !current.isTransferring, current.purpose == .ordinary,
              let second = engine.consult(id, with: number)
        else { return }
        call?.isOnHold = false
        call?.consult = Consultation(engineID: second, number: number, name: store.name(for: number))
        if current.isMuted { engine.setMute(second, true) }
    }

    /// Back to the person who is waiting.
    func cancelConsult() {
        if let second = call?.consult?.engineID { engine.hangUp(second) }
    }

    /// Joins the two and leaves them talking.
    func handOver() {
        guard let id = call?.engineID, call?.consult?.connectedSince != nil, call?.isTransferring == false
        else { return }
        call?.isTransferring = true
        engine.completeTransfer(id)
    }

    /// Events of the second call. Returns false for anything else.
    private func handleConsult(_ event: EngineEvent) -> Bool {
        guard let current = call, let second = current.consult, !current.isOver else { return false }
        switch event {
        case .ringing(second.engineID):
            call?.consult?.isRinging = true
            if !hasEarlyMedia, !store.isDemo { audio.startRingback() }
        case .earlyMedia(second.engineID):
            hasEarlyMedia = true
            audio.stopRingback()
        case .connected(second.engineID):
            audio.stopRingback()
            call?.consult?.connectedSince = .now
        case .secured(second.engineID):
            break
        case .closed(second.engineID, let code, let reason):
            diagnostics.add("second call ended: \(code) \(reason)")
            audio.stopRingback()
            call?.consult = nil
            // The engine has taken the first call off hold.
            if let id = current.engineID, !current.isTransferring {
                engine.setMute(id, current.isMuted)
                if second.connectedSince == nil, CallFailure(sipCode: code, reason: reason) != nil {
                    notice = .colleagueUnavailable
                }
            }
        case .closed(current.engineID ?? -1, _, _) where !current.isTransferring:
            continueWithColleague(second)
        default:
            return false
        }
        return true
    }

    /// The caller hung up while the colleague was being asked: that conversation carries on.
    private func continueWithColleague(_ second: Consultation) {
        guard let current = call else { return }
        store.add(CallRecord(
            number: current.number,
            name: current.name,
            direction: current.direction,
            outcome: .answered,
            date: current.startedAt,
            duration: current.connectedSince.map { Date.now.timeIntervalSince($0) } ?? 0
        ))
        call?.engineID = second.engineID
        call?.number = second.number
        call?.name = second.name
        call?.direction = .outgoing
        call?.startedAt = .now
        call?.consult = nil
        call?.isOnHold = false
        if let since = second.connectedSince {
            call?.phase = .connected(since: since)
        } else {
            call?.phase = second.isRinging ? .ringing : .dialing
        }
        if usesSystemScreen { system.reportPeer(current.id, number: second.number, name: second.name) }
    }

    func transfer(to input: String) {
        let number = DialString.clean(input)
        guard !number.isEmpty, let id = call?.engineID, call?.connectedSince != nil else { return }
        call?.isTransferring = true
        engine.transfer(id, to: number)
    }

    func simulateIncoming(_ purpose: CallPurpose = .ordinary) {
        (engine as? DemoEngine)?.simulateIncoming(purpose)
    }

    // MARK: Performing actions

    private func dial(_ uuid: UUID) -> Bool {
        guard let current = call, current.id == uuid, !current.isOver else { return false }
        guard let id = engine.dial(current.number) else {
            finish(uuid, failure: .network, byUser: false)
            return false
        }
        call?.engineID = id
        audio.setProximity(true)
        if usesSystemScreen { system.reportOutgoing(uuid, name: current.name) }
        return true
    }

    private func accept(_ uuid: UUID) -> Bool {
        guard let current = call, current.id == uuid, current.phase == .incoming,
              let id = current.engineID
        else { return false }
        audio.configure()
        call?.phase = .connecting
        audio.setProximity(true)
        engine.answer(id)
        return true
    }

    private func end(_ uuid: UUID) {
        guard let current = call, current.id == uuid, !current.isOver else { return }
        if let id = current.engineID { engine.hangUp(id) }
        finish(uuid, failure: nil, byUser: true)
    }

    private func setMute(_ uuid: UUID, _ mute: Bool) {
        guard call?.id == uuid, let id = call?.consult?.engineID ?? call?.engineID else { return }
        call?.isMuted = mute
        engine.setMute(id, mute)
    }

    private func setHold(_ uuid: UUID, _ hold: Bool) {
        guard call?.id == uuid, call?.consult == nil, let id = call?.engineID else { return }
        call?.isOnHold = hold
        engine.setHold(id, hold)
    }

    private func finish(_ uuid: UUID, failure: CallFailure?, byUser: Bool) {
        guard let current = call, current.id == uuid, !current.isOver else { return }
        let connected = current.connectedSince

        let outcome: CallRecord.Outcome = if current.wasTurnedAway {
            .declined
        } else if current.purpose == .liveVoicemail {
            .missed
        } else if connected != nil {
            .answered
        } else if current.direction == .incoming {
            byUser ? .declined : .missed
        } else {
            failure == nil ? .unanswered : .failed
        }
        // A voicemail nobody picked up usually follows a ring that is already listed as missed.
        let listedAlready = current.purpose == .liveVoicemail && store.history.first.map {
            $0.number == current.number && current.startedAt.timeIntervalSince($0.date) < 180
        } == true
        if !listedAlready {
            store.add(CallRecord(
                number: current.number,
                name: current.name,
                direction: current.direction,
                outcome: outcome,
                date: current.startedAt,
                duration: connected.map { Date.now.timeIntervalSince($0) } ?? 0
            ))
        }

        audio.stopRingback()
        audio.setProximity(false)
        call?.consult = nil
        // Hanging up yourself also ends the question.
        if byUser { call?.isAskingReason = false }
        if usesSystemScreen {
            if !byUser { system.reportEnded(uuid, failure: failure) }
        } else if !store.isDemo {
            audio.deactivate()
        }
        call?.phase = .ended(failure)

        // Leave the reason on screen for a moment, and longer to say that it will ring again.
        let pause = failure != nil ? 2.5 : current.isAskingReason && !byUser ? 4 : 0.8
        Task {
            try? await Task.sleep(for: .seconds(pause))
            if call?.id == uuid { call = nil }
            if isInBackground, !hasLiveCall { await disconnect() }
        }
    }

    // MARK: Engine events

    private func handle(_ event: EngineEvent) {
        if handleConsult(event) { return }
        switch event {
        case .registering:
            if status != .ready { status = .connecting }

        case .registered:
            status = .ready
            lastRegistrationError = ""
            resolveCheck(nil)

        case .registrationFailed(let reason):
            diagnostics.add("registration failed: \(reason)")
            let problem = RegistrationProblem(reason: reason, transport: store.account?.transport ?? .tls)
            status = .failed(problem)
            lastRegistrationError = reason
            resolveCheck(problem)
            if problem.stopsRetrying, !isChecking {
                let failed = generation
                Task {
                    guard failed == generation else { return }
                    await disconnect()
                    status = .failed(problem)
                }
            }

        case .incoming(let engineID, let number, let serverName):
            receive(engineID, number: number, serverName: serverName)

        case .ringing(let engineID):
            guard call?.engineID == engineID, call?.phase == .dialing else { return }
            call?.phase = .ringing
            if !hasEarlyMedia, !store.isDemo { audio.startRingback() }

        case .earlyMedia(let engineID):
            guard call?.engineID == engineID else { return }
            hasEarlyMedia = true
            audio.stopRingback()

        case .connected(let engineID):
            guard let current = call, current.engineID == engineID, !current.isOver,
                  current.connectedSince == nil
            else { return }
            audio.stopRingback()
            call?.phase = .connected(since: .now)
            if usesSystemScreen, current.direction == .outgoing { system.reportConnected(current.id) }
            startPurpose(current.id)
            if current.isAskingReason {
                call?.isTransferring = true
                engine.transfer(engineID, to: AskReason.destination(for: store.account?.username ?? ""))
            }

        case .closed(let engineID, let code, let reason):
            guard let current = call, current.engineID == engineID else { return }
            diagnostics.add("call ended: \(code) \(reason)")
            finish(current.id, failure: CallFailure(sipCode: code, reason: reason), byUser: false)

        case .transferFailed(let engineID):
            guard let current = call, current.engineID == engineID else { return }
            call?.isTransferring = false
            if current.isAskingReason {
                // The caller is still there: open the mic and say what happened.
                call?.isAskingReason = false
                engine.setMute(engineID, current.isMuted)
                notice = .askReasonFailed
            } else {
                notice = .transferFailed
            }

        case .secured(let engineID):
            if call?.engineID == engineID { call?.isSecure = true }

        case .voicemail(let count):
            voicemailCount = max(0, count)

        case .line(let number, let state):
            lines[number] = state

        case .log(let line):
            diagnostics.add(line)
        }
    }

    private func receive(_ engineID: Int32, number: String, serverName: String) {
        guard !hasLiveCall else {
            engine.hangUp(engineID)
            return
        }
        let (purpose, caller) = CallPurpose.read(serverName)
        let name = store.name(for: number) ?? (caller.isEmpty || caller == number ? nil : caller)
        var new = ActiveCall(engineID: engineID, number: number, name: name, direction: .incoming, phase: .incoming)
        new.purpose = purpose
        call = new
        hasEarlyMedia = false
        usesSystemScreen = !store.isDemo
        guard usesSystemScreen else { return }

        audio.configure()
        var shownName = name
        if purpose == .liveVoicemail {
            let lang = UserDefaults.standard.string(forKey: "language").flatMap(AppLanguage.init) ?? .system
            shownName = lang("live.title") + ": " + new.title
        }
        system.reportIncoming(new.id, number: number, name: shownName) { [weak self] shown in
            // A Focus or the block list can hide the call; the caller then gets "busy".
            guard let self, !shown, self.call?.id == new.id else { return }
            self.engine.hangUp(engineID)
            self.usesSystemScreen = false
            self.finish(new.id, failure: nil, byUser: false)
        }
    }

    // MARK: System call screen

    private func wireSystemScreen() {
        system.handlers.start = { [weak self] uuid in self?.dial(uuid) ?? false }
        system.handlers.answer = { [weak self] uuid in self?.accept(uuid) ?? false }
        system.handlers.end = { [weak self] uuid in self?.end(uuid) }
        system.handlers.hold = { [weak self] uuid, hold in self?.setHold(uuid, hold) }
        system.handlers.mute = { [weak self] uuid, mute in self?.setMute(uuid, mute) }
        system.handlers.digits = { [weak self] uuid, digits in
            guard let self, self.call?.id == uuid else { return }
            digits.forEach { self.send(digit: $0) }
        }
        system.handlers.audioActivated = { [weak self] in
            guard let self else { return }
            self.engine.restartAudio()
            // A tone started before iOS activated the session stays silent, so start it again.
            if self.call?.phase == .ringing, !self.hasEarlyMedia {
                self.audio.stopRingback()
                self.audio.startRingback()
            }
        }
        system.handlers.reset = { [weak self] in
            if let id = self?.call?.id { self?.end(id) }
        }
    }
}

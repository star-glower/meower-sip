import CBaresip
import Foundation
import MeowerCore

/// Swift face of engine/bridge. The engine runs its own thread; events come back on the main thread.
@MainActor
final class SIPEngine: PhoneEngine {
    var onEvent: (@MainActor (EngineEvent) -> Void)?

    /// Starting and stopping block for a moment, and must not overlap, even between instances.
    private static let queue = DispatchQueue(label: "meower.engine")
    private var sink: EventSink?

    func start(account: SIPAccount, password: String) async -> Bool {
        await stop()
        let sink = EventSink { [weak self] event in self?.onEvent?(event) }
        self.sink = sink
        let certificates = Bundle.main.path(forResource: "cacert", ofType: "pem") ?? ""

        return await withCheckedContinuation { continuation in
            Self.queue.async {
                let strings = [
                    account.server, account.username, account.authUsername, password,
                    account.transport.rawValue, certificates,
                ].map { (value: String) in strdup(value) }
                defer { strings.forEach { free($0) } }

                var settings = meower_settings()
                settings.server = UnsafePointer(strings[0])
                settings.port = UInt16(account.port ?? 0)
                settings.user = UnsafePointer(strings[1])
                settings.auth_user = UnsafePointer(strings[2])
                settings.password = UnsafePointer(strings[3])
                settings.transport = UnsafePointer(strings[4])
                settings.ca_file = UnsafePointer(strings[5])
                settings.verify_tls = account.verifyCertificate
                switch account.audioEncryption {
                case .off: settings.srtp = MEOWER_SRTP_OFF
                case .whenPossible: settings.srtp = MEOWER_SRTP_OPTIONAL
                case .required: settings.srtp = MEOWER_SRTP_REQUIRED
                }
                let result = meower_start(&settings, engineEventCallback, Unmanaged.passUnretained(sink).toOpaque())
                continuation.resume(returning: result == 0)
            }
        }
    }

    func stop() async {
        sink?.isActive = false
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            Self.queue.async {
                meower_stop()
                continuation.resume()
            }
        }
    }

    func dial(_ number: String) -> Int32? {
        let id = meower_dial(number)
        return id > 0 ? id : nil
    }

    func answer(_ call: Int32) { meower_answer(call) }
    func hangUp(_ call: Int32) { meower_hangup(call) }
    func setHold(_ call: Int32, _ hold: Bool) { meower_hold(call, hold) }
    func setMute(_ call: Int32, _ mute: Bool) { meower_mute(call, mute) }

    func sendDigit(_ call: Int32, _ digit: Character) {
        guard let value = digit.asciiValue else { return }
        meower_dtmf(call, CChar(bitPattern: value))
    }

    func transfer(_ call: Int32, to number: String) { meower_transfer(call, number) }

    func consult(_ call: Int32, with number: String) -> Int32? {
        let id = meower_consult(call, number)
        return id > 0 ? id : nil
    }

    func completeTransfer(_ call: Int32) { meower_complete_transfer(call) }
    func restartAudio() { meower_audio_restart() }
    func watch(_ numbers: [String]) { meower_watch(numbers.joined(separator: " ")) }
}

/// Lives as long as one engine run, so late events from an old run are dropped.
private final class EventSink: @unchecked Sendable {
    @MainActor var isActive = true
    private let handler: @MainActor (EngineEvent) -> Void

    @MainActor init(handler: @escaping @MainActor (EngineEvent) -> Void) {
        self.handler = handler
    }

    @MainActor func deliver(_ event: EngineEvent) {
        if isActive { handler(event) }
    }
}

/// Runs on the engine thread: copy the data, then hop to the main thread in order.
private func engineEventCallback(_ pointer: UnsafePointer<meower_event>?, _ context: UnsafeMutableRawPointer?) {
    guard let pointer, let context else { return }
    let raw = pointer.pointee
    let text = raw.text.map { String(cString: $0) } ?? ""
    let event: EngineEvent

    switch raw.type {
    case MEOWER_EV_REGISTERING: event = .registering
    case MEOWER_EV_REGISTERED: event = .registered
    case MEOWER_EV_REGISTER_FAILED: event = .registrationFailed(text)
    case MEOWER_EV_INCOMING:
        event = .incoming(
            call: raw.call,
            number: raw.peer_user.map { String(cString: $0) } ?? "",
            name: raw.peer_name.map { String(cString: $0) } ?? ""
        )
    case MEOWER_EV_RINGING: event = .ringing(call: raw.call)
    case MEOWER_EV_EARLY_MEDIA: event = .earlyMedia(call: raw.call)
    case MEOWER_EV_CONNECTED: event = .connected(call: raw.call)
    case MEOWER_EV_CLOSED: event = .closed(call: raw.call, code: Int(raw.scode), reason: text)
    case MEOWER_EV_TRANSFER_FAILED: event = .transferFailed(call: raw.call)
    case MEOWER_EV_SECURE: event = .secured(call: raw.call)
    case MEOWER_EV_VOICEMAIL: event = .voicemail(count: Int(raw.count))
    case MEOWER_EV_LINE:
        let state: LineState? = switch meower_line(rawValue: UInt32(raw.count)) {
        case MEOWER_LINE_FREE: .free
        case MEOWER_LINE_RINGING: .ringing
        case MEOWER_LINE_BUSY: .busy
        case MEOWER_LINE_OFFLINE: .offline
        default: nil
        }
        event = .line(number: raw.peer_user.map { String(cString: $0) } ?? "", state: state)
    case MEOWER_EV_LOG, MEOWER_EV_AUDIO_ERROR: event = .log(text)
    default: return
    }

    let sink = Unmanaged<EventSink>.fromOpaque(context).takeUnretainedValue()
    DispatchQueue.main.async {
        MainActor.assumeIsolated { sink.deliver(event) }
    }
}

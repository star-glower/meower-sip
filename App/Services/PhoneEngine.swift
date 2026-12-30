import Foundation
import MeowerCore

/// Something that happened in the engine.
enum EngineEvent: Sendable, Equatable {
    case registering
    case registered
    case registrationFailed(String)
    case incoming(call: Int32, number: String, name: String)
    case ringing(call: Int32)
    case earlyMedia(call: Int32)
    case connected(call: Int32)
    case closed(call: Int32, code: Int, reason: String)
    case transferFailed(call: Int32)
    case secured(call: Int32)
    case voicemail(count: Int)
    /// nil when the server does not say.
    case line(number: String, state: LineState?)
    case log(String)
}

/// The SIP side of the app. `SIPEngine` talks to a server, `DemoEngine` pretends.
@MainActor
protocol PhoneEngine: AnyObject {
    var onEvent: (@MainActor (EngineEvent) -> Void)? { get set }

    func start(account: SIPAccount, password: String) async -> Bool
    func stop() async
    func dial(_ number: String) -> Int32?
    func answer(_ call: Int32)
    func hangUp(_ call: Int32)
    func setHold(_ call: Int32, _ hold: Bool)
    func setMute(_ call: Int32, _ mute: Bool)
    func sendDigit(_ call: Int32, _ digit: Character)
    func transfer(_ call: Int32, to number: String)
    /// Holds "call" and dials a colleague. Returns the id of that second call.
    func consult(_ call: Int32, with number: String) -> Int32?
    /// Joins the caller and the colleague, and leaves.
    func completeTransfer(_ call: Int32)
    func restartAudio()
    /// Reports what these extensions are doing, replacing any earlier list.
    func watch(_ numbers: [String])
}

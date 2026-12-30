import Foundation
import MeowerCore

/// Behaves like a phone system without any network, so every screen can be tried.
@MainActor
final class DemoEngine: PhoneEngine {
    var onEvent: (@MainActor (EngineEvent) -> Void)?

    private var nextCall: Int32 = 1
    private var liveCall: Int32 = 0
    private var consultCall: Int32 = 0

    func start(account: SIPAccount, password: String) async -> Bool {
        later(0.4, call: nil, [.registered, .voicemail(count: 2)])
        return true
    }

    func stop() async {
        liveCall = 0
        consultCall = 0
    }

    func dial(_ number: String) -> Int32? {
        let call = newCall()
        later(0.8, call: call, [.ringing(call: call)])
        later(3.0, call: call, [.connected(call: call)])
        return call
    }

    func simulateIncoming(_ purpose: CallPurpose) {
        let call = newCall()
        let mark = switch purpose {
        case .ordinary: ""
        case .screening: "[meower-screen] "
        case .liveVoicemail: "[meower-live] "
        }
        later(0.1, call: call, [.incoming(call: call, number: "111", name: mark + "Ion Rusu")])
    }

    func answer(_ call: Int32) { later(0.3, call: call, [.connected(call: call)]) }
    func hangUp(_ call: Int32) {
        if call == liveCall {
            liveCall = 0
            consultCall = 0
        } else if call == consultCall {
            later(0.2, call: call, [.closed(call: call, code: 0, reason: "")])
        }
    }
    func setHold(_ call: Int32, _ hold: Bool) {}
    func setMute(_ call: Int32, _ mute: Bool) {}
    func sendDigit(_ call: Int32, _ digit: Character) {}
    func restartAudio() {}

    func watch(_ numbers: [String]) {
        let states: [String: LineState] = [
            "110": .free, "111": .busy, "112": .ringing, "120": .offline, "121": .free, "200": .busy,
            AskReason.line: .free,
        ]
        later(0.6, call: nil, numbers.map { .line(number: $0, state: states[$0]) })
    }

    func transfer(_ call: Int32, to number: String) {
        later(1.0, call: call, [.closed(call: call, code: 0, reason: "")])
        guard number.hasPrefix(AskReason.line) else { return }
        // As the server would: ring again once the caller has said why.
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(6))
            self?.simulateIncoming(.screening)
        }
    }

    func consult(_ call: Int32, with number: String) -> Int32? {
        nextCall += 1
        consultCall = nextCall
        later(0.6, call: consultCall, [.ringing(call: consultCall)])
        later(2.5, call: consultCall, [.connected(call: consultCall)])
        return consultCall
    }

    func completeTransfer(_ call: Int32) {
        later(0.8, call: call, [
            .closed(call: consultCall, code: 0, reason: ""), .closed(call: call, code: 0, reason: ""),
        ])
    }

    private func newCall() -> Int32 {
        nextCall += 1
        liveCall = nextCall
        return nextCall
    }

    /// Events for a call that has since ended are dropped.
    private func later(_ seconds: Double, call: Int32?, _ events: [EngineEvent]) {
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard let self, call == nil || call == self.liveCall || call == self.consultCall else { return }
            events.forEach { self.onEvent?($0) }
        }
    }
}

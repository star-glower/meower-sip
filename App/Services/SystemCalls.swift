@preconcurrency import AVFoundation
@preconcurrency import CallKit
import MeowerCore

/// Apple's call screen (CallKit): Lock Screen, Dynamic Island, headset buttons.
@MainActor
final class SystemCalls: NSObject, @preconcurrency CXProviderDelegate {
    struct Handlers {
        var start: @MainActor (UUID) -> Bool = { _ in false }
        var answer: @MainActor (UUID) -> Bool = { _ in false }
        var end: @MainActor (UUID) -> Void = { _ in }
        var hold: @MainActor (UUID, Bool) -> Void = { _, _ in }
        var mute: @MainActor (UUID, Bool) -> Void = { _, _ in }
        var digits: @MainActor (UUID, String) -> Void = { _, _ in }
        var audioActivated: @MainActor () -> Void = {}
        var reset: @MainActor () -> Void = {}
    }

    var handlers = Handlers()

    private let provider: CXProvider
    private let controller = CXCallController()

    override init() {
        let configuration = CXProviderConfiguration()
        configuration.supportsVideo = false
        configuration.maximumCallGroups = 1
        configuration.maximumCallsPerCallGroup = 1
        configuration.supportedHandleTypes = [.generic]
        configuration.includesCallsInRecents = false
        provider = CXProvider(configuration: configuration)
        super.init()
        provider.setDelegate(self, queue: .main)
    }

    func setIncludesCallsInRecents(_ include: Bool) {
        let configuration = provider.configuration
        configuration.includesCallsInRecents = include
        provider.configuration = configuration
    }

    // MARK: Requests from the app's own buttons

    func requestStart(_ uuid: UUID, number: String, name: String?, failed: @escaping @MainActor () -> Void) {
        let action = CXStartCallAction(call: uuid, handle: CXHandle(type: .generic, value: number))
        action.contactIdentifier = name
        request(action, failed: failed)
    }

    func requestAnswer(_ uuid: UUID, failed: @escaping @MainActor () -> Void) {
        request(CXAnswerCallAction(call: uuid), failed: failed)
    }

    func requestEnd(_ uuid: UUID, failed: @escaping @MainActor () -> Void) {
        request(CXEndCallAction(call: uuid), failed: failed)
    }

    func requestHold(_ uuid: UUID, _ hold: Bool, failed: @escaping @MainActor () -> Void) {
        request(CXSetHeldCallAction(call: uuid, onHold: hold), failed: failed)
    }

    func requestMute(_ uuid: UUID, _ mute: Bool, failed: @escaping @MainActor () -> Void) {
        request(CXSetMutedCallAction(call: uuid, muted: mute), failed: failed)
    }

    /// If iOS refuses, the app carries on with its own screen.
    private func request(_ action: CXAction, failed: @escaping @MainActor () -> Void) {
        controller.request(CXTransaction(action: action)) { @Sendable error in
            guard error != nil else { return }
            DispatchQueue.main.async { MainActor.assumeIsolated { failed() } }
        }
    }

    // MARK: Reports from the server side

    func reportIncoming(_ uuid: UUID, number: String, name: String?, done: @escaping @MainActor (Bool) -> Void) {
        let update = CXCallUpdate()
        update.remoteHandle = CXHandle(type: .generic, value: number)
        update.localizedCallerName = name ?? number
        update.supportsDTMF = true
        update.supportsHolding = true
        update.supportsGrouping = false
        update.supportsUngrouping = false
        update.hasVideo = false
        provider.reportNewIncomingCall(with: uuid, update: update) { @Sendable error in
            let shown = error == nil
            DispatchQueue.main.async { MainActor.assumeIsolated { done(shown) } }
        }
    }

    func reportOutgoing(_ uuid: UUID, name: String?) {
        let update = CXCallUpdate()
        update.localizedCallerName = name
        update.supportsDTMF = true
        update.supportsHolding = true
        update.supportsGrouping = false
        update.supportsUngrouping = false
        provider.reportCall(with: uuid, updated: update)
        provider.reportOutgoingCall(with: uuid, startedConnectingAt: nil)
    }

    /// The person on the other end has changed; show who it is now.
    func reportPeer(_ uuid: UUID, number: String, name: String?) {
        let update = CXCallUpdate()
        update.remoteHandle = CXHandle(type: .generic, value: number)
        update.localizedCallerName = name ?? number
        provider.reportCall(with: uuid, updated: update)
    }

    func reportConnected(_ uuid: UUID) {
        provider.reportOutgoingCall(with: uuid, connectedAt: nil)
    }

    func reportEnded(_ uuid: UUID, failure: CallFailure?) {
        let reason: CXCallEndedReason = switch failure {
        case nil: .remoteEnded
        case .noAnswer: .unanswered
        default: .failed
        }
        provider.reportCall(with: uuid, endedAt: nil, reason: reason)
    }

    // MARK: CXProviderDelegate

    func providerDidReset(_ provider: CXProvider) {
        handlers.reset()
    }

    func provider(_ provider: CXProvider, perform action: CXStartCallAction) {
        if handlers.start(action.callUUID) { action.fulfill() } else { action.fail() }
    }

    func provider(_ provider: CXProvider, perform action: CXAnswerCallAction) {
        if handlers.answer(action.callUUID) { action.fulfill() } else { action.fail() }
    }

    func provider(_ provider: CXProvider, perform action: CXEndCallAction) {
        handlers.end(action.callUUID)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXSetHeldCallAction) {
        handlers.hold(action.callUUID, action.isOnHold)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXSetMutedCallAction) {
        handlers.mute(action.callUUID, action.isMuted)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, perform action: CXPlayDTMFCallAction) {
        handlers.digits(action.callUUID, action.digits)
        action.fulfill()
    }

    func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        handlers.audioActivated()
    }

    func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {}
}

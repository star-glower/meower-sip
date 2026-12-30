import MeowerCore
import Observation

/// Creates the long-lived objects once and keeps the directory fresh.
@MainActor @Observable
final class AppModel {
    let store = Store()
    let diagnostics = Diagnostics()
    let phone: PhoneController
    let voicemail: VoicemailBox
    /// True while the first-run screens are showing.
    var isOnboarding = false

    init() {
        phone = PhoneController(store: store, diagnostics: diagnostics)
        voicemail = VoicemailBox(store: store, diagnostics: diagnostics)
        phone.onCallStarted = { [voicemail] in voicemail.player.stop() }
        isOnboarding = !store.isSetUp
    }

    /// Returns nil on success. Without an address there is nothing to do.
    @discardableResult
    func syncDirectory() async -> DirectorySync.Failure? {
        guard !store.isDemo, !store.directoryAddress.isEmpty, let token = store.directoryToken else { return nil }
        do throws(DirectorySync.Failure) {
            let users = try await DirectorySync.fetch(address: store.directoryAddress, token: token)
            store.apply(directory: users)
            return nil
        } catch {
            diagnostics.add("directory: \(error.rawValue)")
            return error
        }
    }

    func syncDirectoryIfOld() async {
        if let last = store.lastSync, last.timeIntervalSinceNow > -3600 { return }
        await syncDirectory()
    }
}

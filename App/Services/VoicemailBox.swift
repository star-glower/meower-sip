@preconcurrency import AVFoundation
import Foundation
import MeowerCore
import Observation

/// The mailbox as a list: what is in it, playing a message, and deleting.
@MainActor @Observable
final class VoicemailBox {
    private(set) var messages: [VoicemailMessage] = []
    private(set) var failure: DirectorySync.Failure?
    private(set) var isLoading = false
    private(set) var waveforms: [String: [Float]] = [:]
    let player = VoicemailPlayer()

    @ObservationIgnored private let store: Store
    @ObservationIgnored private let diagnostics: Diagnostics
    @ObservationIgnored private var recordings: [String: Data] = [:]
    /// Which mailbox the list belongs to, so another account never sees it.
    @ObservationIgnored private var owner = ""

    init(store: Store, diagnostics: Diagnostics) {
        self.store = store
        self.diagnostics = diagnostics
    }

    var isSetUp: Bool { store.isDemo || !store.voicemailAddress.isEmpty }

    func refresh() async {
        forgetIfAnotherMailbox()
        guard isSetUp else { return }
        if store.isDemo {
            if messages.isEmpty { messages = Self.demoMessages }
            return
        }
        let asked = owner
        isLoading = true
        defer { isLoading = false }
        do throws(DirectorySync.Failure) {
            let data = try await DirectorySync.send(request())
            guard let payload = try? JSONDecoder().decode(VoicemailPayload.self, from: data), payload.version == 1
            else { throw .response }
            // The account or address may have changed while waiting.
            guard asked == owner else { return }
            messages = payload.messages
            failure = nil
        } catch {
            guard asked == owner else { return }
            diagnostics.add("voicemail: \(error.rawValue)")
            failure = error
        }
    }

    /// Fetches the recording and its shape, once.
    @discardableResult
    func load(_ message: VoicemailMessage) async -> Data? {
        if let data = recordings[message.id] { return data }
        do throws(DirectorySync.Failure) {
            let data = if store.isDemo {
                Self.demoRecording(seconds: message.seconds)
            } else {
                try await DirectorySync.send(request(["folder": message.folder, "audio": message.id]))
            }
            recordings[message.id] = data
            waveforms[message.id] = Waveform.peaks(wav: data, count: 48)
            return data
        } catch {
            diagnostics.add("voicemail recording: \(error.rawValue)")
            // Gone, for example deleted from a desk phone: show what is there now.
            if error == .notFound { await refresh() } else { failure = error }
            return nil
        }
    }

    /// Plays or pauses. A new message counts as heard from the first time it plays.
    func togglePlayback(_ message: VoicemailMessage) async {
        if player.current == message.id {
            player.togglePause()
            return
        }
        guard let data = await load(message), player.play(data, id: message.id) else { return }
        guard let index = messages.firstIndex(where: { $0.id == message.id }), messages[index].isNew else { return }
        messages[index].folder = "Old"
        await change("heard", message)
    }

    func delete(_ message: VoicemailMessage) async {
        if player.current == message.id { player.stop() }
        messages.removeAll { $0.id == message.id }
        recordings[message.id] = nil
        await change("delete", message)
    }

    private func change(_ action: String, _ message: VoicemailMessage) async {
        guard !store.isDemo else { return }
        do throws(DirectorySync.Failure) {
            var request = try request()
            request.httpMethod = "POST"
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            var form = URLComponents()
            form.queryItems = [
                URLQueryItem(name: "action", value: action),
                URLQueryItem(name: "folder", value: message.folder),
                URLQueryItem(name: "id", value: message.id),
            ]
            request.httpBody = Data((form.percentEncodedQuery ?? "").utf8)
            _ = try await DirectorySync.send(request)
        } catch {
            diagnostics.add("voicemail \(action): \(error.rawValue)")
            // Show what the server really has, then say what went wrong. A message
            // that is simply gone needs no warning.
            await refresh()
            if error != .notFound { failure = error }
        }
    }

    private func request(_ query: [String: String] = [:]) throws(DirectorySync.Failure) -> URLRequest {
        guard let url = VoicemailAddress.url(from: store.voicemailAddress),
              var parts = URLComponents(url: url, resolvingAgainstBaseURL: false)
        else { throw .address }
        guard let token = store.voicemailToken else { throw .token }
        parts.queryItems = [URLQueryItem(name: "box", value: store.account?.username ?? "")]
            + query.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) }
        guard let full = parts.url else { throw .address }
        var request = URLRequest(url: full, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.setValue(token, forHTTPHeaderField: "X-Meower-Token")
        return request
    }

    private func forgetIfAnotherMailbox() {
        let now = "\(store.isDemo) \(store.account?.username ?? "") \(store.voicemailAddress)"
        guard now != owner else { return }
        owner = now
        player.stop()
        messages = []
        recordings = [:]
        waveforms = [:]
        failure = nil
    }

    // MARK: Demo

    private static var demoMessages: [VoicemailMessage] {
        let now = Date.now.timeIntervalSince1970
        return [
            VoicemailMessage(id: "demo-1", folder: "INBOX", from: "111", name: "Ion Rusu", date: now - 900, seconds: 9),
            VoicemailMessage(id: "demo-2", folder: "INBOX", from: "+49301234567", name: nil, date: now - 7_200, seconds: 6),
            VoicemailMessage(id: "demo-3", folder: "Old", from: "110", name: "Anna Weber", date: now - 93_000, seconds: 12),
        ]
    }

    /// Soft tones that rise and fall like talking, so the demo has something to show.
    private static func demoRecording(seconds: Int) -> Data {
        let rate = 8000
        let samples = (0..<rate * seconds).map { index -> Int16 in
            let time = Double(index) / Double(rate)
            let words = max(0, sin(time * 5.3) * sin(time * 1.7 + 1))
            return Int16(sin(2 * .pi * (220 + 90 * sin(time * 3)) * time) * words * 5000)
        }
        return CallAudio.wav(samples, rate: rate)
    }
}

/// Plays one recording at a time through the speaker.
@MainActor @Observable
final class VoicemailPlayer: NSObject {
    private(set) var current: String?
    private(set) var isPlaying = false
    /// Counts jumps within a recording, so that views redraw after one.
    private(set) var moves = 0
    @ObservationIgnored private var player: AVAudioPlayer?

    /// Read while redrawing; it changes too often to be observed.
    var time: TimeInterval { player?.currentTime ?? 0 }
    var progress: Double {
        guard let player, player.duration > 0 else { return 0 }
        return player.currentTime / player.duration
    }

    func play(_ data: Data, id: String) -> Bool {
        stop()
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .spokenAudio)
        try? session.setActive(true)
        guard let player = try? AVAudioPlayer(data: data), player.play() else { return false }
        player.delegate = self
        self.player = player
        current = id
        isPlaying = true
        return true
    }

    func togglePause() {
        guard let player else { return }
        if player.isPlaying {
            player.pause()
        } else {
            player.play()
        }
        isPlaying = player.isPlaying
    }

    func seek(to fraction: Double) {
        guard let player else { return }
        player.currentTime = player.duration * min(max(fraction, 0), 0.999)
        moves += 1
    }

    func stop() {
        guard player != nil else { return }
        player?.stop()
        player = nil
        current = nil
        isPlaying = false
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

extension VoicemailPlayer: @preconcurrency AVAudioPlayerDelegate {
    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        isPlaying = false
        player.currentTime = 0
    }
}

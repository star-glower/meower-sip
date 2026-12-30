@preconcurrency import AVFoundation
import UIKit

/// The iOS audio session: routes, speaker, interruptions and the tone you hear while it rings.
@MainActor
final class CallAudio {
    /// Called when another app or a mobile call has handed the audio back.
    var onResume: (@MainActor () -> Void)?
    var onSpeakerChange: (@MainActor (Bool) -> Void)?

    private let session = AVAudioSession.sharedInstance()
    private var ringback: AVAudioPlayer?

    init() {
        let center = NotificationCenter.default
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) {
            [weak self] note in
            let value = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            MainActor.assumeIsolated {
                if value == AVAudioSession.InterruptionType.ended.rawValue { self?.onResume?() }
            }
        }
        center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) {
            [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let speaker = self.session.currentRoute.outputs.contains { $0.portType == .builtInSpeaker }
                self.onSpeakerChange?(speaker)
            }
        }
    }

    static func requestMicrophone() async -> Bool {
        await AVAudioApplication.requestRecordPermission()
    }

    /// Set before a call starts. With the system call screen, iOS activates the session itself.
    func configure() {
        try? session.setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetoothHFP])
    }

    func activate() {
        configure()
        try? session.setActive(true)
    }

    func deactivate() {
        try? session.setActive(false, options: .notifyOthersOnDeactivation)
    }

    func setSpeaker(_ on: Bool) {
        try? session.overrideOutputAudioPort(on ? .speaker : .none)
    }

    /// Turns the screen off when the phone is at your ear.
    func setProximity(_ on: Bool) {
        UIDevice.current.isProximityMonitoringEnabled = on
    }

    func startRingback() {
        guard ringback == nil, let player = try? AVAudioPlayer(data: Self.ringbackTone) else { return }
        player.numberOfLoops = -1
        player.play()
        ringback = player
    }

    func stopRingback() {
        ringback?.stop()
        ringback = nil
    }

    /// One second of 425 Hz, four seconds of silence, as a WAV file in memory.
    private static let ringbackTone: Data = {
        let rate = 8000
        let samples: [Int16] = (0..<rate * 5).map { index in
            guard index < rate else { return 0 }
            let fade = min(1, Double(min(index, rate - index)) / 80)
            return Int16(sin(2 * .pi * 425 * Double(index) / Double(rate)) * 5000 * fade)
        }
        return wav(samples, rate: rate)
    }()

    /// Mono 16-bit samples with the header a player needs.
    static func wav(_ samples: [Int16], rate: Int) -> Data {
        var data = Data()
        func text(_ value: String) { data.append(contentsOf: value.utf8) }
        func number<T: FixedWidthInteger>(_ value: T) {
            withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) }
        }
        let size = UInt32(samples.count * 2)
        text("RIFF"); number(36 + size); text("WAVE")
        text("fmt "); number(UInt32(16)); number(UInt16(1)); number(UInt16(1))
        number(UInt32(rate)); number(UInt32(rate * 2)); number(UInt16(2)); number(UInt16(16))
        text("data"); number(size)
        samples.forEach { number($0) }
        return data
    }
}

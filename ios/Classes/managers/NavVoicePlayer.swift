import AVFoundation
import Foundation

/// Real player of `NavVoiceQueue`: sentences through `AVSpeechSynthesizer`, WAV clips
/// through `AVAudioPlayer` (rate change keeps the pitch).
final class NavVoicePlayer: NSObject, VoicePlayer {

    /// Vietnamese is read at roughly 12–15 characters per second.
    private static let msPerChar: Double = 80
    private static let watchdogMarginSeconds: Double = 3
    /// The utterance rate the plugin has always used; it is the 1.0x speed.
    private static let baseSpeechRate: Float = 0.55

    var speed: Float = 1
    /// Voice language, e.g. `vi-VN`.
    var language: String = "vi-VN"

    private let synthesizer = AVSpeechSynthesizer()
    private var audioPlayer: AVAudioPlayer?
    /// The utterance being read; delegate callbacks for any other one are stale (a
    /// cancelled utterance reports `didCancel` after the next item may have started).
    private var currentUtterance: AVSpeechUtterance?
    private var finishCurrent: (() -> Void)?
    private var watchdog: DispatchWorkItem?

    override init() {
        super.init()
        synthesizer.delegate = self
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(audioSessionInterrupted(_:)),
            name: AVAudioSession.interruptionNotification,
            object: nil
        )
    }

    deinit {
        NotificationCenter.default.removeObserver(self)
    }

    /// A phone call or another app took the audio session: drop what is playing and
    /// release the queue instead of waiting for the watchdog.
    @objc private func audioSessionInterrupted(_ notification: Notification) {
        guard let raw = notification.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
              AVAudioSession.InterruptionType(rawValue: raw) == .began else { return }
        DispatchQueue.main.async {
            let finish = self.finishCurrent
            self.stop()
            finish?()
        }
    }

    func play(_ item: VoiceItem, onDone: @escaping () -> Void) {
        // Each play reports done exactly once, whichever path gets there first.
        var finished = false
        let finish = {
            guard !finished else { return }
            finished = true
            onDone()
        }
        switch item {
        case .speech(let text):
            playSpeech(text, finish: finish)
        case .wav(let data, _):
            playWav(data, finish: finish)
        }
    }

    func stop() {
        cancelWatchdog()
        finishCurrent = nil
        currentUtterance = nil
        if synthesizer.isSpeaking {
            synthesizer.stopSpeaking(at: .immediate)
        }
        audioPlayer?.stop()
        audioPlayer = nil
    }

    private func playSpeech(_ text: String, finish: @escaping () -> Void) {
        let utterance = AVSpeechUtterance(string: text)
        utterance.voice = AVSpeechSynthesisVoice(language: language.isEmpty ? "vi-VN" : language)
        utterance.rate = min(max(NavVoicePlayer.baseSpeechRate * speed, AVSpeechUtteranceMinimumSpeechRate),
                             AVSpeechUtteranceMaximumSpeechRate)
        utterance.pitchMultiplier = 1.0
        utterance.preUtteranceDelay = 0
        utterance.postUtteranceDelay = 0
        utterance.volume = 1.0
        finishCurrent = finish
        currentUtterance = utterance
        // An engine that never reports completion would stall the queue for good; release
        // it after twice the estimated length (scaled by speed so slow reading isn't cut).
        let timeout = Double(text.count) * NavVoicePlayer.msPerChar * 2 / 1000 / Double(speed)
            + NavVoicePlayer.watchdogMarginSeconds
        armWatchdog(after: timeout)
        synthesizer.speak(utterance)
    }

    private func playWav(_ data: Data, finish: @escaping () -> Void) {
        audioPlayer?.stop()
        guard let player = try? AVAudioPlayer(data: data) else {
            finish()
            return
        }
        player.delegate = self
        player.enableRate = true
        player.rate = speed
        finishCurrent = finish
        audioPlayer = player
        guard player.play() else {
            audioPlayer = nil
            finishCurrent = nil
            finish()
            return
        }
        armWatchdog(after: player.duration / Double(speed) + NavVoicePlayer.watchdogMarginSeconds)
    }

    private func complete() {
        cancelWatchdog()
        currentUtterance = nil
        let finish = finishCurrent
        finishCurrent = nil
        finish?()
    }

    private func armWatchdog(after seconds: Double) {
        cancelWatchdog()
        let item = DispatchWorkItem { [weak self] in
            guard let self = self else { return }
            NSLog("[VietMapVoice] voice item did not report completion — releasing the queue")
            let finish = self.finishCurrent
            self.stop()
            finish?()
        }
        watchdog = item
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: item)
    }

    private func cancelWatchdog() {
        watchdog?.cancel()
        watchdog = nil
    }
}

extension NavVoicePlayer: AVSpeechSynthesizerDelegate {
    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        DispatchQueue.main.async {
            guard utterance === self.currentUtterance else { return }
            self.complete()
        }
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        DispatchQueue.main.async {
            guard utterance === self.currentUtterance else { return }
            self.complete()
        }
    }
}

extension NavVoicePlayer: AVAudioPlayerDelegate {
    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        DispatchQueue.main.async {
            guard player === self.audioPlayer else { return }
            self.audioPlayer = nil
            self.complete()
        }
    }

    func audioPlayerDecodeErrorDidOccur(_ player: AVAudioPlayer, error: Error?) {
        DispatchQueue.main.async {
            guard player === self.audioPlayer else { return }
            self.audioPlayer = nil
            self.complete()
        }
    }
}

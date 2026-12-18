import Foundation

/// Where a queued item came from — so each source can be stopped or cleared alone.
enum VoiceSource {
    /// Guidance (and wrong-way) sentences of the plugin, read by TTS.
    case guidance
    /// WAV clips the app pushed through `enqueueVoice`, e.g. `mapzone_nav_speed_alert` alerts.
    case alert
}

/// One item waiting to play.
enum VoiceItem {
    case speech(String)
    /// `priority` follows the speed-alert SDK scale (0 current speed, 1 normal,
    /// 2 speeding). It only picks what to drop under a backlog, never the order.
    case wav(Data, priority: Int)

    var source: VoiceSource {
        switch self {
        case .speech: return .guidance
        case .wav: return .alert
        }
    }

    var isSpeech: Bool {
        if case .speech = self { return true }
        return false
    }

    /// Recorded length of a WAV clip in ms (0 for speech). The byte rate comes from the
    /// WAV header (`byteRate`, offset 28); an invalid header falls back to 44 100 B/s —
    /// PCM 16-bit mono 22 050 Hz, the speed-alert SDK format.
    var durationMs: Int64 {
        guard case let .wav(data, _) = self else { return 0 }
        let headerBytes = 44
        let payload = Int64(max(0, data.count - headerBytes))
        return payload * 1000 / VoiceItem.bytesPerSecond(data)
    }

    var priority: Int? {
        if case let .wav(_, priority) = self { return priority }
        return nil
    }

    private static func bytesPerSecond(_ data: Data) -> Int64 {
        let fallback: Int64 = 44_100
        let bytes = [UInt8](data.prefix(44))
        guard bytes.count == 44,
              bytes[0...3].elementsEqual("RIFF".utf8),
              bytes[8...11].elementsEqual("WAVE".utf8) else { return fallback }
        let rate = Int64(bytes[28]) | Int64(bytes[29]) << 8 | Int64(bytes[30]) << 16 | Int64(bytes[31]) << 24
        return rate > 0 ? rate : fallback
    }
}

/// What actually makes sound; separate so the queue logic stays platform-free.
protocol VoicePlayer: AnyObject {
    /// Plays `item` and calls `onDone` on the main queue when finished, failed or
    /// stopped. May call `onDone` synchronously when it cannot play.
    func play(_ item: VoiceItem, onDone: @escaping () -> Void)
    /// Stops whatever is playing.
    func stop()
    /// Playback speed (1.0 = natural), applied from the next item.
    var speed: Float { get set }
}

/// The single voice queue of the navigation view: guidance sentences and app clips
/// play **one at a time**, never over each other. Same rules as the Android
/// `NavVoiceQueue.kt` (which carries the unit tests):
/// - Clips play before pending guidance; between clips, first come first served.
/// - Nothing that is playing gets cut — a new item always waits.
/// - A new guidance sentence replaces the **pending** one (its distance is stale).
/// - Clips backed up beyond `maxAlertBacklogMs` of real playback time (length ÷ speed)
///   are dropped, priority 0 first, then 1. Priority 2 and guidance are never dropped.
///
/// Main thread only.
final class NavVoiceQueue {

    private static let maxAlertBacklogMs: Int64 = 6_000
    private static let minSpeed: Float = 0.5
    private static let maxSpeed: Float = 2.0
    private static let sheddablePriorities = [0, 1]

    private let player: VoicePlayer
    /// Called when the last item finished and nothing is left to play.
    var onIdle: (() -> Void)?
    private var pending: [VoiceItem] = []
    private var current: VoiceItem?

    /// Bumped on every play or stop; a late `onDone` from an earlier play carries an old
    /// token and is ignored, so it can't advance the queue twice.
    private var playToken: Int64 = 0

    init(player: VoicePlayer) {
        self.player = player
    }

    /// Playback speed for every item, clamped to 0.5…2.0 (NaN → 1.0): 0 or NaN would
    /// shrink the backlog cap to nothing and break the TTS watchdog.
    var speed: Float {
        get { player.speed }
        set { player.speed = newValue.isNaN ? 1 : min(max(newValue, NavVoiceQueue.minSpeed), NavVoiceQueue.maxSpeed) }
    }

    func enqueue(_ item: VoiceItem) {
        if item.isSpeech {
            pending.removeAll { $0.isSpeech }
            pending.append(item)
        } else if let guidance = pending.firstIndex(where: { $0.isSpeech }) {
            // Ahead of the pending guidance sentence (at most one, always last).
            pending.insert(item, at: guidance)
        } else {
            pending.append(item)
        }
        trimAlertBacklog()
        if current == nil { playNext() }
    }

    /// Drops pending items of `source` (nil = all). With `stopCurrent`, also stops the
    /// playing item when it belongs to that source, then moves on to what is left.
    func clear(_ source: VoiceSource? = nil, stopCurrent: Bool) {
        if let source = source {
            pending.removeAll { $0.source == source }
        } else {
            pending.removeAll()
        }
        guard let playing = current, stopCurrent else { return }
        if let source = source, playing.source != source { return }
        playToken += 1
        current = nil
        player.stop()
        playNext()
    }

    private func playNext() {
        guard !pending.isEmpty else {
            onIdle?()
            return
        }
        let next = pending.removeFirst()
        current = next
        playToken += 1
        let token = playToken
        player.play(next) { [weak self] in
            guard let self = self, token == self.playToken else { return }
            self.current = nil
            self.playNext()
        }
    }

    /// Drops the latest clip of the lowest priority still present until the backlog fits.
    private func trimAlertBacklog() {
        var backlog = pending.reduce(Int64(0)) { $0 + $1.durationMs }
        let cap = Int64(Float(NavVoiceQueue.maxAlertBacklogMs) * speed)
        for priority in NavVoiceQueue.sheddablePriorities {
            while backlog > cap, let index = pending.lastIndex(where: { $0.priority == priority }) {
                backlog -= pending.remove(at: index).durationMs
            }
        }
    }
}

package vn.vietmap.navigation.voice

import android.content.Context
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File

/**
 * Engine đọc câu của [AndroidVoicePlayer]. Tách khỏi `TextToSpeech` để `VoiceManager`
 * giữ phần khởi tạo engine (chọn engine Google, chọn ngôn ngữ, dựng lại khi chết).
 */
interface SpeechEngine {
    /** Hệ số tốc độ đọc (1.0 = tự nhiên), áp từ câu [speak] kế tiếp. */
    var rate: Float

    /**
     * Đọc [text]; [onDone] chạy trên luồng chính khi câu xong, lỗi hay bị dừng. Trả về
     * false (và không gọi [onDone]) khi không đọc được.
     */
    fun speak(text: String, onDone: () -> Unit): Boolean

    fun stop()
}

/**
 * Bộ phát thật của [NavVoiceQueue]: câu chỉ đường qua [SpeechEngine], đoạn WAV qua
 * [MediaPlayer].
 */
class AndroidVoicePlayer(
    context: Context,
    private val tts: SpeechEngine,
) : VoicePlayer {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null

    /** Chốt chặn của câu TTS đang đọc — xem [playSpeech]. */
    private var watchdog: Runnable? = null

    /** Áp cho cả TTS lẫn đoạn WAV; câu đang phát giữ tốc độ cũ. */
    override var speed: Float = 1f
        set(value) {
            field = value
            tts.rate = value
        }

    override fun play(item: VoiceItem, onDone: () -> Unit) {
        // Mỗi lượt phát báo xong đúng một lần, dù đường nào tới trước.
        var finished = false
        val finish = {
            if (!finished) {
                finished = true
                onDone()
            }
        }
        when (item) {
            is VoiceItem.Speech -> playSpeech(item.text, finish)
            is VoiceItem.Wav -> playWav(item.bytes, finish)
        }
    }

    override fun stop() {
        cancelWatchdog()
        tts.stop()
        releaseMediaPlayer()
    }

    /**
     * Có engine lỗi không bao giờ gọi `onDone`, và hàng đợi sẽ kẹt mãi sau câu đó. Chốt
     * chặn nhả hàng đợi sau một quãng rộng gấp đôi độ dài ước lượng của câu — độ dài đó
     * tính theo tốc độ đọc, không thì đọc chậm là câu dài bị cắt ngang.
     */
    private fun playSpeech(text: String, finish: () -> Unit) {
        val guard = Runnable {
            Log.w(TAG, "TTS không báo đọc xong — bỏ qua để hàng đợi chạy tiếp")
            tts.stop()
            finish()
        }
        val started = tts.speak(text) {
            main.removeCallbacks(guard)
            finish()
        }
        if (!started) {
            finish()
            return
        }
        cancelWatchdog()
        watchdog = guard
        main.postDelayed(guard, (text.length * MS_PER_CHAR * 2 / speed).toLong() + WATCHDOG_MARGIN_MS)
    }

    private fun playWav(bytes: ByteArray, finish: () -> Unit) {
        releaseMediaPlayer()
        val player = startMediaPlayer(finish) { setDataSource(ByteArrayDataSource(bytes)) }
            // Vài ROM không đọc được MediaDataSource — thử lại qua tệp tạm như SDK.
            ?: withTempFile(bytes) { file -> startMediaPlayer(finish) { setDataSource(file.path) } }
        if (player == null) {
            finish()
            return
        }
        mediaPlayer = player
        // A player that never reports completion or error would stall the queue for good.
        val guard = Runnable {
            Log.w(TAG, "MediaPlayer không báo phát xong — bỏ qua để hàng đợi chạy tiếp")
            releaseMediaPlayer()
            finish()
        }
        cancelWatchdog()
        watchdog = guard
        val durationMs = runCatching { player.duration.toLong() }.getOrDefault(0L).coerceAtLeast(0L)
        main.postDelayed(guard, (durationMs / speed).toLong() + WATCHDOG_MARGIN_MS)
    }

    private fun startMediaPlayer(finish: () -> Unit, source: MediaPlayer.() -> Unit): MediaPlayer? {
        val player = MediaPlayer()
        return runCatching {
            player.apply {
                source()
                setOnCompletionListener { done(it, finish) }
                setOnErrorListener { mp, what, extra ->
                    Log.w(TAG, "Phát cảnh báo lỗi what=$what extra=$extra")
                    done(mp, finish)
                    true
                }
                prepare()
                startAt(speed)
            }
        }.onFailure {
            Log.w(TAG, "Không phát được đoạn cảnh báo: ${it.message}")
            player.release()
        }.getOrNull()
    }

    /**
     * Bắt đầu phát ở [rate]. Với player đã prepare, đặt `playbackParams` có tốc độ khác 0
     * **tự bắt đầu phát** nên nó thay chỗ `start()`; máy nào không chịu thì lùi về tốc độ
     * thường chứ không bỏ câu. `setSpeed` giữ nguyên cao độ.
     */
    private fun MediaPlayer.startAt(rate: Float) {
        if (rate != 1f) {
            val applied = runCatching {
                playbackParams = playbackParams.setSpeed(rate)
                if (!isPlaying) start()
            }.onFailure { Log.w(TAG, "Không đặt được tốc độ đọc $rate: ${it.message}") }
            if (applied.isSuccess) return
        }
        start()
    }

    private fun done(player: MediaPlayer, finish: () -> Unit) {
        cancelWatchdog()
        player.release()
        if (mediaPlayer === player) mediaPlayer = null
        finish()
    }

    private fun withTempFile(bytes: ByteArray, block: (File) -> MediaPlayer?): MediaPlayer? {
        val file = runCatching {
            File.createTempFile("navvoice_", ".wav", appContext.cacheDir).apply { writeBytes(bytes) }
        }.getOrNull() ?: return null
        // MediaPlayer đã mở tệp thì xoá tên tệp cũng không làm đứt tiếng.
        return block(file).also { file.delete() }
    }

    private fun releaseMediaPlayer() {
        mediaPlayer?.let { runCatching { it.release() } }
        mediaPlayer = null
    }

    private fun cancelWatchdog() {
        watchdog?.let(main::removeCallbacks)
        watchdog = null
    }

    /** Đưa mảng byte WAV cho [MediaPlayer] mà không phải ghi ra đĩa. */
    private class ByteArrayDataSource(private val data: ByteArray) : MediaDataSource() {
        override fun getSize(): Long = data.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(size.toLong(), data.size - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, count)
            return count
        }

        override fun close() = Unit
    }

    private companion object {
        const val TAG = "VietMapVoice"

        /** Giọng tiếng Việt đọc cỡ 12–15 ký tự mỗi giây. */
        const val MS_PER_CHAR = 80L
        const val WATCHDOG_MARGIN_MS = 3_000L
    }
}

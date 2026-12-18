package vn.vietmap.navigation.voice

/** Nguồn của một câu trong [NavVoiceQueue] — để dừng/xoá riêng từng nguồn. */
enum class VoiceSource {
    /** Câu chỉ đường (và câu đi ngược chiều) của plugin, đọc bằng TextToSpeech. */
    GUIDANCE,

    /** Đoạn WAV app đẩy vào qua `enqueueVoice`, ví dụ cảnh báo của `mapzone_nav_speed_alert`. */
    ALERT,
}

/** Một câu chờ phát. */
sealed interface VoiceItem {
    val source: VoiceSource

    /** Câu chỉ đường, đọc thẳng bằng TTS chứ không tổng hợp ra bytes trước. */
    data class Speech(val text: String) : VoiceItem {
        override val source get() = VoiceSource.GUIDANCE
    }

    /**
     * Đoạn WAV app đẩy vào. [priority] theo thang của SDK cảnh báo (0 = "hiện tại", 1 =
     * biển/camera sắp tới, 2 = quá tốc độ) — chỉ dùng để chọn câu bỏ khi dồn, **không**
     * dùng để xếp thứ tự.
     */
    class Wav(val bytes: ByteArray, val priority: Int) : VoiceItem {
        override val source get() = VoiceSource.ALERT

        /**
         * Thời lượng bản ghi. Số byte mỗi giây đọc từ header WAV (`byteRate`, offset 28)
         * vì app gửi WAV bất kỳ; header không hợp lệ thì lấy 44 100 B/s — PCM 16-bit mono
         * 22 050 Hz, định dạng của SDK cảnh báo.
         */
        val durationMs: Long
            get() = (bytes.size - WAV_HEADER_BYTES).coerceAtLeast(0) * 1000L / bytesPerSecond()

        private fun bytesPerSecond(): Long {
            if (bytes.size < WAV_HEADER_BYTES || !bytes.hasTag(0, "RIFF") || !bytes.hasTag(8, "WAVE")) {
                return DEFAULT_BYTES_PER_SECOND
            }
            val rate = (bytes[28].toLong() and 0xFF) or
                ((bytes[29].toLong() and 0xFF) shl 8) or
                ((bytes[30].toLong() and 0xFF) shl 16) or
                ((bytes[31].toLong() and 0xFF) shl 24)
            return if (rate > 0) rate else DEFAULT_BYTES_PER_SECOND
        }

        private fun ByteArray.hasTag(offset: Int, tag: String): Boolean =
            tag.indices.all { this[offset + it] == tag[it].code.toByte() }

        private companion object {
            const val WAV_HEADER_BYTES = 44
            const val DEFAULT_BYTES_PER_SECOND = 44_100L
        }
    }
}

/** Thứ thật sự phát ra loa. Tách ra để [NavVoiceQueue] kiểm được bằng JUnit thuần. */
interface VoicePlayer {
    /**
     * Phát [item] và gọi [onDone] trên luồng chính khi xong, lỗi, hay bị dừng. Được phép
     * gọi [onDone] ngay trong lời gọi này khi không phát được.
     */
    fun play(item: VoiceItem, onDone: () -> Unit)

    /** Dừng câu đang phát, nếu có. */
    fun stop()

    /** Hệ số tốc độ đọc (1.0 = tự nhiên), áp từ câu phát kế tiếp. */
    var speed: Float
}

/**
 * Một hàng đợi giọng nói duy nhất cho màn dẫn đường: câu chỉ đường và cảnh báo tuyến
 * phát **lần lượt**, không bao giờ đè nhau.
 *
 * Luật:
 * - **Cảnh báo trước, chỉ đường sau**: câu chỉ đường còn chờ luôn nằm cuối hàng, cảnh
 *   báo tới sau vẫn chen lên trước nó. Giữa các cảnh báo thì đến trước phát trước — mức
 *   ưu tiên của SDK chỉ có nghĩa trong một nhịp của chính SDK, nên không dùng để xếp.
 * - **Không ngắt** câu đang phát, kể cả câu chỉ đường khi cảnh báo tới; câu mới luôn chờ.
 * - Câu chỉ đường mới thay câu chỉ đường **còn chờ**: câu cũ đợi lâu thì số mét đã sai.
 * - Cảnh báo dồn quá [MAX_ALERT_BACKLOG_MS] thời gian phát thật (độ dài bản ghi chia
 *   cho [speed]) thì bỏ bớt, đúng luật bộ phát nội bộ của SDK: câu "hiện tại" trước,
 *   rồi câu biển/camera. Câu quá tốc độ và câu chỉ đường không bao giờ bị bỏ.
 *
 * Mọi lời gọi phải ở luồng chính.
 */
class NavVoiceQueue(private val player: VoicePlayer) {

    private val pending = ArrayDeque<VoiceItem>()
    private var current: VoiceItem? = null

    /**
     * Tăng mỗi lần phát hoặc dừng. `onDone` của một lượt phát cũ (tới muộn sau khi đã
     * [clear]) mang số cũ nên bị bỏ qua, không kéo hàng đợi đi hai bước.
     */
    private var playToken = 0L

    /**
     * Tốc độ đọc cho mọi câu trong hàng, chuyển thẳng xuống [player]. Hàng đợi cũng cần
     * nó: trần backlog tính bằng thời gian phát thật, mà đọc nhanh thì hàng vơi nhanh.
     * Kẹp về [MIN_SPEED]..[MAX_SPEED] như SDK: 0 hay NaN sẽ làm trần về 0 (bỏ sạch cảnh
     * báo) và làm hỏng chốt chặn của câu TTS.
     */
    var speed: Float
        get() = player.speed
        set(value) {
            player.speed = if (value.isNaN()) 1f else value.coerceIn(MIN_SPEED, MAX_SPEED)
        }

    fun enqueue(item: VoiceItem) {
        when (item) {
            is VoiceItem.Speech -> {
                pending.removeAll { it is VoiceItem.Speech }
                pending.addLast(item)
            }
            // Chen trước câu chỉ đường còn chờ (nhiều nhất một câu, luôn ở cuối hàng).
            is VoiceItem.Wav -> {
                val guidance = pending.indexOfFirst { it is VoiceItem.Speech }
                if (guidance < 0) pending.addLast(item) else pending.add(guidance, item)
            }
        }
        trimAlertBacklog()
        if (current == null) playNext()
    }

    /**
     * Xoá các câu còn chờ của [source] (null = mọi nguồn). [stopCurrent] thì dừng luôn
     * câu đang phát nếu nó thuộc nguồn đó, rồi chuyển sang câu kế tiếp còn lại.
     */
    fun clear(source: VoiceSource? = null, stopCurrent: Boolean) {
        if (source == null) pending.clear() else pending.removeAll { it.source == source }
        val playing = current ?: return
        if (!stopCurrent || (source != null && playing.source != source)) return
        playToken++
        current = null
        player.stop()
        playNext()
    }

    private fun playNext() {
        val next = pending.removeFirstOrNull() ?: return
        current = next
        val token = ++playToken
        player.play(next) {
            if (token != playToken) return@play
            current = null
            playNext()
        }
    }

    /** Bỏ câu cảnh báo nằm cuối nhất của mức thấp nhất còn có, tới khi backlog ≤ trần. */
    private fun trimAlertBacklog() {
        var backlog = pending.sumOf { (it as? VoiceItem.Wav)?.durationMs ?: 0L }
        // Độ dài WAV là độ dài bản ghi; chia cho tốc độ mới ra thời gian phát thật.
        val cap = (MAX_ALERT_BACKLOG_MS * speed).toLong()
        for (priority in SHEDDABLE_PRIORITIES) {
            while (backlog > cap) {
                val index = pending.indexOfLast { it is VoiceItem.Wav && it.priority == priority }
                if (index < 0) break
                backlog -= (pending.removeAt(index) as VoiceItem.Wav).durationMs
            }
        }
    }

    private companion object {
        /** Cùng trần với bộ phát nội bộ của Alert View SDK. */
        const val MAX_ALERT_BACKLOG_MS = 6_000L

        /** Cùng thang với `ZoneNetworkManager.setVoiceSpeed` của SDK lái tự do. */
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2.0f

        /** "Hiện tại" bỏ trước, rồi biển/camera. Mức 2 (quá tốc độ) không nằm đây. */
        val SHEDDABLE_PRIORITIES = listOf(0, 1)
    }
}

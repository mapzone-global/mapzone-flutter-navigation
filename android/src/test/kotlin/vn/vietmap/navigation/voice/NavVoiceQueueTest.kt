package vn.vietmap.navigation.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Hàng đợi giọng nói dùng chung của màn dẫn đường: cảnh báo phát trước câu chỉ đường còn
 * chờ, không ngắt câu đang phát, câu chỉ đường mới thay câu còn chờ, cảnh báo dồn thì bỏ
 * bớt theo mức.
 */
class NavVoiceQueueTest {

    /** Bộ phát giả: ghi lại thứ tự phát, và chỉ "xong" khi bài kiểm gọi [finish]. */
    private class FakePlayer : VoicePlayer {
        val played = mutableListOf<String>()
        var stops = 0
        override var speed = 1f
        private val callbacks = mutableListOf<() -> Unit>()

        override fun play(item: VoiceItem, onDone: () -> Unit) {
            played += item.label()
            callbacks += onDone
        }

        override fun stop() {
            stops++
        }

        /** Câu đang phát (hoặc câu thứ [index] từng phát) báo xong. */
        fun finish(index: Int = callbacks.lastIndex) = callbacks[index]()
    }

    private val player = FakePlayer()
    private val queue = NavVoiceQueue(player)

    @Test
    fun `plays one clip at a time without overlap`() {
        queue.enqueue(speech("rẽ phải"))
        queue.enqueue(wav("camera", priority = 1))
        queue.enqueue(wav("quá tốc độ", priority = 2))

        assertEquals(listOf("rẽ phải"), player.played)
        player.finish()
        assertEquals(listOf("rẽ phải", "camera"), player.played)
        player.finish()
        assertEquals(listOf("rẽ phải", "camera", "quá tốc độ"), player.played)
    }

    @Test
    fun `alert priority does not reorder the queue`() {
        queue.enqueue(speech("rẽ trái"))
        queue.enqueue(wav("hiện tại", priority = 0))
        queue.enqueue(wav("quá tốc độ", priority = 2))

        player.finish()
        player.finish()
        assertEquals(listOf("rẽ trái", "hiện tại", "quá tốc độ"), player.played)
    }

    @Test
    fun `alerts arriving later still play before pending guidance`() {
        queue.enqueue(wav("camera", priority = 1)) // giữ bộ phát bận
        queue.enqueue(speech("rẽ phải"))
        queue.enqueue(wav("biển", priority = 1))
        queue.enqueue(wav("quá tốc độ", priority = 2))

        drain()
        assertEquals(listOf("camera", "biển", "quá tốc độ", "rẽ phải"), player.played)
    }

    @Test
    fun `newer guidance goes behind alerts already waiting`() {
        queue.enqueue(speech("đang đọc"))
        queue.enqueue(speech("500 mét nữa"))
        queue.enqueue(wav("camera", priority = 1))
        queue.enqueue(speech("300 mét nữa"))

        drain()
        assertEquals(listOf("đang đọc", "camera", "300 mét nữa"), player.played)
    }

    @Test
    fun `alert does not interrupt guidance being spoken`() {
        queue.enqueue(speech("rẽ trái"))
        queue.enqueue(wav("quá tốc độ", priority = 2))

        assertEquals(0, player.stops)
        assertEquals(listOf("rẽ trái"), player.played)
        player.finish()
        assertEquals(listOf("rẽ trái", "quá tốc độ"), player.played)
    }

    @Test
    fun `new clip never interrupts the one playing`() {
        queue.enqueue(wav("camera", priority = 1))
        queue.enqueue(speech("rẽ phải"))

        assertEquals(0, player.stops)
        assertEquals(listOf("camera"), player.played)
    }

    @Test
    fun `newer guidance replaces pending guidance but not the one speaking`() {
        queue.enqueue(speech("500 mét nữa"))
        queue.enqueue(speech("300 mét nữa"))
        queue.enqueue(speech("100 mét nữa"))

        player.finish()
        assertEquals(listOf("500 mét nữa", "100 mét nữa"), player.played)
    }

    @Test
    fun `alert backlog sheds current-speed clips first and never speeding`() {
        queue.enqueue(speech("đang đọc")) // giữ bộ phát bận để cảnh báo phải chờ
        queue.enqueue(wav("tốc độ", priority = 2, ms = 3_000))
        queue.enqueue(wav("hiện tại", priority = 0, ms = 2_000))
        queue.enqueue(wav("biển", priority = 1, ms = 2_000))

        // 7 s > trần 6 s → bỏ câu "hiện tại" trước.
        drain()
        assertEquals(listOf("đang đọc", "tốc độ", "biển"), player.played)
    }

    @Test
    fun `shedding alerts keeps pending guidance last`() {
        queue.enqueue(wav("đang phát", priority = 1)) // giữ bộ phát bận
        queue.enqueue(speech("rẽ phải"))
        queue.enqueue(wav("tốc độ", priority = 2, ms = 3_000))
        queue.enqueue(wav("hiện tại", priority = 0, ms = 2_000))
        queue.enqueue(wav("biển", priority = 1, ms = 2_000))

        // 7 s > trần 6 s → bỏ câu "hiện tại"; câu chỉ đường không bị bỏ, vẫn cuối hàng.
        drain()
        assertEquals(listOf("đang phát", "tốc độ", "biển", "rẽ phải"), player.played)
    }

    @Test
    fun `sheds normal clips once no current-speed clip is left`() {
        queue.enqueue(speech("đang đọc"))
        queue.enqueue(wav("biển 1", priority = 1, ms = 3_000))
        queue.enqueue(wav("tốc độ", priority = 2, ms = 3_000))
        queue.enqueue(wav("biển 2", priority = 1, ms = 3_000))

        drain()
        assertEquals(listOf("đang đọc", "biển 1", "tốc độ"), player.played)
    }

    @Test
    fun `faster speech lets a longer backlog through`() {
        queue.speed = 1.5f
        queue.enqueue(speech("đang đọc"))
        queue.enqueue(wav("tốc độ", priority = 2, ms = 3_000))
        queue.enqueue(wav("hiện tại", priority = 0, ms = 2_000))
        queue.enqueue(wav("biển", priority = 1, ms = 2_000))

        // 7 s bản ghi ở 1.5x chỉ phát mất ~4.7 s < trần 6 s → không bỏ câu nào.
        drain()
        assertEquals(listOf("đang đọc", "tốc độ", "hiện tại", "biển"), player.played)
    }

    @Test
    fun `slower speech sheds a backlog that fits at normal speed`() {
        queue.speed = 0.75f
        queue.enqueue(speech("đang đọc"))
        queue.enqueue(wav("tốc độ", priority = 2, ms = 3_000))
        queue.enqueue(wav("hiện tại", priority = 0, ms = 2_000))

        // 5 s bản ghi ở 0.75x phát mất ~6.7 s > trần 6 s → bỏ câu "hiện tại".
        drain()
        assertEquals(listOf("đang đọc", "tốc độ"), player.played)
    }

    @Test
    fun `speed is forwarded to the player`() {
        queue.speed = 1.25f
        assertEquals(1.25f, player.speed)
    }

    @Test
    fun `invalid speed is clamped instead of breaking the backlog cap`() {
        queue.speed = 0f
        assertEquals(0.5f, player.speed)
        queue.speed = Float.NaN
        assertEquals(1f, player.speed)
        queue.speed = 9f
        assertEquals(2f, player.speed)
    }

    @Test
    fun `clear of one source stops it and moves on to the other source`() {
        queue.enqueue(speech("rẽ phải"))
        queue.enqueue(wav("camera", priority = 1))

        queue.clear(VoiceSource.GUIDANCE, stopCurrent = true)

        assertEquals(1, player.stops)
        assertEquals(listOf("rẽ phải", "camera"), player.played)
    }

    @Test
    fun `clear without stopCurrent lets the playing clip finish`() {
        queue.enqueue(wav("camera", priority = 1))
        queue.enqueue(wav("biển", priority = 1))

        queue.clear(VoiceSource.ALERT, stopCurrent = false)
        assertEquals(0, player.stops)

        player.finish()
        assertEquals(listOf("camera"), player.played)
    }

    @Test
    fun `clear of another source keeps the playing clip`() {
        queue.enqueue(wav("camera", priority = 1))
        queue.enqueue(speech("rẽ phải"))

        queue.clear(VoiceSource.GUIDANCE, stopCurrent = true)

        assertEquals(0, player.stops)
        player.finish()
        assertEquals(listOf("camera"), player.played)
    }

    @Test
    fun `late completion of a stopped clip is ignored`() {
        queue.enqueue(speech("rẽ phải"))
        queue.enqueue(wav("camera", priority = 1))
        queue.enqueue(wav("biển", priority = 1))

        queue.clear(VoiceSource.GUIDANCE, stopCurrent = true) // camera bắt đầu phát
        player.finish(index = 0) // "rẽ phải" báo xong muộn

        assertEquals(listOf("rẽ phải", "camera"), player.played)
    }

    @Test
    fun `player that fails synchronously moves straight to the next clip`() {
        val failing = object : VoicePlayer {
            val played = mutableListOf<String>()
            override fun play(item: VoiceItem, onDone: () -> Unit) {
                played += item.label()
                if (item is VoiceItem.Speech) onDone()
            }
            override fun stop() = Unit
            override var speed = 1f
        }
        val q = NavVoiceQueue(failing)

        q.enqueue(speech("rẽ phải"))
        q.enqueue(wav("camera", priority = 1))

        assertEquals(listOf("rẽ phải", "camera"), failing.played)
    }

    @Test
    fun `wav duration comes from the pcm payload`() {
        assertEquals(1_000L, VoiceItem.Wav(ByteArray(44 + 44_100), 1).durationMs)
        assertEquals(0L, VoiceItem.Wav(ByteArray(10), 1).durationMs)
    }

    @Test
    fun `wav duration reads the byte rate from the header`() {
        // 16 kHz mono 8-bit → 16 000 byte/giây: cùng số byte nhưng dài gấp ~2,75 lần.
        val bytes = ByteArray(44 + 16_000)
        "RIFF".forEachIndexed { i, c -> bytes[i] = c.code.toByte() }
        "WAVE".forEachIndexed { i, c -> bytes[8 + i] = c.code.toByte() }
        val byteRate = 16_000
        for (i in 0 until 4) bytes[28 + i] = (byteRate shr (8 * i)).toByte()

        assertEquals(1_000L, VoiceItem.Wav(bytes, 1).durationMs)
    }

    private fun drain() {
        repeat(10) { player.finish() }
    }

    private companion object {
        /** Nhãn cho từng câu WAV giả để đọc thứ tự phát — bytes rỗng không phân biệt được. */
        val labels = HashMap<VoiceItem.Wav, String>()

        fun speech(text: String) = VoiceItem.Speech(text)

        fun wav(label: String, priority: Int, ms: Long = 500) =
            VoiceItem.Wav(ByteArray(44 + (ms * 44_100 / 1000).toInt()), priority)
                .also { labels[it] = label }

        fun VoiceItem.label(): String = when (this) {
            is VoiceItem.Speech -> text
            is VoiceItem.Wav -> labels.getValue(this)
        }
    }
}

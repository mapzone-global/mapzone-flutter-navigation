package vn.vietmap.navigation.core

import kotlin.math.abs

/**
 * Phát hiện đi ngược chiều (F9). SDK điều hướng không có sự kiện này nên phải tự
 * tính: so hướng đi thật của thiết bị với hướng của tuyến tại điểm đã bám đường.
 *
 * Ngưỡng và bộ đếm lấy đúng theo bản cũ trong plugin để hành vi hai nền tảng như nhau:
 * phải lệch quá [BEARING_THRESHOLD_DEGREES] liên tiếp [CONSECUTIVE_COUNT] lần,
 * xe phải đang thật sự chạy, và hai lần cảnh báo cách nhau ít nhất
 * [COOLDOWN_MS] để không báo dồn dập.
 */
class WrongWayDetector(
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var consecutiveCount = 0

    /** null nghĩa là chưa cảnh báo lần nào — lần đầu không phải chờ hết thời gian nghỉ. */
    private var lastEventAt: Long? = null

    fun reset() {
        consecutiveCount = 0
        lastEventAt = null
    }

    /**
     * @param userBearing hướng thiết bị đang đi, độ
     * @param routeBearing hướng của tuyến tại vị trí đã bám đường, độ
     * @param speedMetersPerSecond tốc độ hiện tại
     * @param accuracyMeters sai số định vị; kém quá thì bỏ qua để tránh báo nhầm
     * @return true khi cần bật cảnh báo ngược chiều
     */
    fun onLocation(
        userBearing: Float,
        routeBearing: Float,
        speedMetersPerSecond: Float,
        accuracyMeters: Float,
    ): Boolean {
        if (accuracyMeters > MAX_ACCURACY_METERS) {
            consecutiveCount = 0
            return false
        }

        val diff = abs(userBearing - routeBearing) % 360
        val shortestAngle = if (diff > 180) 360 - diff else diff

        if (shortestAngle <= BEARING_THRESHOLD_DEGREES) {
            consecutiveCount = 0
            return false
        }

        consecutiveCount++
        if (consecutiveCount < CONSECUTIVE_COUNT) return false
        if (speedMetersPerSecond <= MIN_SPEED_METERS_PER_SECOND) return false

        val timestamp = now()
        val previous = lastEventAt
        if (previous != null && timestamp - previous <= COOLDOWN_MS) return false

        lastEventAt = timestamp
        consecutiveCount = 0
        return true
    }

    companion object {
        const val BEARING_THRESHOLD_DEGREES = 100.0
        const val CONSECUTIVE_COUNT = 3
        const val COOLDOWN_MS = 6_000L
        const val MAX_ACCURACY_METERS = 15f
        const val MIN_SPEED_METERS_PER_SECOND = 1.0f
    }
}

package vn.vietmap.navigation.core

import kotlin.math.max

/**
 * Ước lượng thời gian còn lại theo **tốc độ thực tế** của xe, thay cho con số SDK.
 *
 * `RouteProgress.durationRemaining()` của SDK chỉ là
 * `(1 − quãng đã đi / tổng quãng) × thời gian dự tính lúc lập tuyến` — thuần tỉ lệ
 * quãng đường, dùng tốc độ trung bình của tuyến. Kẹt xe hay bò trong phố thì con số
 * đó vẫn thản nhiên như lúc lập, nên "Còn lại" trên thanh đáy trông như không đổi.
 *
 * Cách làm: giữ các mẫu (mét, giây) của những nhịp xe **có tiến** trong một cửa sổ
 * dài [windowMeters] gần nhất, lấy tốc độ trung bình của cửa sổ rồi chia cho quãng
 * còn lại. Cửa sổ đo bằng **mét** chứ không bằng thời gian, và nhịp không tiến (đứng
 * đèn đỏ, dóng vị trí nhiễu) không sinh mẫu: đứng yên vài phút không kéo tốc độ về
 * không rồi hất "Còn lại" lên hàng giờ.
 *
 * Kết quả **không bao giờ nhỏ hơn** con số SDK. SDK giả định tốc độ lý tưởng của cả
 * tuyến; vừa chạy nhanh trên một đoạn cao tốc không có nghĩa phần phố còn lại cũng
 * nhanh theo, nên con số SDK là cận dưới hợp lý. Chưa gom đủ [windowMeters] thì trả
 * thẳng con số SDK — vài mẫu đầu chuyến chưa nói lên được gì.
 *
 * Thuần Kotlin, không đụng SDK hay Android, để kiểm thử được bằng JVM.
 */
class RemainingTimeEstimator(
    private val windowMeters: Double = DEFAULT_WINDOW_METERS,
) {
    private class Sample(val meters: Double, val seconds: Double)

    private val samples = ArrayDeque<Sample>()
    private var windowDistance = 0.0
    private var windowSeconds = 0.0
    private var lastDistanceRemaining = Double.NaN
    private var lastTimeMillis = 0L

    /** Gọi khi bắt đầu tuyến mới hoặc dựng lại tuyến: mốc cũ nằm trên tuyến vừa bỏ. */
    fun reset() {
        clearWindow()
        lastDistanceRemaining = Double.NaN
        lastTimeMillis = 0L
    }

    private fun clearWindow() {
        samples.clear()
        windowDistance = 0.0
        windowSeconds = 0.0
    }

    /**
     * Nạp nhịp mới rồi trả về số giây còn lại nên hiển thị.
     *
     * @param distanceRemaining quãng còn lại của cả tuyến, mét.
     * @param sdkDurationSeconds con số SDK tính ở nhịp này — cận dưới của kết quả.
     * @param nowMillis mốc thời gian đơn điệu của nhịp (ví dụ `elapsedRealtime`).
     */
    fun estimate(distanceRemaining: Double, sdkDurationSeconds: Double, nowMillis: Long): Double {
        val previousDistance = lastDistanceRemaining
        val previousTime = lastTimeMillis
        lastDistanceRemaining = distanceRemaining
        lastTimeMillis = nowMillis

        if (!previousDistance.isNaN()) {
            val meters = previousDistance - distanceRemaining
            val seconds = (nowMillis - previousTime) / MILLIS_PER_SECOND
            when {
                // Nhảy xa hơn cả cửa sổ trong một nhịp là đứt đoạn (SDK dóng vọt lên
                // phía trước khi xe nhập lại tuyến, bỏ qua một chặng), không phải tốc
                // độ thật. Một mẫu như thế sẽ đè hết mẫu khác và kẹt lại suốt 500 m
                // kế tiếp, nên bỏ cả cửa sổ và gom lại từ đầu.
                meters > windowMeters -> clearWindow()
                meters > 0.0 && seconds > 0.0 -> push(Sample(meters, seconds))
            }
        }

        if (windowDistance < windowMeters || windowSeconds <= 0.0) return sdkDurationSeconds
        val averageSpeed = windowDistance / windowSeconds
        return max(sdkDurationSeconds, distanceRemaining / averageSpeed)
    }

    /** Thêm mẫu mới rồi bỏ mẫu cũ nhất chừng nào cửa sổ vẫn còn đủ [windowMeters]. */
    private fun push(sample: Sample) {
        samples.addLast(sample)
        windowDistance += sample.meters
        windowSeconds += sample.seconds
        while (samples.size > 1 && windowDistance - samples.first().meters >= windowMeters) {
            val dropped = samples.removeFirst()
            windowDistance -= dropped.meters
            windowSeconds -= dropped.seconds
        }
    }

    companion object {
        /**
         * Đủ dài để một nhịp GPS nhiễu không đổi kết quả, đủ ngắn để vào đoạn kẹt là
         * thấy "Còn lại" nhích lên trong vòng một hai phút.
         */
        const val DEFAULT_WINDOW_METERS = 500.0
        private const val MILLIS_PER_SECOND = 1000.0
    }
}

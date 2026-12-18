package vn.vietmap.navigation.core

import kotlin.math.abs

/**
 * Quyết định hai việc tách bạch: **xe có đang lệch tuyến không** ([isOffRoute]), và
 * **có cần dựng lại tuyến không** ([onOffRoute]).
 *
 * ## Vì sao sự kiện lệch tuyến của SDK không được dùng để trả lời câu thứ nhất
 *
 * `OffRouteDetector` bắn `userOffRoute` dày và gần như vô căn cứ. Đo trên ba phiên chạy
 * đường thật: **738 sự kiện**, khoảng cách tới tuyến lúc bắn có trung vị **5,3 m** và
 * **75% dưới 10 m** — tức xe đang ở ngay trên tuyến. Hai lý do nằm trong chính SDK:
 *
 *  - Bán kính lệch thật không phải `maximumDistanceOffRoute` (tuỳ chọn đó không class
 *    nào trong bản 2.6.5 đọc tới) mà là
 *    `max(minimumDistanceBeforeRerouting, accuracy × deadReckoningTimeInterval)`. Với
 *    sai số 10–20 m thì bán kính lên 50–100 m nên phép kiểm này gần như không bao giờ
 *    nổ, và mọi thứ rơi xuống nhánh dự phòng.
 *  - Nhánh dự phòng ấy — "khoảng cách tới chỉ dẫn tăng ba nhịp liên tiếp" — hỏng: bộ
 *    đệm vòng của nó xoá đúng phần tử vừa đẩy vào, nên đầy 3 phần tử rồi là **mọi**
 *    bản tin lọt qua cổng chặn lặp đều trả về "lệch tuyến", cho tới khi chỉ số bước
 *    tăng.
 *
 * ## Trạng thái lệch: hướng là tín hiệu chính, lệch ngang là dự phòng
 *
 * [isOffRoute] chỉ do [onProgress] đổi, đo trực tiếp mỗi bản tin. Đo trên 10 phiên
 * đường thật (~27 000 nhịp, 118 lần dựng lại tuyến):
 *
 *  - **Hướng xe so với hướng tuyến** khi bám tuyến sạch: p95 = 12°, p99 = 45°; trong
 *    khúc cua p90 = 51° (GPS trễ một nhịp so với tiếp tuyến ở góc gắt). Còn trước một
 *    lần dựng lại tuyến thật thì lệch **~90° ngay từ nhịp thứ mười trở đi**. Luật
 *    "≥ [BEARING_ENTER_DEGREES] suốt [ENTER_CONSECUTIVE_COUNT] nhịp, tốc độ ≥
 *    [BEARING_MIN_SPEED_METERS_PER_SECOND]" nhận ra xe rời tuyến sau trung vị **17 m**
 *    (p75 34 m), hai đợt giả trên toàn bộ log — cả hai đều là quay đầu chậm 3,8–4,8 m/s
 *    mà GPS chưa kịp xoay, nên sàn tốc độ đặt ở 4 m/s.
 *  - **Lệch ngang** (khoảng cách thô → dóng) nhận ra cùng chuyện đó sau trung vị
 *    **51 m**, và sáu đợt giả — đều do điểm dóng đóng băng khi SDK chậm tiến bước (xem
 *    [StepSnapper]). Giữ lại làm dự phòng cho bản tin không có hướng hoặc xe chạy chậm.
 *  - **Ra** khỏi trạng thái lệch cần cả hai: về sát tuyến (< [BACK_ON_ROUTE_METERS])
 *    và hướng không còn lệch. Chỉ xét khoảng cách thì vào bằng hướng lúc mới rẽ khỏi
 *    tuyến — lệch ngang còn nhỏ — sẽ bị xoá ngay hai nhịp sau.
 *  - Trong vòng xuyến tín hiệu hướng bị tắt: tuyến uốn liên tục, chỉ cần điểm dóng trễ
 *    một nhịp là tiếp tuyến đã sai hàng chục độ.
 *  - Bản tin có sai số hơn [MAX_ACCURACY_METERS] thì không đếm vào cũng không đếm ra.
 *    Sai số của nguồn `fused` gần như hằng (p50 12,6 m, p90 18 m) và không tương quan
 *    với lệch ngang thật (r = 0,02), nên nó chỉ đáng làm phủ quyết chứ không làm trọng
 *    số.
 *
 * ## Quyết định dựng lại tuyến
 *
 * Vẫn chạy trên sự kiện SDK (nó bắn dày nên không thiếu nhịp), nhưng chỉ khi đã ở
 * trạng thái lệch. Mốc đo quãng đã đi neo **tại nhịp vào trạng thái lệch**, không neo
 * ở sự kiện SDK đầu tiên như bản trước: sự kiện đó thường là rác bắn lúc xe còn trên
 * tuyến, mốc đặt ở đó rồi không bao giờ xoá, nên chắn quãng đường thành vô hiệu và
 * 25/197 lần dựng lại tuyến đo được là lúc xe cách tuyến 1–13 m. Ba chắn còn lại:
 *
 *  1. Phải đi thêm [REROUTE_DISPLACEMENT_METERS] từ mốc. 25 m chọn theo mô phỏng:
 *     không thêm lần dựng lại nào do nhiễu GPS (dải nhiễu p99 = 17–23 m), trong khi
 *     50 m thì trung vị 84 m rời tuyến mới dựng lại.
 *  2. Hướng xe phải lệch ít nhất [BEARING_THRESHOLD_DEGREES] so với hướng tuyến. Đi
 *     đúng đường mà GPS nhảy sang làn bên cạnh thì hướng vẫn trùng nhau.
 *  3. Xe chậm hơn [MIN_SPEED_METERS_PER_SECOND] thì **không quyết định gì**: dưới đó
 *     hướng không tin được, mà không có hướng thì không phân biệt được "GPS nhảy" với
 *     "đi lạc". Đo được trên đường đôi: đứng đèn đỏ, GPS nhảy sang làn ngược chiều,
 *     dựng lại tuyến từ đúng làn đó nên tuyến mới mở đầu bằng quay đầu.
 *
 * Ngưỡng tốc độ là con số chung, không theo phương tiện; hiện chỉ ô tô và xe máy là
 * mục tiêu.
 *
 * Thuần số học, không chạm SDK lẫn `android.location`, giống [WrongWayDetector].
 *
 * @param rerouteDisplacementMeters quãng phải đi từ mốc vào trạng thái lệch mới dựng lại
 *   tuyến. Mặc định [REROUTE_DISPLACEMENT_METERS]; app đặt option `distanceToOffRoute`
 *   thì dùng con số đó.
 */
class OffRouteGate(
    private val rerouteDisplacementMeters: Double = REROUTE_DISPLACEMENT_METERS,
) {

    /**
     * Toạ độ thô tại nhịp vào trạng thái lệch; null khi chưa lệch. Là gốc đo quãng đã
     * đi cho [onOffRoute]; xoá cùng lúc với [isOffRoute] hoặc ngay sau khi dựng lại
     * tuyến để lần lệch kế tiếp đo lại từ đầu.
     */
    private var offRouteAnchor: GeoPoint? = null

    private var consecutiveBearingCount = 0
    private var consecutiveLateralCount = 0
    private var consecutiveOnRouteCount = 0

    /** Đang trong một đợt lệch tuyến hay không. Chỉ [onProgress] đổi được giá trị này. */
    var isOffRoute: Boolean = false
        private set

    fun reset() {
        offRouteAnchor = null
        consecutiveBearingCount = 0
        consecutiveLateralCount = 0
        consecutiveOnRouteCount = 0
        isOffRoute = false
    }

    /**
     * Nạp mỗi bản tin định vị trong lúc chạy. Vào trạng thái lệch khi hướng lệch (hoặc,
     * dự phòng, lệch ngang) đủ [ENTER_CONSECUTIVE_COUNT] nhịp liên tiếp; ra khi xe gần
     * tuyến **và** không còn lệch hướng đủ [REQUIRED_ON_ROUTE_COUNT] nhịp.
     *
     * @param latitude toạ độ **thô** của bản tin — thành mốc nếu nhịp này vào trạng thái lệch
     * @param longitude toạ độ thô
     * @param distanceFromRouteMeters khoảng cách từ toạ độ thô tới toạ độ đã dóng — lệch ngang
     * @param userBearingDegrees hướng xe đang đi; null khi bản tin không kèm hướng
     * @param routeBearingDegrees hướng của tuyến tại điểm đã dóng
     * @param speedMetersPerSecond tốc độ hiện tại; bản tin không có tốc độ thì đưa 0
     * @param accuracyMeters sai số ngang của bản tin; quá [MAX_ACCURACY_METERS] thì nhịp bị bỏ qua
     * @param isRoundabout chỉ dẫn đang thực hiện có phải vòng xuyến không
     * @return true đúng một lần, ở nhịp xác nhận xe đã quay lại tuyến. Việc **vào**
     *   trạng thái lệch không có giá trị trả về; đọc [isOffRoute] để biết.
     */
    fun onProgress(
        latitude: Double,
        longitude: Double,
        distanceFromRouteMeters: Double,
        userBearingDegrees: Float?,
        routeBearingDegrees: Float,
        speedMetersPerSecond: Float,
        accuracyMeters: Float,
        isRoundabout: Boolean,
    ): Boolean {
        if (accuracyMeters > MAX_ACCURACY_METERS) return false

        val bearingDiverges = !isRoundabout &&
            userBearingDegrees != null &&
            speedMetersPerSecond >= BEARING_MIN_SPEED_METERS_PER_SECOND &&
            shortestAngle(userBearingDegrees, routeBearingDegrees) >= BEARING_ENTER_DEGREES

        if (!isOffRoute) {
            consecutiveBearingCount = if (bearingDiverges) consecutiveBearingCount + 1 else 0
            consecutiveLateralCount =
                if (distanceFromRouteMeters > OFF_ROUTE_ENTER_METERS) consecutiveLateralCount + 1 else 0

            if (consecutiveBearingCount >= ENTER_CONSECUTIVE_COUNT ||
                consecutiveLateralCount >= ENTER_CONSECUTIVE_COUNT
            ) {
                isOffRoute = true
                offRouteAnchor = GeoPoint(latitude, longitude)
                consecutiveBearingCount = 0
                consecutiveLateralCount = 0
                consecutiveOnRouteCount = 0
            }
            return false
        }

        // Về tuyến là vừa **gần** vừa **cùng hướng**. Chỉ xét gần thôi thì không được:
        // vào trạng thái lệch bằng hướng thường xảy ra ngay lúc xe mới rẽ khỏi tuyến,
        // lệch ngang còn dưới 20 m, hai nhịp sau đã bị xoá trạng thái rồi ba nhịp nữa
        // lại vào — mốc đo quãng bị đặt lại mỗi lần như thế và dựng lại tuyến trễ theo.
        // Hai ngưỡng khoảng cách khác nhau theo chiều (35 m vào, 20 m ra) để một bản tin
        // nhiễu quanh đúng một con số không lật qua lật lại trạng thái.
        if (distanceFromRouteMeters >= BACK_ON_ROUTE_METERS || bearingDiverges) {
            consecutiveOnRouteCount = 0
            return false
        }

        consecutiveOnRouteCount++
        if (consecutiveOnRouteCount < REQUIRED_ON_ROUTE_COUNT) return false

        reset()
        return true
    }

    /**
     * SDK vừa báo lệch tuyến. **Không** đổi [isOffRoute] và không phải bằng chứng gì:
     * chưa ở trạng thái lệch thì bỏ qua thẳng.
     *
     * @param latitude toạ độ **thô** của bản tin gây ra sự kiện
     * @param longitude toạ độ thô
     * @param userBearingDegrees hướng xe đang đi; null khi bản tin không kèm hướng
     * @param routeBearingDegrees hướng của tuyến tại điểm đã dóng
     * @param speedMetersPerSecond tốc độ hiện tại; bản tin không có tốc độ thì đưa 0
     * @param accuracyMeters sai số ngang; quá [MAX_ACCURACY_METERS] thì bỏ qua như ở [onProgress]
     * @return true khi thật sự cần dựng lại tuyến
     */
    fun onOffRoute(
        latitude: Double,
        longitude: Double,
        userBearingDegrees: Float?,
        routeBearingDegrees: Float,
        speedMetersPerSecond: Float,
        accuracyMeters: Float,
    ): Boolean {
        val anchor = offRouteAnchor ?: return false
        if (accuracyMeters > MAX_ACCURACY_METERS) return false
        if (speedMetersPerSecond < MIN_SPEED_METERS_PER_SECOND) return false
        if (anchor.distanceMetersTo(GeoPoint(latitude, longitude)) <= rerouteDisplacementMeters) return false

        // Bản tin không có hướng thì không có gì để bác bỏ, cho qua chắn này. Tốc độ
        // đã chắn ở trên nên tới đây hướng — nếu có — là đáng tin.
        val bearingBlocks = userBearingDegrees != null &&
            shortestAngle(userBearingDegrees, routeBearingDegrees) < BEARING_THRESHOLD_DEGREES
        if (bearingBlocks) return false

        // Dời mốc tới đây chứ **không** xoá [isOffRoute]: nếu tuyến mới không về (request
        // hỏng, hoặc bị chốt "đang dựng tuyến" nuốt) thì lần phát kế tiếp phải đo lại
        // 25 m từ chỗ này, không phát dồn dập mỗi nhịp. Còn trạng thái lệch thì tuyến
        // mới sẽ tự kéo lệch ngang xuống, và [onProgress] xoá nó sau hai nhịp.
        offRouteAnchor = GeoPoint(latitude, longitude)
        return true
    }

    private fun shortestAngle(first: Float, second: Float): Float {
        val diff = abs(first - second) % 360
        return if (diff > 180) 360 - diff else diff
    }

    companion object {
        /**
         * Hướng xe lệch hướng tuyến từ mức này là một nhịp bằng chứng để vào trạng thái
         * lệch. Trên p99 = 45° của lái bình thường; trong khúc cua vẫn có 1/5 số nhịp
         * vượt, nên phải liên tiếp [ENTER_CONSECUTIVE_COUNT] nhịp.
         */
        const val BEARING_ENTER_DEGREES = 45.0

        /**
         * Dưới tốc độ này (~14 km/h) tín hiệu hướng không đếm: hai đợt giả duy nhất
         * trong log đều là quay đầu chậm 3,8–4,8 m/s mà GPS chưa kịp xoay.
         */
        const val BEARING_MIN_SPEED_METERS_PER_SECOND = 4f

        /**
         * Lệch ngang quá mức này là một nhịp bằng chứng dự phòng để vào trạng thái lệch.
         * Đặt ngay trên đỉnh 31 m của phiên chạy sạch nhất trong log, và dưới hẳn p90
         * 41 m của đoạn lạc thật.
         */
        const val OFF_ROUTE_ENTER_METERS = 35.0

        /**
         * Xuống dưới mức này — và hướng không còn lệch — thì bắt đầu đếm để về lại
         * tuyến. Thấp hơn hẳn ngưỡng vào để tạo vùng chết. Vẫn trên p90 nhiễu (11,6 m)
         * nên phục hồi không bị nhiễu chặn.
         */
        const val BACK_ON_ROUTE_METERS = 20.0

        /** Số bản tin liên tiếp có bằng chứng (hướng hoặc lệch ngang) để coi là đã lệch tuyến. */
        const val ENTER_CONSECUTIVE_COUNT = 3

        /** Số bản tin liên tiếp nằm trong ngưỡng để coi là đã về lại tuyến. */
        const val REQUIRED_ON_ROUTE_COUNT = 2

        /**
         * Bản tin có sai số ngang hơn mức này bị bỏ qua, cả khi xét vào/ra trạng thái
         * lệch lẫn khi quyết định dựng lại tuyến — quãng 25 m đo bằng bản tin nhiễu 40 m
         * thì không nói lên gì. Chỉ 4,8% số nhịp trong log vượt mức này.
         */
        const val MAX_ACCURACY_METERS = 30f

        /**
         * Phải đi xa mốc vào trạng thái lệch chừng này mới coi là đáng dựng lại tuyến.
         * Đây là **quãng đã đi** tính từ mốc, không phải lệch ngang.
         */
        const val REROUTE_DISPLACEMENT_METERS = 25.0

        /** Dưới mức lệch này thì coi như vẫn đang đi theo tuyến, không dựng lại. */
        const val BEARING_THRESHOLD_DEGREES = 30.0

        /**
         * Dưới ngưỡng này (~5,4 km/h) hướng do máy báo không đáng tin, nên [onOffRoute]
         * bỏ qua hẳn bản tin — xem mục 3 ở đầu lớp.
         */
        const val MIN_SPEED_METERS_PER_SECOND = 1.5f
    }
}

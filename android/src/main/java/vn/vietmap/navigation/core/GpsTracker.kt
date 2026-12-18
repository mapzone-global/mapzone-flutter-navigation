package vn.vietmap.navigation.core

import kotlin.math.abs

/**
 * Chọn toạ độ để **vẽ** chấm vị trí lúc đang dẫn đường.
 *
 * Bám tuyến là đúng khi xe thật sự đang ở trên tuyến. Lúc đi lạc thì không: toạ độ
 * dóng lên tuyến chỉ trượt dọc con đường mà xe đã rời khỏi, nên chấm vị trí đứng
 * yên hoặc bò ngược trong khi xe chạy thẳng — đúng hiện tượng "GPS bị đơ".
 *
 * Cách xử của bản cũ trong plugin (`GpsTracker.blendLocation`), bê nguyên sang đây:
 *
 *  - Còn bám tuyến thì dùng thẳng toạ độ đã dóng tuyến.
 *  - Lệch hẳn ra thì **bỏ tuyến, quay về GPS thô** đã làm mượt, và báo cho bên gọi
 *    biết để dóng tiếp vào mạng đường thật — xem [vn.vietmap.factory.managers.RoadSnapper].
 *
 * Phép chuyển giữa hai nhánh đi qua **hai ngưỡng khác nhau**, không phải một. Bản trước
 * lật nhánh ở đúng 10 m và lật ngay từ một bản tin: GPS nội đô lệch 10-20 m là chuyện
 * thường ngày, nên chấm vị trí bị hất ra khỏi tuyến rồi kéo về liên tục, và mỗi lần bị
 * hất ra là một lần [vn.vietmap.factory.managers.RoadSnapper] có cơ hội đính nhầm sang
 * nhánh song song bên kia dải phân cách. Nay phải lệch quá
 * [OFF_ROUTE_SNAP_START_DISTANCE_METERS] liên tiếp [SWITCH_CONSECUTIVE_COUNT] nhịp mới
 * rời tuyến, và phải về trong [ON_ROUTE_SNAP_RESUME_DISTANCE_METERS] cũng đủ bấy nhiêu
 * nhịp mới bám lại. Khoảng giữa hai ngưỡng là vùng chết, không nhịp nào lật được.
 *
 * Ngưỡng rời tuyến cũng đã nới cho khớp với [OffRouteGate]: trước đây app coi là **vẫn
 * bám tuyến** cho tới 50 m trong khi chấm vị trí đã bị hất ra từ 10 m — hai lớp nói hai
 * chuyện khác nhau về cùng một bản tin.
 *
 * Hai chỗ lệch có chủ ý so với bản cũ trong plugin, đều đã kiểm lại trên chính mã nguồn đó:
 *
 *  1. **Hướng không đi qua Kalman.** Bản cũ trong plugin đẩy `bearing` qua cùng một bộ lọc vô
 *     hướng với vĩ/kinh độ, nên đi từ 359° sang 1° là ước lượng nhảy về ~262° rồi bò
 *     ngược qua phía nam mất vài giây. Ở đây dùng đúng hàm nội suy góc mà chính bản
 *     Flutter đã viết sẵn cho camera (`smoothBearing`), có xử lý điểm nối 0°/360°.
 *  2. **Đặt lại bộ lọc mỗi khi quay về bám tuyến.** Bộ lọc chỉ chạy trong lúc lạc, nên
 *     nếu không xoá, đợt lạc sau sẽ khởi động từ trạng thái của đợt trước — có thể cách
 *     đó vài cây số — và bản tin đầu tiên bị kéo phần lớn quãng đường về chỗ cũ. Bản
 *     Flutter không gặp vì bên đó lạc là dựng lại tuyến ngay, kéo theo `resetForReroute`;
 *     còn [OffRouteGate] ở đây cho phép lạc rồi tự về tuyến mà không dựng lại lần nào.
 */
class GpsTracker(
    private val now: () -> Long = System::currentTimeMillis,
) {

    private val kalmanLat = GpsKalmanFilter()
    private val kalmanLng = GpsKalmanFilter()

    private var bearingDivergenceCount = 0

    /** Toạ độ của bản tin trước, để đo xem xe có nhúc nhích không. */
    private var lastPoint: GeoPoint? = null

    private var stuckCount = 0
    private var engineResetCount = 0

    /** Hướng đã làm mượt gần nhất; NaN nghĩa là chưa có. */
    private var lastSmoothedBearing: Float = Float.NaN

    /** Hướng xe đang lệch hẳn khỏi hướng tuyến — dấu hiệu đang đi trên đường khác. */
    var isBearingDiverging: Boolean = false
        private set

    /** Nhánh đang chọn để vẽ. Bắt đầu phiên là bám tuyến. */
    private var isSnappedToRoute = true

    /** Số nhịp liên tiếp đòi lật sang nhánh còn lại; đứt một nhịp là xoá. */
    private var switchVoteCount = 0

    /** Toạ độ đã trả ra lần trước và mốc thời gian của nó, để đo bước nhảy. */
    private var lastDisplayPoint: GeoPoint? = null
    private var lastDisplayTimeMillis = 0L

    /** Số bản tin liên tiếp bị cổng liên tục chặn. */
    private var rejectedJumpCount = 0

    fun reset() {
        bearingDivergenceCount = 0
        isBearingDiverging = false
        lastSmoothedBearing = Float.NaN
        lastPoint = null
        stuckCount = 0
        engineResetCount = 0
        isSnappedToRoute = true
        switchVoteCount = 0
        lastDisplayPoint = null
        lastDisplayTimeMillis = 0L
        rejectedJumpCount = 0
        resetSmoothing()
    }

    // ------------------------------------------------- nguồn định vị bị treo

    /** Đã đủ số nhịp nghi ngờ để coi là nguồn định vị treo thật. */
    val isStuckBeyondLimit: Boolean get() = stuckCount >= MAX_STUCK_COUNT

    /** Còn lượt dựng lại nguồn định vị hay không. */
    val canAttemptRecovery: Boolean get() = engineResetCount < MAX_ENGINE_RESETS

    fun onRecoveryPerformed() {
        engineResetCount++
        stuckCount = 0
        lastPoint = null
    }

    fun clearStuckCount() {
        stuckCount = 0
    }

    /**
     * Phân biệt **nguồn định vị treo** với **xe đang đứng yên**. Hai thứ trông giống
     * hệt nhau nếu chỉ nhìn toạ độ: cả hai đều cho ra một chỗ không đổi.
     *
     * Điểm phân biệt là [LocationFix.fixTimeMillis]. Xe dừng đèn đỏ thì mốc thời gian
     * vẫn nhích theo từng bản tin — nguồn định vị vẫn đang bắt tín hiệu, chỉ là kết quả
     * không đổi. Nguồn treo thì phát lại đúng bản tin cũ, mốc thời gian đứng im theo.
     * Sai số tăng vọt cũng là dấu hiệu: mất vệ tinh rồi mà vẫn trả toạ độ.
     *
     * Không dùng [LocationFix.speedMetersPerSecond] để phân biệt như phản xạ thường
     * thấy: GPS đứng yên vẫn trôi và vẫn báo tốc độ khác 0, nên tin vào nó là báo nhầm
     * suốt mỗi lần dừng xe. Bản cũ trong plugin đã ghi rõ điều này trong `detectGpsStuck`.
     *
     * @return true khi nhịp này đáng ngờ; hỏi thêm [isStuckBeyondLimit] để biết đã đủ
     *   nhiều nhịp liên tiếp mà ra tay hay chưa.
     */
    fun detectGpsStuck(fix: LocationFix): Boolean {
        val previous = lastPoint
        lastPoint = fix.point
        if (previous == null) return false

        val positionUnchanged =
            previous.distanceMetersTo(fix.point) < STUCK_DISTANCE_METERS
        val timeFrozen = now() - fix.fixTimeMillis > STUCK_TIME_FROZEN_MS
        val suspect = timeFrozen || fix.accuracyMeters > STUCK_ACCURACY_METERS

        if (positionUnchanged && suspect) stuckCount++ else if (!positionUnchanged) stuckCount = 0

        return positionUnchanged && suspect && stuckCount > 0
    }

    /**
     * Hướng xe có đang lệch hẳn khỏi hướng tuyến không. Phải lệch quá
     * [BEARING_DIVERGENCE_THRESHOLD_DEGREES] liên tiếp
     * [BEARING_DIVERGENCE_CONSECUTIVE_COUNT] lần mới tính, để một bản tin nhiễu không
     * hất chấm vị trí ra khỏi tuyến.
     *
     * Sai số kém quá thì bỏ qua hẳn: lúc đó hướng cũng không đáng tin, mà kết luận
     * "đang đi đường khác" dựa trên dữ liệu rác là cách nhanh nhất để chấm vị trí nhảy
     * lung tung.
     */
    fun detectBearingDivergence(
        userBearingDegrees: Float?,
        routeBearingDegrees: Float,
        accuracyMeters: Float,
    ): Boolean {
        if (userBearingDegrees == null || accuracyMeters > MAX_ACCURACY_METERS) {
            bearingDivergenceCount = 0
            isBearingDiverging = false
            return false
        }

        val diff = abs(userBearingDegrees - routeBearingDegrees) % 360
        val shortestAngle = if (diff > 180) 360 - diff else diff

        if (shortestAngle <= BEARING_DIVERGENCE_THRESHOLD_DEGREES) {
            bearingDivergenceCount = 0
            isBearingDiverging = false
            return false
        }

        bearingDivergenceCount++
        isBearingDiverging = bearingDivergenceCount >= BEARING_DIVERGENCE_CONSECUTIVE_COUNT
        return isBearingDiverging
    }

    /**
     * Chọn toạ độ hiển thị giữa [raw] và [snapped].
     *
     * [distanceFromRouteMeters] là khoảng cách từ toạ độ thô tới toạ độ đã dóng tuyến.
     * Gọi [detectBearingDivergence] trước để cờ lệch hướng còn tươi.
     */
    fun blend(
        raw: LocationFix,
        snapped: LocationFix,
        distanceFromRouteMeters: Double,
    ): Display {
        updateSnapBranch(distanceFromRouteMeters)

        if (isSnappedToRoute) {
            resetSmoothing()
            return remember(Display(fix = snapped, isRawFallback = false))
        }
        return remember(guardJump(Display(fix = smooth(raw), isRawFallback = true)))
    }

    /**
     * Bỏ phiếu cho nhánh còn lại, và chỉ lật khi đủ [SWITCH_CONSECUTIVE_COUNT] phiếu
     * liên tiếp. Điều kiện lật khác nhau theo chiều — đó là chỗ tạo ra vùng chết.
     */
    private fun updateSnapBranch(distanceFromRouteMeters: Double) {
        val wantsSwitch = if (isSnappedToRoute) {
            isBearingDiverging ||
                distanceFromRouteMeters > OFF_ROUTE_SNAP_START_DISTANCE_METERS
        } else {
            !isBearingDiverging &&
                distanceFromRouteMeters <= ON_ROUTE_SNAP_RESUME_DISTANCE_METERS
        }

        if (!wantsSwitch) {
            switchVoteCount = 0
            return
        }

        switchVoteCount++
        if (switchVoteCount < SWITCH_CONSECUTIVE_COUNT) return

        isSnappedToRoute = !isSnappedToRoute
        switchVoteCount = 0
        // Bộ lọc chỉ chạy ở nhánh GPS thô. Vào nhánh đó với trạng thái của đợt trước —
        // có thể cách đây vài cây số — là bản tin đầu tiên bị kéo về chỗ cũ.
        resetSmoothing()
        lastDisplayPoint = null
        rejectedJumpCount = 0
    }

    /**
     * Chặn bước nhảy vô lý ở nhánh GPS thô.
     *
     * Một bản tin nhảy vài chục mét sang con đường bên cạnh là đủ để
     * [vn.vietmap.factory.managers.RoadSnapper] đính chấm vị trí vào đúng con đường đó, và
     * chấm ở lại đấy cho tới khi GPS tự về. Chặn ngay tại đây rẻ hơn nhiều so với gỡ
     * sau khi đã đính.
     *
     * Chỉ chặn được [MAX_REJECTED_JUMPS] nhịp liên tiếp: xe có thể nhảy thật — ra khỏi
     * hầm, khỏi gầm cầu — và giữ chấm đứng yên mãi thì đúng là lỗi "GPS đơ" mà cả lớp
     * này sinh ra để tránh.
     */
    private fun guardJump(display: Display): Display {
        val previous = lastDisplayPoint
        if (previous == null || rejectedJumpCount >= MAX_REJECTED_JUMPS) return display

        val elapsedSeconds = (display.fix.fixTimeMillis - lastDisplayTimeMillis)
            .coerceAtLeast(0L) / 1000.0
        val plausibleMeters = display.fix.speedMetersPerSecond * elapsedSeconds *
            JUMP_SPEED_TOLERANCE + JUMP_BASE_TOLERANCE_METERS

        if (previous.distanceMetersTo(display.fix.point) <= plausibleMeters) {
            rejectedJumpCount = 0
            return display
        }

        rejectedJumpCount++
        return display.copy(fix = display.fix.copy(point = previous))
    }

    /** Ghi lại toạ độ vừa trả ra, để nhịp sau còn đo bước nhảy. */
    private fun remember(display: Display): Display {
        lastDisplayPoint = display.fix.point
        lastDisplayTimeMillis = display.fix.fixTimeMillis
        return display
    }

    /**
     * Nội suy góc theo đường ngắn nhất, có xử lý điểm nối 0°/360°: 350° → 10° đi qua 0°
     * chứ không vòng ngược qua 180°. [alpha] nhỏ thì mượt hơn nhưng trễ hơn.
     */
    private fun smoothBearing(target: Float, alpha: Float = BEARING_SMOOTHING_ALPHA): Float {
        if (lastSmoothedBearing.isNaN()) {
            lastSmoothedBearing = target
            return target
        }
        var diff = target - lastSmoothedBearing
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        lastSmoothedBearing = ((lastSmoothedBearing + alpha * diff) % 360f + 360f) % 360f
        return lastSmoothedBearing
    }

    /** Toạ độ và hướng được làm mượt; tốc độ, sai số và mốc thời gian giữ nguyên bản gốc. */
    private fun smooth(raw: LocationFix): LocationFix = raw.copy(
        point = raw.point.copy(
            lat = kalmanLat.update(raw.point.lat),
            lng = kalmanLng.update(raw.point.lng),
        ),
        bearingDegrees = raw.bearingDegrees?.let { smoothBearing(it) },
    )

    private fun resetSmoothing() {
        kalmanLat.reset()
        kalmanLng.reset()
        lastSmoothedBearing = Float.NaN
    }

    /**
     * Toạ độ để vẽ. [isRawFallback] true nghĩa là đây là GPS thô đã làm mượt chứ không
     * phải toạ độ bám tuyến — bên gọi nên dóng tiếp vào mạng đường thật.
     */
    data class Display(
        val fix: LocationFix,
        val isRawFallback: Boolean,
    )

    companion object {
        /** Lệch quá chừng này thì thôi bám tuyến, quay về GPS thô. */
        const val OFF_ROUTE_SNAP_START_DISTANCE_METERS = 30.0

        /**
         * Về trong chừng này thì bám tuyến lại. Thấp hơn hẳn ngưỡng rời tuyến để tạo
         * vùng chết — bằng nhau là lật qua lật lại quanh đúng con số đó.
         */
        const val ON_ROUTE_SNAP_RESUME_DISTANCE_METERS = 15.0

        /** Số nhịp liên tiếp phải đồng ý trước khi đổi nhánh, theo cả hai chiều. */
        const val SWITCH_CONSECUTIVE_COUNT = 3

        /** Hệ số nới cho quãng đường tối đa xe có thể đi giữa hai bản tin. */
        const val JUMP_SPEED_TOLERANCE = 2.0

        /** Phần cộng cứng vào quãng cho phép, gánh sai số của chính bản tin. */
        const val JUMP_BASE_TOLERANCE_METERS = 15.0

        /** Chặn quá bấy nhiêu nhịp liên tiếp thì thôi, coi như xe nhảy thật. */
        const val MAX_REJECTED_JUMPS = 2

        const val BEARING_DIVERGENCE_THRESHOLD_DEGREES = 60.0
        const val BEARING_DIVERGENCE_CONSECUTIVE_COUNT = 4

        /** Sai số tệ hơn mức này thì không kết luận gì về hướng. */
        const val MAX_ACCURACY_METERS = 15f

        /** Nhúc nhích dưới chừng này thì coi như toạ độ không đổi. */
        const val STUCK_DISTANCE_METERS = 1.0

        /** Mốc thời gian của bản tin cũ hơn chừng này nghĩa là nguồn đang phát lại đồ cũ. */
        const val STUCK_TIME_FROZEN_MS = 2_000L

        /** Sai số vọt quá mức này là dấu hiệu mất tín hiệu mà vẫn trả toạ độ. */
        const val STUCK_ACCURACY_METERS = 50f

        /** Bấy nhiêu nhịp đáng ngờ liên tiếp thì mới dựng lại nguồn định vị. */
        const val MAX_STUCK_COUNT = 4

        /** Số lần được phép dựng lại nguồn trong một chuyến, chống lặp vô hạn trong hầm. */
        const val MAX_ENGINE_RESETS = 3

        private const val BEARING_SMOOTHING_ALPHA = 0.15f
    }
}

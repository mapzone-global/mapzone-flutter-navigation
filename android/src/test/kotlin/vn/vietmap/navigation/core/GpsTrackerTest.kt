package vn.vietmap.navigation.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chọn toạ độ hiển thị lúc dẫn đường — phần chống "GPS bị đơ" khi đi lạc. */
class GpsTrackerTest {

    private var clock = 100_000L
    private val tracker = GpsTracker { clock }

    private fun fix(lat: Double, lng: Double = BASE_LNG, bearing: Float? = 0f) = LocationFix(
        point = GeoPoint(lat, lng),
        speedMetersPerSecond = 10f,
        bearingDegrees = bearing,
        accuracyMeters = 5f,
        fixTimeMillis = 1L,
    )

    /**
     * Đẩy đủ [GpsTracker.SWITCH_CONSECUTIVE_COUNT] nhịp cùng một khoảng lệch, trả về
     * kết quả của nhịp cuối — nhịp mà nhánh đã lật.
     */
    private fun blendRepeated(
        distanceFromRouteMeters: Double,
        raw: LocationFix = fix(BASE_LAT),
        snapped: LocationFix = fix(BASE_LAT + 0.001),
    ): GpsTracker.Display {
        var last = tracker.blend(raw, snapped, distanceFromRouteMeters)
        repeat(GpsTracker.SWITCH_CONSECUTIVE_COUNT - 1) {
            last = tracker.blend(raw, snapped, distanceFromRouteMeters)
        }
        return last
    }

    private fun diverge(times: Int, accuracy: Float = 5f) {
        repeat(times) {
            tracker.detectBearingDivergence(
                userBearingDegrees = 180f,
                routeBearingDegrees = 0f,
                accuracyMeters = accuracy,
            )
        }
    }

    @Test
    fun `con bam tuyen thi dung thang toa do da dong tuyen`() {
        val snapped = fix(BASE_LAT + 0.001)
        val result = tracker.blend(raw = fix(BASE_LAT), snapped = snapped, distanceFromRouteMeters = 5.0)

        assertFalse(result.isRawFallback)
        assertEquals(snapped, result.fix)
    }

    @Test
    fun `lech qua nguong du so nhip thi bo tuyen quay ve gps tho`() {
        val snapped = fix(BASE_LAT + 0.001)

        // Chưa đủ nhịp thì vẫn bám tuyến: một bản tin nhiễu không hất được chấm ra.
        repeat(GpsTracker.SWITCH_CONSECUTIVE_COUNT - 1) {
            assertFalse(
                tracker.blend(fix(BASE_LAT), snapped, distanceFromRouteMeters = 40.0)
                    .isRawFallback
            )
        }

        val result = tracker.blend(fix(BASE_LAT), snapped, distanceFromRouteMeters = 40.0)
        assertTrue(result.isRawFallback)
        assertNotEquals(snapped.point, result.fix.point)
    }

    @Test
    fun `mot nhip sach xoa het phieu doi nhanh`() {
        val snapped = fix(BASE_LAT + 0.001)
        repeat(GpsTracker.SWITCH_CONSECUTIVE_COUNT - 1) {
            tracker.blend(fix(BASE_LAT), snapped, distanceFromRouteMeters = 40.0)
        }
        tracker.blend(fix(BASE_LAT), snapped, distanceFromRouteMeters = 2.0)

        assertFalse(
            tracker.blend(fix(BASE_LAT), snapped, distanceFromRouteMeters = 40.0).isRawFallback
        )
    }

    @Test
    fun `vung chet giua hai nguong khong lat nhanh nao`() {
        blendRepeated(40.0)

        // Nằm giữa ngưỡng về (15 m) và ngưỡng rời (30 m): không đủ gần để bám lại.
        val result = blendRepeated(20.0)
        assertTrue(result.isRawFallback)

        // Vào hẳn trong ngưỡng về thì mới bám lại.
        assertFalse(blendRepeated(10.0).isRawFallback)
    }

    @Test
    fun `phai lech huong du bon lan lien tiep moi tinh la lech huong`() {
        diverge(3)
        assertFalse(tracker.isBearingDiverging)
        diverge(1)
        assertTrue(tracker.isBearingDiverging)
    }

    @Test
    fun `lech huong keo toa do ve gps tho du van sat tuyen`() {
        diverge(4)
        assertTrue(blendRepeated(2.0).isRawFallback)
    }

    @Test
    fun `sai so kem thi khong ket luan gi ve huong`() {
        diverge(4)
        assertTrue(tracker.isBearingDiverging)
        diverge(1, accuracy = 40f)
        assertFalse(tracker.isBearingDiverging)
    }

    @Test
    fun `khong co huong trong ban tin thi khong ket luan gi`() {
        repeat(4) {
            tracker.detectBearingDivergence(
                userBearingDegrees = null,
                routeBearingDegrees = 0f,
                accuracyMeters = 5f,
            )
        }
        assertFalse(tracker.isBearingDiverging)
    }

    @Test
    fun `lam muot huong di qua duong ngan nhat khi cat qua huong bac`() {
        val snapped = fix(BASE_LAT + 0.001)
        blendRepeated(40.0, raw = fix(BASE_LAT, bearing = 359f), snapped = snapped)
        val result = tracker.blend(fix(BASE_LAT, bearing = 1f), snapped, distanceFromRouteMeters = 40.0)

        // Đi qua 0° thì hướng phải nằm quanh đó, không được vòng ngược qua phía nam.
        val bearing = result.fix.bearingDegrees!!
        assertTrue("hướng làm mượt = $bearing", bearing > 355f || bearing < 5f)
    }

    @Test
    fun `ve lai tuyen thi xoa bo loc, dot lac sau khong bi keo ve cho cu`() {
        val snapped = fix(BASE_LAT + 0.001)
        // Đợt lạc thứ nhất, ở rất xa.
        blendRepeated(40.0, raw = fix(FAR_LAT), snapped = snapped)
        // Về lại tuyến.
        blendRepeated(2.0, snapped = snapped)
        // Đợt lạc thứ hai phải bắt đầu từ chính bản tin của nó.
        val result = blendRepeated(40.0, snapped = snapped)

        assertEquals(BASE_LAT, result.fix.point.lat, 1e-9)
    }

    // ------------------------------------------------------------- cổng liên tục

    /** Bản tin ở nhánh GPS thô, mốc thời gian nhích đúng một giây mỗi nhịp. */
    private fun timedFix(lat: Double, atMillis: Long) = LocationFix(
        point = GeoPoint(lat, BASE_LNG),
        speedMetersPerSecond = 10f,
        bearingDegrees = 0f,
        accuracyMeters = 5f,
        fixTimeMillis = atMillis,
    )

    @Test
    fun `buoc nhay vo ly bi giu lai o toa do cu`() {
        val snapped = fix(BASE_LAT + 0.001)
        blendRepeated(40.0, raw = timedFix(BASE_LAT, 1_000L), snapped = snapped)

        // Nhảy thẳng 15 km trong một giây — bất khả thi ở tốc độ 10 m/s.
        val jumped = tracker.blend(timedFix(FAR_LAT, 2_000L), snapped, 40.0)
        assertEquals(BASE_LAT, jumped.fix.point.lat, 1e-9)
    }

    @Test
    fun `nhay lien tiep qua nhieu nhip thi chap nhan, khong giu cham dung yen mai`() {
        val snapped = fix(BASE_LAT + 0.001)
        blendRepeated(40.0, raw = timedFix(BASE_LAT, 1_000L), snapped = snapped)

        repeat(GpsTracker.MAX_REJECTED_JUMPS) {
            tracker.blend(timedFix(FAR_LAT, 2_000L + it * 1_000L), snapped, 40.0)
        }
        val accepted = tracker.blend(timedFix(FAR_LAT, 9_000L), snapped, 40.0)

        assertNotEquals(BASE_LAT, accepted.fix.point.lat)
    }

    // ------------------------------------------------- nguồn định vị bị treo

    /** Bản tin đứng yên nhưng mốc thời gian vẫn nhích — xe dừng đèn đỏ, nguồn vẫn sống. */
    private fun stationaryFix() = LocationFix(
        point = GeoPoint(BASE_LAT, BASE_LNG),
        speedMetersPerSecond = 0f,
        bearingDegrees = null,
        accuracyMeters = 5f,
        fixTimeMillis = clock,
    )

    /** Bản tin đứng yên và mốc thời gian đứng theo — nguồn đang phát lại đồ cũ. */
    private fun frozenFix() = LocationFix(
        point = GeoPoint(BASE_LAT, BASE_LNG),
        speedMetersPerSecond = 0f,
        bearingDegrees = null,
        accuracyMeters = 5f,
        fixTimeMillis = clock - 10_000L,
    )

    @Test
    fun `dung den do khong bi coi la nguon dinh vi treo`() {
        repeat(10) { assertFalse(tracker.detectGpsStuck(stationaryFix())) }
        assertFalse(tracker.isStuckBeyondLimit)
    }

    @Test
    fun `moc thoi gian dung im thi coi la nguon treo sau bon nhip`() {
        tracker.detectGpsStuck(frozenFix()) // nhịp đầu chỉ ghi mốc
        repeat(3) { assertTrue(tracker.detectGpsStuck(frozenFix())) }
        assertFalse(tracker.isStuckBeyondLimit)
        assertTrue(tracker.detectGpsStuck(frozenFix()))
        assertTrue(tracker.isStuckBeyondLimit)
    }

    @Test
    fun `sai so vot cao khi dung yen cung tinh la treo`() {
        val bad = stationaryFix().copy(accuracyMeters = 80f)
        tracker.detectGpsStuck(bad)
        repeat(4) { tracker.detectGpsStuck(bad) }
        assertTrue(tracker.isStuckBeyondLimit)
    }

    @Test
    fun `xe nhuc nhich lai thi xoa bo dem treo`() {
        tracker.detectGpsStuck(frozenFix())
        repeat(4) { tracker.detectGpsStuck(frozenFix()) }
        assertTrue(tracker.isStuckBeyondLimit)

        tracker.detectGpsStuck(frozenFix().copy(point = GeoPoint(BASE_LAT + 0.001, BASE_LNG)))
        assertFalse(tracker.isStuckBeyondLimit)
    }

    @Test
    fun `chi duoc dung lai nguon ba lan moi chuyen`() {
        repeat(3) {
            assertTrue(tracker.canAttemptRecovery)
            tracker.onRecoveryPerformed()
        }
        assertFalse(tracker.canAttemptRecovery)
    }

    private companion object {
        const val BASE_LAT = 10.762622
        const val BASE_LNG = 106.660172
        const val FAR_LAT = 10.9
    }
}

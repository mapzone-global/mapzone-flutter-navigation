package vn.vietmap.navigation.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cổng lệch tuyến — hai việc tách bạch: trạng thái lệch do hướng (chính) hoặc lệch
 * ngang (dự phòng) quyết định, còn quyết định dựng lại tuyến do quãng đã đi từ mốc vào
 * trạng thái lệch quyết định.
 */
class OffRouteGateTest {

    private val gate = OffRouteGate()

    /** ~111 320 m cho mỗi độ vĩ tuyến, đủ chính xác để đặt mốc trong bài kiểm. */
    private fun latAfter(meters: Double): Double = BASE_LAT + meters / 111_320.0

    /** Một nhịp tiến trình. Mặc định: xe bám tuyến, cùng hướng, chạy 10 m/s, sai số tốt. */
    private fun progress(
        metersFromStart: Double = 0.0,
        distanceFromRoute: Double = 5.0,
        userBearing: Float? = 0f,
        routeBearing: Float = 0f,
        speed: Float = 10f,
        accuracy: Float = 10f,
        isRoundabout: Boolean = false,
    ): Boolean = gate.onProgress(
        latitude = latAfter(metersFromStart),
        longitude = BASE_LNG,
        distanceFromRouteMeters = distanceFromRoute,
        userBearingDegrees = userBearing,
        routeBearingDegrees = routeBearing,
        speedMetersPerSecond = speed,
        accuracyMeters = accuracy,
        isRoundabout = isRoundabout,
    )

    /** Một sự kiện lệch tuyến của SDK. Mặc định: hướng lệch 90°, chạy 10 m/s. */
    private fun offRoute(
        metersFromStart: Double = 0.0,
        userBearing: Float? = 90f,
        routeBearing: Float = 0f,
        speed: Float = 10f,
        accuracy: Float = 10f,
    ): Boolean = gate.onOffRoute(
        latitude = latAfter(metersFromStart),
        longitude = BASE_LNG,
        userBearingDegrees = userBearing,
        routeBearingDegrees = routeBearing,
        speedMetersPerSecond = speed,
        accuracyMeters = accuracy,
    )

    /** Vào trạng thái lệch bằng hướng, mốc đặt tại [metersFromStart]. */
    private fun enterByBearing(metersFromStart: Double = 0.0) {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) {
            progress(metersFromStart = metersFromStart, userBearing = 90f)
        }
    }

    // ------------------------------------------------- vào trạng thái lệch: hướng

    @Test
    fun `huong lech du so nhip lien tiep thi vao trang thai lech`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT - 1) { progress(userBearing = 90f) }
        assertFalse(gate.isOffRoute)
        progress(userBearing = 90f)
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `huong lech duoi nguong khong dem`() {
        repeat(5) { progress(userBearing = 40f) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `mot nhip trung huong xoa het bo dem huong`() {
        progress(userBearing = 90f)
        progress(userBearing = 90f)
        progress(userBearing = 0f)
        progress(userBearing = 90f)
        progress(userBearing = 90f)
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `chay cham thi huong khong duoc tinh`() {
        repeat(5) { progress(userBearing = 90f, speed = OffRouteGate.BEARING_MIN_SPEED_METERS_PER_SECOND - 0.5f) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `ban tin khong co huong thi khong dem huong`() {
        repeat(5) { progress(userBearing = null) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `trong vong xuyen tat tin hieu huong`() {
        repeat(5) { progress(userBearing = 90f, isRoundabout = true) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `goc lech tinh theo cung ngan nhat`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(userBearing = 350f, routeBearing = 10f) }
        assertFalse(gate.isOffRoute)
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(userBearing = 350f, routeBearing = 60f) }
        assertTrue(gate.isOffRoute)
    }

    // ------------------------------------------------- vào trạng thái lệch: lệch ngang dự phòng

    @Test
    fun `lech ngang du so nhip lien tiep van vao trang thai lech du huong trung`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT - 1) { progress(distanceFromRoute = 40.0) }
        assertFalse(gate.isOffRoute)
        progress(distanceFromRoute = 40.0)
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `lech ngang dem ca khi khong co huong va trong vong xuyen`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) {
            progress(distanceFromRoute = 40.0, userBearing = null, isRoundabout = true)
        }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `mot nhip bam tuyen xoa het bo dem lech ngang`() {
        progress(distanceFromRoute = 40.0)
        progress(distanceFromRoute = 40.0)
        progress(distanceFromRoute = 10.0)
        progress(distanceFromRoute = 40.0)
        progress(distanceFromRoute = 40.0)
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `hai bo dem doc lap nhau`() {
        // Hai nhịp hướng lệch, rồi hai nhịp lệch ngang: không bộ đếm nào đủ ba.
        progress(userBearing = 90f)
        progress(userBearing = 90f)
        progress(distanceFromRoute = 40.0)
        progress(distanceFromRoute = 40.0)
        assertFalse(gate.isOffRoute)
    }

    // ------------------------------------------------- sai số

    @Test
    fun `sai so xau thi nhip bi bo qua khong dem vao`() {
        progress(userBearing = 90f)
        progress(userBearing = 90f)
        progress(userBearing = 90f, accuracy = OffRouteGate.MAX_ACCURACY_METERS + 1f)
        assertFalse(gate.isOffRoute)
        progress(userBearing = 90f)
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `sai so xau thi nhip bi bo qua khong dem ra`() {
        enterByBearing()
        progress(distanceFromRoute = 5.0)
        assertFalse(progress(distanceFromRoute = 5.0, accuracy = OffRouteGate.MAX_ACCURACY_METERS + 1f))
        assertTrue(gate.isOffRoute)
        assertTrue(progress(distanceFromRoute = 5.0))
    }

    // ------------------------------------------------- ra khỏi trạng thái lệch

    @Test
    fun `hai nhip bam lai tuyen thi tu xoa trang thai lech`() {
        enterByBearing()
        assertFalse(progress(distanceFromRoute = 10.0))
        assertTrue(progress(distanceFromRoute = 10.0))
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `vung chet giua hai nguong khong keo duoc ve tuyen`() {
        enterByBearing()
        repeat(5) { assertFalse(progress(distanceFromRoute = 25.0)) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `lech lai giua chung thi dat lai bo dem quay ve tuyen`() {
        enterByBearing()
        progress(distanceFromRoute = 10.0)
        progress(distanceFromRoute = 30.0)
        assertFalse(progress(distanceFromRoute = 10.0))
        assertTrue(progress(distanceFromRoute = 10.0))
    }

    @Test
    fun `dang lech thi huong trung lai khong tu xoa trang thai`() {
        enterByBearing()
        repeat(5) { progress(distanceFromRoute = 40.0, userBearing = 0f) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `gan tuyen ma huong con lech thi chua phai ve tuyen`() {
        // Vừa rẽ khỏi tuyến: lệch ngang còn nhỏ nhưng hướng đã lệch hẳn.
        enterByBearing()
        repeat(5) { assertFalse(progress(distanceFromRoute = 5.0, userBearing = 90f)) }
        assertTrue(gate.isOffRoute)
        // Quay lại đúng hướng thì hai nhịp là về tuyến.
        assertFalse(progress(distanceFromRoute = 5.0, userBearing = 0f))
        assertTrue(progress(distanceFromRoute = 5.0, userBearing = 0f))
    }

    @Test
    fun `gan tuyen ma huong lech luc chay cham hoac trong vong xuyen van tinh la ve tuyen`() {
        enterByBearing()
        progress(distanceFromRoute = 5.0, userBearing = 90f, speed = 2f)
        assertTrue(progress(distanceFromRoute = 5.0, userBearing = 90f, isRoundabout = true))
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `huong lech xen giua thi dat lai bo dem ve tuyen`() {
        enterByBearing()
        progress(distanceFromRoute = 5.0, userBearing = 0f)
        progress(distanceFromRoute = 5.0, userBearing = 90f)
        assertFalse(progress(distanceFromRoute = 5.0, userBearing = 0f))
        assertTrue(progress(distanceFromRoute = 5.0, userBearing = 0f))
    }

    // ------------------------------------------------- quyết định dựng lại tuyến

    @Test
    fun `chua lech thi su kien sdk khong dung lai tuyen du di xa`() {
        assertFalse(offRoute())
        assertFalse(offRoute(metersFromStart = 100.0))
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `quang dung lai tuyen theo option distanceToOffRoute`() {
        val custom = OffRouteGate(rerouteDisplacementMeters = 50.0)
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) {
            custom.onProgress(BASE_LAT, BASE_LNG, 5.0, 90f, 0f, 10f, 10f, false)
        }
        fun offRouteAt(meters: Double) =
            custom.onOffRoute(latAfter(meters), BASE_LNG, 90f, 0f, 10f, 10f)

        assertFalse(offRouteAt(45.0))
        assertTrue(offRouteAt(55.0))
    }

    @Test
    fun `phai roi xa moc vao trang thai lech du quang moi dung lai tuyen`() {
        enterByBearing()
        assertFalse(offRoute(metersFromStart = OffRouteGate.REROUTE_DISPLACEMENT_METERS - 5.0))
        assertTrue(offRoute(metersFromStart = OffRouteGate.REROUTE_DISPLACEMENT_METERS + 5.0))
    }

    @Test
    fun `moc neo tai nhip vao trang thai lech chu khong phai nhip dau tien`() {
        progress(metersFromStart = 0.0, userBearing = 90f)
        progress(metersFromStart = 10.0, userBearing = 90f)
        progress(metersFromStart = 20.0, userBearing = 90f)
        // Mốc ở 20 m; 40 m mới đi được 20 m từ mốc.
        assertFalse(offRoute(metersFromStart = 40.0))
        assertTrue(offRoute(metersFromStart = 50.0))
    }

    @Test
    fun `dung lai tuyen xong thi moc doi toi do, khong ban lien tuc`() {
        enterByBearing()
        assertTrue(offRoute(metersFromStart = 30.0))
        assertFalse(offRoute(metersFromStart = 40.0))
        assertTrue(offRoute(metersFromStart = 60.0))
    }

    @Test
    fun `dung lai tuyen khong tu tat trang thai lech`() {
        enterByBearing()
        assertTrue(offRoute(metersFromStart = 30.0))
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `huong xe con trung huong tuyen thi khong dung lai tuyen`() {
        enterByBearing()
        assertFalse(offRoute(metersFromStart = 30.0, userBearing = 10f))
        assertTrue(offRoute(metersFromStart = 30.0, userBearing = 40f))
    }

    @Test
    fun `khong co huong thi khong chan duoc`() {
        enterByBearing()
        assertTrue(offRoute(metersFromStart = 30.0, userBearing = null))
    }

    @Test
    fun `xe gan nhu dung yen thi khong dung lai tuyen du roi xa moc`() {
        enterByBearing()
        assertFalse(offRoute(metersFromStart = 30.0, speed = OffRouteGate.MIN_SPEED_METERS_PER_SECOND - 0.5f))
        assertTrue(offRoute(metersFromStart = 30.0))
    }

    @Test
    fun `sai so xau thi su kien sdk khong dung lai tuyen`() {
        enterByBearing()
        assertFalse(offRoute(metersFromStart = 30.0, accuracy = OffRouteGate.MAX_ACCURACY_METERS + 1f))
        assertTrue(offRoute(metersFromStart = 30.0))
    }

    @Test
    fun `ve lai tuyen thi moc bi xoa`() {
        enterByBearing()
        progress(distanceFromRoute = 5.0)
        progress(distanceFromRoute = 5.0)
        assertFalse(offRoute(metersFromStart = 100.0))
    }

    @Test
    fun `reset xoa sach moi thu`() {
        enterByBearing()
        gate.reset()
        assertFalse(gate.isOffRoute)
        assertFalse(offRoute(metersFromStart = 100.0))
    }

    // ------------------------------------------------- gioi han chinh xac

    @Test
    fun `toc do chinh xac 4 m_s thi tinh duoc huong`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(userBearing = 90f, speed = OffRouteGate.BEARING_MIN_SPEED_METERS_PER_SECOND) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `toc do duoi 4 m_s thi khong tinh huong`() {
        repeat(5) { progress(userBearing = 90f, speed = OffRouteGate.BEARING_MIN_SPEED_METERS_PER_SECOND - 0.1f) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `huong lech chinh xac 45 do thi dem duoc`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(userBearing = 45f, routeBearing = 0f) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `huong lech duoi 45 do thi khong dem`() {
        repeat(5) { progress(userBearing = 44.9f, routeBearing = 0f) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `lech ngang chinh xac 35 m thi khong dem vao`() {
        repeat(5) { progress(distanceFromRoute = OffRouteGate.OFF_ROUTE_ENTER_METERS) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `lech ngang tren 35 m thi dem vao`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(distanceFromRoute = OffRouteGate.OFF_ROUTE_ENTER_METERS + 0.1) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `khoang cach chinh xac 20 m thi khong the ve tuyen`() {
        enterByBearing()
        repeat(5) { progress(distanceFromRoute = OffRouteGate.BACK_ON_ROUTE_METERS) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `khoang cach duoi 20 m va huong trung thi ve tuyen`() {
        enterByBearing()
        progress(distanceFromRoute = OffRouteGate.BACK_ON_ROUTE_METERS - 0.1)
        assertTrue(progress(distanceFromRoute = OffRouteGate.BACK_ON_ROUTE_METERS - 0.1))
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `sai so chinh xac 30 m thi tinh duoc`() {
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(userBearing = 90f, accuracy = OffRouteGate.MAX_ACCURACY_METERS) }
        assertTrue(gate.isOffRoute)
    }

    @Test
    fun `sai so tren 30 m thi khong tinh`() {
        repeat(5) { progress(userBearing = 90f, accuracy = OffRouteGate.MAX_ACCURACY_METERS + 0.1f) }
        assertFalse(gate.isOffRoute)
    }

    @Test
    fun `khong sai so chinh xac 25 m thi khong dung lai tuyen`() {
        enterByBearing()
        assertFalse(offRoute(metersFromStart = OffRouteGate.REROUTE_DISPLACEMENT_METERS))
        assertTrue(offRoute(metersFromStart = OffRouteGate.REROUTE_DISPLACEMENT_METERS + 0.1))
    }

    @Test
    fun `huong lech chinh xac 30 do thi cho phep dung lai tuyen`() {
        enterByBearing()
        // Bearing diff = 30 is NOT blocked (< 30 is false), so it allows reroute
        assertTrue(offRoute(metersFromStart = 30.0, userBearing = OffRouteGate.BEARING_THRESHOLD_DEGREES.toFloat()))
        // Bearing diff < 30 is blocked
        assertFalse(offRoute(metersFromStart = 30.0, userBearing = (OffRouteGate.BEARING_THRESHOLD_DEGREES - 0.1).toFloat()))
    }

    @Test
    fun `toc do dung lai chinh xac 1_5 m_s thi cho phep dung lai tuyen`() {
        enterByBearing()
        // Speed >= 1.5 allows reroute
        assertTrue(offRoute(metersFromStart = 30.0, speed = OffRouteGate.MIN_SPEED_METERS_PER_SECOND))
        // Speed < 1.5 blocks
        assertFalse(offRoute(metersFromStart = 30.0, speed = OffRouteGate.MIN_SPEED_METERS_PER_SECOND - 0.1f))
    }

    @Test
    fun `huong nguoc 1 do vs 359 do tinh dung la 2 do`() {
        // Shortest angle from 1 to 359 is 2 degrees, not 358
        // So this should NOT trigger (2 < 45)
        repeat(5) { progress(userBearing = 1f, routeBearing = 359f) }
        assertFalse(gate.isOffRoute)
        // 1 to 310 is 51 degrees (309 -> 360-309=51), so should trigger
        repeat(OffRouteGate.ENTER_CONSECUTIVE_COUNT) { progress(userBearing = 1f, routeBearing = 310f) }
        assertTrue(gate.isOffRoute)
    }

    private companion object {
        const val BASE_LAT = 10.77
        const val BASE_LNG = 106.66
    }
}

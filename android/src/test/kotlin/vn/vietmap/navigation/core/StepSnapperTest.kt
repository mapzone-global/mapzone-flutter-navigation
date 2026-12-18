package vn.vietmap.navigation.core

import com.mapbox.geojson.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dóng lên bước hiện tại + bước kế: xe vừa qua cuối bước là bám sang bước kế ngay,
 * không đợi SDK tiến chỉ số.
 */
class StepSnapperTest {

    private val snapper = StepSnapper()

    /** ~111 320 m mỗi độ vĩ tuyến; kinh tuyến ở vĩ độ này ~109 300 m mỗi độ. */
    private fun north(meters: Double) = BASE_LAT + meters / 111_320.0
    private fun east(meters: Double) = BASE_LNG + meters / 109_300.0

    /** Bước hiện tại đi về đông 100 m, bước kế rẽ lên bắc 100 m từ đúng đỉnh cuối. */
    private val current = listOf(
        Point.fromLngLat(BASE_LNG, BASE_LAT),
        Point.fromLngLat(east(100.0), BASE_LAT),
    )
    private val upcoming = listOf(
        Point.fromLngLat(east(100.0), BASE_LAT),
        Point.fromLngLat(east(100.0), north(100.0)),
    )

    @Test
    fun `it hon hai dinh thi khong dong duoc`() {
        assertNull(snapper.snap(BASE_LAT, BASE_LNG, emptyList()))
        assertNull(snapper.snap(BASE_LAT, BASE_LNG, current.take(1)))
    }

    @Test
    fun `xe tren buoc hien tai thi dong len buoc do, huong theo doan`() {
        val snap = snapper.snap(north(5.0), east(50.0), current)
        assertNotNull(snap)
        assertEquals(5.0, snap!!.distanceMeters, 0.5)
        assertEquals(90f, snap.bearingDegrees, 1f)
        assertEquals(BASE_LAT, snap.latitude, 1e-6)
    }

    @Test
    fun `chi dong len buoc hien tai thi qua cuoi buoc la ket o dinh cuoi`() {
        // Xe đã rẽ lên bắc 40 m — chính là chỗ SDK để "lệch ngang" phồng lên.
        val snap = snapper.snap(north(40.0), east(100.0), current)
        assertNotNull(snap)
        assertEquals(40.0, snap!!.distanceMeters, 0.5)
    }

    @Test
    fun `ghep buoc ke vao thi qua cuoi buoc van bam tuyen`() {
        val joined = StepSnapper.join(current, upcoming)
        assertEquals(3, joined.size)
        val snap = snapper.snap(north(40.0), east(103.0), joined)
        assertNotNull(snap)
        assertEquals(3.0, snap!!.distanceMeters, 0.5)
        assertEquals(0f, snap.bearingDegrees, 1f)
    }

    @Test
    fun `bo lo nga re thi khoang cach la toi dinh re`() {
        // Tuyến rẽ bắc ở mét thứ 100, xe đi thẳng thêm 60 m về đông.
        val snap = snapper.snap(BASE_LAT, east(160.0), StepSnapper.join(current, upcoming))
        assertNotNull(snap)
        assertEquals(60.0, snap!!.distanceMeters, 1.0)
    }

    @Test
    fun `ghep giu nguyen khi khong trung dinh noi va tra chuoi kia khi mot ben rong`() {
        val gap = listOf(Point.fromLngLat(east(120.0), BASE_LAT), Point.fromLngLat(east(150.0), BASE_LAT))
        assertEquals(4, StepSnapper.join(current, gap).size)
        assertTrue(StepSnapper.join(emptyList(), upcoming) === upcoming)
        assertTrue(StepSnapper.join(current, emptyList()) === current)
    }

    @Test
    fun `chi so doan cho biet diem dong nam tren buoc nao`() {
        val joined = StepSnapper.join(current, upcoming)
        assertEquals(0, snapper.snap(north(5.0), east(50.0), joined)!!.segmentIndex)
        assertEquals(1, snapper.snap(north(40.0), east(103.0), joined)!!.segmentIndex)
    }

    @Test
    fun `doan suy bien thi lay huong cua doan gan nhat co do dai`() {
        // Đỉnh cuối lặp lại (bước arrive): điểm dóng rơi vào đoạn có độ dài 0.
        val points = current + current.last()
        val snap = snapper.snap(BASE_LAT, east(160.0), points)
        assertNotNull(snap)
        assertEquals(90f, snap!!.bearingDegrees, 1f)
        // Toàn bộ chuỗi chỉ là một điểm lặp thì không dóng được.
        assertNull(snapper.snap(BASE_LAT, BASE_LNG, listOf(current[0], current[0])))
    }

    @Test
    fun `ghep hai danh sach trong thi tra ve danh sach trong`() {
        val result = StepSnapper.join(emptyList(), emptyList())
        assertTrue(result.isEmpty())
    }

    @Test
    fun `huong dong 90 do va huong bac 0 do tien theo dung huong`() {
        val snap = snapper.snap(north(50.0), east(50.0), current)
        assertNotNull(snap)
        // Huong dong theo tan, la 90 do
        assertEquals(90f, snap!!.bearingDegrees, 1f)
    }

    @Test
    fun `huong bac 0 do sau re`() {
        val snap = snapper.snap(north(50.0), east(103.0), StepSnapper.join(current, upcoming))
        assertNotNull(snap)
        // Doan sau re trien len bac, bearing la 0
        assertEquals(0f, snap!!.bearingDegrees, 1f)
    }

    private companion object {
        const val BASE_LAT = 10.77
        const val BASE_LNG = 106.66
    }
}

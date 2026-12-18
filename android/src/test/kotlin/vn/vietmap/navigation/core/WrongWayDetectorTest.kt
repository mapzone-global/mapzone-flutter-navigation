package vn.vietmap.navigation.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quy tắc phát hiện đi ngược chiều của F9. */
class WrongWayDetectorTest {

    private var clock = 0L
    private val detector = WrongWayDetector { clock }

    private fun feed(angleDiff: Float, speed: Float = 10f, accuracy: Float = 5f): Boolean =
        detector.onLocation(
            userBearing = angleDiff,
            routeBearing = 0f,
            speedMetersPerSecond = speed,
            accuracyMeters = accuracy,
        )

    @Test
    fun `phai lech du ba lan lien tiep moi canh bao`() {
        assertFalse(feed(170f))
        assertFalse(feed(170f))
        assertTrue(feed(170f))
    }

    @Test
    fun `lech duoi nguong thi khong canh bao va dat lai bo dem`() {
        feed(170f)
        feed(170f)
        assertFalse(feed(10f))
        assertFalse(feed(170f))
    }

    @Test
    fun `dung yen thi khong canh bao`() {
        feed(170f)
        feed(170f)
        assertFalse(feed(170f, speed = 0.5f))
    }

    @Test
    fun `sai so dinh vi kem thi bo qua`() {
        assertFalse(feed(170f, accuracy = 40f))
        assertFalse(feed(170f, accuracy = 40f))
        assertFalse(feed(170f, accuracy = 40f))
    }

    @Test
    fun `trong thoi gian cho thi khong canh bao lai`() {
        feed(170f); feed(170f)
        assertTrue(feed(170f))

        clock += 1_000
        feed(170f); feed(170f)
        assertFalse(feed(170f))
    }

    /**
     * Hết thời gian nghỉ thì mẫu lệch kế tiếp cảnh báo ngay: bộ đếm không bị đặt lại
     * khi bị thời gian nghỉ chặn, nên nó vẫn đang trên ngưỡng. Giống hệt bản Flutter.
     */
    @Test
    fun `het thoi gian cho thi mau lech ke tiep canh bao ngay`() {
        feed(170f); feed(170f)
        assertTrue(feed(170f))

        clock += WrongWayDetector.COOLDOWN_MS + 1
        feed(170f); feed(170f)
        assertTrue(feed(170f))
    }
}

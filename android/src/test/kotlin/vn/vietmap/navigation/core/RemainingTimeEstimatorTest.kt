package vn.vietmap.navigation.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Ước lượng "Còn lại" theo tốc độ thực tế: cận dưới là con số SDK, chỉ vượt lên khi
 * xe thực sự đi chậm hơn dự tính, và đứng yên không làm con số bung ra.
 */
class RemainingTimeEstimatorTest {

    private val estimator = RemainingTimeEstimator(windowMeters = 500.0)

    /** Chạy đều [speed] m/s, mỗi nhịp [stepMeters]; trả về ước lượng ở nhịp cuối. */
    private fun drive(
        startRemaining: Double,
        speed: Double,
        stepMeters: Double,
        steps: Int,
        sdkSeconds: Double,
        startMillis: Long = 0L,
    ): Double {
        var remaining = startRemaining
        var now = startMillis
        var result = estimator.estimate(remaining, sdkSeconds, now)
        repeat(steps) {
            remaining -= stepMeters
            now += (stepMeters / speed * 1000).toLong()
            result = estimator.estimate(remaining, sdkSeconds, now)
        }
        return result
    }

    @Test
    fun `tra ve con so SDK khi chua gom du cua so`() {
        // 4 nhịp × 100 m = 400 m < 500 m: chưa đủ để tin.
        val result = drive(startRemaining = 10_000.0, speed = 5.0, stepMeters = 100.0, steps = 4, sdkSeconds = 900.0)
        assertEquals(900.0, result, 0.0)
    }

    @Test
    fun `xe cham hon du tinh thi con lai tang theo toc do thuc te`() {
        // SDK dự tính 10 km hết 900 s (~40 km/h); xe thực tế bò 5 m/s (18 km/h).
        val result = drive(startRemaining = 10_000.0, speed = 5.0, stepMeters = 100.0, steps = 6, sdkSeconds = 900.0)
        val remaining = 10_000.0 - 600.0
        assertEquals(remaining / 5.0, result, 1.0)
    }

    @Test
    fun `xe nhanh hon du tinh thi khong xuong duoi con so SDK`() {
        // Chạy 25 m/s nhưng SDK vẫn là cận dưới.
        val result = drive(startRemaining = 10_000.0, speed = 25.0, stepMeters = 100.0, steps = 6, sdkSeconds = 900.0)
        assertEquals(900.0, result, 0.0)
    }

    @Test
    fun `dung yen khong sinh mau nen khong keo toc do ve khong`() {
        drive(startRemaining = 10_000.0, speed = 10.0, stepMeters = 100.0, steps = 6, sdkSeconds = 100.0)
        val before = estimator.estimate(9_400.0, 100.0, 60_000L)
        // Đứng đèn đỏ 3 phút: cùng quãng, chỉ thời gian trôi.
        val during = estimator.estimate(9_400.0, 100.0, 240_000L)
        assertEquals(before, during, 0.0)
        // Nhịp đầu tiên sau khi lăn bánh lại cũng không mang theo 3 phút đứng chờ:
        // mẫu (100 m, 10 s) thêm vào không đổi tốc độ trung bình 10 m/s.
        val after = estimator.estimate(9_300.0, 100.0, 250_000L)
        assertEquals(9_300.0 / 10.0, after, 1.0)
    }

    @Test
    fun `cua so truot theo met nen doan cham cu roi ra khi da di du xa`() {
        // 600 m bò 5 m/s rồi 600 m chạy 20 m/s: cửa sổ 500 m giờ chỉ còn đoạn nhanh.
        drive(startRemaining = 10_000.0, speed = 5.0, stepMeters = 100.0, steps = 6, sdkSeconds = 100.0)
        val result = drive(startRemaining = 9_400.0, speed = 20.0, stepMeters = 100.0, steps = 6, sdkSeconds = 100.0, startMillis = 500_000L)
        assertEquals(8_800.0 / 20.0, result, 1.0)
    }

    @Test
    fun `nhay xa hon cua so trong mot nhip thi bo cua so, khong thanh mau`() {
        drive(startRemaining = 10_000.0, speed = 5.0, stepMeters = 100.0, steps = 6, sdkSeconds = 100.0)
        // SDK dóng vọt 2 km trong một giây: không phải 2000 m/s, và mẫu cũ cũng bỏ.
        val jumped = estimator.estimate(7_400.0, 100.0, 121_000L)
        assertEquals(100.0, jumped, 0.0)
        // Gom lại từ đầu: 4 nhịp tiếp theo vẫn chưa đủ 500 m.
        val result = drive(startRemaining = 7_400.0, speed = 5.0, stepMeters = 100.0, steps = 4, sdkSeconds = 100.0, startMillis = 121_000L)
        assertEquals(100.0, result, 0.0)
    }

    @Test
    fun `reset xoa sach mau`() {
        drive(startRemaining = 10_000.0, speed = 5.0, stepMeters = 100.0, steps = 6, sdkSeconds = 100.0)
        estimator.reset()
        assertEquals(100.0, estimator.estimate(9_400.0, 100.0, 999_000L), 0.0)
    }
}

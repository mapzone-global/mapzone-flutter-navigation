package vn.vietmap.navigation.core

/**
 * Lọc Kalman một chiều, dùng để làm mượt toạ độ GPS thô.
 *
 * Bê nguyên bộ số của bản cũ trong plugin (`GpsKalmanFilter`). Chỉ dùng cho **một trục vô
 * hướng** — vĩ độ hoặc kinh độ. Đừng đưa hướng đi vào đây: hướng là đại lượng vòng,
 * 359° và 1° cách nhau 2° chứ không phải 358°, mà bộ lọc này không biết điều đó nên
 * sẽ kéo mũi tên đi vòng qua phía nam mỗi lần xe cắt qua hướng bắc. Phần làm mượt
 * hướng nằm ở [GpsTracker].
 */
class GpsKalmanFilter(
    /** Nhiễu tiến trình — kỳ vọng trạng thái thật đổi nhanh tới đâu. */
    private val processNoise: Double = 0.00001,
    /** Nhiễu đo — mức nhiễu của chính bản tin GPS. */
    private val measurementNoise: Double = 0.0001,
) {
    private var errorCovariance: Double = 1.0
    private var estimate: Double = 0.0
    private var initialized: Boolean = false

    fun update(measurement: Double): Double {
        if (!initialized) {
            estimate = measurement
            initialized = true
            return estimate
        }
        // Dự đoán
        errorCovariance += processNoise
        // Hiệu chỉnh
        val gain = errorCovariance / (errorCovariance + measurementNoise)
        estimate += gain * (measurement - estimate)
        errorCovariance *= (1 - gain)
        return estimate
    }

    fun reset() {
        initialized = false
        errorCovariance = 1.0
    }
}

package vn.vietmap.navigation.core

import com.mapbox.geojson.Point
import com.mapbox.turf.TurfConstants
import com.mapbox.turf.TurfMeasurement
import com.mapbox.turf.TurfMisc

/**
 * Dóng một toạ độ thô lên chuỗi đỉnh của tuyến. Thay cho `SnapToRoute` của SDK.
 *
 * `SnapToRoute` chỉ chiếu lên hình học của **bước hiện tại**, còn chỉ số bước thì SDK
 * tiến lên theo `checkManeuverCompletion`: ngã rẽ ≤ 30° chỉ tiến khi
 * `stepDistanceRemaining == 0` *chính xác*, mà số đó là độ dài `lineSlice` từ điểm dóng
 * tới toạ độ maneuver — chỉ bằng 0 khi hai toạ độ trùng nhau từng chữ số. Không trùng
 * thì bước đứng yên cho tới khi `OffRouteDetector` thấy xe cách bước hiện tại hơn bán
 * kính lệch (~50 m) rồi mới đẩy chỉ số. Trong quãng đó điểm dóng kẹt ở đỉnh cuối bước,
 * còn "lệch ngang" phồng lên theo từng mét xe đi — đo trên 10 phiên log: 22 đợt như
 * thế khi xe đang đi đúng tuyến, xe đi thêm trung vị 33 m (tối đa 160 m) mới gỡ.
 *
 * Bên gọi ghép đỉnh của bước hiện tại với bước kế rồi đưa vào đây, nên xe vừa qua cuối
 * bước là điểm dóng đã bám sang bước kế, không cần đợi SDK. Xe **chưa tới** bước hiện
 * tại (SDK tiến bước sớm khi hướng xe đã khớp ±30° trong 40 m cuối) thì điểm dóng vẫn
 * kẹt ở đỉnh đầu như trước — chấp nhận, vì lúc đó hướng đã khớp nên không tín hiệu nào
 * của [OffRouteGate] bị đánh lừa.
 *
 * Hướng trả về là **tiếp tuyến của đoạn chứa điểm dóng**, không phải
 * `along(distanceTraveled)` như SDK: cùng một đại lượng, nhưng lấy đúng chỗ điểm dóng
 * đang đứng thay vì chỗ SDK nghĩ xe đang đứng.
 *
 * Thuần số học, không chạm `android.location` — kiểm thử được trên JVM. Cách gọi Turf
 * giống `RoadSnapper`, không dùng chung lớp vì lớp đó gắn với map và style.
 */
class StepSnapper {

    /**
     * Kết quả dóng: toạ độ trên tuyến, khoảng cách từ toạ độ thô tới đó, hướng tuyến tại
     * đó, và chỉ số đoạn (đỉnh `segmentIndex` → `segmentIndex + 1`) chứa điểm dóng — bên
     * gọi dùng nó để biết điểm dóng đang nằm trên bước nào khi đã ghép nhiều bước.
     */
    data class Snap(
        val latitude: Double,
        val longitude: Double,
        val distanceMeters: Double,
        val bearingDegrees: Float,
        val segmentIndex: Int,
    )

    /**
     * @param points chuỗi đỉnh liền nhau, ít nhất hai đỉnh; ít hơn thì không dóng được
     * @return null khi không dóng được — bên gọi tự quyết dùng toạ độ thô hay bỏ nhịp
     */
    fun snap(latitude: Double, longitude: Double, points: List<Point>): Snap? {
        if (points.size < 2) return null
        val raw = Point.fromLngLat(longitude, latitude)
        val feature = runCatching { TurfMisc.nearestPointOnLine(raw, points) }.getOrNull() ?: return null
        val snapped = feature.geometry() as? Point ?: return null
        val distanceMeters = feature.getNumberProperty(PROPERTY_DISTANCE)?.toDouble()?.let { it * 1000.0 }
            ?: TurfMeasurement.distance(raw, snapped, TurfConstants.UNIT_METERS)
        val index = (feature.getNumberProperty(PROPERTY_INDEX)?.toInt() ?: 0)
            .coerceIn(0, points.size - 2)
        // Hai đỉnh trùng nhau (bước `arrive` chỉ có một điểm lặp lại) thì Turf trả bearing
        // 0° — mà 0° cũng là một hướng hợp lệ, và hướng nay là tín hiệu chính của
        // [OffRouteGate]. Lùi/tiến sang đoạn có độ dài; không có đoạn nào thì không dóng.
        val bearingIndex = nearestNonDegenerateSegment(points, index) ?: return null
        val bearing = TurfMeasurement.bearing(points[bearingIndex], points[bearingIndex + 1])
        return Snap(
            latitude = snapped.latitude(),
            longitude = snapped.longitude(),
            distanceMeters = distanceMeters,
            bearingDegrees = ((bearing % 360.0 + 360.0) % 360.0).toFloat(),
            segmentIndex = index,
        )
    }

    private fun nearestNonDegenerateSegment(points: List<Point>, index: Int): Int? {
        for (offset in 0 until points.size - 1) {
            for (candidate in listOf(index - offset, index + offset)) {
                if (candidate in 0 until points.size - 1 && points[candidate] != points[candidate + 1]) {
                    return candidate
                }
            }
        }
        return null
    }

    companion object {
        /**
         * Nối hai chuỗi đỉnh, bỏ đỉnh trùng ở mối nối (đỉnh cuối bước này thường chính
         * là đỉnh đầu bước kế). Chuỗi nào rỗng thì trả chuỗi kia.
         */
        fun join(current: List<Point>, upcoming: List<Point>): List<Point> {
            if (current.isEmpty()) return upcoming
            if (upcoming.isEmpty()) return current
            val dropJunction = current.last() == upcoming.first()
            return current + if (dropJunction) upcoming.drop(1) else upcoming
        }

        /** Tên thuộc tính Turf gắn vào feature trả về của `nearestPointOnLine`. */
        private const val PROPERTY_DISTANCE = "dist"
        private const val PROPERTY_INDEX = "index"
    }
}

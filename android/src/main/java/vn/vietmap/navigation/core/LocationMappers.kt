package vn.vietmap.navigation.core

import android.location.Location

/** `Location` của Android → bản tin thuần. Đây là chỗ duy nhất chạm `android.location`. */
fun Location.toFix(): LocationFix = LocationFix(
    point = GeoPoint(latitude, longitude),
    speedMetersPerSecond = if (hasSpeed()) speed else 0f,
    bearingDegrees = if (hasBearing()) bearing else null,
    accuracyMeters = if (hasAccuracy()) accuracy else 0f,
    fixTimeMillis = time,
)

/**
 * Bản tin thuần → `Location`, lấy [template] làm gốc để giữ provider và các trường
 * khác. [fallbackBearing] dùng khi bản tin không có hướng (xe đứng yên): bỏ trống thì
 * lớp vị trí đọc ra 0° và bản đồ quay về bắc.
 */
fun LocationFix.toLocation(template: Location, fallbackBearing: Float? = null): Location =
    Location(template).also {
        it.latitude = point.lat
        it.longitude = point.lng
        it.speed = speedMetersPerSecond
        it.accuracy = accuracyMeters
        it.time = fixTimeMillis
        val heading = bearingDegrees ?: fallbackBearing
        if (heading != null) it.bearing = heading else it.removeBearing()
    }

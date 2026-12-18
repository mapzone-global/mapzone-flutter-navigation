package vn.vietmap.navigation.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Toạ độ địa lý thuần Kotlin, để các lớp dẫn đường kiểm thử được trên JVM mà không
 * cần `android.location.Location` hay `LatLng` của SDK.
 */
data class GeoPoint(
    val lat: Double,
    val lng: Double,
) {
    /** Khoảng cách tới [other], mét, theo haversine — đủ chính xác ở tầm dẫn đường. */
    fun distanceMetersTo(other: GeoPoint): Double {
        val dLat = Math.toRadians(other.lat - lat)
        val dLng = Math.toRadians(other.lng - lng)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * EARTH_RADIUS_METERS * atan2(sqrt(a), sqrt(1 - a))
    }

    companion object {
        /** Bán kính Trái Đất trung bình, mét. */
        const val EARTH_RADIUS_METERS = 6_371_000.0
    }
}

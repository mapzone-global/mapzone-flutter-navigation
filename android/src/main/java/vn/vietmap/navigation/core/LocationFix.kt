package vn.vietmap.navigation.core

/**
 * Một bản tin định vị ở dạng thuần — toạ độ kèm tốc độ, hướng, sai số và mốc thời gian.
 */
data class LocationFix(
    val point: GeoPoint,
    /** Tốc độ tức thời, mét trên giây. 0 khi bản tin không mang tốc độ. */
    val speedMetersPerSecond: Float = 0f,
    /**
     * Hướng **di chuyển** (course over ground), độ, 0 = chính bắc. Null khi bản tin
     * không kèm hướng — không thay bằng 0, vì 0 là một hướng hợp lệ.
     */
    val bearingDegrees: Float? = null,
    /** Bán kính sai số, mét. */
    val accuracyMeters: Float = 0f,
    /** Mốc thời gian của lần bắt tín hiệu, epoch millis. */
    val fixTimeMillis: Long = 0L,
)

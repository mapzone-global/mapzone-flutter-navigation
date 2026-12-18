package vn.vietmap.navigation.core

import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

/**
 * Đếm request HTTP mà SDK gửi đi — tuyến (dựng tuyến, tìm lại tuyến) và API traffic — và in một dòng
 * ngay trước khi gửi, chỉ ở bản debug. Mỗi dòng mang tổng cả hai loại từ lúc mở app (mọi màn bản đồ),
 * nên dòng cuối là đủ biết đã gọi bao nhiêu; cuối dòng là URL của request. Lọc logcat theo tag [TAG].
 */
object RequestLog {
    const val TAG = "MapZoneRequest"

    private val routes = AtomicInteger()
    private val traffic = AtomicInteger()

    /**
     * Một request tuyến sắp gửi; [detail] ví dụ "build driving-traffic GET", [url] là URL GET của tuyến
     * (đi qua gateway MapZone thì là URL GET tương đương: gateway + `directions/v6/...` + tham số).
     * Trả số thứ tự của nó.
     */
    fun route(debug: Boolean, detail: String, url: String): Int = count(routes, "route", detail, url, debug)

    /** Một request API traffic sắp gửi tới [url]; [detail] ví dụ "navigation vertices 12..523/600". Trả số thứ tự. */
    fun traffic(debug: Boolean, detail: String, url: String): Int = count(traffic, "traffic", detail, url, debug)

    /** Request API traffic số [number] không dùng được ([status]: "http 500", "failed"…). */
    fun trafficFailed(debug: Boolean, number: Int, status: String, millis: Long) {
        if (debug) Log.w(TAG, "traffic #$number failed: $status, $millis ms")
    }

    private fun count(counter: AtomicInteger, kind: String, detail: String, url: String, debug: Boolean): Int {
        val number = counter.incrementAndGet()
        if (debug) Log.d(TAG, message(kind, number, detail, url))
        return number
    }

    internal fun message(kind: String, number: Int, detail: String, url: String): String =
        "$kind #$number $detail | total route=${routes.get()} traffic=${traffic.get()} | $url"
}

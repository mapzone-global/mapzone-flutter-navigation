package vn.vietmap.factory.managers

import android.util.Log
import com.mapbox.geojson.Point
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import vn.vietmap.models.Tag
import vn.vietmap.navigation.core.RequestLog
import vn.vietmap.navigation.core.RouteTrafficApi
import vn.vietmap.navigation.core.TrafficUpdate
import vn.vietmap.navigation.trace.NavTrace
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Gọi API traffic cho tuyến đang dẫn đường hoặc tuyến đang chọn ở màn xem tuyến (`TrafficOptions.congestion`).
 *
 * Mỗi lần gọi gửi một cửa sổ của tuyến (xem [RouteTrafficApi.windowEnd]) bằng POST JSON
 * `{"polyline6": …}`, không chặn luồng nào. API chưa cần xác thực.
 */
class RouteTrafficManager(private val debugLog: () -> Boolean) {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()
    }

    /**
     * Gọi API cho phần [line] từ đỉnh [fromVertex] tới [toVertex]. [onResult] chạy trên luồng OkHttp với dữ
     * liệu của cửa sổ đó, hoặc null khi API lỗi / response không dùng được / lần gọi bị huỷ.
     *
     * @param purpose "navigation" / "preview", ghi vào dòng log của lần gọi ([RequestLog])
     * @return lần gọi đang chạy, để huỷ ([Call.cancel]); null khi không gọi được.
     */
    fun fetch(
        url: String,
        line: List<Point>,
        cum: DoubleArray,
        fromVertex: Int,
        toVertex: Int,
        purpose: String,
        onResult: (TrafficUpdate?) -> Unit,
    ): Call? {
        val request = runCatching {
            Request.Builder()
                .url(url)
                .post(RouteTrafficApi.requestBody(line, fromVertex, toVertex).toRequestBody(JSON))
                .build()
        }.getOrElse {
            Log.w(Tag.FLUTTER_MAP_VIEW_FACTORY, "Traffic API url invalid: ${it.message}")
            onResult(null)
            return null
        }
        val number = RequestLog.traffic(
            debugLog(),
            "$purpose vertices $fromVertex..$toVertex/${line.size - 1}",
            request.url.toString(),
        )
        val startedAt = System.currentTimeMillis()
        val call = client.newCall(request)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                finish(null, if (call.isCanceled()) CANCELLED else "failed")

            override fun onResponse(call: Call, response: Response) {
                val update = runCatching {
                    response.use { r ->
                        if (!r.isSuccessful) return@use null
                        r.body?.string()?.let {
                            RouteTrafficApi.parse(it, line, cum, fromVertex, toVertex)
                        }
                    }
                }.getOrNull()
                // Cancelled while the body was read: not a failure.
                finish(update, if (call.isCanceled()) CANCELLED else "http ${response.code}")
            }

            private fun finish(update: TrafficUpdate?, status: String) {
                val millis = System.currentTimeMillis() - startedAt
                NavTrace.log("traffic") {
                    addProperty("from", fromVertex)
                    addProperty("to", toVertex)
                    addProperty("ok", update != null)
                    addProperty("closures", update?.closures?.size ?: 0)
                    addProperty("incidents", update?.incidents?.size ?: 0)
                    addProperty("ms", millis)
                }
                // Only failures are logged after the call: each call is logged when sent (RequestLog).
                if (update == null && status != CANCELLED) {
                    val reason =
                        if (status.startsWith("http 2")) "$status, unusable response" else status
                    RequestLog.trafficFailed(debugLog(), number, reason, millis)
                }
                onResult(update)
            }
        })
        return call
    }

    private companion object {
        /** Chờ API tối đa ngần này giây mỗi lần gọi (đo được 0,1–1,7 s). */
        const val TIMEOUT_SECONDS = 10L
        const val CANCELLED = "cancelled"
        val JSON = "application/json".toMediaType()
    }
}

package vn.vietmap.navigation.core

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.mapbox.geojson.Point
import com.mapbox.geojson.utils.PolylineUtils
import java.io.Reader
import java.io.StringReader

/**
 * Một trạm thu phí trên tuyến, giá (VND) theo loại xe của request tuyến.
 *
 * @property distanceFromStart khoảng cách (m) dọc hình học tuyến từ điểm đầu tới hình chiếu của trạm
 */
data class TollStation(
    val id: Long,
    val name: String,
    val address: String,
    val type: String,
    val price: Long,
    val lat: Double,
    val lng: Double,
    val distanceFromStart: Double = 0.0,
)

/**
 * Trạm thu phí của một tuyến, đã đặt lên hình học tuyến ([RouteTolls.alongRoute]).
 *
 * @property lineLength chiều dài hình học tuyến (m), để quy [TollStation.distanceFromStart] sang đơn vị
 *   quãng đường của tuyến (`route.distance / lineLength`)
 */
class RouteTollStations(val stations: List<TollStation>, val lineLength: Double)

/**
 * Lõi thuần (không mạng, không SDK bản đồ) của trạm thu phí: đọc từ response directions v6, nơi mỗi tuyến
 * (`routes[i]`) có `tolls` (cùng dạng Route v4: id, name, address, type, price, lat, lng) khi request có
 * `annotations=…toll`. Response không cho vị trí dọc tuyến nên trạm được chiếu lên hình học tuyến.
 *
 * Bản Swift tương ứng ở `ios/Classes/heplers/RouteTolls.swift`: giữ cùng cách tính.
 */
object RouteTolls {

    /**
     * Trạm của từng tuyến trong response tuyến, theo thứ tự `routes`: null ở tuyến không có trường `tolls`
     * (chưa biết, không phải không có trạm). Null khi body không đọc được hoặc không có `routes`.
     *
     * Đọc dạng luồng: chỉ dựng cây JSON cho `tolls`, bỏ qua hình học / bước của tuyến.
     */
    fun parseResponse(body: Reader): List<List<TollStation>?>? = readRoutes(body)?.map { it.second }

    fun parseResponse(body: String): List<List<TollStation>?>? = parseResponse(StringReader(body))

    /**
     * Trạm của từng tuyến trong response tuyến, đã đặt lên hình học tuyến (`geometry`, polyline6), theo
     * `geometry`: chạy được ngoài luồng chính, ngay khi response về. Tuyến không có `tolls` hoặc hình học
     * không đọc được thì không có ở đây (chưa biết). Null khi body không đọc được.
     */
    fun byGeometry(body: Reader): Map<String, RouteTollStations>? = readRoutes(body)?.mapNotNull { (geometry, tolls) ->
        if (geometry == null || tolls == null) return@mapNotNull null
        val line = runCatching { PolylineUtils.decode(geometry, GEOMETRY_PRECISION) }.getOrNull()
            ?.takeIf { it.size >= 2 } ?: return@mapNotNull null
        val cum = RouteTrafficApi.cumulativeLengths(line)
        geometry to RouteTollStations(alongRoute(tolls, line, cum), cum.last())
    }?.toMap()

    /**
     * [tolls] chiếu lên cả [line] (trạm do engine định tuyến trả cho chính tuyến này nên không lọc theo
     * khoảng cách tới tuyến), gán [TollStation.distanceFromStart] và sắp theo thứ tự gặp.
     *
     * @param cum khoảng cách cộng dồn của [line] ([RouteTrafficApi.cumulativeLengths])
     */
    fun alongRoute(tolls: List<TollStation>, line: List<Point>, cum: DoubleArray): List<TollStation> {
        if (line.size < 2) return tolls.map { it.copy(distanceFromStart = 0.0) }
        return tolls.map { t ->
            val p = Point.fromLngLat(t.lng, t.lat)
            var best = Double.MAX_VALUE
            var along = 0.0
            for (i in 0 until line.size - 1) {
                val (distance, f) = RouteTrafficApi.distanceToSegment(p, line[i], line[i + 1])
                if (distance < best) {
                    best = distance
                    along = cum[i] + f * (cum[i + 1] - cum[i])
                }
            }
            t.copy(distanceFromStart = along)
        }.sortedBy { it.distanceFromStart }
    }

    /**
     * Payload event `currentRouteTollsChanged`: trạm của tuyến (vị trí [routeIndex] trong response), `route`
     * null khi chưa biết. `tollCost` là tổng `price` của các trạm.
     *
     * @param scale quy mét đo trên hình học sang đơn vị quãng đường của tuyến (`route.distance / chiều dài
     *   hình học`), để app so được với `RouteProgressEvent.distanceTraveled`
     */
    fun eventJson(routeIndex: Int, tolls: List<TollStation>?, scale: Double = 1.0): String {
        val route = tolls?.let {
            JsonObject().apply {
                addProperty("routeIndex", routeIndex)
                addProperty("tollCost", it.sumOf { t -> t.price })
                val list = JsonArray()
                it.forEach { t ->
                    list.add(JsonObject().apply {
                        addProperty("id", t.id)
                        addProperty("name", t.name)
                        addProperty("address", t.address)
                        addProperty("type", t.type)
                        addProperty("price", t.price)
                        addProperty("lat", t.lat)
                        addProperty("lng", t.lng)
                        addProperty("distanceFromStart", t.distanceFromStart * scale)
                    })
                }
                add("tolls", list)
            }
        }
        return JsonObject().apply { add("route", route ?: JsonNull.INSTANCE) }.toString()
    }

    /** `geometry` của tuyến điều hướng là polyline6. */
    private const val GEOMETRY_PRECISION = 6

    /**
     * (`geometry`, `tolls`) của từng phần tử `routes`, đọc dạng luồng: chỉ dựng cây JSON cho `tolls`, bỏ
     * qua bước / chỉ dẫn của tuyến. Null khi body không đọc được hoặc không có `routes`.
     */
    private fun readRoutes(body: Reader): List<Pair<String?, List<TollStation>?>>? = runCatching {
        JsonReader(body).use { reader ->
            var routes: List<Pair<String?, List<TollStation>?>>? = null
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() == "routes" && reader.peek() == JsonToken.BEGIN_ARRAY) {
                    val list = mutableListOf<Pair<String?, List<TollStation>?>>()
                    reader.beginArray()
                    while (reader.hasNext()) list.add(readRoute(reader))
                    reader.endArray()
                    routes = list
                } else {
                    reader.skipValue()
                }
            }
            routes
        }
    }.getOrNull()

    /**
     * `geometry` (chuỗi) và `tolls` của một phần tử `routes` (reader đứng trước phần tử đó); `tolls` null khi
     * thiếu / không phải mảng.
     */
    private fun readRoute(reader: JsonReader): Pair<String?, List<TollStation>?> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return null to null
        }
        var geometry: String? = null
        var tolls: List<TollStation>? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "tolls" -> {
                    val element = JsonParser.parseReader(reader)
                    tolls = element.takeIf { it.isJsonArray }?.let { parseStations(it.asJsonArray) }
                }
                "geometry" -> geometry = if (reader.peek() == JsonToken.STRING) reader.nextString() else {
                    reader.skipValue()
                    null
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return geometry to tolls
    }

    /** Trạm thu phí; trạm thiếu toạ độ bị bỏ. */
    private fun parseStations(array: JsonArray): List<TollStation> = array.mapNotNull { element ->
        val o = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val lat = o.get("lat").doubleOrNull() ?: return@mapNotNull null
        val lng = o.get("lng").doubleOrNull() ?: return@mapNotNull null
        TollStation(
            id = o.get("id").doubleOrNull()?.toLong() ?: 0,
            name = o.get("name").stringOrNull() ?: "",
            address = o.get("address").stringOrNull() ?: "",
            type = o.get("type").stringOrNull() ?: "",
            price = o.get("price").doubleOrNull()?.toLong() ?: 0,
            lat = lat,
            lng = lng,
        )
    }

    private fun JsonElement?.stringOrNull(): String? =
        this?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonElement?.doubleOrNull(): Double? =
        this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
}

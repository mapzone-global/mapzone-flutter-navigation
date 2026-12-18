package vn.vietmap.navigation.core

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.mapbox.geojson.Point
import com.mapbox.geojson.utils.PolylineUtils
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Một đoạn đường cấm trên tuyến (`closures`), chỉ để vẽ: từ đỉnh [fromVertex] tới đỉnh [toVertex] của
 * hình học tuyến. App nhận đoạn cấm qua [RouteIncident] loại `road_closed`.
 *
 * @property distanceFromStart khoảng cách (m) dọc hình học tuyến từ điểm đầu tới đầu đoạn cấm
 * @property length chiều dài đoạn cấm (m)
 * @property points hình học của đoạn cấm (từ [fromVertex] tới [toVertex])
 */
data class RouteClosure(
    val fromVertex: Int,
    val toVertex: Int,
    val distanceFromStart: Double,
    val length: Double,
    val points: List<Point>,
) {
    val distanceToEnd: Double get() = distanceFromStart + length
}

/**
 * Một sự cố trên tuyến (`incidents`: đường cấm, thi công, tai nạn…), hoặc sự cố `road_closed` SDK tự tạo
 * cho một đoạn `closures` không có sự cố đi kèm.
 *
 * @property type nguyên chuỗi API trả (`road_closed`, `construction`…); thiếu thì `unknown`
 * @property lat / [lng] toạ độ API trả cho sự cố (đầu đoạn cấm với sự cố SDK tự tạo)
 * @property distanceFromStart khoảng cách (m) dọc hình học tuyến tới chỗ sự cố bắt đầu: đầu đoạn cấm khi
 *   sự cố thuộc một đoạn cấm, nếu không là vị trí `at_m` của API
 * @property length chiều dài (m) của đoạn cấm chứa sự cố; 0 khi sự cố là một điểm
 * @property onClosure sự cố thuộc một đoạn cấm: icon của nó là icon giữa đoạn cấm, không vẽ thêm
 * @property closureEnd cuối đoạn cấm chứa sự cố (null với sự cố một điểm), để nhận ra đoạn cấm qua các lần gọi
 */
data class RouteIncident(
    val type: String,
    val title: String?,
    val text: String?,
    val until: String?,
    val updated: String?,
    val lat: Double,
    val lng: Double,
    val distanceFromStart: Double,
    val length: Double = 0.0,
    val onClosure: Boolean = false,
    val closureEnd: Point? = null,
) {
    val distanceToEnd: Double get() = distanceFromStart + length

    /**
     * Nhận ra cùng một sự cố qua các lần gọi API (API không có id): loại + toạ độ làm tròn ~10 m. Sự cố của
     * một đoạn cấm lấy cuối đoạn: không đổi khi đầu đoạn bị cắt theo đầu cửa sổ (xe đang trong đoạn) hay khi
     * lần gọi sau trả / không trả sự cố `road_closed` kèm đoạn đó.
     */
    val key: String
        get() {
            val at = closureEnd ?: Point.fromLngLat(lng, lat)
            return "$type@${(at.latitude() * 1e4).roundToLong()},${(at.longitude() * 1e4).roundToLong()}"
        }
}

/**
 * Dữ liệu một lần gọi API traffic cho phần tuyến từ đỉnh [fromVertex] tới đỉnh [toVertex].
 *
 * @property congestion mức kẹt của từng đoạn trong phần đó (`toVertex − fromVertex` phần tử)
 * @property closures đoạn cấm trong phần đó, chỉ số theo cả tuyến
 * @property incidents sự cố trong phần đó (gồm sự cố tự tạo cho đoạn cấm), vị trí theo cả tuyến, theo thứ
 *   tự gặp
 */
class TrafficUpdate(
    val fromVertex: Int,
    val toVertex: Int,
    val congestion: List<String>,
    val closures: List<RouteClosure>,
    val incidents: List<RouteIncident> = emptyList(),
)

/**
 * Lõi thuần (không mạng, không SDK bản đồ) của việc lấy kẹt xe từ API traffic khi dẫn đường.
 *
 * API nhận hình học tuyến (`polyline6`) và trả một mức kẹt cho **mỗi đoạn của chính hình học đó**,
 * cùng các đoạn cấm (`closures`, chỉ số đỉnh) và sự kiện (`incidents`). Mỗi lần chỉ gửi phần tuyến từ
 * vị trí hiện tại tới tối đa [MAX_WINDOW_METERS] phía trước (API từ chối tuyến dài hơn 300 km).
 *
 * Bản Swift tương ứng ở `ios/Classes/heplers/RouteTrafficApi.swift`: giữ cùng hằng số và cách tính.
 */
object RouteTrafficApi {

    /** API traffic qua proxy MapZone; app không đổi được. */
    const val URL = "https://driving.map.zone/api/traffic/route"

    /** Chiều dài tối đa gửi một lần (API giới hạn 300 km, chừa sai số cách đo). */
    const val MAX_WINDOW_METERS = 290_000.0

    /** Phần tuyến còn lại ngắn hơn ngần này (m) thì không gọi nữa. */
    const val MIN_WINDOW_METERS = 300.0

    /** Sự kiện `road_closed` cách đoạn cấm (dọc tuyến) không quá ngần này thì gắn vào đoạn đó. */
    const val INCIDENT_MATCH_METERS = 50.0

    /** Sự cố cách sự cố đầu cụm (dọc tuyến) không quá ngần này thì chung một lần cảnh báo. */
    const val INCIDENT_CLUSTER_METERS = 100.0

    /** Mặc định của `TrafficOptions.incidentAlertDistance`: còn ngần này mét tới sự cố thì cảnh báo. */
    const val DEFAULT_INCIDENT_ALERT_METERS = 1000.0

    const val UNKNOWN = "unknown"
    const val ROAD_CLOSED = "road_closed"
    const val CONSTRUCTION = "construction"

    /** Tên loại tai nạn có thể gặp (BE chưa chốt tên). */
    val ACCIDENT_TYPES = setOf("accident", "crash", "collision")

    /** 5 mức SDK hiểu; mức khác (vd. `closed`) quy về các mức này. */
    private val CONGESTION_LEVELS = setOf(UNKNOWN, "low", "moderate", "heavy", "severe")

    private const val METERS_PER_DEGREE_LAT = 110_540.0
    private const val METERS_PER_DEGREE_LNG = 111_320.0

    /** Đi bộ / xe đạp không cần kẹt xe: không gọi API. */
    fun supportsProfile(profile: String): Boolean = profile != "walking" && profile != "cycling"

    /**
     * Đỉnh cuối của cửa sổ gửi API, bắt đầu từ đỉnh [fromVertex]: xa nhất mà phần từ [fromVertex] tới đó
     * không quá [MAX_WINDOW_METERS] (ít nhất một đoạn). Null khi phần còn lại ngắn hơn [MIN_WINDOW_METERS].
     *
     * @param cum khoảng cách cộng dồn của [cumulativeLengths] trên hình học tuyến
     */
    fun windowEnd(cum: DoubleArray, fromVertex: Int): Int? {
        if (fromVertex < 0 || fromVertex >= cum.size - 1) return null
        if (cum.last() - cum[fromVertex] < MIN_WINDOW_METERS) return null
        var end = fromVertex + 1
        while (end < cum.size - 1 && cum[end + 1] - cum[fromVertex] <= MAX_WINDOW_METERS) end++
        return end
    }

    /** Body JSON gửi API cho phần [line] từ đỉnh [fromVertex] tới [toVertex] (gồm cả hai đầu). */
    fun requestBody(line: List<Point>, fromVertex: Int, toVertex: Int): String =
        JsonObject().apply {
            addProperty("polyline6", PolylineUtils.encode(line.subList(fromVertex, toVertex + 1), 6))
        }.toString()

    /**
     * Đọc response cho cửa sổ [fromVertex]..[toVertex] của [line]. Null khi response không dùng được:
     * `ok` false, thiếu `congestion` hoặc số mức khác số đoạn đã gửi.
     */
    fun parse(
        body: String,
        line: List<Point>,
        cum: DoubleArray,
        fromVertex: Int,
        toVertex: Int,
    ): TrafficUpdate? = runCatching {
        val root = JsonParser.parseString(body).asJsonObject
        if (root.get("ok")?.takeIf { !it.isJsonNull }?.asBoolean == false) return null
        val levels = root.arrayOrNull("congestion") ?: return null
        val segments = toVertex - fromVertex
        if (levels.size() != segments) return null
        val congestion = levels.map { normalizeLevel(it.stringOrNull()) }

        val closures = root.arrayOrNull("closures")?.mapNotNull { element ->
            val o = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val from = fromVertex + (o.get("from_index").doubleOrNull()?.toInt() ?: return@mapNotNull null).coerceIn(0, segments)
            val to = fromVertex + (o.get("to_index").doubleOrNull()?.toInt() ?: return@mapNotNull null).coerceIn(0, segments)
            if (to <= from) return@mapNotNull null
            RouteClosure(
                fromVertex = from,
                toVertex = to,
                distanceFromStart = cum[from],
                length = cum[to] - cum[from],
                points = line.subList(from, to + 1).toList(),
            )
        }?.sortedBy { it.fromVertex } ?: emptyList()

        val incidents = incidentsOnWindow(
            parseIncidents(root.arrayOrNull("incidents"), line, cum, fromVertex, toVertex), closures,
        )
        TrafficUpdate(fromVertex, toVertex, congestion, closures, incidents)
    }.getOrNull()

    /**
     * Sự cố của cửa sổ [fromVertex]..[toVertex], vị trí theo cả tuyến. `at_m` tính từ đầu cửa sổ; sự cố
     * thiếu `at_m` hoặc nằm ngoài cửa sổ bị bỏ, thiếu toạ độ thì lấy điểm trên tuyến tại `at_m`.
     */
    private fun parseIncidents(
        array: JsonArray?,
        line: List<Point>,
        cum: DoubleArray,
        fromVertex: Int,
        toVertex: Int,
    ): List<RouteIncident> {
        val windowLength = cum[toVertex] - cum[fromVertex]
        return array?.mapNotNull { element ->
            val o = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val at = o.get("at_m").doubleOrNull() ?: return@mapNotNull null
            if (at < 0 || at > windowLength + INCIDENT_MATCH_METERS) return@mapNotNull null
            val along = cum[fromVertex] + min(at, windowLength)
            val lat = o.get("lat").doubleOrNull()
            val lng = o.get("lng").doubleOrNull()
            val point = if (lat != null && lng != null) null else pointAt(line, cum, along)
            RouteIncident(
                type = o.get("type").stringOrNull()?.takeIf { it.isNotBlank() } ?: UNKNOWN,
                title = o.get("title").stringOrNull(),
                text = o.get("text").stringOrNull(),
                until = o.get("until").stringOrNull(),
                updated = o.get("updated").stringOrNull(),
                lat = lat ?: point!!.latitude(),
                lng = lng ?: point!!.longitude(),
                distanceFromStart = along,
            )
        } ?: emptyList()
    }

    /**
     * Gắn sự cố `road_closed` vào đoạn cấm chứa nó (cách đoạn không quá [INCIDENT_MATCH_METERS]): vị trí là
     * đầu đoạn, chiều dài là chiều dài đoạn. Đoạn cấm không có sự cố `road_closed` nào thì tạo một sự cố
     * `road_closed` không tiêu đề ở đầu đoạn, để app vẫn được cảnh báo.
     */
    private fun incidentsOnWindow(incidents: List<RouteIncident>, closures: List<RouteClosure>): List<RouteIncident> {
        fun RouteIncident.closure(): RouteClosure? = closures.firstOrNull {
            type == ROAD_CLOSED &&
                distanceFromStart >= it.distanceFromStart - INCIDENT_MATCH_METERS &&
                distanceFromStart <= it.distanceToEnd + INCIDENT_MATCH_METERS
        }
        val matched = incidents.map { incident ->
            incident.closure()?.let {
                incident.copy(
                    distanceFromStart = it.distanceFromStart,
                    length = it.length,
                    onClosure = true,
                    closureEnd = it.points.last(),
                )
            } ?: incident
        }
        val synthesized = closures.filter { c -> incidents.none { it.closure() == c } }.map {
            RouteIncident(
                type = ROAD_CLOSED,
                title = null,
                text = null,
                until = null,
                updated = null,
                lat = it.points.first().latitude(),
                lng = it.points.first().longitude(),
                distanceFromStart = it.distanceFromStart,
                length = it.length,
                onClosure = true,
                closureEnd = it.points.last(),
            )
        }
        return (matched + synthesized).sortedBy { it.distanceFromStart }
    }

    /**
     * Mức kẹt cả tuyến ([segments] đoạn) sau khi nhận [update]: phần trong cửa sổ lấy mức mới, phần còn lại
     * giữ [previous] (thiếu hoặc sai kích thước thì `unknown`).
     */
    fun mergeCongestion(previous: List<String>?, segments: Int, update: TrafficUpdate): List<String> {
        val merged = previous?.takeIf { it.size == segments }?.toMutableList()
            ?: MutableList(segments) { UNKNOWN }
        update.congestion.forEachIndexed { i, level ->
            val k = update.fromVertex + i
            if (k in 0 until segments) merged[k] = level
        }
        return merged
    }

    /** Đoạn cấm chưa đi hết, khi đã đi [alongMeters] mét dọc tuyến. */
    fun closuresAhead(closures: List<RouteClosure>, alongMeters: Double): List<RouteClosure> =
        closures.filter { it.distanceToEnd > alongMeters }

    /** Sự cố chưa đi qua (sự cố một điểm: chưa tới điểm đó), khi đã đi [alongMeters] mét dọc tuyến. */
    fun incidentsAhead(incidents: List<RouteIncident>, alongMeters: Double): List<RouteIncident> =
        incidents.filter { it.distanceToEnd > alongMeters }

    /**
     * Thứ tự ưu tiên của loại sự cố (nhỏ hơn = quan trọng hơn): đường cấm, tai nạn, thi công, loại khác.
     * Quyết định sự cố đứng đầu một lần cảnh báo và icon nằm trên khi trùng chỗ.
     */
    fun incidentPriority(type: String): Int = when (type) {
        ROAD_CLOSED -> 0
        in ACCIDENT_TYPES -> 1
        CONSTRUCTION -> 2
        else -> 3
    }

    /**
     * Gộp [incidents] thành cụm theo thứ tự gặp: sự cố nằm trước cuối sự cố đầu cụm (cuối đoạn cấm, hoặc
     * chính điểm đó) cộng [clusterMeters] dọc tuyến thì chung cụm — sự cố nằm trong một đoạn cấm đi cùng
     * cảnh báo của đoạn đó. Mỗi cụm sắp theo [incidentPriority] rồi theo vị trí.
     */
    fun incidentClusters(
        incidents: List<RouteIncident>,
        clusterMeters: Double = INCIDENT_CLUSTER_METERS,
    ): List<List<RouteIncident>> {
        val clusters = mutableListOf<MutableList<RouteIncident>>()
        incidents.sortedBy { it.distanceFromStart }.forEach { incident ->
            val last = clusters.lastOrNull()
            if (last != null && incident.distanceFromStart - last.first().distanceToEnd <= clusterMeters) {
                last.add(incident)
            } else {
                clusters.add(mutableListOf(incident))
            }
        }
        return clusters.map { cluster ->
            cluster.sortedWith(compareBy({ incidentPriority(it.type) }, { it.distanceFromStart }))
        }
    }

    /**
     * Sự cố cần cảnh báo bây giờ, hoặc null: các sự cố chưa nằm trong [alerted] ([RouteIncident.key]) của cụm
     * gần nhất còn phía trước, cách [alongMeters] không quá [alertMeters] (tính tới sự cố gần nhất của cụm),
     * theo thứ tự ưu tiên của cụm. Mỗi lần chỉ trả một cụm, để các cụm gần nhau không cảnh báo dồn một lúc;
     * sự cố đã cảnh báo không được gửi lại khi một sự cố mới xuất hiện cùng chỗ.
     */
    fun nextIncidentAlert(
        incidents: List<RouteIncident>,
        alongMeters: Double,
        alertMeters: Double,
        alerted: Set<String>,
    ): List<RouteIncident>? = incidentClusters(incidentsAhead(incidents, alongMeters)).firstNotNullOfOrNull { cluster ->
        cluster.filter { it.key !in alerted }
            .takeIf { it.isNotEmpty() && cluster.minOf { c -> c.distanceFromStart } - alongMeters <= alertMeters }
    }

    /**
     * Payload event `routeIncidentsAhead`: một cụm sự cố (đã sắp theo ưu tiên), kèm khoảng cách từ
     * [alongMeters].
     *
     * @param scale quy mét đo trên hình học sang đơn vị quãng đường của tuyến (`route.distance / chiều dài
     *   hình học`), để app so được với `RouteProgressEvent.distanceTraveled`
     */
    fun incidentsEventJson(incidents: List<RouteIncident>, alongMeters: Double, scale: Double = 1.0): String {
        val list = JsonArray()
        incidents.forEach { i ->
            list.add(JsonObject().apply {
                addProperty("type", i.type)
                add("title", i.title?.let { JsonPrimitive(it) } ?: JsonNull.INSTANCE)
                add("text", i.text?.let { JsonPrimitive(it) } ?: JsonNull.INSTANCE)
                add("until", i.until?.let { JsonPrimitive(it) } ?: JsonNull.INSTANCE)
                add("updated", i.updated?.let { JsonPrimitive(it) } ?: JsonNull.INSTANCE)
                addProperty("lat", i.lat)
                addProperty("lng", i.lng)
                addProperty("distanceFromStart", i.distanceFromStart * scale)
                addProperty("distanceAhead", max(0.0, i.distanceFromStart - alongMeters) * scale)
                addProperty("length", i.length * scale)
            })
        }
        return JsonObject().apply { add("incidents", list) }.toString()
    }

    /** Điểm giữa (theo chiều dài) của [points], để đặt icon đoạn cấm. */
    fun midpoint(points: List<Point>): Point {
        if (points.size < 2) return points.first()
        val cum = cumulativeLengths(points)
        val target = cum.last() / 2
        var j = 0
        while (j < points.size - 2 && cum[j + 1] < target) j++
        val span = cum[j + 1] - cum[j]
        val t = if (span == 0.0) 0.0 else ((target - cum[j]) / span).coerceIn(0.0, 1.0)
        val a = points[j]
        val b = points[j + 1]
        return Point.fromLngLat(
            a.longitude() + t * (b.longitude() - a.longitude()),
            a.latitude() + t * (b.latitude() - a.latitude()),
        )
    }

    /** Điểm trên [line] cách đỉnh đầu [alongMeters] mét (kẹp trong tuyến). */
    fun pointAt(line: List<Point>, cum: DoubleArray, alongMeters: Double): Point {
        if (line.size < 2) return line.first()
        val j = vertexAt(cum, alongMeters)
        val span = cum[j + 1] - cum[j]
        val t = if (span == 0.0) 0.0 else ((alongMeters - cum[j]) / span).coerceIn(0.0, 1.0)
        val a = line[j]
        val b = line[j + 1]
        return Point.fromLngLat(
            a.longitude() + t * (b.longitude() - a.longitude()),
            a.latitude() + t * (b.latitude() - a.latitude()),
        )
    }

    /** Đỉnh đầu của đoạn chứa điểm cách đỉnh đầu tuyến [alongMeters] mét (kẹp trong `0..số đoạn − 1`). */
    fun vertexAt(cum: DoubleArray, alongMeters: Double): Int {
        if (cum.size < 2) return 0
        var k = 0
        while (k < cum.size - 2 && cum[k + 1] <= alongMeters) k++
        return k
    }

    /** Độ dài đoạn (m) trong toạ độ phẳng cục bộ quanh vĩ độ của [a]. */
    fun segmentLength(a: Point, b: Point): Double {
        val k = cos(Math.toRadians(a.latitude())) * METERS_PER_DEGREE_LNG
        val dx = (b.longitude() - a.longitude()) * k
        val dy = (b.latitude() - a.latitude()) * METERS_PER_DEGREE_LAT
        return sqrt(dx * dx + dy * dy)
    }

    fun cumulativeLengths(points: List<Point>): DoubleArray {
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) cum[i] = cum[i - 1] + segmentLength(points[i - 1], points[i])
        return cum
    }

    /** Khoảng cách (m) từ [p] tới đoạn [a]–[b] và tham số chiếu `t` ∈ [0, 1]. */
    internal fun distanceToSegment(p: Point, a: Point, b: Point): Pair<Double, Double> {
        val k = cos(Math.toRadians(p.latitude())) * METERS_PER_DEGREE_LNG
        val ax = (a.longitude() - p.longitude()) * k
        val ay = (a.latitude() - p.latitude()) * METERS_PER_DEGREE_LAT
        val bx = (b.longitude() - p.longitude()) * k
        val by = (b.latitude() - p.latitude()) * METERS_PER_DEGREE_LAT
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val x = ax + t * dx
        val y = ay + t * dy
        return Pair(sqrt(x * x + y * y), t)
    }

    /** Mức lạ quy về 5 mức SDK hiểu (iOS SDK force-unwrap tên mức khi parse): `closed` → `severe`. */
    private fun normalizeLevel(level: String?): String = when {
        level == null -> UNKNOWN
        level in CONGESTION_LEVELS -> level
        level == "closed" -> "severe"
        else -> UNKNOWN
    }

    private fun JsonElement?.stringOrNull(): String? =
        this?.takeIf { it.isJsonPrimitive }?.asString

    /** Số, hoặc null khi thiếu / `null` / không phải số — một trường hỏng chỉ bỏ phần tử đó. */
    private fun JsonElement?.doubleOrNull(): Double? =
        this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble

    /** Mảng, hoặc null khi thiếu / `null` / không phải mảng. */
    private fun JsonObject.arrayOrNull(name: String): JsonArray? =
        get(name)?.takeIf { it.isJsonArray }?.asJsonArray
}

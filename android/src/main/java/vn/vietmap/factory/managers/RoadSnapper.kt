package vn.vietmap.factory.managers

import android.graphics.RectF
import com.mapbox.geojson.Feature
import com.mapbox.geojson.LineString
import com.mapbox.geojson.MultiLineString
import com.mapbox.geojson.Point
import com.mapbox.turf.TurfConstants
import com.mapbox.turf.TurfMeasurement
import com.mapbox.turf.TurfMisc
import vn.vietmap.navigation.core.GeoPoint
import vn.vietmap.navigation.core.LocationFix
import vn.vietmap.vietmapsdk.geometry.LatLng
import vn.vietmap.vietmapsdk.maps.Style
import vn.vietmap.vietmapsdk.maps.VietMapGL
import vn.vietmap.vietmapsdk.style.expressions.Expression
import vn.vietmap.vietmapsdk.style.layers.LineLayer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Dóng một bản tin GPS thô vào con đường gần nhất **trong mạng đường đang vẽ trên bản
 * đồ**, bằng cách hỏi thẳng các lớp đường của style.
 *
 * Dùng khi đang dẫn đường mà xe đi lạc: [vn.vietmap.navigation.core.GpsTracker] đã bỏ
 * toạ độ bám tuyến và quay về GPS thô; lớp này kéo nó về lòng con đường xe đang thật
 * sự chạy, thay vì để chấm vị trí trôi giữa hai dãy nhà.
 *
 * **Chỉ để vẽ.** Không có toạ độ nào từ đây quay ngược vào tiến trình tuyến hay phép
 * dò lệch tuyến — chúng vẫn ăn bản tin gốc.
 *
 * ## Vòng đời
 *
 * View gọi [bind] khi style đã nạp và [unbind] khi bị huỷ. Chưa gắn bản đồ thì
 * [snapToNearestRoad] trả null và bên gọi dùng toạ độ gốc. Mọi lời gọi vào SDK bản đồ
 * được bọc bắt lỗi, phòng nhịp cuối lọt qua giữa lúc bản đồ đang tháo.
 *
 * Phải gọi trên **luồng chính** — cả [bind], [unbind] lẫn [snapToNearestRoad].
 *
 * ## Giá phải trả
 *
 * `queryRenderedFeatures` không rẻ, mà bản tin thì về mỗi giây. Ba lớp chắn:
 *
 *  1. Hình học đường quanh xe giữ lại trong [cachedRoads], chỉ hỏi lại khi xe rời khỏi
 *     vùng đã hỏi (bán kính [QUERY_RADIUS_METERS] trừ [REQUERY_MARGIN_METERS]) hoặc khi
 *     mức thu phóng đổi đủ nhiều để bản đồ vẽ lớp đường ở độ chi tiết khác. Ở 60 km/h
 *     là khoảng bảy giây một lần; đứng yên thì không lần nào.
 *  2. Hỏi mà không ra con đường nào thì nghỉ [EMPTY_QUERY_COOLDOWN_FIXES] bản tin — xem
 *     [emptyQueryCooldown].
 *  3. Mỗi bản tin chỉ chấm điểm những đoạn đường có khung bao chạm tới tầm dóng, thay
 *     vì gọi Turf cho cả mấy trăm đoạn trong vùng đã nhớ.
 */
class RoadSnapper {

    private var map: VietMapGL? = null
    private var roadLayerIds: Array<String> = emptyArray()

    private var cachedRoads: List<CachedRoad> = emptyList()
    private var cacheCenter: Point? = null
    private var cacheZoom: Double = Double.NaN

    /**
     * Số bản tin còn phải bỏ qua sau một lần hỏi không ra con đường nào.
     *
     * Không có nó thì điều kiện "cache rỗng" trong [refreshCacheIfNeeded] khiến mỗi bản
     * tin lại hỏi bản đồ một lần: bản đồ thu quá nhỏ để vẽ lớp đường, hoặc chấm vị trí
     * nằm ngoài khung nhìn, là rơi thẳng vào nhịp 1 Hz và ở đó mãi.
     *
     * Đếm theo **số bản tin** chứ không theo đồng hồ, để phép nghỉ không phụ thuộc nhịp
     * GPS thật — nguồn định vị có lúc trả nhanh hơn một giây một bản.
     */
    private var emptyQueryCooldown: Int = 0

    /**
     * Hình học tuyến đang dẫn, đã giải mã. Rỗng khi lái tự do — lúc đó không có tuyến
     * nào để thiên vị, phép chấm điểm chạy y như trước.
     */
    private var routePoints: List<Point> = emptyList()

    /**
     * Lát tuyến quanh xe, cắt từ [routePoints]. Chấm điểm ứng viên phải đo khoảng cách
     * tới tuyến, mà đo trên cả tuyến dài chục cây số cho từng ứng viên từng bản tin là
     * không kham nổi. Lát này làm mới cùng nhịp với vùng nhớ đường.
     */
    private var routeWindow: List<Point> = emptyList()
    private var routeWindowCenter: Point? = null

    /** Bản đồ đã sẵn sàng và đã tìm ra lớp đường để hỏi chưa. */
    val isReady: Boolean get() = map != null && roadLayerIds.isNotEmpty()

    /**
     * Gắn bản đồ đang hiện. Gọi lại với style khác là nhận style đó và bỏ hết phần đã
     * nhớ — đổi kiểu bản đồ thì tên lớp đường cũng đổi theo.
     */
    fun bind(map: VietMapGL, style: Style) {
        this.map = map
        roadLayerIds = runCatching { drivableRoadLayerIds(style) }.getOrDefault(emptyList())
            .toTypedArray()
        invalidate()
    }

    /**
     * Nhả bản đồ. [map] để đối chiếu: hai màn hình có thể chồng lên nhau, và màn hình
     * dưới tháo sau khi màn hình trên đã gắn bản đồ của nó thì không được nhả nhầm.
     */
    fun unbind(map: VietMapGL) {
        if (this.map !== map) return
        this.map = null
        roadLayerIds = emptyArray()
        invalidate()
    }

    /**
     * Giao tuyến đang dẫn cho lớp này, hoặc [encodedGeometry] null để bỏ tuyến khi
     * chuyển về lái tự do.
     *
     * Có tuyến thì phép chấm điểm thiên vị con đường **mang tuyến**: giữa hai nhánh
     * song song cách nhau một dải phân cách, nhánh mang tuyến thắng kể cả khi bản tin
     * thô rơi gần nhánh bên kia hơn. Đây là chỗ chặn việc chấm vị trí bị đính sang
     * nhánh ngược chiều lúc GPS nhảy.
     *
     * Không thiên vị theo *chiều* của tuyến: hướng số hoá của đường hai chiều là tuỳ ý,
     * nên chỉ đo khoảng cách chứ không đo góc.
     *
     * @param encodedGeometry hình học tuyến mã hoá polyline ở độ chính xác 1e6
     */
    fun setRoute(encodedGeometry: String?) {
        routePoints = if (encodedGeometry.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { LineString.fromPolyline(encodedGeometry, ROUTE_PRECISION).coordinates() }
                .getOrDefault(emptyList())
        }
        routeWindow = emptyList()
        routeWindowCenter = null
    }

    fun invalidate() {
        cachedRoads = emptyList()
        cacheCenter = null
        cacheZoom = Double.NaN
        emptyQueryCooldown = 0
        routeWindow = emptyList()
        routeWindowCenter = null
    }

    /**
     * Toạ độ đã dóng vào đường, hoặc null khi không dóng được — chưa gắn bản đồ, style
     * không có lớp đường nào, quanh đó không có đường, hoặc con đường gần nhất còn xa
     * hơn [MAX_SNAP_DISTANCE_METERS] (lúc đó xe đang ở chỗ không phải đường thật, kéo
     * về là bịa).
     *
     * Chỉ đổi toạ độ. Hướng, tốc độ, sai số và mốc thời gian giữ nguyên của bản tin gốc.
     */
    fun snapToNearestRoad(fix: LocationFix): LocationFix? {
        val gl = map ?: return null
        if (roadLayerIds.isEmpty()) return null

        if (emptyQueryCooldown > 0) {
            emptyQueryCooldown--
            return null
        }

        val gps = Point.fromLngLat(fix.point.lng, fix.point.lat)
        refreshCacheIfNeeded(gl, gps)
        refreshRouteWindowIfNeeded(gps)
        if (cachedRoads.isEmpty()) {
            emptyQueryCooldown = EMPTY_QUERY_COOLDOWN_FIXES
            return null
        }

        // Đứng yên thì hướng chỉ là nhiễu, không đem ra chấm điểm con đường nào cả.
        val bearing = fix.bearingDegrees
            ?.takeIf { fix.speedMetersPerSecond >= MIN_BEARING_SPEED_MPS }
            ?.toDouble()

        // Lề của phép loại thô: quy [MAX_SNAP_DISTANCE_METERS] ra độ. Vĩ độ thì cố
        // định, kinh độ co lại theo cos(vĩ độ) — ở Việt Nam cos còn ~0,96 nên chênh
        // không đáng kể, nhưng cứ tính đúng để lớp này không phụ thuộc vùng địa lý.
        val latMargin = MAX_SNAP_DISTANCE_METERS / METERS_PER_DEGREE_LAT
        val lngMargin = latMargin / max(cos(Math.toRadians(fix.point.lat)), MIN_COS_LATITUDE)

        var bestPoint: Point? = null
        var bestScoreMeters = Double.MAX_VALUE

        for (road in cachedRoads) {
            // Loại thô bằng khung bao trước khi gọi Turf. Trong nội đô, bán kính 150 m
            // ra tới vài trăm đoạn đường, mà `nearestPointOnLine` duyệt từng đỉnh của
            // từng đoạn — chạy hết chúng mỗi giây trên luồng chính là quá phí, trong
            // khi tuyệt đại đa số nằm xa hơn ngưỡng dóng từ đầu.
            if (fix.point.lat < road.minLat - latMargin) continue
            if (fix.point.lat > road.maxLat + latMargin) continue
            if (fix.point.lng < road.minLng - lngMargin) continue
            if (fix.point.lng > road.maxLng + lngMargin) continue

            val feature = runCatching { TurfMisc.nearestPointOnLine(gps, road.points) }.getOrNull()
                ?: continue
            val snapped = feature.geometry() as? Point ?: continue
            val distanceMeters =
                (feature.getNumberProperty(PROPERTY_DISTANCE)?.toDouble() ?: continue) * 1000.0

            // Loại luôn ở đây thay vì chấm điểm rồi mới loại ở cuối. Khác bản Flutter
            // một chút: bên đó chọn con đường điểm cao nhất **rồi** mới kiểm khoảng
            // cách, nên một con đường xa 60 m nhưng đúng chiều có thể hất cẳng con
            // đường sát bên 45 m, và kết quả cuối là không dóng được gì. Ở đây phạm vi
            // xét đúng bằng ngưỡng dóng, nên trường hợp đó cho ra con đường 45 m.
            if (distanceMeters > MAX_SNAP_DISTANCE_METERS) continue

            // Điểm phạt theo độ lệch hướng: giữa hai con đường song song cách đều nhau,
            // con đường chạy đúng chiều xe đang đi mới là con đường xe đang ở trên.
            var scoreMeters = distanceMeters
            if (bearing != null) {
                val index = feature.getNumberProperty(PROPERTY_INDEX)?.toInt()
                if (index != null && index in 0 until road.points.size - 1) {
                    val segmentBearing =
                        TurfMeasurement.bearing(road.points[index], road.points[index + 1])
                    val folded = foldedBearingDiff(bearing, segmentBearing)
                    scoreMeters += BEARING_PENALTY_METERS * (folded / 90.0)
                }
            }

            // Điểm phạt theo khoảng cách tới tuyến. Kẹp trần nên khi xe lạc thật —
            // mọi ứng viên đều xa tuyến — phạt bằng nhau và triệt tiêu, khoảng cách
            // quyết định như cũ.
            scoreMeters += routePenaltyMeters(snapped)

            if (scoreMeters < bestScoreMeters) {
                bestScoreMeters = scoreMeters
                bestPoint = snapped
            }
        }

        val best = bestPoint ?: return null
        return fix.copy(point = GeoPoint(best.latitude(), best.longitude()))
    }

    /**
     * Khoảng cách từ [candidate] tới lát tuyến quanh xe, quy ra điểm phạt.
     *
     * Trả 0 khi không có tuyến hoặc tuyến nằm ngoài vùng đang xét — lúc đó lớp này
     * chạy đúng như khi chưa có tuyến.
     */
    private fun routePenaltyMeters(candidate: Point): Double {
        if (routeWindow.size < 2) return 0.0
        val distanceMeters = runCatching {
            TurfMisc.nearestPointOnLine(candidate, routeWindow)
                .getNumberProperty(PROPERTY_DISTANCE)?.toDouble()
        }.getOrNull()?.times(1000.0) ?: return 0.0
        return ROUTE_PENALTY_METERS * min(1.0, distanceMeters / ROUTE_PENALTY_SCALE_METERS)
    }

    /**
     * Cắt lại lát tuyến quanh xe khi xe đã ra khỏi vùng của lát cũ. Cùng bán kính hiệu
     * lực với vùng nhớ đường nên hai thứ làm mới cùng nhịp.
     */
    private fun refreshRouteWindowIfNeeded(gps: Point) {
        if (routePoints.size < 2) {
            routeWindow = emptyList()
            routeWindowCenter = null
            return
        }
        val center = routeWindowCenter
        if (center != null &&
            TurfMeasurement.distance(gps, center) * 1000.0 <= validRadiusMeters
        ) {
            return
        }
        routeWindow = sliceRouteAround(gps)
        routeWindowCenter = gps
    }

    /**
     * Đoạn tuyến liền mạch phủ hết phần nằm trong [QUERY_RADIUS_METERS] quanh [gps],
     * nới thêm một đỉnh mỗi đầu để không cụt mất đoạn nối.
     *
     * Lấy một dải liền chứ không lọc từng đỉnh: [TurfMisc.nearestPointOnLine] hiểu danh
     * sách đầu vào là một đường gấp khúc, nên nhặt rời rạc sẽ tạo ra những đoạn thẳng
     * chưa từng tồn tại. Tuyến quay đầu đi qua vùng này hai lần thì cả hai lần đều nằm
     * trong dải — đúng ý, vì cả hai đều là tuyến.
     */
    private fun sliceRouteAround(gps: Point): List<Point> {
        var first = -1
        var last = -1
        for (index in routePoints.indices) {
            if (approxDistanceMeters(gps, routePoints[index]) > QUERY_RADIUS_METERS) continue
            if (first < 0) first = index
            last = index
        }
        if (first < 0) return emptyList()
        val from = max(0, first - 1)
        val to = min(routePoints.size - 1, last + 1)
        if (to - from < 1) return emptyList()
        return routePoints.subList(from, to + 1)
    }

    /**
     * Khoảng cách xấp xỉ theo phép chiếu phẳng. Dùng để quét cả tuyến — dài hàng nghìn
     * đỉnh — nên phải rẻ; sai số của phép này ở cỡ vài trăm mét là không đáng kể so với
     * bán kính đang xét.
     */
    private fun approxDistanceMeters(first: Point, second: Point): Double {
        val latMeters = (first.latitude() - second.latitude()) * METERS_PER_DEGREE_LAT
        val cosLat = max(cos(Math.toRadians(first.latitude())), MIN_COS_LATITUDE)
        val lngMeters = (first.longitude() - second.longitude()) * METERS_PER_DEGREE_LAT * cosLat
        return sqrt(latMeters * latMeters + lngMeters * lngMeters)
    }

    private fun refreshCacheIfNeeded(gl: VietMapGL, gps: Point) {
        val zoom = runCatching { gl.cameraPosition.zoom }.getOrNull() ?: return
        val center = cacheCenter
        val zoomStale = cacheZoom.isNaN() || abs(zoom - cacheZoom) > ZOOM_INVALIDATE_DELTA
        val outsideRegion = center == null ||
                TurfMeasurement.distance(gps, center) * 1000.0 > validRadiusMeters
        if (!zoomStale && !outsideRegion && cachedRoads.isNotEmpty()) return

        cachedRoads = queryRoadsAround(gl, gps)
        cacheCenter = gps
        cacheZoom = zoom
    }

    /**
     * Hỏi hình học đường trong một ô vuông quanh xe. Ô tính bằng toạ độ địa lý rồi mới
     * đổi sang toạ độ màn hình, nên bán kính giữ nguyên bất kể bản đồ đang nghiêng hay
     * xoay bao nhiêu.
     */
    private fun queryRoadsAround(gl: VietMapGL, center: Point): List<CachedRoad> {
        val radiusKm = QUERY_RADIUS_METERS / 1000.0
        val km = TurfConstants.UNIT_KILOMETERS

        val features: List<Feature> = runCatching {
            val north = TurfMeasurement.destination(center, radiusKm, 0.0, km).latitude()
            val south = TurfMeasurement.destination(center, radiusKm, 180.0, km).latitude()
            val east = TurfMeasurement.destination(center, radiusKm, 90.0, km).longitude()
            val west = TurfMeasurement.destination(center, radiusKm, -90.0, km).longitude()

            val ne = gl.projection.toScreenLocation(LatLng(north, east))
            val sw = gl.projection.toScreenLocation(LatLng(south, west))
            val rect = RectF(
                minOf(ne.x, sw.x),
                minOf(ne.y, sw.y),
                maxOf(ne.x, sw.x),
                maxOf(ne.y, sw.y),
            )
            gl.queryRenderedFeatures(rect, null as Expression?, *roadLayerIds)
        }.getOrDefault(emptyList())

        val roads = ArrayList<CachedRoad>(features.size)
        for (feature in features) {
            when (val geometry = feature.geometry()) {
                is LineString -> CachedRoad.of(geometry.coordinates())?.let { roads.add(it) }
                is MultiLineString ->
                    geometry.coordinates().forEach { CachedRoad.of(it)?.let(roads::add) }

                else -> Unit
            }
        }
        return roads
    }

    /**
     * Một đoạn đường đã nhớ, kèm sẵn khung bao của nó. Khung bao tính đúng một lần lúc
     * hỏi bản đồ chứ không tính lại mỗi bản tin — đó mới là chỗ nó đáng giá.
     */
    private class CachedRoad(
        val points: List<Point>,
        val minLat: Double,
        val maxLat: Double,
        val minLng: Double,
        val maxLng: Double,
    ) {
        companion object {
            /** Null khi đoạn đường không đủ hai đỉnh để dóng vào. */
            fun of(points: List<Point>): CachedRoad? {
                if (points.size < 2) return null
                var minLat = Double.MAX_VALUE
                var maxLat = -Double.MAX_VALUE
                var minLng = Double.MAX_VALUE
                var maxLng = -Double.MAX_VALUE
                for (point in points) {
                    val lat = point.latitude()
                    val lng = point.longitude()
                    if (lat < minLat) minLat = lat
                    if (lat > maxLat) maxLat = lat
                    if (lng < minLng) minLng = lng
                    if (lng > maxLng) maxLng = lng
                }
                return CachedRoad(points, minLat, maxLat, minLng, maxLng)
            }
        }
    }

    /**
     * Các lớp đường xe chạy được trong style. Bỏ lớp viền (`casing`) vì nó vẽ chồng lên
     * đúng hình học của lớp chính, giữ lại chỉ tổ xét hai lần một con đường; bỏ đường
     * đi bộ, phà, đường đang thi công và đường sắt vì xe không chạy trên đó.
     */
    private fun drivableRoadLayerIds(style: Style): List<String> =
        style.layers
            .filterIsInstance<LineLayer>()
            .filter { it.sourceLayer in ROAD_SOURCE_LAYERS }
            .map { it.id }
            .filter { id -> EXCLUDED_LAYER_KEYWORDS.none { id.contains(it, ignoreCase = true) } }

    /**
     * Độ lệch góc ngắn nhất, gập về [0, 90]: một con đường mang xe chạy theo cả hai
     * chiều, nên đi ngược chiều nó vẫn là "đang nằm trên con đường này".
     */
    private fun foldedBearingDiff(first: Double, second: Double): Double {
        var diff = abs(first - second) % 360.0
        if (diff > 180.0) diff = 360.0 - diff
        if (diff > 90.0) diff = 180.0 - diff
        return diff
    }

    private val validRadiusMeters: Double
        get() = QUERY_RADIUS_METERS - REQUERY_MARGIN_METERS

    private companion object {
        /** Bán kính vùng hỏi quanh xe, mét. */
        const val QUERY_RADIUS_METERS = 150.0

        /** Biên dự phòng: xe còn cách mép vùng đã hỏi chừng này thì chưa cần hỏi lại. */
        const val REQUERY_MARGIN_METERS = 40.0

        /** Xa hơn mức này thì coi như quanh đó không có đường nào để dóng vào. */
        const val MAX_SNAP_DISTANCE_METERS = 50.0

        /** Quy đổi độ lệch hướng thành mét để cộng vào điểm chấm. */
        const val BEARING_PENALTY_METERS = 30.0

        /**
         * Điểm phạt tối đa cho ứng viên xa tuyến. Lớn hơn khoảng cách giữa hai nhánh
         * của một con đường có dải phân cách, nên nhánh mang tuyến luôn thắng nhánh
         * bên kia; nhỏ hơn [MAX_SNAP_DISTANCE_METERS] nên không tự bịa ra một con
         * đường ở tận đâu chỉ vì nó bám tuyến.
         */
        const val ROUTE_PENALTY_METERS = 40.0

        /** Xa tuyến quá mức này thì ăn trọn [ROUTE_PENALTY_METERS]. */
        const val ROUTE_PENALTY_SCALE_METERS = 20.0

        /** Độ chính xác polyline của hình học tuyến do dịch vụ tìm đường trả về. */
        const val ROUTE_PRECISION = 6

        /** Thu phóng đổi quá chừng này thì bản đồ đã vẽ đường ở độ chi tiết khác. */
        const val ZOOM_INVALIDATE_DELTA = 1.0

        /** Dưới ngưỡng này (~5,4 km/h) hướng do máy báo không đáng tin. */
        const val MIN_BEARING_SPEED_MPS = 1.5f

        /** Số bản tin bỏ qua sau một lần hỏi không ra con đường nào. */
        const val EMPTY_QUERY_COOLDOWN_FIXES = 10

        /** Một độ vĩ tuyến đổi ra mét — hằng số, không phụ thuộc vị trí. */
        const val METERS_PER_DEGREE_LAT = 111_320.0

        /** Chặn dưới cho cos(vĩ độ), để phép chia không nổ ở gần hai cực. */
        const val MIN_COS_LATITUDE = 0.01

        val ROAD_SOURCE_LAYERS = setOf("road", "transportation")

        val EXCLUDED_LAYER_KEYWORDS = listOf("casing", "path", "ferry", "construction", "rail")

        /** Tên thuộc tính `TurfMisc.nearestPointOnLine` gắn vào kết quả. */
        const val PROPERTY_DISTANCE = "dist"
        const val PROPERTY_INDEX = "index"
    }
}

package vn.vietmap.factory.managers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import vn.vietmap.navigation.core.RouteClosure
import vn.vietmap.navigation.core.RouteIncident
import vn.vietmap.navigation.core.RouteTrafficApi
import vn.vietmap.vietmapsdk.maps.Style
import vn.vietmap.vietmapsdk.style.expressions.Expression.get
import vn.vietmap.vietmapsdk.style.layers.Layer
import vn.vietmap.vietmapsdk.style.layers.LineLayer
import vn.vietmap.vietmapsdk.style.layers.Property
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconAllowOverlap
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconIgnorePlacement
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconImage
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineCap
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineColor
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineDasharray
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineJoin
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineWidth
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.symbolSortKey
import vn.vietmap.vietmapsdk.style.layers.SymbolLayer
import vn.vietmap.vietmapsdk.style.sources.GeoJsonSource

/**
 * Vẽ sự cố trên tuyến đang dẫn đường:
 * - đoạn cấm: nét đứt đỏ sẫm xen trắng dọc đoạn, icon cấm đi ngược chiều (tròn đỏ, vạch trắng) ở giữa đoạn;
 * - sự cố một điểm: icon theo loại — cấm, thi công (thoi cam, cọc tiêu), tai nạn (tròn đỏ, ô tô), loại khác
 *   (tam giác vàng, dấu chấm than).
 *
 * Icon trùng chỗ không chồng lên nhau: icon có [RouteTrafficApi.incidentPriority] cao hơn được giữ. Nguồn /
 * layer riêng, nằm trên route line và dưới vị trí người dùng. Icon vẽ bằng bitmap, không phụ thuộc sprite
 * của style.
 */
class RouteIncidentLayer(
    private val context: Context,
    private val styleProvider: () -> Style?,
) {
    /** Thay mọi thứ đang vẽ bằng [closures] và [incidents]; cả hai rỗng thì xoá. */
    fun show(closures: List<RouteClosure>, incidents: List<RouteIncident>) {
        val style = styleProvider()?.takeIf { it.isFullyLoaded } ?: return
        if (closures.isEmpty() && incidents.isEmpty()) {
            // Không có gì thì chỉ làm rỗng nguồn đã có — không thêm nguồn/layer vào style của app.
            style.getSourceAs<GeoJsonSource>(LINE_SOURCE_ID)?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            style.getSourceAs<GeoJsonSource>(ICON_SOURCE_ID)?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val lines = closures.filter { it.points.size >= 2 }.map { Feature.fromGeometry(LineString.fromLngLats(it.points)) }
        val icons = closures.map { iconFeature(RouteTrafficApi.midpoint(it.points), RouteTrafficApi.ROAD_CLOSED) } +
            // Sự cố thuộc đoạn cấm dùng icon giữa đoạn ở trên.
            incidents.filter { !it.onClosure }.map { iconFeature(Point.fromLngLat(it.lng, it.lat), it.type) }
        setData(style, LINE_SOURCE_ID, lines)
        setData(style, ICON_SOURCE_ID, icons)
        addImages(style)
        addLayers(style)
    }

    fun clear() = show(emptyList(), emptyList())

    private fun iconFeature(point: Point, type: String): Feature = Feature.fromGeometry(point).apply {
        addStringProperty(ICON_PROPERTY, imageOf(type))
        addNumberProperty(RANK_PROPERTY, RouteTrafficApi.incidentPriority(type))
    }

    private fun imageOf(type: String): String = when {
        type == RouteTrafficApi.ROAD_CLOSED -> CLOSED_IMAGE
        type in RouteTrafficApi.ACCIDENT_TYPES -> ACCIDENT_IMAGE
        type == RouteTrafficApi.CONSTRUCTION -> CONSTRUCTION_IMAGE
        else -> OTHER_IMAGE
    }

    private fun setData(style: Style, sourceId: String, features: List<Feature>) {
        val collection = FeatureCollection.fromFeatures(features)
        val source = style.getSourceAs<GeoJsonSource>(sourceId)
        if (source != null) source.setGeoJson(collection) else style.addSource(GeoJsonSource(sourceId, collection))
    }

    private fun addImages(style: Style) {
        if (style.getImage(CLOSED_IMAGE) == null) style.addImage(CLOSED_IMAGE, draw(::drawClosed))
        if (style.getImage(CONSTRUCTION_IMAGE) == null) style.addImage(CONSTRUCTION_IMAGE, draw(::drawConstruction))
        if (style.getImage(ACCIDENT_IMAGE) == null) style.addImage(ACCIDENT_IMAGE, draw(::drawAccident))
        if (style.getImage(OTHER_IMAGE) == null) style.addImage(OTHER_IMAGE, draw(::drawOther))
    }

    private fun addLayers(style: Style) {
        if (style.getLayer(BASE_LAYER_ID) == null) {
            addBelowPuck(
                style,
                LineLayer(BASE_LAYER_ID, LINE_SOURCE_ID).withProperties(
                    lineColor(Color.WHITE),
                    lineWidth(LINE_WIDTH),
                    lineCap(Property.LINE_CAP_BUTT),
                    lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }
        if (style.getLayer(DASH_LAYER_ID) == null) {
            addBelowPuck(
                style,
                LineLayer(DASH_LAYER_ID, LINE_SOURCE_ID).withProperties(
                    lineColor(DASH_COLOR),
                    lineWidth(LINE_WIDTH),
                    lineDasharray(arrayOf(1.2f, 0.8f)),
                    lineCap(Property.LINE_CAP_BUTT),
                    lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }
        if (style.getLayer(ICON_LAYER_ID) == null) {
            addBelowPuck(
                style,
                SymbolLayer(ICON_LAYER_ID, ICON_SOURCE_ID).withProperties(
                    iconImage(get(ICON_PROPERTY)),
                    // Trùng chỗ: icon có hạng nhỏ (ưu tiên cao) được đặt trước, icon sau va chạm thì ẩn.
                    symbolSortKey(get(RANK_PROPERTY)),
                    iconAllowOverlap(false),
                    iconIgnorePlacement(false),
                ),
            )
        }
    }

    private fun addBelowPuck(style: Style, layer: Layer) {
        val puckLayerId = style.layers.firstOrNull { it.id.startsWith(PUCK_LAYER_PREFIX) }?.id
        if (puckLayerId != null) style.addLayerBelow(layer, puckLayerId) else style.addLayer(layer)
    }

    /** Bitmap vuông [ICON_SIZE_DP]; [paint] vẽ trong cạnh `s` (px) với đơn vị viền `d` (px của 1 dp). */
    private fun draw(paint: (Canvas, Paint, Float, Float) -> Unit): Bitmap {
        val density = context.resources.displayMetrics.density
        val size = (ICON_SIZE_DP * density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        paint(Canvas(bitmap), Paint(Paint.ANTI_ALIAS_FLAG), size.toFloat(), density)
        return bitmap
    }

    /** Biển cấm: tròn đỏ viền trắng, vạch ngang trắng ở giữa. */
    private fun drawClosed(canvas: Canvas, paint: Paint, s: Float, d: Float) {
        val c = s / 2
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, c, paint)
        paint.color = CLOSED_COLOR
        canvas.drawCircle(c, c, c - RIM_DP * d, paint)
        paint.color = Color.WHITE
        val halfWidth = c * 0.55f
        val halfHeight = c * 0.16f
        canvas.drawRoundRect(RectF(c - halfWidth, c - halfHeight, c + halfWidth, c + halfHeight), halfHeight / 2, halfHeight / 2, paint)
    }

    /** Thi công: thoi cam viền trắng, cọc tiêu trắng (sọc cam) đứng trên đế. */
    private fun drawConstruction(canvas: Canvas, paint: Paint, s: Float, d: Float) {
        val c = s / 2
        paint.color = Color.WHITE
        canvas.drawPath(diamond(c, c), paint)
        paint.color = CONSTRUCTION_COLOR
        canvas.drawPath(diamond(c, c - RIM_DP * d * 1.4f), paint)
        paint.color = Color.WHITE
        canvas.drawPath(Path().apply {
            moveTo(c, s * 0.28f)
            lineTo(c + s * 0.17f, s * 0.66f)
            lineTo(c - s * 0.17f, s * 0.66f)
            close()
        }, paint)
        canvas.drawRect(c - s * 0.23f, s * 0.65f, c + s * 0.23f, s * 0.72f, paint)
        // Sọc cùng màu nền: phần tràn ra ngoài cọc tiêu không thấy.
        paint.color = CONSTRUCTION_COLOR
        canvas.drawRect(c - s * 0.12f, s * 0.44f, c + s * 0.12f, s * 0.51f, paint)
    }

    /** Tai nạn: tròn đỏ viền trắng, ô tô trắng bánh sẫm. */
    private fun drawAccident(canvas: Canvas, paint: Paint, s: Float, d: Float) {
        val c = s / 2
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, c, paint)
        paint.color = ACCIDENT_COLOR
        canvas.drawCircle(c, c, c - RIM_DP * d, paint)
        paint.color = Color.WHITE
        canvas.drawPath(Path().apply {
            moveTo(s * 0.31f, s * 0.48f)
            lineTo(s * 0.38f, s * 0.32f)
            lineTo(s * 0.62f, s * 0.32f)
            lineTo(s * 0.69f, s * 0.48f)
            close()
        }, paint)
        canvas.drawRoundRect(RectF(s * 0.22f, s * 0.46f, s * 0.78f, s * 0.65f), s * 0.05f, s * 0.05f, paint)
        paint.color = WHEEL_COLOR
        canvas.drawCircle(s * 0.35f, s * 0.66f, s * 0.065f, paint)
        canvas.drawCircle(s * 0.65f, s * 0.66f, s * 0.065f, paint)
    }

    /** Loại khác: tam giác vàng viền trắng, dấu chấm than sẫm. */
    private fun drawOther(canvas: Canvas, paint: Paint, s: Float, d: Float) {
        val c = s / 2
        paint.color = Color.WHITE
        canvas.drawPath(triangle(s, 0f), paint)
        paint.color = OTHER_COLOR
        canvas.drawPath(triangle(s, RIM_DP * d * 1.6f), paint)
        paint.color = WHEEL_COLOR
        canvas.drawRoundRect(RectF(c - s * 0.045f, s * 0.36f, c + s * 0.045f, s * 0.66f), s * 0.04f, s * 0.04f, paint)
        canvas.drawCircle(c, s * 0.76f, s * 0.05f, paint)
    }

    /** Hình thoi tâm ([c], [c]), nửa đường chéo [r]. */
    private fun diamond(c: Float, r: Float) = Path().apply {
        moveTo(c, c - r)
        lineTo(c + r, c)
        lineTo(c, c + r)
        lineTo(c - r, c)
        close()
    }

    /** Tam giác đều đỉnh trên trong ô cạnh [s], thụt vào [inset]. */
    private fun triangle(s: Float, inset: Float) = Path().apply {
        moveTo(s / 2, s * 0.06f + inset * 1.6f)
        lineTo(s - inset * 1.3f, s * 0.9f - inset * 0.7f)
        lineTo(inset * 1.3f, s * 0.9f - inset * 0.7f)
        close()
    }

    private companion object {
        const val LINE_SOURCE_ID = "vietmap-route-closure-line-source"
        const val ICON_SOURCE_ID = "vietmap-route-incident-icon-source"
        const val BASE_LAYER_ID = "vietmap-route-closure-base-layer"
        const val DASH_LAYER_ID = "vietmap-route-closure-dash-layer"
        const val ICON_LAYER_ID = "vietmap-route-incident-icon-layer"
        const val CLOSED_IMAGE = "vietmap-route-incident-closed"
        const val CONSTRUCTION_IMAGE = "vietmap-route-incident-construction"
        const val ACCIDENT_IMAGE = "vietmap-route-incident-accident"
        const val OTHER_IMAGE = "vietmap-route-incident-other"
        const val ICON_PROPERTY = "icon"
        const val RANK_PROPERTY = "rank"

        /** Ids of the SDK's location puck layers (`LocationComponentConstants`) start with this. */
        const val PUCK_LAYER_PREFIX = "mapbox-location-"

        const val LINE_WIDTH = 6f
        const val ICON_SIZE_DP = 24f
        const val RIM_DP = 2f
        val DASH_COLOR = Color.rgb(0xB7, 0x1C, 0x1C)
        val CLOSED_COLOR = Color.rgb(0xE5, 0x39, 0x35)
        val CONSTRUCTION_COLOR = Color.rgb(0xF5, 0x7C, 0x00)
        val ACCIDENT_COLOR = Color.rgb(0xC6, 0x28, 0x28)
        val OTHER_COLOR = Color.rgb(0xFB, 0xC0, 0x2D)
        val WHEEL_COLOR = Color.rgb(0x21, 0x21, 0x21)
    }
}

package vn.vietmap.factory.managers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Point
import vn.vietmap.navigation.core.TollStation
import vn.vietmap.vietmapsdk.maps.Style
import vn.vietmap.vietmapsdk.style.expressions.Expression
import vn.vietmap.vietmapsdk.style.layers.Property
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconAllowOverlap
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconAnchor
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconIgnorePlacement
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconImage
import vn.vietmap.vietmapsdk.style.layers.SymbolLayer
import vn.vietmap.vietmapsdk.style.sources.GeoJsonSource
import java.text.NumberFormat
import java.util.Locale

/**
 * Vẽ trạm thu phí của tuyến đang chọn: một nguồn GeoJSON + một SymbolLayer riêng, tách khỏi marker
 * của app. Mỗi trạm là một nhãn vẽ sẵn bằng bitmap (giá, hoặc "Trạm thu phí" khi giá 0) — không phụ
 * thuộc font của style bản đồ.
 */
class TollStationLayer(
    private val context: Context,
    private val styleProvider: () -> Style?,
) {
    /** Thay toàn bộ trạm đang vẽ bằng [tolls]; rỗng thì xoá. */
    fun show(tolls: List<TollStation>) {
        val style = styleProvider() ?: return
        if (!style.isFullyLoaded) return
        if (tolls.isEmpty()) {
            // Không có trạm thì chỉ làm rỗng nguồn đã có — không thêm nguồn/layer vào style của app.
            style.getSourceAs<GeoJsonSource>(SOURCE_ID)?.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val features = tolls.map { toll ->
            val icon = ensureImage(style, toll.price)
            Feature.fromGeometry(Point.fromLngLat(toll.lng, toll.lat)).apply {
                addStringProperty(PROPERTY_ICON, icon)
                addStringProperty("name", toll.name)
            }
        }
        val collection = FeatureCollection.fromFeatures(features)
        val source = style.getSourceAs<GeoJsonSource>(SOURCE_ID)
        if (source != null) {
            source.setGeoJson(collection)
        } else {
            style.addSource(GeoJsonSource(SOURCE_ID, collection))
        }
        if (style.getLayer(LAYER_ID) == null) {
            style.addLayer(
                SymbolLayer(LAYER_ID, SOURCE_ID).withProperties(
                    iconImage(Expression.get(PROPERTY_ICON)),
                    iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    iconAllowOverlap(true),
                    iconIgnorePlacement(true),
                )
            )
        }
    }

    fun clear() = show(emptyList())

    /** Ảnh nhãn cho một mức giá, tạo một lần cho mỗi giá. */
    private fun ensureImage(style: Style, price: Long): String {
        val id = "$IMAGE_PREFIX$price"
        if (style.getImage(id) == null) style.addImage(id, badge(label(price)))
        return id
    }

    private fun label(price: Long): String =
        if (price <= 0) "Trạm thu phí"
        else NumberFormat.getInstance(Locale("vi", "VN")).format(price) + " ₫"

    /** Nhãn bo góc màu cam, chữ trắng, có đuôi nhọn chỉ xuống vị trí trạm. */
    private fun badge(text: String): Bitmap {
        val density = context.resources.displayMetrics.density
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * density
            isFakeBoldText = true
        }
        val padH = 8f * density
        val padV = 4f * density
        val tail = 6f * density
        val textWidth = paint.measureText(text)
        val metrics = paint.fontMetrics
        val boxHeight = (metrics.descent - metrics.ascent) + 2 * padV
        val width = (textWidth + 2 * padH).toInt() + 2
        val height = (boxHeight + tail).toInt() + 2
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BADGE_COLOR }
        canvas.drawRoundRect(RectF(1f, 1f, width - 1f, boxHeight), 6f * density, 6f * density, fill)
        val path = android.graphics.Path().apply {
            moveTo(width / 2f - tail, boxHeight - 1f)
            lineTo(width / 2f + tail, boxHeight - 1f)
            lineTo(width / 2f, boxHeight + tail)
            close()
        }
        canvas.drawPath(path, fill)
        canvas.drawText(text, padH + 1f, padV - metrics.ascent, paint)
        return bitmap
    }

    companion object {
        const val SOURCE_ID = "vietmap-toll-station-source"
        const val LAYER_ID = "vietmap-toll-station-layer"
        private const val IMAGE_PREFIX = "vietmap-toll-station-"
        private const val PROPERTY_ICON = "icon"
        private val BADGE_COLOR = Color.rgb(0xEF, 0x6C, 0x00)
    }
}

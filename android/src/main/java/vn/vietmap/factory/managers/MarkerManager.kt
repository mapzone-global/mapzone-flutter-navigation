package vn.vietmap.factory.managers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import vn.vietmap.vietmapsdk.annotations.IconFactory
import vn.vietmap.vietmapsdk.annotations.Marker
import vn.vietmap.vietmapsdk.annotations.MarkerOptions
import vn.vietmap.vietmapsdk.geometry.LatLng
import vn.vietmap.vietmapsdk.maps.VietMapGL
import android.content.Context

/**
 * Manages marker CRUD operations on the map.
 *
 * Responsibilities:
 * - Adding individual markers and marker groups
 * - Removing individual markers and all markers
 * - Maintaining the marker list
 * - Bitmap scaling for marker icons
 */
class MarkerManager(
    private val context: Context,
    private val vietmapGLProvider: () -> VietMapGL?
) {
    private val listMarkers: ArrayList<Marker> = ArrayList()

    private val vietmapGL: VietMapGL?
        get() = vietmapGLProvider()

    fun addMarkerGroup(call: MethodCall, result: MethodChannel.Result) {
        val markerGroupId = call.argument<String>("markerGroupId") ?: ""
        val byteArray: ByteArray? = call.argument<ByteArray>("imageBytes")
        val iconBitmap = BitmapFactory.decodeByteArray(byteArray, 0, byteArray!!.size)

        vietmapGL!!.setOnMarkerClickListener { marker ->
            val markerId = marker.id
            false
        }
        vietmapGL!!.style!!.addImage(markerGroupId, iconBitmap)
    }

    fun addMarker(call: MethodCall, result: MethodChannel.Result) {
        val data = call.arguments as Map<String, Any>
        val listMarkerId = ArrayList<Long>()
        try {
            data.entries.forEach() {
                val d = it.value as Map<String, Any>
                val position = LatLng(d["latitude"] as Double, d["longitude"] as Double)
                val byteArray: ByteArray? = d["imageBytes"] as ByteArray?
                val width: Int? = d["width"] as? Int?
                val height: Int? = d["height"] as? Int?
                var iconBitmap: Bitmap? =
                    BitmapFactory.decodeByteArray(byteArray, 0, byteArray!!.size)
                if (width != null && height != null) {
                    iconBitmap =
                        iconBitmap?.let { it1 ->
                            Bitmap.createScaledBitmap(
                                it1,
                                width,
                                height,
                                false
                            )
                        }
                }
                val icon =
                    iconBitmap?.let { it1 -> IconFactory.getInstance(context).fromBitmap(it1) }

                val markerOption = MarkerOptions().icon(icon).title((d["title"] ?: "") as String)
                    .snippet((d["snippet"] ?: "") as String).position(position)

                val marker: Marker = vietmapGL!!.addMarker(markerOption)
                listMarkerId.add(marker.id)
                listMarkers.add(marker)
            }

            result.success(listMarkerId)
        } catch (e: Exception) {
            e.printStackTrace()
            result.success(listMarkerId)
        }
    }

    fun removeMarker(call: MethodCall, result: MethodChannel.Result) {
        val data = (call.arguments as Map<String, Any>)["markerIds"] as ArrayList<Int>
        try {
            data.forEach() { markerId ->
                val temp = ArrayList<Marker>()
                listMarkers.forEach() {
                    if (it.id == markerId.toLong()) {
                        it.remove()
                        temp.add(it)
                    }
                }
                listMarkers.removeAll(temp.toSet())
            }
            result.success(true)
        } catch (e: Exception) {
            e.printStackTrace()
            result.success(false)
        }
    }

    fun removeAllMarkers(call: MethodCall, result: MethodChannel.Result) {
        try {
            listMarkers.forEach {
                it.remove()
            }
            result.success(true)
        } catch (e: Exception) {
            e.printStackTrace()
            result.success(false)
        }
    }

    fun calculateInSampleSize(
        options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int,
    ): Int {
        val (height: Int, width: Int) = options.run { outHeight to outWidth }
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            val heightRatio: Int = Math.round(height.toFloat() / reqHeight.toFloat())
            val widthRatio: Int = Math.round(width.toFloat() / reqWidth.toFloat())
            inSampleSize = if (heightRatio < widthRatio) heightRatio else widthRatio
        }

        return inSampleSize
    }

    /**
     * Find a marker near a given screen point.
     */
    fun findMarkerAtPoint(point: com.mapbox.geojson.Point): Marker? {
        val latLng = LatLng(point.latitude(), point.longitude())
        val screenPoint = vietmapGL?.projection?.toScreenLocation(latLng)
        for (marker in listMarkers) {
            val markerScreenPoint = vietmapGL?.projection?.toScreenLocation(marker.position)
            if (markerScreenPoint != null && screenPoint != null) {
                val distance = kotlin.math.sqrt(
                    (markerScreenPoint.x - screenPoint.x).toDouble().let { it * it } +
                            (markerScreenPoint.y - screenPoint.y).toDouble().let { it * it }
                )
                if (distance < 50) {
                    return marker
                }
            }
        }
        return null
    }
}

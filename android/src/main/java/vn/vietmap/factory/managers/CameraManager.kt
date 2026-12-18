package vn.vietmap.factory.managers

import vn.vietmap.services.android.navigation.ui.v5.camera.CameraOverviewCancelableCallback
import vn.vietmap.services.android.navigation.v5.navigation.VietmapNavigation
import vn.vietmap.services.android.navigation.v5.navigation.camera.RouteInformation
import vn.vietmap.services.android.navigation.v5.routeprogress.RouteProgress
import vn.vietmap.vietmapsdk.camera.CameraPosition
import vn.vietmap.vietmapsdk.camera.CameraUpdate
import vn.vietmap.vietmapsdk.camera.CameraUpdateFactory
import vn.vietmap.vietmapsdk.camera.CameraUpdateFactory.newLatLngBounds
import vn.vietmap.vietmapsdk.geometry.LatLng
import vn.vietmap.vietmapsdk.geometry.LatLngBounds
import vn.vietmap.vietmapsdk.maps.VietMapGL
import com.mapbox.geojson.Point

/**
 * Manages all camera movement operations on the map.
 *
 * Responsibilities:
 * - Camera movement with/without animation
 * - Route overview camera positioning
 * - Recenter to current location
 * - Route overview with bounds calculation
 */
class CameraManager(
    private val vietmapGLProvider: () -> VietMapGL?,
    private val navigationProvider: () -> VietmapNavigation?
) {
    private val vietmapGL: VietMapGL?
        get() = vietmapGLProvider()

    private val navigation: VietmapNavigation?
        get() = navigationProvider()

    fun moveCamera(
        location: LatLng,
        bearing: Float?,
        zoom: Double,
        tilt: Double,
        animateBuildRoute: Boolean
    ) {
        val cameraPosition = CameraPosition.Builder().target(location).zoom(zoom).tilt(tilt)

        if (bearing != null) {
            cameraPosition.bearing(bearing.toDouble())
        }

        var duration = 1000
        if (!animateBuildRoute) duration = 1
        vietmapGL?.animateCamera(
            CameraUpdateFactory.newCameraPosition(cameraPosition.build()), duration
        )
    }

    fun animateCamera(
        location: LatLng,
        bearing: Float?,
        duration: Int = 1000,
        zoom: Double?,
        tilt: Double?
    ) {
        val cameraPosition = CameraPosition.Builder().target(location)
        zoom?.let {
            cameraPosition.zoom(it)
        }
        tilt?.let {
            cameraPosition.tilt(it)
        }

        if (bearing != null) {
            cameraPosition.bearing(bearing.toDouble())
        }
        vietmapGL?.animateCamera(
            CameraUpdateFactory.newCameraPosition(cameraPosition.build()), duration
        )
    }

    fun moveCameraWithoutAnimation(
        location: LatLng,
        bearing: Float?,
        zoom: Double?,
        tilt: Double?
    ) {
        val cameraPosition = CameraPosition.Builder().target(location)
        zoom?.let {
            cameraPosition.zoom(it)
        }
        tilt?.let {
            cameraPosition.tilt(it)
        }
        if (bearing != null) {
            cameraPosition.bearing(bearing.toDouble())
        }

        vietmapGL?.moveCamera(
            CameraUpdateFactory.newCameraPosition(cameraPosition.build())
        )
    }

    fun showRouteOverview(padding: IntArray?, currentRouteProgress: RouteProgress) {
        val routeInformation: RouteInformation =
            buildRouteInformationFromProgress(currentRouteProgress)
        animateCameraForRouteOverview(routeInformation, padding!!)
    }

    fun animateVietmapGLForRouteOverview(padding: IntArray, routePoints: List<Point>) {
        if (routePoints.size <= 1) {
            return
        }
        val resetUpdate: CameraUpdate = buildResetCameraUpdate()
        val overviewUpdate: CameraUpdate = buildOverviewCameraUpdate(padding, routePoints)
        vietmapGL?.animateCamera(
            resetUpdate, 150, CameraOverviewCancelableCallback(overviewUpdate, vietmapGL)
        )
    }

    private fun buildRouteInformationFromProgress(routeProgress: RouteProgress?): RouteInformation {
        return if (routeProgress == null) {
            RouteInformation.create(null, null, null)
        } else RouteInformation.create(routeProgress.directionsRoute(), null, null)
    }

    private fun animateCameraForRouteOverview(
        routeInformation: RouteInformation, padding: IntArray,
    ) {
        val cameraEngine = navigation?.cameraEngine
        val routePoints = cameraEngine?.overview(routeInformation)
        if (routePoints?.isNotEmpty() == true) {
            animateVietmapGLForRouteOverview(padding, routePoints)
        }
    }

    private fun buildResetCameraUpdate(): CameraUpdate {
        val resetPosition: CameraPosition = CameraPosition.Builder().tilt(0.0).bearing(0.0).build()
        return CameraUpdateFactory.newCameraPosition(resetPosition)
    }

    private fun buildOverviewCameraUpdate(
        padding: IntArray, routePoints: List<Point>,
    ): CameraUpdate {
        val routeBounds = convertRoutePointsToLatLngBounds(routePoints)
        return newLatLngBounds(
            routeBounds, padding[0], padding[1], padding[2], padding[3]
        )
    }

    private fun convertRoutePointsToLatLngBounds(routePoints: List<Point>): LatLngBounds {
        val latLngs: MutableList<LatLng> = ArrayList()
        for (routePoint in routePoints) {
            latLngs.add(LatLng(routePoint.latitude(), routePoint.longitude()))
        }
        return LatLngBounds.Builder().includes(latLngs).build()
    }
}

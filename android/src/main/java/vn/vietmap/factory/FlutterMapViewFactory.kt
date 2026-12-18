package vn.vietmap.factory

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.mapbox.api.directions.v5.DirectionsCriteria
import com.mapbox.api.directions.v5.models.BannerInstructions
import com.mapbox.api.directions.v5.models.DirectionsResponse
import com.mapbox.api.directions.v5.models.DirectionsRoute
import com.mapbox.api.directions.v5.models.LegAnnotation
import com.mapbox.geojson.Feature
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.geojson.utils.PolylineUtils
import com.mapbox.turf.TurfMisc
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.platform.PlatformView
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import timber.log.Timber
import vn.vietmap.android.gestures.MoveGestureDetector
import vn.vietmap.factory.managers.CameraManager
import vn.vietmap.factory.managers.MarkerManager
import vn.vietmap.factory.managers.RoadSnapper
import vn.vietmap.factory.managers.RouteIncidentLayer
import vn.vietmap.factory.managers.RouteTrafficManager
import vn.vietmap.factory.managers.TollStationLayer
import vn.vietmap.factory.managers.VoiceManager
import vn.vietmap.models.Constant
import vn.vietmap.models.CurrentCenterPoint
import vn.vietmap.models.Tag
import vn.vietmap.navigation.core.DirectionsRequest
import vn.vietmap.navigation.core.RequestLog
import vn.vietmap.navigation.core.RouteClosure
import vn.vietmap.navigation.core.RouteIncident
import vn.vietmap.navigation.core.RouteTrafficApi
import vn.vietmap.navigation.core.RouteTollStations
import vn.vietmap.navigation.core.RouteTolls
import vn.vietmap.navigation.core.TrafficUpdate
import vn.vietmap.models.VietMapEvents
import vn.vietmap.models.VietMapRouteProgressEvent
import vn.vietmap.navigation.core.GpsTracker
import vn.vietmap.navigation.core.LocationFix
import vn.vietmap.navigation.core.OffRouteGate
import vn.vietmap.navigation.core.RemainingTimeEstimator
import vn.vietmap.navigation.core.StepSnapper
import vn.vietmap.navigation.core.WrongWayDetector
import vn.vietmap.navigation.core.toFix
import vn.vietmap.navigation.core.toLocation
import vn.vietmap.navigation.trace.NavTrace
import vn.vietmap.navigation.trace.NavTraceSampler
import vn.vietmap.navigation_plugin.LifecycleProvider
import vn.vietmap.navigation_plugin.VietMapNavigationPlugin
import vn.vietmap.services.android.navigation.ui.v5.R
import vn.vietmap.services.android.navigation.ui.v5.ThemeSwitcher
import vn.vietmap.services.android.navigation.ui.v5.listeners.BannerInstructionsListener
import vn.vietmap.services.android.navigation.ui.v5.listeners.NavigationListener
import vn.vietmap.services.android.navigation.ui.v5.listeners.RouteListener
import vn.vietmap.services.android.navigation.ui.v5.listeners.SpeechAnnouncementListener
import vn.vietmap.services.android.navigation.ui.v5.route.NavigationMapRoute
import vn.vietmap.services.android.navigation.ui.v5.voice.SpeechAnnouncement
import vn.vietmap.services.android.navigation.v5.location.engine.LocationEngineProvider
import vn.vietmap.services.android.navigation.v5.location.replay.ReplayRouteLocationEngine
import vn.vietmap.services.android.navigation.v5.milestone.Milestone
import vn.vietmap.services.android.navigation.v5.milestone.MilestoneEventListener
import vn.vietmap.services.android.navigation.v5.milestone.VoiceInstructionMilestone
import vn.vietmap.services.android.navigation.v5.navigation.NavigationConstants
import vn.vietmap.services.android.navigation.v5.navigation.NavigationEventListener
import vn.vietmap.services.android.navigation.v5.navigation.NavigationRoute
import vn.vietmap.services.android.navigation.v5.navigation.NavigationRoute.Builder
import vn.vietmap.services.android.navigation.v5.navigation.NavigationTimeFormat
import vn.vietmap.services.android.navigation.v5.navigation.VietmapNavigation
import vn.vietmap.services.android.navigation.v5.navigation.VietmapNavigationOptions
import vn.vietmap.services.android.navigation.v5.offroute.OffRouteListener
import vn.vietmap.services.android.navigation.v5.route.FasterRouteListener
import vn.vietmap.services.android.navigation.v5.routeprogress.ProgressChangeListener
import vn.vietmap.services.android.navigation.v5.routeprogress.RouteProgress
import vn.vietmap.services.android.navigation.v5.utils.RouteUtils
import vn.vietmap.utilities.PluginUtilities
import vn.vietmap.vietmapsdk.camera.CameraPosition
import vn.vietmap.vietmapsdk.camera.CameraUpdateFactory
import vn.vietmap.vietmapsdk.geometry.LatLng
import vn.vietmap.vietmapsdk.location.LocationComponentActivationOptions
import vn.vietmap.vietmapsdk.location.LocationComponentOptions
import vn.vietmap.vietmapsdk.location.engine.LocationEngine
import vn.vietmap.vietmapsdk.location.modes.CameraMode
import vn.vietmap.vietmapsdk.location.modes.RenderMode
import vn.vietmap.vietmapsdk.maps.MapView
import vn.vietmap.vietmapsdk.maps.OnMapReadyCallback
import vn.vietmap.vietmapsdk.maps.Style
import vn.vietmap.vietmapsdk.maps.VietMapGL
import vn.vietmap.vietmapsdk.maps.VietMapGL.OnMoveListener
import vn.vietmap.vietmapsdk.maps.VietMapGLOptions
import vn.vietmap.vietmapsdk.style.expressions.Expression
import vn.vietmap.vietmapsdk.style.layers.LineLayer
import vn.vietmap.vietmapsdk.style.layers.Property.LINE_CAP_ROUND
import vn.vietmap.vietmapsdk.style.layers.Property.LINE_JOIN_ROUND
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconAllowOverlap
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconIgnorePlacement
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.iconImage
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineCap
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineColor
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineJoin
import vn.vietmap.vietmapsdk.style.layers.PropertyFactory.lineWidth
import vn.vietmap.vietmapsdk.style.layers.SymbolLayer
import vn.vietmap.vietmapsdk.style.sources.GeoJsonSource
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt


class FlutterMapViewFactory : PlatformView, MethodCallHandler, OnMapReadyCallback,
    ProgressChangeListener,
    OffRouteListener, MilestoneEventListener, NavigationEventListener, NavigationListener,
    FasterRouteListener, SpeechAnnouncementListener, BannerInstructionsListener, RouteListener,
    EventChannel.StreamHandler, VietMapGL.OnMapLongClickListener, VietMapGL.OnMapClickListener,
    DefaultLifecycleObserver {

    private var activity: Activity? = null
    private val context: Context
    private val methodChannel: MethodChannel
    private val eventChannel: EventChannel
    private val options: VietMapGLOptions
    private var mapView: MapView? = null
    private var mapViewCapturer: MapViewCapturer? = null
    private var vietmapGL: VietMapGL? = null
    private var currentRoute: DirectionsRoute? = null
    private var routeClicked: Boolean = false
    private var locationEngine: LocationEngine? = null
    private var navigationMapRoute: NavigationMapRoute? = null
    private var directionsRoutes: List<DirectionsRoute>? = null

    /**
     * Option `distanceToOffRoute`: quãng phải đi từ chỗ bắt đầu lệch tuyến mới dựng lại
     * tuyến. Null khi app không đặt — lúc đó dùng mặc định của [OffRouteGate].
     */
    private var distanceToOffRoute: Double? = null
    private val navigationOptions =
        VietmapNavigationOptions.builder().maxTurnCompletionOffset(30.0).maneuverZoneRadius(40.0)
            .maximumDistanceOffRoute(50.0).deadReckoningTimeInterval(5.0)
            .maxManipulatedCourseAngle(25.0).userLocationSnapDistance(20.0).secondsBeforeReroute(3)
            .enableOffRouteDetection(true).enableFasterRouteDetection(false).snapToRoute(false)
            .manuallyEndNavigationUponCompletion(false).defaultMilestonesEnabled(true)
            .minimumDistanceBeforeRerouting(10.0).metersRemainingTillArrival(20.0)
            .isFromNavigationUi(false).isDebugLoggingEnabled(false)
            .roundingIncrement(NavigationConstants.ROUNDING_INCREMENT_FIFTY)
            .timeFormatType(NavigationTimeFormat.NONE_SPECIFIED)
            .locationAcceptableAccuracyInMetersThreshold(100).build()
    private var navigation: VietmapNavigation? = null
    private var mapReady = false
    private var isDisposed = false
    private var isRefreshing = false
    private var isBuildingRoute = false
    private var isNavigationInProgress = false

    // Real-GPS engine used to follow the user on the idle map (no route). The
    // map's own engine may be a replay engine (simulateRoute) or detached after
    // a navigation, so idle tracking never relies on it.
    private var idleLocationEngine: LocationEngine? = null
    private var isNavigationCanceled = false
    private var isOverviewing = false

    /** Camera đang ở góc nhìn ngã rẽ — vào và ra đúng một lần mỗi ngã rẽ. */
    private var isTurnViewActive = false
    private var currentCenterPoint: CurrentCenterPoint? = null
    private var routeUtils = RouteUtils()
    private var apikey: String? = null
    private var routeProgress: RouteProgress? = null
    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var bitmapDrawable: BitmapDrawable? = null
    private var maxDifference: Double = 60.0
    private var primaryRouteIndex = 0
    private var mapReadyResult: MethodChannel.Result? = null
    private var lifecycleProvider: LifecycleProvider? = null
    private var lastAnnouncedStepDistanceThreshold: Double = Double.MAX_VALUE
    private var belowLayerId: String? = null
    private var voiceManager: VoiceManager
    private val gpsTracker = GpsTracker()

    /** Runs while this trip is traced; see [NavTrace]. */
    private var traceSampler: NavTraceSampler? = null
    private val roadSnapper = RoadSnapper()
    private val stepSnapper = StepSnapper()

    private var offRouteGate = OffRouteGate()
    private val wrongWayDetector = WrongWayDetector()
    private val remainingTime = RemainingTimeEstimator()

    /** Mốc nhận progress gần nhất, cho watchdog sau khi dựng lại nguồn định vị. */
    private var lastProgressTimestamp = 0L

    /** Hướng đi gần nhất còn giá trị, bơm lại khi bản tin không có hướng (xe đứng yên). */
    private var heldBearing: Float? = null
    private var cameraManager: CameraManager
    private var markerManager: MarkerManager

    /**
     * Kẹt xe + đoạn cấm / sự cố (`TrafficOptions.congestion`) từ API traffic ([RouteTrafficApi.URL]).
     * Khi dẫn đường: gọi ngay khi bắt đầu / đổi tuyến, rồi mỗi [trafficRefreshIntervalMillis]. Ở màn xem
     * tuyến: gọi một lần cho tuyến đang chọn, khi có tuyến và mỗi lần chọn tuyến khác ([schedulePreviewTraffic]).
     */
    private val routeTraffic = RouteTrafficManager { isAppDebuggable() }
    private var trafficEnabled = false
    private var tollsEnabled = false
    private var trafficRefreshIntervalMillis = DEFAULT_TRAFFIC_REFRESH_SECONDS * 1000L
    private val trafficRefreshHandler = Handler(Looper.getMainLooper())
    private val trafficRefreshTask = Runnable { refreshTraffic() }
    private val tollStationLayer: TollStationLayer
    private val routeIncidentLayer: RouteIncidentLayer

    /** Tăng mỗi khi tuyến đổi / dừng dẫn đường: kết quả của thế hệ cũ bị bỏ. */
    private var trafficRefreshGeneration = 0

    /** Lần gọi API của màn xem tuyến đang chạy: huỷ khi chọn tuyến khác, xoá tuyến hay bắt đầu dẫn đường. */
    private var previewTrafficCall: okhttp3.Call? = null
    private val previewTrafficTask = Runnable { fetchPreviewTraffic() }

    /** Đoạn cấm / sự cố còn phía trước trên tuyến đang dẫn, theo lần gọi API gần nhất. */
    private var routeClosures: List<RouteClosure> = emptyList()
    private var routeIncidents: List<RouteIncident> = emptyList()

    /** `TrafficOptions.incidentAlertDistance` đặt / giá trị (m). */
    private var incidentAlerts = false
    private var incidentAlertDistance = RouteTrafficApi.DEFAULT_INCIDENT_ALERT_METERS

    /** [RouteIncident.key] của sự cố đã cảnh báo trong chuyến: mỗi sự cố chỉ cảnh báo một lần. */
    private val alertedIncidents = mutableSetOf<String>()

    /** Chiều dài hình học tuyến đang dẫn (m), để quy quãng đã đi của SDK ra vị trí trên hình học. */
    private var trafficLineLength = 0.0

    /** Đã báo Dart trạm thu phí: khi đổi tuyến hay dừng thì báo xoá. */
    private var tollsReported = false

    /**
     * Trạm thu phí (`TrafficOptions.tolls`) của các tuyến trong response tuyến gần nhất, đã đặt lên tuyến,
     * theo hình học tuyến (không đổi khi kẹt xe được thay, [applyRefreshedCongestion]). Tuyến không có ở
     * đây: chưa biết trạm.
     */
    private var routeTolls: Map<String, RouteTollStations> = emptyMap()

    /**
     * Base URL set by the app (`MapOptions.baseUrl`): route requests are then a GET to it. Without one
     * they go to the MapZone gateway ([MAP_ZONE_BASE_URL]) as a POST.
     */
    private var customBaseUrl: String? = null
    private var customQueryParams: Map<String, String>? = null
    private var customHeaders: Map<String, String>? = null

    /**
     * Vehicle parameters (`capacity`, `container_feet`) for the truck / container profiles.
     * Replaced on every route build (empty for other profiles) and reused by reroutes.
     */
    private var vehicleQueryParams: Map<String, String> = emptyMap()
    private var completedWaypointIndex: Int = 0
    private var pendingArrivalPoint: Point? = null
    private var lastArrivedLegIndex: Int = -1

    constructor(
        cxt: Context,
        messenger: BinaryMessenger,
        viewId: Int,
        args: Any?,
        lifecycle: LifecycleProvider,
        activity: Activity?,
    ) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
            this.activity = VietMapNavigationPlugin.currentActivity!!
        } else {
            if (activity != null) {
                this.activity = activity
            }
        }
        context = cxt
        voiceManager = VoiceManager(context) { this.activity }
        cameraManager = CameraManager({ this.vietmapGL }, { this.navigation })
        markerManager = MarkerManager(cxt) { this.vietmapGL }
        tollStationLayer = TollStationLayer(cxt) { this.vietmapGL?.style }
        routeIncidentLayer =
            RouteIncidentLayer(cxt) { if (isDisposed) null else this.vietmapGL?.style }
        val arguments = args as? Map<*, *>
        if (arguments != null) setOptions(arguments)

        lifecycleProvider = lifecycle
        methodChannel = MethodChannel(messenger, "navigation_plugin/${viewId}")
        eventChannel = EventChannel(messenger, "navigation_plugin/${viewId}/events")
        eventChannel.setStreamHandler(this)

        fusedLocationClient =
            this.activity?.let { LocationServices.getFusedLocationProviderClient(it) }
        options =
            VietMapGLOptions.createFromAttributes(context).compassEnabled(false).logoEnabled(true)
    }

    companion object {

        private var disposed = false

        /** MapZone gateway every route request goes to when the app sets no `baseUrl`. */
        private const val MAP_ZONE_BASE_URL = "https://driving.map.zone/routing/api/navigations/"

        //Config
        var isMapViewStarted: Boolean = false
        var initialLatitude: Double? = null
        var initialLongitude: Double? = null
        var profile: String = "driving-traffic"
        val wayPoints: MutableList<Point> = mutableListOf()
        var navigationMode = DirectionsCriteria.PROFILE_DRIVING_TRAFFIC
        var simulateRoute = false
        var mapStyleURL: String? = null
        var navigationLanguage = Locale("vi")
        var navigationVoiceUnits = DirectionsCriteria.IMPERIAL
        var zoom = 20.0
        var bearing = 0.0
        var tilt = 0.0
        var distanceRemaining: Double? = null
        var durationRemaining: Double? = null
        var alternatives = true

        var bannerInstructionsEnabled = true
        var longPressDestinationEnabled = true
        var animateBuildRoute = true
        var isOptimized = false
        var originPoint: Point? = null
        var destinationPoint: Point? = null
        var isRunning: Boolean = false


        var padding: IntArray = intArrayOf(150, 500, 150, 500)

    }

    @SuppressLint("MissingPermission")
    private fun changeLocationIcon(call: MethodCall, result: MethodChannel.Result) {
        if (isDisposed) {
            result.success(false)
            return
        }

        if (!mapReady || vietmapGL == null || mapView == null) {
            result.success(false)
            return
        }

        val arguments = call.arguments as? Map<*, *>
        if (arguments == null) {
            result.success(false)
            return
        }

        val byteArray = arguments["imageBytes"] as? ByteArray
        if (byteArray == null || byteArray.isEmpty()) {
            result.success(false)
            return
        }

        val width = (arguments["width"] as? Number)?.toInt()?.takeIf { it > 0 } ?: 60
        val height = (arguments["height"] as? Number)?.toInt()?.takeIf { it > 0 } ?: 60

        val style = vietmapGL!!.style
        if (style == null) {
            result.success(false)
            return
        }

        try {
            val rawBitmap = BitmapFactory.decodeByteArray(byteArray, 0, byteArray.size)
            if (rawBitmap == null) {
                result.success(false)
                return
            }

            val scaledBitmap = Bitmap.createScaledBitmap(rawBitmap, width, height, true)

            if (style.getImage(Constant.ID_LOCATION_ICON) != null) {
                style.removeImage(Constant.ID_LOCATION_ICON)
            }
            style.addImage(Constant.ID_LOCATION_ICON, scaledBitmap)

            val locationComponent = vietmapGL!!.locationComponent

            val newOptions = LocationComponentOptions.builder(context)
                .gpsName(Constant.ID_LOCATION_ICON)
                .pulseEnabled(true)
                .build()

            if (locationComponent.isLocationComponentActivated) {
                // Component đã active → chỉ cần applyStyle để cập nhật icon
                locationComponent.applyStyle(newOptions)
            } else {
                // Component chưa active (edge case: gọi trước startNavigation)
                locationComponent.activateLocationComponent(
                    LocationComponentActivationOptions.builder(context, style)
                        .locationComponentOptions(newOptions)
                        .locationEngine(locationEngine)
                        .build()
                )
                // Khôi phục trạng thái navigation nếu đang chạy
                if (isNavigationInProgress) {
                    locationComponent.renderMode = RenderMode.GPS
                    locationComponent.cameraMode = CameraMode.TRACKING_GPS
                    locationComponent.locationEngine = locationEngine
                }
                locationComponent.isLocationComponentEnabled = true
            }

            result.success(true)

        } catch (oom: OutOfMemoryError) {
            result.success(false)
        } catch (e: Exception) {
            Log.e(Tag.FLUTTER_MAP_VIEW_FACTORY, "Unexpected error — ${e.message}", e)
            result.success(false)
        }
    }

    override fun getView(): View {
        return mapView!!
    }

    override fun onMethodCall(methodCall: MethodCall, result: MethodChannel.Result) {
        when (methodCall.method) {

            "buildRoute" -> {
                buildRoute(methodCall, result)
            }

            "buildAndStartNavigation" -> {
                buildRouteAndStartNavigation(methodCall, result)
            }

            "clearRoute" -> {
                clearRoute(result)
            }

            "startNavigation" -> {
                startNavigation(methodCall, result)
            }

            "setCenterIcon" -> {

                val arguments = methodCall.arguments as? Map<*, *>
                val byteArray = arguments?.get("customLocationCenterIcon") as? ByteArray
                if (byteArray != null) {
                    this.bitmapDrawable = loadImageFromBinary(byteArray)
                }
            }

            "finishNavigation" -> {
                finishNavigation(result)
            }

            "getDistanceRemaining" -> {
                result.success(distanceRemaining)
            }

            "addMarkerGroup" -> {
                markerManager.addMarkerGroup(methodCall, result)
            }

            "addMarkers" -> {
                markerManager.addMarker(methodCall, result)
            }

            "removeMarkers" -> {
                markerManager.removeMarker(methodCall, result)
            }

            "removeAllMarkers" -> {
                markerManager.removeAllMarkers(methodCall, result)
            }

            "getDurationRemaining" -> {
                result.success(durationRemaining)
            }

            "recenter" -> {
                recenter()
                result.success(null)
            }

            "overview" -> {
                overViewRoute()
            }

            "mute" -> {
                val muteState = methodCall.argument<Boolean>("isMute") ?: false
                voiceManager.setMute(muteState)
                result.success(voiceManager.isMuted)
            }

            "enqueueVoice" -> {
                val wav = methodCall.argument<ByteArray>("wav")
                val priority = methodCall.argument<Int>("priority") ?: 1
                result.success(wav != null && voiceManager.enqueueExternalVoice(wav, priority))
            }

            "clearExternalVoices" -> {
                voiceManager.clearExternalVoices()
                result.success(null)
            }

            "setVoiceSpeed" -> {
                val speed = methodCall.argument<Double>("speed") ?: 1.0
                voiceManager.setVoiceSpeed(speed)
                result.success(null)
            }

            "queryRenderedFeatures" -> {

                val reply: MutableMap<String, Any> = HashMap()
                val features: List<Feature>
                val layerIds = (methodCall.argument<List<String>>("layerIds")
                    ?: listOf<String>()).toTypedArray<String>()
                var jsonElement: JsonElement? = null
                if (methodCall.argument<List<Any>>("filter") != null) {
                    val filter: List<Any> = methodCall.argument<List<Any>>("filter")!!
                    jsonElement = Gson().toJsonTree(filter)
                }
                var jsonArray: JsonArray? = null
                if (jsonElement != null && jsonElement.isJsonArray) {
                    jsonArray = jsonElement.asJsonArray
                }
                val filterExpression =
                    if (jsonArray == null) null else Expression.Converter.convert(jsonArray)
                features = if (methodCall.hasArgument("x")) {
                    val x: Double = methodCall.argument("x")!!
                    val y: Double = methodCall.argument("y")!!
                    val pixel = PointF(x.toFloat(), y.toFloat())
                    vietmapGL!!.queryRenderedFeatures(pixel, filterExpression, *layerIds)
                } else {
                    val left: Double = methodCall.argument("left")!!
                    val top: Double = methodCall.argument("top")!!
                    val right: Double = methodCall.argument("right")!!
                    val bottom: Double = methodCall.argument("bottom")!!
                    val rectF = RectF(
                        left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()
                    )
                    vietmapGL!!.queryRenderedFeatures(rectF, filterExpression, *layerIds)
                }
                val featuresJson: MutableList<String> = ArrayList()
                for (feature in features) {
                    featuresJson.add(feature.toJson())
                }
                reply["features"] = featuresJson
                result.success(reply)
            }

            "animateCamera" -> {
                val location = LatLng(
                    methodCall.argument("latitude")!!,
                    methodCall.argument("longitude")!!
                )

                PluginUtilities.sendEvent(VietMapEvents.ON_MAP_MOVE)
                isOverviewing = true
                stopIdleTracking()
                cameraManager.animateCamera(
                    location,
                    methodCall.argument("bearing") as? Float?,
                    methodCall.argument("duration") ?: 1000,
                    methodCall.argument("zoom") as? Double?,
                    methodCall.argument("tilt") as? Double?
                )
            }

            "moveCamera" -> {
                val location = LatLng(
                    methodCall.argument("latitude")!!,
                    methodCall.argument("longitude")!!
                )

                PluginUtilities.sendEvent(VietMapEvents.ON_MAP_MOVE)
                isOverviewing = true
                stopIdleTracking()
                cameraManager.moveCameraWithoutAnimation(
                    location,
                    methodCall.argument("bearing") as? Float?,
                    methodCall.argument("zoom") as? Double?,
                    methodCall.argument("tilt") as? Double?
                )
            }

            "onDispose" -> {
                try {
                    isDisposed = true
                    mapReady = false
                    // A traffic result still in flight must not restart the navigation service below.
                    stopTrafficRefresh()
                    releaseCapturer()
                    mapView?.onStop()
                    navigation?.onDestroy()
                    mapView?.onDestroy()
                    result.success(true)
                } catch (e: Exception) {
                    e.printStackTrace()
                    result.success(false)
                }
            }

            "map#toScreenLocationBatch" -> {
                val param: DoubleArray? = methodCall.argument("coordinates") as DoubleArray?
                val reply = DoubleArray(param?.size ?: 0)
                if (param == null) return
                var i = 0
                while (i < param.size) {
                    val latLng: LatLng = LatLng(param[i], param[i + 1])
                    val pointf = vietmapGL!!.projection.toScreenLocation(latLng)
                    reply[i] = pointf.x.toDouble()
                    reply[i + 1] = pointf.y.toDouble()
                    i += 2
                }
                // println(reply)
                result.success(reply)
            }

            "map#toScreenLocation" -> {

                val reply: MutableMap<String, Any> = HashMap()
                val pointf = vietmapGL!!.projection.toScreenLocation(
                    LatLng(
                        methodCall.argument("latitude")!!, methodCall.argument("longitude")!!
                    )
                )
                reply["x"] = pointf.x
                reply["y"] = pointf.y
                result.success(reply)
            }

            "map#toLatLng" -> {

                val reply: MutableMap<String, Any> = HashMap()
                val x: Double = methodCall.argument("x")!!
                val y: Double = methodCall.argument("y")!!
                val latlng = vietmapGL!!.projection.fromScreenLocation(
                    PointF(
                        x.toFloat(), y.toFloat()
                    )
                )
                reply["latitude"] = latlng.latitude
                reply["longitude"] = latlng.longitude
                result.success(reply)
            }

            "map#waitForMap" -> {

                if (vietmapGL != null) {
                    result.success(null)
                    return
                }
            }

            "changeNavigationIcon" -> {
                changeLocationIcon(methodCall, result)
            }

            "map#captureView" -> {
                val view = mapView
                if (view == null || isDisposed || !mapReady) {
                    result.error("MAP_NOT_READY", "Map view is not ready", null)
                } else {
                    val capturer = mapViewCapturer ?: MapViewCapturer(view).also {
                        mapViewCapturer = it
                    }
                    capturer.capture(
                        methodCall.argument<Int>("width") ?: 0,
                        methodCall.argument<Int>("height") ?: 0,
                        methodCall.argument<Int>("quality") ?: 80,
                        methodCall.argument<String>("fit") ?: "contain",
                        methodCall.argument<Boolean>("skipIfUnchanged") ?: true,
                        result
                    )
                }
            }

            else -> result.notImplemented()
        }
    }

    private fun recenter() {
        isOverviewing = false
        val locationComponent = vietmapGL?.locationComponent ?: return
        if (!locationComponent.isLocationComponentActivated) return
        if (isNavigationInProgress) {
            // Smoothly animate back to the user's location over 1 second, restoring the
            // navigation zoom and tilt (or the turn view while inside a turn zone).
            if (isTurnViewActive) followUser(TURN_VIEW_ZOOM, TURN_VIEW_TILT) else followUser(
                zoom,
                tilt
            )
        } else {
            // No route: follow the GPS position north-up (no rotation, no tilt).
            // A pan gesture drops the camera back to NONE; recenter resumes it.
            val engine = idleLocationEngine
                ?: LocationEngineProvider.getBestLocationEngine(context)
                    .also { idleLocationEngine = it }
            locationComponent.locationEngine = engine
            locationComponent.isLocationComponentEnabled = true
            locationComponent.setCameraMode(
                CameraMode.TRACKING,
                1000L,
                zoom,
                0.0,
                0.0,
                null
            )
        }
    }

    private fun overViewRoute() {
        isOverviewing = true
        routeProgress?.let { cameraManager.showRouteOverview(padding, it) }
    }

    // ====== Camera delegation methods ======

    /**
     * An explicit camera move ends idle GPS following (iOS `setCamera` does the
     * same), otherwise the next fix would pull the camera back to the user.
     */
    private fun stopIdleTracking() {
        if (isNavigationInProgress) return
        val locationComponent = vietmapGL?.locationComponent ?: return
        if (locationComponent.isLocationComponentActivated) {
            locationComponent.cameraMode = CameraMode.NONE
        }
    }

    private fun moveCamera(location: LatLng, bearing: Float?) {
        stopIdleTracking()
        cameraManager.moveCamera(location, bearing, zoom, tilt, animateBuildRoute)
    }

    private fun animateVietmapGLForRouteOverview(padding: IntArray, routePoints: List<Point>) {
        stopIdleTracking()
        cameraManager.animateVietmapGLForRouteOverview(padding, routePoints)
    }


    private fun buildRoute(methodCall: MethodCall, result: MethodChannel.Result) {
        isNavigationCanceled = false
        isNavigationInProgress = false
        completedWaypointIndex = 0
        pendingArrivalPoint = null
        lastArrivedLegIndex = -1

        val arguments = methodCall.arguments as? Map<*, *>
        if (arguments != null) setOptions(arguments)

        if (mapReady) {
            wayPoints.clear()
            val points = arguments?.get("wayPoints") as HashMap<*, *>
            for (item in points) {
                val point = item.value as HashMap<*, *>
                val latitude = point["Latitude"] as Double
                val longitude = point["Longitude"] as Double
                wayPoints.add(Point.fromLngLat(longitude, latitude))
            }
            // Kept on the field so a later reroute (doOnNewRoute) uses the same profile.
            profile = arguments["profile"] as? String ?: DirectionsCriteria.PROFILE_DRIVING_TRAFFIC
            vehicleQueryParams = parseVehicleParams(arguments)
            originPoint = Point.fromLngLat(wayPoints[0].longitude(), wayPoints[0].latitude())
            val lastIndex = wayPoints.size - 1
            val lastWaypoint = wayPoints[lastIndex]
            destinationPoint = Point.fromLngLat(lastWaypoint.longitude(), lastWaypoint.latitude())

            fetchRouteWithBearing(false, profile)
            result.success(true)
        } else {
            result.success(false)
        }
    }

    private fun buildRouteAndStartNavigation(
        methodCall: MethodCall, result: MethodChannel.Result,
    ) {
        isNavigationCanceled = false
        isNavigationInProgress = false
        completedWaypointIndex = 0
        pendingArrivalPoint = null
        lastArrivedLegIndex = -1

        val arguments = methodCall.arguments as? Map<*, *>
        if (arguments != null) setOptions(arguments)

        if (mapReady) {
            wayPoints.clear()
            val points = arguments?.get("wayPoints") as HashMap<*, *>
            for (item in points) {
                val point = item.value as HashMap<*, *>
                val latitude = point["Latitude"] as Double
                val longitude = point["Longitude"] as Double
                wayPoints.add(Point.fromLngLat(longitude, latitude))
            }

            // Kept on the field so a later reroute (doOnNewRoute) uses the same profile.
            profile = arguments["profile"] as? String ?: DirectionsCriteria.PROFILE_DRIVING_TRAFFIC
            vehicleQueryParams = parseVehicleParams(arguments)
            originPoint = Point.fromLngLat(wayPoints[0].longitude(), wayPoints[0].latitude())
            val lastWaypoint = wayPoints.last()
            destinationPoint = Point.fromLngLat(lastWaypoint.longitude(), lastWaypoint.latitude())

            fetchRouteWithBearing(true, profile)
            result.success(true)
        } else {
            result.success(false)
        }
    }

    private fun clearRoute(result: MethodChannel.Result) {
        if (navigationMapRoute != null) {
            navigationMapRoute?.removeRoute()
        }
        stopTrafficRefresh()
        resetTrafficOverlays()
        roadSnapper.setRoute(null)
        currentRoute = null
        directionsRoutes = null
        routeTolls = emptyMap()
        primaryRouteIndex = 0
        wayPoints.clear()
        completedWaypointIndex = 0
        pendingArrivalPoint = null
        lastArrivedLegIndex = -1
        originPoint = null
        destinationPoint = null
        result.success(true)
        PluginUtilities.sendEvent(VietMapEvents.NAVIGATION_CANCELLED)
    }

    private fun startNavigation(methodCall: MethodCall, result: MethodChannel.Result) {

        val arguments = methodCall.arguments as? Map<*, *>
        if (arguments != null) setOptions(arguments)

        startNavigation()

        if (currentRoute != null) {
            result.success(true)
        } else {
            result.success(false)
        }
    }

    private fun finishNavigation(result: MethodChannel.Result) {
        finishNavigation()
        if (currentRoute != null) {
            result.success(true)
        } else {
            result.success(false)
        }
    }

    private fun startNavigation() {
        // The `zoom`/`tilt` options are the start-up map camera; navigation always uses
        // its own view, as before (it used to force zoom 19 and maximum tilt).
        tilt = NAVIGATION_TILT
        zoom = NAVIGATION_ZOOM
        isOverviewing = false
        isNavigationCanceled = false
        resetPerRouteState()
        gpsTracker.reset()
        heldBearing = null
        // A previous trip on the same route left its progress: the traffic window must start from this one.
        routeProgress = null

        if (currentRoute != null) {
            startTrace()
            if (simulateRoute) {
                val mockLocationEngine = ReplayRouteLocationEngine()
                mockLocationEngine.assign(currentRoute)
                navigation?.locationEngine = mockLocationEngine
            } else {
                locationEngine?.let {
                    navigation?.locationEngine = it
                }
            }
            isRunning = true
            vietmapGL?.locationComponent?.locationEngine = null
            navigation?.addNavigationEventListener(this)
            navigation?.addFasterRouteListener(this)
            navigation?.addMilestoneEventListener(this)
            navigation?.addOffRouteListener(this)
            navigation?.addProgressChangeListener(this)

            navigationMapRoute!!.updateRouteArrowVisibilityTo(true)
            navigationMapRoute!!.showAlternativeRoutes(true)
            navigationMapRoute!!.updateRouteVisibilityTo(true)
            navigationMapRoute!!.showAlternativeRoutes(true)
            currentRoute?.let {
                isNavigationInProgress = true
                navigation?.startNavigation(it)
                PluginUtilities.sendEvent(VietMapEvents.NAVIGATION_RUNNING)
                recenter()
            }
            // Chuyến mới: sự cố đã cảnh báo ở chuyến trước được cảnh báo lại.
            alertedIncidents.clear()
            showRouteTolls(currentRoute)
            restartTrafficRefresh()
        }
    }

    /** Opens this trip's trace when the app turned recording on; see [NavTrace]. */
    private fun startTrace() {
        NavTrace.begin(context) {
            addProperty("debuggable", isAppDebuggable())
            addProperty("simulated", simulateRoute)
            addProperty("traffic", trafficEnabled)
            addProperty("tolls", tollsEnabled)
            addProperty("profile", profile)
            addProperty("source", if (usesGateway()) "mapZone" else "baseUrl")
        }
        if (!NavTrace.isRecording) return
        traceRoute("start", currentRoute)
        if (traceSampler == null) {
            traceSampler = mapView?.let { NavTraceSampler(context, it) }?.also { it.start() }
        }
    }

    private fun stopTrace() {
        // Null: another map view is recording its trip, or nobody is.
        val sampler = traceSampler ?: return
        sampler.stop()
        traceSampler = null
        NavTrace.end()
    }

    private fun traceRoute(reason: String, route: DirectionsRoute?) = NavTrace.log("route") {
        addProperty("why", reason)
        addProperty("geometry", route?.geometry())
        addProperty("precision", ROUTE_GEOMETRY_PRECISION)
        addProperty("distance", route?.distance())
    }

    private fun traceReroute(step: String, detail: String? = null) = NavTrace.log("reroute") {
        addProperty("step", step)
        detail?.let { addProperty("detail", it) }
    }

    private fun finishNavigation(isOffRouted: Boolean = false) {

        zoom = 15.0
        bearing = 0.0
        tilt = 0.0
        isNavigationCanceled = true
        offRouteGate.reset()
        stopTrafficRefresh()
        resetTrafficOverlays()
        isTurnViewActive = false
        // Always clear: pending point belongs to the old route geometry, and
        // the new route's leg indexing restarts from 0.
        pendingArrivalPoint = null
        lastArrivedLegIndex = -1

        if (!isOffRouted) {
            isNavigationInProgress = false
            moveCameraToOriginOfRoute()
            stopTrace()
            // Only reset waypoint progress on a real finish — reroute must keep
            // completedWaypointIndex so already-visited waypoints aren't re-added.
            completedWaypointIndex = 0
        }

        if (currentRoute != null) {
            isRunning = false
            navigation?.stopNavigation()
            navigation?.removeFasterRouteListener(this)
            navigation?.removeMilestoneEventListener(this)
            navigation?.removeNavigationEventListener(this)
            navigation?.removeOffRouteListener(this)
            navigation?.removeProgressChangeListener(this)
        }

    }

    private fun loadImageFromBinary(binaryData: ByteArray): BitmapDrawable {
        val bitmap: Bitmap = BitmapFactory.decodeByteArray(binaryData, 0, binaryData.size)
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun setOptions(arguments: Map<*, *>) {
        // `mode` no longer touches `profile`: the route profile comes only from the `profile`
        // argument of buildRoute / buildAndStartNavigation, so a reroute asks for the same
        // profile as the route it replaces.
        val navMode = arguments["mode"] as? String
        if (navMode != null) {
            when (navMode) {
                "walking" -> {
                    navigationMode = DirectionsCriteria.PROFILE_WALKING
                }

                "cycling" -> {
                    navigationMode = DirectionsCriteria.PROFILE_CYCLING
                }

                "driving" -> {
                    navigationMode = DirectionsCriteria.PROFILE_DRIVING
                }

                "drivingWithTraffic" -> {
                    navigationMode = DirectionsCriteria.PROFILE_DRIVING_TRAFFIC
                }

            }
        }

        val simulated = arguments["simulateRoute"] as? Boolean
        if (simulated != null) {
            simulateRoute = simulated
        }

        val language = arguments["language"] as? String
        if (language != null) navigationLanguage = Locale(language)

        val units = arguments["units"] as? String

        if (units != null) {
            if (units == "imperial") navigationVoiceUnits = DirectionsCriteria.IMPERIAL
            else if (units == "metric") navigationVoiceUnits = DirectionsCriteria.METRIC
        }
        val styleUrl = arguments["mapStyle"] as? String

        if (styleUrl != null && styleUrl != "") {
            mapStyleURL = styleUrl
        }
        val apik = arguments["apikey"] as? String
        if (apik != null && apik != "") {
            apikey = apik
        }


        val byteArray = arguments["customLocationCenterIcon"] as? ByteArray
        if (byteArray != null) {
            this.bitmapDrawable = loadImageFromBinary(byteArray)
        }

        initialLatitude = arguments["initialLatitude"] as? Double
        initialLongitude = arguments["initialLongitude"] as? Double

        val zm = arguments["zoom"] as? Double
        if (zm != null) zoom = zm

        val br = arguments["bearing"] as? Double
        if (br != null) bearing = br

        val tt = arguments["tilt"] as? Double
        if (tt != null) tilt = tt

        val optim = arguments["isOptimized"] as? Boolean
        if (optim != null) isOptimized = optim

        val anim = arguments["animateBuildRoute"] as? Boolean
        if (anim != null) animateBuildRoute = anim

        val altRoute = arguments["alternatives"] as? Boolean
        if (altRoute != null) alternatives = altRoute

        val voiceEnabled = arguments["voiceInstructionsEnabled"] as? Boolean
        if (voiceEnabled != null) {
            voiceManager.setVoiceEnabled(voiceEnabled)
        }

        val bannerEnabled = arguments["bannerInstructionsEnabled"] as? Boolean
        if (bannerEnabled != null) bannerInstructionsEnabled = bannerEnabled

        val longPress = arguments["longPressDestinationEnabled"] as? Boolean
        if (longPress != null) longPressDestinationEnabled = longPress

        val distanceToOffRouteParam = arguments["distanceToOffRoute"] as? Double
        if (distanceToOffRouteParam != null) distanceToOffRoute = distanceToOffRouteParam

        val baseUrl = arguments["baseUrl"] as? String
        if (!baseUrl.isNullOrEmpty()) {
            try {
                // Validate URL format before assigning
                java.net.URL(baseUrl)
                this.customBaseUrl = baseUrl
            } catch (e: Exception) {
                Log.w(
                    Tag.FLUTTER_MAP_VIEW_FACTORY,
                    "Invalid url provided: ${e.message}, using default"
                )
            }
        }

        val trafficOptionsBefore = listOf(trafficEnabled, trafficRefreshIntervalMillis)
        val tollsBefore = tollsEnabled
        (arguments["traffic"] as? Boolean)?.let { trafficEnabled = it }
        (arguments["tolls"] as? Boolean)?.let { tollsEnabled = it }
        (arguments["trafficRefreshIntervalSeconds"] as? Number)?.let {
            trafficRefreshIntervalMillis = maxOf(MIN_TRAFFIC_REFRESH_SECONDS, it.toLong()) * 1000L
        }
        // Bật / tắt trạm thu phí: áp dụng ngay cho tuyến đang chọn / đang dẫn (trạm có sẵn từ response tuyến).
        if (tollsEnabled != tollsBefore) {
            if (tollsEnabled) showRouteTolls(currentRoute) else clearTolls()
        }
        // Đổi tuỳ chọn traffic giữa chuyến: áp dụng ngay (bật / tắt / chu kỳ mới).
        if (isRunning && trafficOptionsBefore != listOf(trafficEnabled, trafficRefreshIntervalMillis)) {
            if (!trafficEnabled) clearIncidents()
            restartTrafficRefresh()
        }
        (arguments["incidentAlerts"] as? Boolean)?.let { incidentAlerts = it }
        (arguments["incidentAlertDistance"] as? Number)?.toDouble()?.takeIf { it > 0 }?.let {
            incidentAlertDistance = it
        }

        val queryParams = arguments["queryParams"] as? Map<*, *>
        if (queryParams != null && queryParams.isNotEmpty()) {
            this.customQueryParams = queryParams.entries
                .filter { it.key != null && it.value != null }
                .associate { it.key.toString() to it.value.toString() }
        }

        val headers = arguments["headers"] as? Map<*, *>
        if (headers != null && headers.isNotEmpty()) {
            this.customHeaders = headers.entries
                .filter { it.key != null && it.value != null }
                .associate { it.key.toString() to it.value.toString() }
        }
    }

    override fun onMapReady(map: VietMapGL) {
        if (mapReadyResult != null) {
            mapReadyResult!!.success(null)
            mapReadyResult = null
        }
        this.mapReady = true
        this.vietmapGL = map
        if (simulateRoute) {
            locationEngine = ReplayRouteLocationEngine()
        }
        // Wait for the style through getStyle() instead of setStyle()'s callback. The SDK
        // drops the setStyle() callback as soon as a style request fails, even when its
        // automatic retry loads the style a moment later, which left the map without the
        // location puck and the route layers. getStyle() callbacks stay queued until the
        // style has finished loading.
        vietmapGL?.setStyle(mapStyleURL?.let { Style.Builder().fromUri(it) })
        vietmapGL?.getStyle { style ->
            vietmapGL?.addOnMoveListener(object : OnMoveListener {
                override fun onMoveBegin(moveGestureDetector: MoveGestureDetector) {
                    isOverviewing = true
                    PluginUtilities.sendEvent(VietMapEvents.ON_MAP_MOVE)
                }

                override fun onMove(moveGestureDetector: MoveGestureDetector) {}
                override fun onMoveEnd(moveGestureDetector: MoveGestureDetector) {
                    PluginUtilities.sendEvent(VietMapEvents.ON_MAP_MOVE_END)
                }
            })


            val routeLineLayer = LineLayer("line-layer-id", "source-id")
            routeLineLayer.setProperties(
                lineWidth(9f),
                lineColor(Color.RED),
                lineCap(LINE_CAP_ROUND),
                lineJoin(LINE_JOIN_ROUND)
            )
            val firstSymbolId = findFirstSymbolLayerId(style)
            if (firstSymbolId != null) {
                style.addLayerBelow(routeLineLayer, firstSymbolId)
            } else {
                style.addLayer(routeLineLayer)
            }
            enableLocationComponent(style)
            initMapRoute()

            context.addDestinationIconSymbolLayer(style)
            // Snap-to-road for the off-route display fallback queries this style's road layers.
            roadSnapper.bind(map, style)
        }

        //        mapView?.setOnTouchListener(this)
        if (longPressDestinationEnabled) vietmapGL?.addOnMapLongClickListener(this)



        if (initialLatitude != null && initialLongitude != null) {
            // println("MoveCamera5")

            moveCamera(

                LatLng(
                    initialLatitude!!,
                    initialLongitude!!
                ), null
            )
        }
        vietmapGL!!.setOnMarkerClickListener { marker ->
            PluginUtilities.sendEvent(VietMapEvents.MARKER_CLICKED, "{\'markerId\':${marker.id}}")
            return@setOnMarkerClickListener true
        }
        PluginUtilities.sendEvent(VietMapEvents.MAP_READY)
    }

    private fun initMapRoute() {
        if (vietmapGL != null) {
            val routeStyleRes = ThemeSwitcher.retrieveNavigationViewStyle(
                mapView!!.context,
                vn.vietmap.services.android.navigation.R.attr.navigationViewRouteStyle
            )
            // Dynamically find the first SymbolLayer to place route below.
            // Passing null lets the SDK's findRouteBelowLayerId() handle it
            // automatically, finding the last non-SymbolLayer for proper ordering.
            belowLayerId = vietmapGL?.style?.let { findFirstSymbolLayerId(it) }
            // Not subscribed to `navigation`: the factory feeds the route line itself with
            // the snapped location (see onProgressChange) — the SDK would hand it raw GPS.
            navigationMapRoute =
                NavigationMapRoute(
                    null,
                    mapView!!,
                    vietmapGL!!,
                    routeStyleRes,
                    belowLayerId
                )
        }

        navigationMapRoute?.setOnRouteSelectionChangeListener {
            routeClicked = true

            currentRoute = it

            // Position in directionsRoutes: progress is only handled for directionsRoutes[primaryRouteIndex],
            // and the native routeIndex is not filled in (it used to fall back to 0, the first route).
            primaryRouteIndex = directionsRoutes?.indexOf(it)?.takeIf { index -> index >= 0 } ?: 0
            if (isRunning) {
                // Stay on the driver: no overview flight while navigating.
                switchRouteInPlace(it)
                if (!isOverviewing) followUser(zoom, tilt)
            } else {
                val routePoints: List<Point> = routeShape(currentRoute)
                animateVietmapGLForRouteOverview(padding, routePoints)
                schedulePreviewTraffic()
            }
            PluginUtilities.sendEvent(
                VietMapEvents.ON_NEW_ROUTE_SELECTED, routeJsonWithIndex(it)
            )
        }

        vietmapGL?.addOnMapClickListener(this)
    }

    /**
     * Find the first SymbolLayer ID in the style.
     * Route layers should be inserted below this layer so they appear
     * above road/fill layers but below labels and POI icons.
     */
    private fun findFirstSymbolLayerId(style: Style): String? {
        for (layer in style.layers) {
            if (layer is SymbolLayer) {
                return layer.id
            }
        }
        return null
    }

    override fun onMapLongClick(point: LatLng): Boolean {
        val pointf = vietmapGL!!.projection.toScreenLocation(point)
        if (wayPoints.size == 2) {
            wayPoints.clear()
        }
        PluginUtilities.sendEvent(
            VietMapEvents.ON_MAP_LONG_CLICK,

            "{\"latitude\":${point.latitude},\"longitude\":${point.longitude},\"x\":${pointf.x},\"y\":${pointf.y}}"
        )
        return false
    }

    private fun Context.addDestinationIconSymbolLayer(loadedMapStyle: Style) {
        val geoJsonSource = GeoJsonSource("destination-source-id")
        loadedMapStyle.addSource(geoJsonSource)

        val destinationSymbolLayer =
            SymbolLayer("destination-symbol-layer-id", "destination-source-id")
        destinationSymbolLayer.withProperties(
            iconImage("destination-icon-id"), iconAllowOverlap(true), iconIgnorePlacement(true)
        )
        loadedMapStyle.addLayer(destinationSymbolLayer)
    }

    private fun getRoute(
        context: Context,
        isStartNavigation: Boolean,
        bearing: Float?,
        profile: String,
        vehicleParams: Map<String, String>,
        isFromReroute: Boolean = false
    ) {

        if (!PluginUtilities.isNetworkAvailable(context)) {
            // Release the reroute latch too, or no later off-route could ever reroute.
            isBuildingRoute = false
            if (isFromReroute) traceReroute("failed", "offline")
            PluginUtilities.sendEvent(
                VietMapEvents.ROUTE_BUILD_FAILED, "No Internet Connection"
            )
            return
        }

        PluginUtilities.sendEvent(VietMapEvents.ROUTE_BUILDING)

        // Captured now so a setOptions call while this request is in flight cannot mix targets.
        val viaGateway = usesGateway()
        val base = routeBaseUrl()
        val builder = buildRequestGettingRoute(bearing, isFromReroute, profile, base)
        // Trạm thu phí của từng tuyến trong response, đọc và đặt lên tuyến trong interceptor (luồng OkHttp),
        // dùng ở onResponse.
        var responseTolls: Map<String, RouteTollStations>? = null

        builder.interceptor { chain ->
            val originRequest = chain.request()
            val requestBuilder = originRequest.newBuilder()

            customHeaders?.forEach { (key, value) ->
                try {
                    requestBuilder.addHeader(key, value)
                } catch (e: Exception) {
                    Log.e(Tag.FLUTTER_MAP_VIEW_FACTORY, "${e.message}", e)
                }
            }

            // Directions v6, always with the SDK's default params (`annotations`, `mode`; also in the
            // gateway's parameters, built from this URL); an app query param of the same name wins.
            val urlBuilder = DirectionsRequest
                .toV6(originRequest.url, customQueryParams?.keys ?: emptySet())
                .newBuilder()
            customQueryParams?.forEach { (key, value) ->
                try {
                    urlBuilder.addQueryParameter(key, value)
                } catch (e: Exception) {
                    Log.e(Tag.FLUTTER_MAP_VIEW_FACTORY, "${e.message}", e)
                }
            }
            // set (not add) so a vehicle value wins over a same-named custom query param.
            vehicleParams.forEach { (key, value) -> urlBuilder.setQueryParameter(key, value) }

            val routeUrl = urlBuilder.build()
            RequestLog.route(
                isAppDebuggable(),
                "${if (isFromReroute) "reroute" else "build"} $profile ${if (viaGateway) "POST" else "GET"}",
                // Via the gateway this is the GET equivalent of the POST body (gateway + subpath + parameters).
                routeUrl.toString(),
            )
            val response = if (viaGateway) {
                // Same request, re-sent as the gateway's POST {mapbox_subpath, parameters}.
                chain.proceed(toGatewayRequest(requestBuilder, routeUrl, base))
            } else {
                chain.proceed(requestBuilder.url(routeUrl).build())
            }
            // The SDK's route model has no `tolls`: read them from the body, which Retrofit still parses.
            if (response.isSuccessful) responseTolls = runCatching {
                RouteTolls.byGeometry(response.peekBody(Long.MAX_VALUE).charStream())
            }.getOrNull()
            response
        }

        builder.build().getRoute(object : Callback<DirectionsResponse> {
            override fun onResponse(
                call: Call<DirectionsResponse>, response: Response<DirectionsResponse>,
            ) {
                if (!response.isSuccessful) {
                    isBuildingRoute = false
                    if (isFromReroute) traceReroute("failed", "http ${response.code()}")
                    val message = extractErrorMessage(response)
                    PluginUtilities.sendEvent(VietMapEvents.ROUTE_BUILD_FAILED, message)
                    return
                }

                if (isFromReroute && !isNavigationInProgress) {
                    // Navigation ended (arrival or stop) while the reroute was in flight.
                    isBuildingRoute = false
                    return
                }

                // The API reports errors such as NoRoute or ZERO_RESULTS with HTTP 200: pass on its message.
                val body = response.body()
                val routes = body?.routes()
                if (routes.isNullOrEmpty() || DirectionsRequest.isFailure(
                        body?.code(),
                        routes.size
                    )
                ) {
                    isBuildingRoute = false
                    if (isFromReroute) traceReroute(
                        "failed",
                        body?.code()?.takeIf { it != "Ok" } ?: "no route")
                    PluginUtilities.sendEvent(
                        VietMapEvents.ROUTE_BUILD_FAILED,
                        DirectionsRequest.failureMessage(body?.code(), body?.message())
                    )
                    return
                }

                if (isFromReroute) traceReroute("response")
                // A new route build starts on the first route, the one the map draws as selected below; a route
                // picked on a previous preview no longer applies.
                if (!isFromReroute) primaryRouteIndex = 0
                directionsRoutes = routes
                routeTolls = responseTolls ?: emptyMap()
                currentRoute = if (routes.size <= primaryRouteIndex) routes[0]
                else routes[primaryRouteIndex]

                PluginUtilities.sendEvent(VietMapEvents.ROUTE_BUILT, "${currentRoute?.toJson()}")

                if (navigationMapRoute != null) {
                    navigationMapRoute?.removeRoute()
                } else {
                    val routeStyleRes = ThemeSwitcher.retrieveNavigationViewStyle(
                        mapView!!.context,
                        vn.vietmap.services.android.navigation.R.attr.navigationViewRouteStyle
                    )
                    navigationMapRoute = NavigationMapRoute(
                        null, mapView!!, vietmapGL!!, routeStyleRes, belowLayerId
                    )
                }

                if (routes.size > 1) {
                    navigationMapRoute?.addRoutes(directionsRoutes!!)
                } else {
                    navigationMapRoute?.addRoute(currentRoute)
                }

                roadSnapper.setRoute(currentRoute?.geometry())
                isBuildingRoute = false

                // Reroute while the session runs: swap the route on the live session —
                // no stop/start, no overview flight, the banner never goes blank.
                if (isFromReroute && isRunning) {
                    currentRoute?.let { switchRouteInPlace(it) }
                    traceReroute("applied")
                    return
                }

                val routePoints: List<Point> = routeShape(currentRoute)
                animateVietmapGLForRouteOverview(padding, routePoints)

                if (isNavigationInProgress || isStartNavigation) {
                    startNavigation()
                } else {
                    schedulePreviewTraffic()
                }
            }

            override fun onFailure(call: Call<DirectionsResponse?>, throwable: Throwable) {
                isBuildingRoute = false
                // The class only: a message may carry the request URL.
                if (isFromReroute) traceReroute("failed", throwable.javaClass.simpleName)
                PluginUtilities.sendEvent(
                    VietMapEvents.ROUTE_BUILD_FAILED,
                    throwable.message?.replace("\"", "'") ?: "Request failed"
                )
            }
        })
    }

    /**
     * JSON của [route] cho `onNewRouteSelected`, kèm `routeIndex` = vị trí của tuyến trong response
     * (SDK native không điền), trùng với `RouteTolls.routeIndex`.
     */
    private fun routeJsonWithIndex(route: DirectionsRoute): String {
        val json = JsonParser.parseString(route.toJson()).asJsonObject
        val index = directionsRoutes?.indexOf(route) ?: -1
        if (index >= 0) json.addProperty("routeIndex", index.toString())
        return json.toString()
    }

    /** API traffic chỉ cấp kẹt xe / đoạn cấm / sự cố: trạm thu phí lấy từ response tuyến ([showRouteTolls]). */
    private val isTrafficRequested: Boolean get() = trafficEnabled

    /** Gọi API traffic ngay cho tuyến đang dẫn rồi theo chu kỳ; kết quả đang chờ của tuyến cũ bị bỏ. */
    private fun restartTrafficRefresh() {
        stopTrafficRefresh()
        if (isTrafficRequested && isRunning && !isDisposed) trafficRefreshHandler.post(
            trafficRefreshTask
        )
    }

    /** Dừng gọi API: chu kỳ khi dẫn đường, lần gọi đang chờ / đang chạy của màn xem tuyến; kết quả còn về bị bỏ. */
    private fun stopTrafficRefresh() {
        trafficRefreshGeneration++
        trafficRefreshHandler.removeCallbacks(trafficRefreshTask)
        trafficRefreshHandler.removeCallbacks(previewTrafficTask)
        previewTrafficCall?.cancel()
        previewTrafficCall = null
    }

    /**
     * Màn xem tuyến (chưa dẫn đường): vẽ / báo ngay trạm thu phí của tuyến đang chọn, rồi gọi API traffic cho
     * tuyến đó sau [PREVIEW_TRAFFIC_DEBOUNCE_MILLIS]. Chọn tuyến khác trong lúc chờ / lúc API đang chạy thì lần
     * trước bị huỷ: chọn nhanh liên tục chỉ gửi tuyến cuối. Dữ liệu của tuyến trước được xoá ngay. Không gọi
     * lại theo chu kỳ.
     */
    private fun schedulePreviewTraffic() {
        if (isRunning) return
        stopTrafficRefresh()
        // The new route's toll stations replace the previous ones (no `null` in between).
        resetIncidentOverlays()
        showRouteTolls(currentRoute)
        if (isTrafficRequested && !isDisposed && currentRoute != null) {
            trafficRefreshHandler.postDelayed(previewTrafficTask, PREVIEW_TRAFFIC_DEBOUNCE_MILLIS)
        }
    }

    /** Một lần gọi API cho tuyến đang chọn ở màn xem tuyến: cửa sổ tính từ đầu tuyến. */
    private fun fetchPreviewTraffic() {
        if (isRunning || isDisposed || !isTrafficRequested) return
        val route = currentRoute ?: return
        if (!RouteTrafficApi.supportsProfile(profile)) return
        val (line, cum) = routeLine(route) ?: return
        val to = RouteTrafficApi.windowEnd(cum, 0) ?: return
        val generation = trafficRefreshGeneration
        previewTrafficCall =
            routeTraffic.fetch(RouteTrafficApi.URL, line, cum, 0, to, "preview") { update ->
                Handler(Looper.getMainLooper()).post {
                    // Đã chọn tuyến khác / xoá tuyến / bắt đầu dẫn đường trong lúc chờ API.
                    if (generation != trafficRefreshGeneration || isDisposed || isRunning || currentRoute !== route) {
                        return@post
                    }
                    previewTrafficCall = null
                    if (update != null) applyTrafficUpdate(
                        route,
                        line,
                        cum,
                        update,
                        navigating = false
                    )
                }
            }
    }

    /** Hình học [route] (polyline6) và chiều dài cộng dồn tới từng đỉnh; null khi không đọc được. */
    private fun routeLine(route: DirectionsRoute): Pair<List<Point>, DoubleArray>? {
        val geometry = route.geometry() ?: return null
        val line =
            runCatching { PolylineUtils.decode(geometry, ROUTE_GEOMETRY_PRECISION) }.getOrNull()
                ?: return null
        if (line.size < 2) return null
        return line to RouteTrafficApi.cumulativeLengths(line)
    }

    private fun postTrafficRefresh(delayMillis: Long) {
        trafficRefreshHandler.removeCallbacks(trafficRefreshTask)
        if (isTrafficRequested && isRunning && !isDisposed) {
            trafficRefreshHandler.postDelayed(trafficRefreshTask, delayMillis)
        }
    }

    /**
     * Một lần gọi API traffic: gửi phần tuyến từ vị trí hiện tại tới tối đa
     * [RouteTrafficApi.MAX_WINDOW_METERS] phía trước. Khi SDK chưa chạy trên tuyến này (vừa bắt đầu / vừa
     * đổi tuyến) hoặc đang lệch tuyến / dựng lại tuyến thì thử lại sau [TRAFFIC_RETRY_MILLIS], không gọi API.
     */
    private fun refreshTraffic() {
        if (!isRunning || isDisposed || !isTrafficRequested) return
        val route = currentRoute ?: return
        if (!RouteTrafficApi.supportsProfile(profile)) return
        if (!isRefreshableRoute(route)) {
            postTrafficRefresh(TRAFFIC_RETRY_MILLIS)
            return
        }
        postTrafficRefresh(trafficRefreshIntervalMillis)
        val (line, cum) = routeLine(route) ?: return
        val from = RouteTrafficApi.vertexAt(cum, alongOnLine(route, cum.last()))
        val to = RouteTrafficApi.windowEnd(cum, from) ?: return
        val generation = trafficRefreshGeneration
        routeTraffic.fetch(
            RouteTrafficApi.URL,
            line,
            cum,
            from,
            to,
            "navigation"
        ) { update ->
            if (update == null) return@fetch
            Handler(Looper.getMainLooper()).post {
                // Tuyến đã đổi / dừng dẫn đường / bắt đầu lệch tuyến trong lúc chờ API.
                if (generation != trafficRefreshGeneration || isDisposed || !isRunning ||
                    currentRoute !== route || !isRefreshableRoute(route)
                ) return@post
                applyTrafficUpdate(route, line, cum, update)
            }
        }
    }

    /**
     * [route] dùng được: SDK đang dẫn đường đúng tuyến này (không phải tuyến `currentRoute` vừa nhảy sang
     * mà SDK chưa nhận) và không đang lệch tuyến / dựng lại tuyến.
     */
    private fun isRefreshableRoute(route: DirectionsRoute): Boolean =
        !isBuildingRoute && !offRouteGate.isOffRoute && routeProgress?.directionsRoute() == route

    /** Quãng đã đi trên hình học [route] (m): quãng của SDK tính theo chiều dài API, quy sang [lineLength]. */
    private fun alongOnLine(route: DirectionsRoute, lineLength: Double): Double {
        val progress = routeProgress ?: return 0.0
        val distance = route.distance()
        return if (distance > 0) progress.distanceTraveled() * lineLength / distance else 0.0
    }

    /**
     * Vẽ / báo dữ liệu một lần gọi API: đoạn cấm / sự cố, rồi màu kẹt xe (đổi `currentRoute`).
     *
     * @param navigating false ở màn xem tuyến: tính từ đầu tuyến và không cảnh báo sự cố
     */
    private fun applyTrafficUpdate(
        route: DirectionsRoute,
        line: List<Point>,
        cum: DoubleArray,
        update: TrafficUpdate,
        navigating: Boolean = true,
    ) {
        // routeProgress may still hold the previous trip on the preview.
        val along = if (navigating) alongOnLine(route, cum.last()) else 0.0
        // Distances sent to Dart in the unit of RouteProgressEvent.distanceTraveled (route.distance()).
        val scale =
            if (cum.last() > 0 && route.distance() > 0) route.distance() / cum.last() else 1.0
        if (!trafficEnabled) return
        trafficLineLength = cum.last()
        routeClosures = RouteTrafficApi.closuresAhead(update.closures, along)
        routeIncidents = RouteTrafficApi.incidentsAhead(update.incidents, along)
        routeIncidentLayer.show(routeClosures, routeIncidents)
        if (navigating) alertIncidents(along, scale)
        val previous = route.legs()?.firstOrNull()?.annotation()?.congestion()
        val congestion = RouteTrafficApi.mergeCongestion(previous, line.size - 1, update)
        if (congestion != previous) applyRefreshedCongestion(route, congestion, navigating)
    }

    /**
     * Vẽ trạm thu phí của [route] (từ response tuyến, cả tuyến) và báo Dart (`currentRouteTollsChanged`) khi
     * app bật `TrafficOptions.tolls`. Không biết trạm của [route] (response không có `tolls`): xoá trạm đang
     * vẽ và báo chưa biết nếu đã báo trạm.
     */
    private fun showRouteTolls(route: DirectionsRoute?) {
        if (!tollsEnabled) return
        val tolls = route?.geometry()?.let { routeTolls[it] }
        if (route == null || tolls == null) {
            clearTolls()
            return
        }
        // Distances sent to Dart in the unit of RouteProgressEvent.distanceTraveled (route.distance()).
        val scale =
            if (tolls.lineLength > 0 && route.distance() > 0) route.distance() / tolls.lineLength else 1.0
        tollStationLayer.show(tolls.stations)
        PluginUtilities.sendEvent(
            VietMapEvents.CURRENT_ROUTE_TOLLS_CHANGED,
            RouteTolls.eventJson(directionsRoutes?.indexOf(route)?.takeIf { it >= 0 } ?: 0, tolls.stations, scale)
        )
        tollsReported = true
    }

    /** Theo tiến độ: bỏ đoạn cấm / sự cố xe đã đi qua khỏi bản đồ, rồi cảnh báo sự cố đã tới gần. */
    private fun updateIncidents(progress: RouteProgress) {
        if (routeIncidents.isEmpty() || trafficLineLength <= 0) return
        val distance = progress.directionsRoute().distance()
        if (distance <= 0) return
        val along = progress.distanceTraveled() * trafficLineLength / distance
        if (routeIncidents.any { it.distanceToEnd <= along } || routeClosures.any { it.distanceToEnd <= along }) {
            routeClosures = RouteTrafficApi.closuresAhead(routeClosures, along)
            routeIncidents = RouteTrafficApi.incidentsAhead(routeIncidents, along)
            routeIncidentLayer.show(routeClosures, routeIncidents)
        }
        alertIncidents(along, distance / trafficLineLength)
    }

    /**
     * Gọi `routeIncidentsAhead` cho cụm sự cố gần nhất đã vào khoảng [incidentAlertDistance] và chưa cảnh báo
     * (khi app bật `incidentAlerts`). Mỗi lần một cụm: cụm sau (nếu cũng tới) được báo ở lần tiến độ sau.
     *
     * @param along quãng đã đi trên hình học tuyến (m)
     * @param scale quy mét trên hình học sang đơn vị quãng đường của tuyến
     */
    private fun alertIncidents(along: Double, scale: Double) {
        if (!incidentAlerts || routeIncidents.isEmpty() || scale <= 0) return
        val cluster = RouteTrafficApi.nextIncidentAlert(
            routeIncidents, along, incidentAlertDistance / scale, alertedIncidents,
        ) ?: return
        cluster.forEach { alertedIncidents.add(it.key) }
        PluginUtilities.sendEvent(
            VietMapEvents.ROUTE_INCIDENTS_AHEAD,
            RouteTrafficApi.incidentsEventJson(cluster, along, scale)
        )
    }

    /** Xoá đoạn cấm, sự cố và trạm thu phí đang vẽ (tuyến đổi, dừng dẫn đường); đã báo trạm thì báo xoá. */
    private fun resetTrafficOverlays() {
        resetIncidentOverlays()
        clearTolls()
    }

    /** Xoá đoạn cấm / sự cố đang vẽ khi tuyến đổi; trạm thu phí do [showRouteTolls] thay. */
    private fun resetIncidentOverlays() {
        clearIncidents()
        trafficLineLength = 0.0
    }

    private fun clearIncidents() {
        routeClosures = emptyList()
        routeIncidents = emptyList()
        routeIncidentLayer.clear()
    }

    private fun clearTolls() {
        tollStationLayer.clear()
        if (tollsReported) {
            tollsReported = false
            PluginUtilities.sendEvent(
                VietMapEvents.CURRENT_ROUTE_TOLLS_CHANGED,
                RouteTolls.eventJson(0, null)
            )
        }
    }

    /**
     * Thay kẹt xe của [route] (dồn ở leg đầu: route line Android đánh chỉ số kẹt theo hình học cả tuyến)
     * bằng [congestion] mà không dựng lại phiên: cùng hình học nên SDK coi là cùng tuyến
     * (`RouteUtils.isNewRoute` so geometry) và giữ nguyên tiến độ. Ở màn xem tuyến ([navigating] false) chỉ
     * thay tuyến và vẽ lại; bắt đầu dẫn đường trên tuyến này thì đã có sẵn màu kẹt xe.
     */
    private fun applyRefreshedCongestion(
        route: DirectionsRoute,
        congestion: List<String>,
        navigating: Boolean
    ) {
        val legs = route.legs()?.takeIf { it.isNotEmpty() } ?: return
        val first = legs[0]
        val annotation =
            (first.annotation()?.toBuilder() ?: LegAnnotation.builder()).congestion(congestion)
                .build()
        val refreshed = route.toBuilder()
            .legs(listOf(first.toBuilder().annotation(annotation).build()) + legs.drop(1))
            .build()
        // Progress chỉ được xử lý khi tuyến của SDK bằng tuyến trong directionsRoutes: thay cả hai.
        if (navigating) {
            try {
                navigation?.startNavigation(refreshed)
            } catch (e: Exception) {
                Log.e(Tag.FLUTTER_MAP_VIEW_FACTORY, "Traffic not applied: ${e.message}", e)
                return
            }
        }
        directionsRoutes = directionsRoutes?.map { if (it == route) refreshed else it }
        currentRoute = refreshed
        val others = directionsRoutes?.filter { it != refreshed } ?: emptyList()
        if (others.isEmpty()) navigationMapRoute?.addRoute(refreshed)
        else navigationMapRoute?.addRoutes(listOf(refreshed) + others)
    }

    private fun buildRequestGettingRoute(
        bearing: Float?,
        isFromReroute: Boolean,
        profile: String,
        baseUrl: String
    ): Builder {
        // Build the route request with profile is one of "motorcycle", "driving-traffic", "walking",
        // "cycling", "truck", "container" (vehicle parameters are added by the interceptor in getRoute)
        val builder = NavigationRoute.builder(activity)
            .apikey(apikey ?: "")
            .alternatives(true)
            .profile(profile)
            .baseUrl(baseUrl)
        if (isFromReroute && bearing != null) {
            // Start the new route in the direction the car is already moving.
            builder.origin(originPoint!!, bearing.toDouble(), REROUTE_BEARING_TOLERANCE_DEGREES)
                .destination(destinationPoint!!)
        } else {
            builder.origin(originPoint!!).destination(destinationPoint!!)
        }

        // Only add waypoints that haven't been visited yet.
        // wayPoints layout: [origin, wp1, wp2, ..., destination]
        // completedWaypointIndex tracks how many intermediate waypoints are done.
        val firstRemainingIdx = 1 + completedWaypointIndex
        for (i in firstRemainingIdx until wayPoints.size - 1) {
            builder.addWaypoint(wayPoints[i])
        }

        return builder
    }

    /**
     * Base the route request is built on: the app's `baseUrl`, else the MapZone gateway.
     * Ends with "/" because Retrofit requires it for a base with a path.
     */
    private fun routeBaseUrl(): String {
        val base = customBaseUrl ?: MAP_ZONE_BASE_URL
        return if (base.endsWith("/")) base else "$base/"
    }

    /** Whether route requests go to the MapZone gateway as a POST: the app set no `baseUrl`. */
    private fun usesGateway(): Boolean = customBaseUrl == null

    /** Turns the built GET route request into the MapZone gateway call ([DirectionsRequest.gatewayBody]). */
    private fun toGatewayRequest(
        requestBuilder: okhttp3.Request.Builder,
        routeUrl: HttpUrl,
        baseUrl: String
    ): okhttp3.Request = requestBuilder
        .url(DirectionsRequest.gatewayTarget(baseUrl))
        .post(
            DirectionsRequest.gatewayBody(routeUrl, baseUrl)
                .toRequestBody("application/json; charset=utf-8".toMediaType())
        )
        .build()

    /** Reads `vehicleParams` sent by buildRoute / buildAndStartNavigation (empty when absent). */
    private fun parseVehicleParams(arguments: Map<*, *>): Map<String, String> {
        val params = arguments["vehicleParams"] as? Map<*, *> ?: return emptyMap()
        return params.entries
            .filter { it.key != null && it.value != null }
            .associate { it.key.toString() to it.value.toString() }
    }

    private fun isAppDebuggable(): Boolean =
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun extractErrorMessage(response: Response<DirectionsResponse>): String {
        val raw = try {
            response.errorBody()?.string()
        } catch (_: Exception) {
            null
        }
        if (raw.isNullOrEmpty()) return response.message()

        // Try JSON first
        try {
            val json = JSONObject(raw)
            val msg = json.optString("message", null)
                ?: json.optString("error", null)
                ?: json.optString("error_description", null)
            if (!msg.isNullOrEmpty()) return msg
        } catch (e: Exception) {
            // Not JSON, will try to clean as plain text below
            Log.w(Tag.FLUTTER_MAP_VIEW_FACTORY, "${e.message}")
        }

        // Non-JSON (HTML, plain text) — strip tags, trim, truncate
        val cleaned = raw.replace(Regex("<[^>]*>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.length > 200) cleaned.take(200) + "…" else cleaned
    }

    private fun moveCameraToOriginOfRoute() {
        currentRoute?.let {
            try {
                val originCoordinate = it.routeOptions()?.coordinates()?.get(0)
                originCoordinate?.let {
                    val location = LatLng(originCoordinate.latitude(), originCoordinate.longitude())
                    // println("MoveCamera1")
                    moveCamera(location, null)
                }
            } catch (e: java.lang.Exception) {
                Timber.i(String.format("moveCameraToOriginOfRoute, %s", "Error: ${e.message}"))
            }
        }
    }

    //    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
    //        mapView?.onCreate(savedInstanceState)
    //
    //    }


    override fun onCreate(owner: LifecycleOwner) {

        if (disposed) {
            return
        }
        mapView?.onCreate(null)
    }

    override fun onStart(owner: LifecycleOwner) {
        if (disposed) {
            return
        }

        //        if (!isMapViewStarted) {
        mapView?.onStart()
        isMapViewStarted = true
        //        }
    }

    override fun onResume(owner: LifecycleOwner) {

        if (disposed) {
            return
        }
        mapView?.onResume()

    }

    override fun onPause(owner: LifecycleOwner) {

        if (disposed) {
            return
        }
        mapView?.onPause()
    }

    override fun onStop(owner: LifecycleOwner) {

        if (disposed) {
            return
        }
        mapView?.onStop()
    }


    private fun destroyMapViewIfNecessary() {

        if (mapView == null) {
            return
        }
        stopTrace()
        releaseCapturer()
        mapView?.onStop()
        mapView?.onDestroy()

        mapView = null
    }

    private fun releaseCapturer() {
        mapViewCapturer?.release()
        mapViewCapturer = null
    }

    override fun onDestroy(owner: LifecycleOwner) {

        owner.lifecycle.removeObserver(this)
        if (disposed) {
            return
        }
        destroyMapViewIfNecessary()
    }

    fun init() {

        mapView = MapView(context, options)

        lifecycleProvider?.getVietMapLifecycle()?.addObserver(this)

        locationEngine = if (simulateRoute) {
            ReplayRouteLocationEngine()
        } else {
            LocationEngineProvider.getBestLocationEngine(context)
        }
        navigation = VietmapNavigation(
            context, navigationOptions, locationEngine!!
        )
        methodChannel.setMethodCallHandler(this)
        mapView?.getMapAsync(this)
        mapView?.addOnDidFinishRenderingMapListener {
            PluginUtilities.sendEvent(
                VietMapEvents.ON_MAP_RENDERED
            )
        }
        voiceManager.navigationLanguage = navigationLanguage
        voiceManager.configure()

    }


    override fun onProgressChange(location: Location, routeProgress: RouteProgress) {
        lastProgressTimestamp = System.currentTimeMillis()
        val startedNanos = System.nanoTime()
        NavTrace.logFix(location) {}
        val raw = location.toFix()

        // --- Detect stuck GPS ---
        if (!isNavigationCanceled && isNavigationInProgress && !isBuildingRoute) {
            if (gpsTracker.detectGpsStuck(raw) && gpsTracker.isStuckBeyondLimit) {
                attemptEngineRecovery(location)
            }
        }

        if (!isNavigationCanceled) {
            try {
                val noRoutes: Boolean = directionsRoutes?.isEmpty() ?: true

                val safeRouteIndex =
                    if ((directionsRoutes?.size ?: 0) <= primaryRouteIndex) 0 else primaryRouteIndex
                val newCurrentRoute: Boolean =
                    if (noRoutes) false else !routeProgress.directionsRoute()
                        .equals(directionsRoutes?.get(safeRouteIndex))
                val isANewRoute: Boolean = noRoutes || newCurrentRoute
                if (!isANewRoute) {
                    this.routeProgress = routeProgress
                    distanceRemaining = routeProgress.distanceRemaining()
                    durationRemaining = remainingTime.estimate(
                        distanceRemaining = routeProgress.distanceRemaining(),
                        sdkDurationSeconds = routeProgress.durationRemaining(),
                        nowMillis = SystemClock.elapsedRealtime(),
                    )

                    // Keep drawing while a reroute request is in flight: the location
                    // component has no engine of its own during navigation, so skipping
                    // this would freeze the dot for the whole network round trip.
                    if (!isDisposed) {
                        val snappedLocation = processLocation(location, raw, routeProgress)
                        // After the off-route gate has been updated for this tick: the route
                        // line reads the gate state through setRouteLineUpdateEnabled.
                        navigationMapRoute?.onProgressChange(snappedLocation, routeProgress)
                        updateIncidents(routeProgress)
                        PluginUtilities.sendEvent(
                            VietMapRouteProgressEvent(
                                routeProgress, location, snappedLocation, durationRemaining
                            )
                        )
                    }

                    if (!isRefreshing) {
                        isRefreshing = true
                    }
                }
                handleProgressChange(routeProgress, location)
                NavTrace.log("tick") {
                    addProperty("ft", location.time)
                    addProperty("ms", (System.nanoTime() - startedNanos) / 1_000 / 1_000.0)
                    // A tick of the route being replaced draws nothing.
                    addProperty("stale", isANewRoute)
                }
                checkPendingArrival(location, routeProgress)
            } catch (e: java.lang.Exception) {
                Log.e(Tag.FLUTTER_MAP_VIEW_FACTORY, "${e.message}", e)
            }
        }
    }

    /**
     * One tick of location handling: snap onto the current + upcoming step, update the
     * off-route gate, pick the location to draw and detect wrong-way driving.
     *
     * @return the snapped location (raw when the step geometry can't be snapped onto),
     *   used for the route line and the progress event.
     */
    private fun processLocation(
        location: Location,
        raw: LocationFix,
        progress: RouteProgress,
    ): Location {
        val snap = snapToSteps(raw, progress)
        if (snap == null) {
            // Snapping failed: the distance would read 0 and the gate would take it as
            // "back on route", so skip the gate entirely and draw the raw fix.
            pushUserLocation(raw, location)
            return location
        }
        val snappedLocation = Location(location).also {
            it.latitude = snap.latitude
            it.longitude = snap.longitude
            it.bearing = snap.bearingDegrees
        }

        offRouteGate.onProgress(
            latitude = raw.point.lat,
            longitude = raw.point.lng,
            distanceFromRouteMeters = snap.distanceMeters,
            userBearingDegrees = raw.bearingDegrees,
            routeBearingDegrees = snap.bearingDegrees,
            speedMetersPerSecond = raw.speedMetersPerSecond,
            accuracyMeters = raw.accuracyMeters,
            isRoundabout = isRoundabout(progress, snap),
        )
        // The only thing that freezes the route line is a confirmed off-route episode.
        navigationMapRoute?.setRouteLineUpdateEnabled(!offRouteGate.isOffRoute)

        gpsTracker.detectBearingDivergence(
            userBearingDegrees = raw.bearingDegrees,
            routeBearingDegrees = snap.bearingDegrees,
            accuracyMeters = raw.accuracyMeters,
        )
        val display = gpsTracker.blend(
            raw = raw,
            snapped = snappedLocation.toFix(),
            distanceFromRouteMeters = snap.distanceMeters,
        )
        val displayFix = if (display.isRawFallback) {
            roadSnapper.snapToNearestRoad(display.fix) ?: display.fix
        } else {
            display.fix
        }
        pushUserLocation(displayFix, location)

        detectWrongWay(raw, snap)
        return snappedLocation
    }

    /**
     * The route's actual shape, for fitting the camera. `routeOptions().coordinates()`
     * are only the requested waypoints — a camera fitted to them cuts off any part of
     * the road that bends outside their bounding box. Falls back to the waypoints when
     * the route carries no geometry.
     */
    private fun routeShape(route: DirectionsRoute?): List<Point> {
        val geometry = route?.geometry()
        if (!geometry.isNullOrBlank()) {
            val shape = runCatching {
                LineString.fromPolyline(geometry, ROUTE_GEOMETRY_PRECISION).coordinates()
            }.getOrNull()
            if (!shape.isNullOrEmpty()) return shape
        }
        return route?.routeOptions()?.coordinates().orEmpty()
    }

    /** Draws [fix], holding the last valid heading while the fix carries none. */
    private fun pushUserLocation(fix: LocationFix, template: Location) {
        fix.bearingDegrees?.let { heldBearing = it }
        val drawn = fix.toLocation(template, heldBearing)
        currentCenterPoint = CurrentCenterPoint(drawn.latitude, drawn.longitude, drawn.bearing)
        val locationComponent = vietmapGL?.locationComponent ?: return
        traceDraw(drawn, template)
        locationComponent.forceLocationUpdate(drawn)
    }

    private fun traceDraw(drawn: Location, template: Location) = NavTrace.log("draw") {
        addProperty("ft", template.time)
        addProperty("lat", drawn.latitude)
        addProperty("lng", drawn.longitude)
        if (drawn.hasBearing()) addProperty("brg", drawn.bearing)
        addProperty("off", offRouteGate.isOffRoute)
        addProperty("building", isBuildingRoute)
        addProperty("leftM", routeProgress?.distanceRemaining())
        addProperty("step", routeProgress?.currentLegProgress()?.stepIndex())
    }

    /**
     * Snaps [raw] onto the current step **and the next one** — see [StepSnapper] for why
     * the SDK's SnapToRoute (current step only) is not used. Null when the progress has
     * fewer than two vertices to snap onto.
     */
    private fun snapToSteps(raw: LocationFix, progress: RouteProgress): StepSnapper.Snap? {
        val points = StepSnapper.join(
            progress.currentStepPoints().orEmpty(),
            progress.upcomingStepPoints().orEmpty(),
        )
        return stepSnapper.snap(raw.point.lat, raw.point.lng, points)
    }

    private fun detectWrongWay(raw: LocationFix, snap: StepSnapper.Snap) {
        val userBearing = raw.bearingDegrees ?: return
        val triggered = wrongWayDetector.onLocation(
            userBearing = userBearing,
            routeBearing = snap.bearingDegrees,
            speedMetersPerSecond = raw.speedMetersPerSecond,
            accuracyMeters = raw.accuracyMeters,
        )
        if (!triggered) return
        val diff = abs(userBearing - snap.bearingDegrees) % 360
        val angleDiff = if (diff > 180) 360 - diff else diff
        voiceManager.voiceWrongWay()
        PluginUtilities.sendEvent(
            VietMapEvents.WRONG_WAY_DETECTED,
            "{\"latitude\":${raw.point.lat},\"longitude\":${raw.point.lng},\"userBearing\":$userBearing,\"routeBearing\":${snap.bearingDegrees},\"angleDiff\":$angleDiff}"
        )
    }

    /** State that belongs to one route: cleared on start and on every route swap. */
    private fun resetPerRouteState() {
        offRouteGate = distanceToOffRoute?.let { OffRouteGate(it) } ?: OffRouteGate()
        wrongWayDetector.reset()
        remainingTime.reset()
        navigationMapRoute?.setRouteLineUpdateEnabled(true)
        voiceManager.resetLastSpoken()
        lastAnnouncedStepDistanceThreshold = Double.MAX_VALUE
        isTurnViewActive = false
        // The pending arrival belongs to the old geometry; leg indexing restarts at 0.
        pendingArrivalPoint = null
        lastArrivedLegIndex = -1
    }

    /**
     * Puts [route] on the running session instead of stopping and restarting it: a
     * restart detaches every listener and recreates the location feed, leaving the
     * banner blank for a beat mid-drive. Used for reroute, faster route and picking
     * another route while navigating.
     */
    private fun switchRouteInPlace(route: DirectionsRoute) {
        currentRoute = route
        traceRoute("switch", route)
        resetPerRouteState()
        if (simulateRoute) {
            // The replay engine plays the route it was assigned; give it the new one.
            navigation?.locationEngine =
                ReplayRouteLocationEngine().also { it.assign(route) }
        }
        // Đoạn cấm / trạm thu phí của tuyến cũ không còn đúng: xoá sự cố, thay trạm bằng trạm của tuyến mới,
        // rồi gọi API ngay.
        resetIncidentOverlays()
        showRouteTolls(route)
        try {
            navigation?.startNavigation(route)
            restartTrafficRefresh()
        } catch (e: Exception) {
            Log.e(Tag.FLUTTER_MAP_VIEW_FACTORY, "In-place route switch failed: ${e.message}", e)
            // Cùng chuyến: sự cố đã cảnh báo không được cảnh báo lại sau khi dựng lại phiên.
            val alerted = alertedIncidents.toSet()
            finishNavigation(isOffRouted = true)
            startNavigation()
            alertedIncidents.addAll(alerted)
        }
    }

    /**
     * Attempt to recover from a stuck GPS engine.
     *
     * Safety measures:
     * 1. Max reset limit to prevent infinite loop (e.g., in tunnel/indoor)
     * 2. Skip if currently building route (avoid conflict with reroute flow)
     * 3. Re-attach all listeners after engine swap
     * 4. Verify new engine delivers location before considering success
     */
    private fun attemptEngineRecovery(lastKnownLocation: Location) {
        if (!gpsTracker.canAttemptRecovery) {
            gpsTracker.clearStuckCount()
            return
        }

        if (isBuildingRoute || isDisposed || isNavigationCanceled) {
            return
        }

        gpsTracker.onRecoveryPerformed()
        NavTrace.log("gpsRecovery") {}

        try {
            // 1. Detach listeners from navigation to prevent callbacks during swap
            navigation?.removeProgressChangeListener(this)
            navigation?.removeOffRouteListener(this)
            navigation?.removeMilestoneEventListener(this)

            // 2. Create fresh engine
            val newEngine = LocationEngineProvider.getBestLocationEngine(context)

            // 3. Swap engine on navigation
            locationEngine = newEngine
            navigation?.locationEngine = newEngine


            // 5. Re-attach listeners
            navigation?.addProgressChangeListener(this)
            navigation?.addOffRouteListener(this)
            navigation?.addMilestoneEventListener(this)

            // 7. Set a watchdog: if no progress callback within 10s after reset, log critical error
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isDisposed && !isNavigationCanceled && isNavigationInProgress) {
                    val timeSinceReset =
                        System.currentTimeMillis() - lastProgressTimestamp
                    if (lastProgressTimestamp == 0L || timeSinceReset > 8000) {
                        PluginUtilities.sendEvent(
                            VietMapEvents.NAVIGATION_CANCELLED
                        )
                    }
                }
            }, 10_000)

        } catch (e: Exception) {
            try {
                navigation?.addProgressChangeListener(this)
                navigation?.addOffRouteListener(this)
                navigation?.addMilestoneEventListener(this)
            } catch (reattachError: Exception) {
                Log.e(
                    Tag.FLUTTER_MAP_VIEW_FACTORY,
                    "Error re-attaching listeners after failed engine recovery: ${reattachError.message}",
                    reattachError
                )
            }
        }
    }


    fun snapLocationToClosestLatLng(targetLocation: LatLng, latLngList: List<LatLng>): LatLng? {
        var closestLatLng: LatLng? = null
        var closestDistance = Double.MAX_VALUE

        for (latLng in latLngList) {
            val distance = calculateHaversineDistance(targetLocation, latLng)
            if (distance < closestDistance) {
                closestDistance = distance
                closestLatLng = latLng
            }
        }

        return closestLatLng
    }

    private fun calculateHaversineDistance(point1: LatLng, point2: LatLng): Double {
        val lat1 = Math.toRadians(point1.latitude)
        val lon1 = Math.toRadians(point1.longitude)
        val lat2 = Math.toRadians(point2.latitude)
        val lon2 = Math.toRadians(point2.longitude)

        val dLat = lat2 - lat1
        val dLon = lon2 - lon1

        val a = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))

        // Radius of the Earth in kilometers (mean value)
        val earthRadius = 6371.0

        return earthRadius * c
    }

    /**
     * The SDK fires this densely and early — on real drives the median distance to the
     * route when it fired was 5 m. It is only a tick to ask [OffRouteGate] whether a
     * confirmed off-route episode has travelled far enough to reroute.
     */
    override fun userOffRoute(location: Location) {
        NavTrace.log("sdkOffRoute") { addProperty("ft", location.time) }
        if (isBuildingRoute || isNavigationCanceled) return
        val progress = routeProgress ?: return
        val raw = location.toFix()
        val snap = snapToSteps(raw, progress) ?: return

        val shouldReroute = offRouteGate.onOffRoute(
            latitude = raw.point.lat,
            longitude = raw.point.lng,
            userBearingDegrees = raw.bearingDegrees,
            routeBearingDegrees = snap.bearingDegrees,
            speedMetersPerSecond = raw.speedMetersPerSecond,
            accuracyMeters = raw.accuracyMeters,
        )
        if (!shouldReroute) return
        requestReroute(location, raw.bearingDegrees)
    }

    /** Reports off-route and builds a new route from [location], unless an alternative fits. */
    private fun requestReroute(location: Location, bearingDegrees: Float?) {
        // Driving on one of the alternative routes: switch to it instead of rerouting.
        if (!checkIfUserIsDrivingToOtherRoute(location)) {
            traceReroute("otherRoute")
            return
        }

        PluginUtilities.sendEvent(
            VietMapEvents.USER_OFF_ROUTE,
            "{\"latitude\":${location.latitude},\"longitude\":${location.longitude}}"
        )
        doOnNewRoute(Point.fromLngLat(location.longitude, location.latitude), bearingDegrees)
    }

    /**
     * Whether the maneuver at the snapped position is a roundabout, where the route
     * bends sharply within metres and raw GPS leaving the geometry is not getting lost.
     * Judged by the step that **contains the snap point**: the snap reaches the next
     * step before the SDK advances its step index.
     */
    private fun isRoundabout(progress: RouteProgress, snap: StepSnapper.Snap): Boolean {
        val leg = progress.currentLegProgress() ?: return false
        val onUpcomingStep = snap.segmentIndex >= progress.currentStepPoints().orEmpty().size - 1
        val step = if (onUpcomingStep) leg.upComingStep() else leg.currentStep()
        return isRoundaboutManeuver(step?.maneuver()?.type())
    }

    /**
     * Check if a maneuver type string represents a roundabout or rotary.
     * Matches: "roundabout", "exit roundabout", "rotary", "exit rotary", etc.
     */
    private fun isRoundaboutManeuver(type: String?): Boolean {
        if (type == null) return false
        return type.contains("roundabout", ignoreCase = true) ||
                type.contains("rotary", ignoreCase = true)
    }

    private fun checkIfUserIsDrivingToOtherRoute(location: Location): Boolean {
        directionsRoutes?.forEach {
            val coordinates = it.routeOptions()?.coordinates() ?: return@forEach
            snapLocationLatLng(
                location,
                coordinates
            ).let { snapLocation ->
                val distance: Double = calculateDistanceBetween2Point(location, snapLocation)
                if (distance < 30) {
                    if (it != currentRoute) {
                        currentRoute = it
                        // The session keeps the previous route: its closures / toll stations no longer apply,
                        // and traffic waits for the next route change.
                        resetTrafficOverlays()
                        PluginUtilities.sendEvent(
                            VietMapEvents.ON_NEW_ROUTE_SELECTED,
                            routeJsonWithIndex(it)
                        )
                        return false
                    }

                }
            }
        }
        return true
    }

    private fun snapLocationLatLng(location: Location, stepCoordinates: List<Point>): Location {
        val snappedLocation = Location(location)
        val locationToPoint = Point.fromLngLat(location.longitude, location.latitude)
        if (stepCoordinates.size > 1) {
            val feature = TurfMisc.nearestPointOnLine(locationToPoint, stepCoordinates)
            val point = feature.geometry() as? Point ?: return snappedLocation
            snappedLocation.longitude = point.longitude()
            snappedLocation.latitude = point.latitude()
        }
        return snappedLocation
    }

    private fun calculateDistanceBetween2Point(location1: Location, location2: Location): Double {
        val radius = 6371000.0 // meters

        val dLat = (location2.latitude - location1.latitude) * PI / 180.0
        val dLon = (location2.longitude - location1.longitude) * PI / 180.0

        val a =
            sin(dLat / 2.0) * sin(dLat / 2.0) + cos(location1.latitude * PI / 180.0) * cos(location2.latitude * PI / 180.0) * sin(
                dLon / 2.0
            ) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))

        return radius * c
    }

    /**
     * Check if the user is close enough to the pending arrival point.
     * Called from onProgressChange — fires exactly once per waypoint/destination.
     */
    private fun checkPendingArrival(location: Location, routeProgress: RouteProgress) {
        val arrivalPoint = pendingArrivalPoint ?: return
        if (!isNavigationInProgress || isNavigationCanceled) return

        val arrivalLocation = Location("").apply {
            latitude = arrivalPoint.latitude()
            longitude = arrivalPoint.longitude()
        }
        val distance = calculateDistanceBetween2Point(location, arrivalLocation)

        if (distance <= 15.0) {
            pendingArrivalPoint = null
            lastArrivedLegIndex = routeProgress.legIndex()
            val isFinalLeg = routeUtils.isLastLeg(routeProgress)

            if (isFinalLeg) {
                vietmapGL?.locationComponent?.locationEngine = locationEngine
                PluginUtilities.sendEvent(VietMapEvents.ON_ARRIVAL)
                finishNavigation()
            } else {
                completedWaypointIndex++
                PluginUtilities.sendEvent(
                    VietMapEvents.ON_WAYPOINT_ARRIVAL,
                    "{\"latitude\":${arrivalPoint.latitude()},\"longitude\":${arrivalPoint.longitude()}}"
                )
            }
        }
    }

    override fun onMilestoneEvent(
        routeProgress: RouteProgress, instruction: String, milestone: Milestone,
    ) {
        if (voiceManager.voiceInstructionsEnabled && milestone is VoiceInstructionMilestone) {
            val stepDistanceRemaining = routeProgress.currentLegProgress()
                ?.currentStepProgress()?.distanceRemaining() ?: 0.0

            // Only play start-of-step voice when the step is long enough (≥ 30m).
            // Short steps (alleys, quick turns) only get end-of-step announcement
            // from handleProgressChange() to avoid rapid-fire chatter.
            if (stepDistanceRemaining >= Constant.MIN_STEP_DISTANCE_FOR_START_VOICE) {
                voiceManager.playAnnouncement(routeProgress)
            }
        }
        // Arm arrival detection: when current or upcoming step is "arrive",
        // capture the arrive maneuver location so onProgressChange can fire
        // the event exactly once when the user is close enough.
        // Skip re-arming if this leg's arrival has already been fired — prevents
        // duplicate fires while the user is still within the 15m radius and the
        // leg hasn't advanced yet.
        val currentLegIdx = routeProgress.legIndex()
        if (pendingArrivalPoint == null && isNavigationInProgress && currentLegIdx > lastArrivedLegIndex) {
            val legProgress = routeProgress.currentLegProgress()
            val upComingStep = legProgress?.upComingStep()
            val currentStep = legProgress?.currentStep()

            if (upComingStep?.maneuver()?.type()?.contains("arrive") == true) {
                pendingArrivalPoint = upComingStep.maneuver().location()
            } else if (currentStep?.maneuver()?.type()?.contains("arrive") == true) {
                pendingArrivalPoint = currentStep.maneuver().location()
            }
        }
        if (!isNavigationCanceled) {
            PluginUtilities.sendEvent(VietMapEvents.MILESTONE_EVENT, instruction)
        }
    }

    override fun onRunning(running: Boolean) {

        if (!isNavigationCanceled) {
            PluginUtilities.sendEvent(VietMapEvents.NAVIGATION_RUNNING)

        }
    }

    override fun onCancelNavigation() {
        PluginUtilities.sendEvent(VietMapEvents.NAVIGATION_CANCELLED)
        offRouteGate.reset()
        stopTrafficRefresh()
        resetTrafficOverlays()
        navigation?.stopNavigation()
        isRunning = false
    }

    override fun onNavigationFinished() {
        vietmapGL?.locationComponent?.locationEngine = locationEngine
        PluginUtilities.sendEvent(VietMapEvents.NAVIGATION_FINISHED)
    }

    override fun onNavigationRunning() {
        if (!isNavigationCanceled) {
            PluginUtilities.sendEvent(VietMapEvents.NAVIGATION_RUNNING)

        }
    }

    override fun fasterRouteFound(directionsRoute: DirectionsRoute) {
        PluginUtilities.sendEvent(VietMapEvents.FASTER_ROUTE_FOUND, directionsRoute.toJson())

        refreshNavigation(directionsRoute)

    }

    private fun refreshNavigation(directionsRoute: DirectionsRoute?) {
        val route = directionsRoute ?: return
        // Progress is only processed for the route found in directionsRoutes, and the
        // route line no longer follows the SDK on its own — register and draw it here.
        directionsRoutes = listOf(route)
        primaryRouteIndex = 0
        navigationMapRoute?.removeRoute()
        navigationMapRoute?.addRoute(route)
        roadSnapper.setRoute(route.geometry())
        switchRouteInPlace(route)
    }

    override fun willVoice(announcement: SpeechAnnouncement?): SpeechAnnouncement? {
        return voiceManager.willVoice(announcement)
    }

    override fun willDisplay(instructions: BannerInstructions?): BannerInstructions? {
        return if (bannerInstructionsEnabled) {
            PluginUtilities.sendEvent(
                VietMapEvents.BANNER_INSTRUCTION,
                "${instructions?.primary()?.text()}"
            )

            return instructions
        } else {
            null
        }
    }

    override fun onArrival() {
        // Debug by leg: if checkPendingArrival already fired for this leg,
        // bail out even if a milestone just re-armed pendingArrivalPoint.
        val currentLegIdx = this.routeProgress?.legIndex() ?: Int.MAX_VALUE
        if (currentLegIdx <= lastArrivedLegIndex) return

        // Fallback: if onProgressChange already handled this arrival,
        // pendingArrivalPoint will be null → skip to avoid duplicate.
        if (pendingArrivalPoint == null && !isNavigationCanceled) return

        val isLastLeg = routeProgress?.let { routeUtils.isLastLeg(it) } ?: true
        lastArrivedLegIndex = currentLegIdx
        if (isLastLeg) {
            pendingArrivalPoint = null
            vietmapGL?.locationComponent?.locationEngine = locationEngine
            PluginUtilities.sendEvent(VietMapEvents.ON_ARRIVAL)
            if (!isNavigationCanceled) {
                finishNavigation()
            }
        } else {
            val point = pendingArrivalPoint
            pendingArrivalPoint = null
            completedWaypointIndex++
            PluginUtilities.sendEvent(
                VietMapEvents.ON_WAYPOINT_ARRIVAL,
                "{\"latitude\":${
                    point?.latitude() ?: 0.0
                },\"longitude\":${point?.longitude() ?: 0.0}}"
            )
        }
    }

    override fun onFailedReroute(errorMessage: String?) {
        PluginUtilities.sendEvent(VietMapEvents.FAILED_TO_REROUTE, "$errorMessage")

    }

    override fun onOffRoute(offRoutePoint: Point?) {
        PluginUtilities.sendEvent(
            VietMapEvents.USER_OFF_ROUTE,
            "{\"latitude\":${offRoutePoint?.latitude()},\"longitude\":${offRoutePoint?.longitude()}}"
        )
        doOnNewRoute(offRoutePoint, null)
    }

    /**
     * Requests a route from the off-route fix itself. The fused provider's last location
     * can be up to 30 s old, and a route from where the car was half a minute ago is
     * off-route the moment it arrives.
     */
    private fun doOnNewRoute(offRoutePoint: Point?, bearing: Float?) {
        if (isBuildingRoute || offRoutePoint == null) return
        isBuildingRoute = true
        traceReroute("request")
        originPoint = offRoutePoint
        isNavigationInProgress = true
        getRoute(context, false, bearing, profile, vehicleQueryParams, true)
    }

    /**
     * Profile and vehicle parameters are captured here, at the build call, so a later
     * buildRoute cannot change them before the location callback fires.
     */
    @SuppressLint("MissingPermission")
    private fun fetchRouteWithBearing(isStartNavigation: Boolean, profile: String) {
        val vehicleParams = vehicleQueryParams
        activity?.let {
            fusedLocationClient?.lastLocation?.addOnSuccessListener(it) {
                getRoute(context, isStartNavigation, null, profile, vehicleParams)
            }
        }
    }

    override fun onRerouteAlong(directionsRoute: DirectionsRoute?) {
        PluginUtilities.sendEvent(VietMapEvents.REROUTE_ALONG, "${directionsRoute?.toJson()}")
        refreshNavigation(directionsRoute)
    }

    override fun allowRerouteFrom(offRoutePoint: Point?): Boolean {

        return true
    }


    @SuppressLint("MissingPermission")
    private fun enableLocationComponent(loadedMapStyle: Style) {
        val customLocationComponentOptions =
            LocationComponentOptions.builder(context).pulseEnabled(true)
                //                .backgroundDrawable()
                .gpsDrawable(
                    R.drawable.ic_user_location_navigation
                )
                .build()
        vietmapGL?.locationComponent?.let { locationComponent ->
            locationComponent.activateLocationComponent(
                LocationComponentActivationOptions.builder(context, loadedMapStyle)
                    .locationComponentOptions(customLocationComponentOptions)
                    .locationEngine(locationEngine).build()
            )

            locationComponent.setCameraMode(
                CameraMode.TRACKING_GPS,
                750L,
                zoom,
                locationComponent.lastKnownLocation?.bearing?.toDouble() ?: 0.0,
                tilt,
                null
            )
            locationComponent.zoomWhileTracking(18.0)
            locationComponent.renderMode = RenderMode.GPS
            locationComponent.locationEngine = locationEngine

            locationComponent.isLocationComponentEnabled = true
        }

    }

    override fun dispose() {
        isDisposed = true
        mapReady = false

        if (disposed) {
            return
        }
        disposed = true
        stopTrafficRefresh()
        stopTrace()
        methodChannel.setMethodCallHandler(null)
        // Delegate voice resource cleanup to VoiceManager
        voiceManager.dispose()
        vietmapGL?.let { roadSnapper.unbind(it) }
        if (isNavigationInProgress) {
            finishNavigation()
        }
        navigation?.onDestroy()

        releaseCapturer()
        mapView?.onStop()
        mapView?.onDestroy()

        lifecycleProvider?.getVietMapLifecycle()?.removeObserver(this)
    }

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        VietMapNavigationPlugin.eventSink = events
    }

    override fun onCancel(arguments: Any?) {
        VietMapNavigationPlugin.eventSink = null
    }

    override fun onMapClick(point: LatLng): Boolean {
        if (routeClicked) {
            routeClicked = false
            return true
        }

        val pointf = vietmapGL!!.projection.toScreenLocation(point)
        PluginUtilities.sendEvent(
            VietMapEvents.ON_MAP_CLICK,
            "{\"latitude\":${point.latitude},\"longitude\":${point.longitude},\"x\":${pointf.x},\"y\":${pointf.y}}"
        )
        return true
    }


    /**
     * Calculate end-of-step announcement distance based on current speed.
     * Uses speed × lead time (3s) to give the user enough time to hear and react.
     * Clamped between [Constant.MIN_END_STEP_THRESHOLD, Constant.MAX_END_STEP_THRESHOLD].
     */
    private fun calculateEndStepThreshold(speedMps: Float): Double {
        if (speedMps < 1f) return Constant.END_STEP_THRESHOLD
        val threshold = speedMps * Constant.ANNOUNCEMENT_LEAD_TIME_SECONDS
        return threshold.coerceIn(Constant.MIN_END_STEP_THRESHOLD, Constant.MAX_END_STEP_THRESHOLD)
    }

    /**
     * "Turn now" announcement and the turn camera view.
     *
     * The announcement fires once when crossing the speed-adaptive threshold. The camera
     * switches to the turn view **once** when entering the turn zone and back **once**
     * after leaving it — never per tick: re-issuing a camera animation every second
     * cancels the one in flight and makes the map flicker.
     */
    private fun handleProgressChange(routeProgress: RouteProgress, location: Location) {
        if (isNavigationCanceled || isDisposed || location.speed < 1) return

        val distanceRemainingToNextTurn =
            routeProgress.currentLegProgress()?.currentStepProgress()?.distanceRemaining() ?: return

        // Speed-adaptive threshold: faster speed → earlier announcement
        val dynamicThreshold = calculateEndStepThreshold(location.speed)

        if (distanceRemainingToNextTurn < dynamicThreshold) {

            // Announce "turn now" only once when crossing the dynamic threshold
            if (lastAnnouncedStepDistanceThreshold >= dynamicThreshold) {
                if (!isDisposed) {
                    voiceManager.playAnnouncement(routeProgress)
                }
                lastAnnouncedStepDistanceThreshold = distanceRemainingToNextTurn
            }

            // A short next step stays in the turn view: it is already inside its own
            // turn zone, so switching back and forth would only jerk the camera.
            if (!isTurnViewActive) {
                isTurnViewActive = true
                if (!isOverviewing) followUser(TURN_VIEW_ZOOM, TURN_VIEW_TILT)
            }
        } else {
            if (lastAnnouncedStepDistanceThreshold < Double.MAX_VALUE) {
                lastAnnouncedStepDistanceThreshold = Double.MAX_VALUE
            }
            if (isTurnViewActive) {
                isTurnViewActive = false
                if (!isOverviewing) followUser(zoom, tilt)
            }
        }
    }

    /**
     * Hands the camera to the location component in GPS-tracking mode, which interpolates
     * smoothly between fixes. The SDK ignores a mode change to the mode already running,
     * so drop to NONE first for the new zoom and tilt to apply.
     */
    private fun followUser(zoomLevel: Double, tiltDegrees: Double) {
        val locationComponent = vietmapGL?.locationComponent ?: return
        if (!locationComponent.isLocationComponentActivated) return
        if (locationComponent.cameraMode != CameraMode.NONE) {
            locationComponent.cameraMode = CameraMode.NONE
        }
        locationComponent.setCameraMode(
            CameraMode.TRACKING_GPS,
            CAMERA_FOLLOW_ANIMATION_MS,
            zoomLevel,
            null,
            tiltDegrees,
            null
        )
    }
}

/** Default navigation camera when the app sets no zoom/tilt option. */
private const val NAVIGATION_ZOOM = 17.0
private const val NAVIGATION_TILT = 45.0

/** Flat, slightly wider view around a maneuver. */
private const val TURN_VIEW_ZOOM = 17.0
private const val TURN_VIEW_TILT = 0.0

private const val CAMERA_FOLLOW_ANIMATION_MS = 1000L

/** Tolerance for the origin bearing of a reroute request. */
private const val REROUTE_BEARING_TOLERANCE_DEGREES = 60.0

/** Routing responses encode geometry as polyline6. */
private const val ROUTE_GEOMETRY_PRECISION = 6

/** `TrafficOptions.refreshInterval` mặc định, và mức thấp nhất được nhận (giây). */
private const val DEFAULT_TRAFFIC_REFRESH_SECONDS = 300L
private const val MIN_TRAFFIC_REFRESH_SECONDS = 60L

/** Chờ ngần này rồi thử gọi API traffic lại khi SDK chưa chạy trên tuyến mới / đang lệch tuyến. */
private const val TRAFFIC_RETRY_MILLIS = 3_000L

/** Màn xem tuyến: chờ ngần này sau lần chọn tuyến cuối rồi mới gọi API traffic, để chọn nhanh không gửi dồn. */
private const val PREVIEW_TRAFFIC_DEBOUNCE_MILLIS = 400L

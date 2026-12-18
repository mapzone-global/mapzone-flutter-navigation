import Flutter
import UIKit
import VietMap
import VietMapDirections
import VietMapCoreNavigation
import VietMapNavigation
import AVFoundation
import VietMapTurf


private typealias RouteRequestSuccess = (([Route]) -> Void)
private typealias RouteRequestFailure = ((NSError) -> Void)

private var routeTollStationsKey: UInt8 = 0

extension Route {
    /// Toll stations of this route from its directions response (`RouteTolls.parse`), placed on the route,
    /// set by `CustomDirections`; nil when unknown (no `tolls` in the response).
    var tollStations: RouteTollStations? {
        get { objc_getAssociatedObject(self, &routeTollStationsKey) as? RouteTollStations }
        set { objc_setAssociatedObject(self, &routeTollStationsKey, newValue, .OBJC_ASSOCIATION_RETAIN_NONATOMIC) }
    }
}

// MARK: - CustomDirections
/// Subclass of Directions that sends every route request (route build and reroutes): directions
/// v6 path, custom base URL, query parameters and HTTP headers.
///
/// It handles the entire request lifecycle via URLSession.shared — including HTTP status code
/// validation and structured error propagation. Server errors (401, 404, 500, etc.) and errors
/// the API reports with HTTP 200 (`code` such as `NoRoute`) reach the Flutter layer with the
/// server's message.
///
/// The full `customBaseUrl` (including path) is preserved. For example, if the user
/// passes `https://maps.vietmap.vn/api/v1/`, the final URL will be:
/// `https://maps.vietmap.vn/api/v1/directions/v6/mapbox/driving-traffic/coords.json?...`
class CustomDirections: Directions {
    /// MapZone gateway every route request goes to when the app sets no base URL
    /// (`MapOptions.baseUrl`, Info.plist `VietMapAPIBaseURL`).
    static let mapZoneGatewayUrl = "https://driving.map.zone/routing/api/navigations/"

    var customQueryParams: [String: String]?
    var customHeaders: [String: String]?
    /// Full custom base URL (including path), e.g. "https://maps.vietmap.vn/api/v1/"
    var customBaseUrl: String?
    /// MapZone gateway: send the built request as `POST {customBaseUrl}` with
    /// `{"mapbox_subpath": "directions/v6/...", "parameters": {...}}` instead of a GET.
    var postsToGateway = false
    /// "build" or "reroute", for the request log (`RequestLog`); "build" when not set.
    var requestKind: (() -> String)?
    
    /// Stored API key for route metadata (since base class `accessToken` is internal)
    private(set) var storedApiKey: String?
    /// Stored API endpoint for route metadata (since base class `apiEndpoint` is internal)
    var storedApiEndpoint: URL?
    
    /// Custom initializer that stores the apiKey and host for later use.
    override init(accessToken: String?, host: String?) {
        self.storedApiKey = accessToken ?? Bundle.main.object(forInfoDictionaryKey: "VietMapAccessToken") as? String
        
        // Compute apiEndpoint the same way the base class does
        if let customHost = host, !customHost.isEmpty {
            var components = URLComponents()
            components.scheme = "https"
            components.host = host
            self.storedApiEndpoint = components.url
        } else {
            let defaultUrl = Bundle.main.object(forInfoDictionaryKey: "VietMapAPIBaseURL") as? String
            self.storedApiEndpoint = URL(string: defaultUrl ?? "https://maps.vietmap.vn/api/navigations/route/")
        }
        
        super.init(accessToken: accessToken, host: host)
    }
    
    override func url(forCalculating options: DirectionsOptions) -> URL {
        // Get the URL built by the base SDK (with default host + SDK path + query params)
        var url = super.url(forCalculating: options)
        
        // If a full custom base URL is set, replace scheme+host and prepend the custom path
        if let customBase = customBaseUrl,
           let baseUrl = URL(string: customBase),
           let baseHost = baseUrl.host,
           var components = URLComponents(url: url, resolvingAgainstBaseURL: true) {
            
            // Replace scheme, host, and port
            components.scheme = baseUrl.scheme ?? "https"
            components.host = baseHost
            components.port = baseUrl.port
            
            // Prepend the custom base path to the SDK's path
            // e.g. baseUrl path = "/api/navigation/route/"
            //      SDK path = "/directions/v5/mapbox/driving-traffic/coords.json"
            //      result = "/api/navigation/route/directions/v5/mapbox/driving-traffic/coords.json" (v6 below)
            let basePath = baseUrl.path
            if !basePath.isEmpty && basePath != "/" {
                let sdkPath = components.path // e.g., "/directions/v5/..."
                let cleanBasePath = basePath.hasSuffix("/") ? basePath : basePath + "/"
                let cleanSdkPath = sdkPath.hasPrefix("/") ? String(sdkPath.dropFirst()) : sdkPath
                components.path = cleanBasePath + cleanSdkPath
            }
            
            url = components.url ?? url
        }
        
        // Directions v6, always with the SDK's default params (`annotations`, `mode`; also in the
        // gateway's parameters, built from this URL); an app query param of the same name wins.
        url = DirectionsRequest.toV6(url, appParamNames: Set((customQueryParams ?? [:]).keys))

        // Append custom query params if present
        if let params = customQueryParams, !params.isEmpty,
           var components = URLComponents(url: url, resolvingAgainstBaseURL: true) {
            var queryItems = components.queryItems ?? []
            for (key, value) in params {
                queryItems.append(URLQueryItem(name: key, value: value))
            }
            components.queryItems = queryItems
            url = components.url ?? url
        }
        return url
    }
    
    @discardableResult
    override func calculate(_ options: RouteOptions, completionHandler: @escaping RouteCompletionHandler) -> URLSessionDataTask {
        let profile = options.profileIdentifier.rawValue.replacingOccurrences(of: "mapbox/", with: "")
        let routeUrl = self.url(forCalculating: options)
        // Via the gateway this is the GET equivalent of the POST body (gateway + subpath + parameters).
        RequestLog.route("\(requestKind?() ?? "build") \(profile) \(postsToGateway ? "POST" : "GET")",
                         url: routeUrl.absoluteString)
        var request = postsToGateway ? gatewayRequest(for: routeUrl) : URLRequest(url: routeUrl)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        customHeaders?.forEach { request.setValue($0.value, forHTTPHeaderField: $0.key) }
        
        let apiKey = self.storedApiKey
        let apiEndpoint = self.storedApiEndpoint
        
        // Captures self strongly, like Directions.calculate: a request replaced by a new buildRoute
        // (which drops this instance) must still call completionHandler, or the Dart call never returns.
        let task = URLSession.shared.dataTask(with: request) { data, response, error in
            if let error = error {
                self.complete(completionHandler, error: error.localizedDescription)
                return
            }
            
            if let statusCode = (response as? HTTPURLResponse)?.statusCode,
               !(200...299).contains(statusCode) {
                let message = self.extractErrorMessage(from: data) ?? "Request failed"
                self.complete(completionHandler, error: message)
                return
            }
            
            guard let data = data else {
                self.complete(completionHandler, error: "No data received from server")
                return
            }
            
            do {
                guard let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                    self.complete(completionHandler, error: "Invalid response format")
                    return
                }
                
                if let errorMessage = self.extractApiError(from: json) {
                    self.complete(completionHandler, error: errorMessage)
                    return
                }
                
                let waypoints = self.parseWaypoints(from: json, options: options) ?? options.waypoints
                let routes = (json["routes"] as? [[String: Any]])?.map { routeJson -> Route in
                    let route = Route(json: routeJson, waypoints: waypoints, options: options)
                    // The SDK's route model has no `tolls`: keep them on the route, placed on it here (off
                    // the main thread).
                    if let tolls = RouteTolls.parse(route: routeJson), let coords = route.coordinates, coords.count >= 2 {
                        route.tollStations = RouteTolls.onRoute(
                            tolls, line: coords.map { GeoPoint(lat: $0.latitude, lng: $0.longitude) })
                    }
                    return route
                }
                guard let routes = routes, !routes.isEmpty else {
                    let message = DirectionsRequest.failureMessage(code: json["code"] as? String, message: json["message"] as? String)
                    self.complete(completionHandler, error: message)
                    return
                }
                
                routes.forEach { route in
                    route.accessToken = apiKey
                    route.apiEndpoint = apiEndpoint
                    route.routeIdentifier = json["uuid"] as? String
                }
                
                DispatchQueue.main.async { completionHandler(waypoints, routes, nil) }
            } catch {
                self.complete(completionHandler, error: "Failed to parse route response")
            }
        }
        task.resume()
        return task
    }
    
    // MARK: - Private Helpers

    /// Builds the MapZone gateway call from the GET route URL: `POST {customBaseUrl}` with
    /// `{"mapbox_subpath": <path after the base>, "parameters": <query items>}`.
    /// The gateway rejects duplicate parameter names (case-insensitive), so a repeated name keeps
    /// its last value (an app query param or vehicle param overrides the SDK's own).
    private func gatewayRequest(for routeUrl: URL) -> URLRequest {
        let base = URL(string: customBaseUrl ?? "")
        let baseSegments = (base?.path ?? "").split(separator: "/").map(String.init)
        let components = URLComponents(url: routeUrl, resolvingAgainstBaseURL: true)
        var segments = (components?.path ?? routeUrl.path).split(separator: "/").map(String.init)
        if Array(segments.prefix(baseSegments.count)) == baseSegments {
            segments.removeFirst(baseSegments.count)
        }

        var parameters: [String: String] = [:]
        components?.queryItems?.forEach { item in
            guard let value = item.value else { return }
            parameters.keys.filter { $0.lowercased() == item.name.lowercased() }.forEach { parameters.removeValue(forKey: $0) }
            parameters[item.name] = value
        }
        let subpath = segments.joined(separator: "/")
        let body: [String: Any] = ["mapbox_subpath": subpath, "parameters": parameters]

        var target = customBaseUrl ?? ""
        while target.hasSuffix("/") { target.removeLast() }
        var request = URLRequest(url: URL(string: target) ?? routeUrl)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try? JSONSerialization.data(withJSONObject: body)
        return request
    }
    
    private func complete(_ handler: @escaping RouteCompletionHandler, error message: String) {
        let error = NSError(
            domain: "MBDirectionsErrorDomain",
            code: -1,
            userInfo: [NSLocalizedDescriptionKey: message, NSLocalizedFailureReasonErrorKey: message]
        )
        DispatchQueue.main.async { handler(nil, nil, error) }
    }
    
    private func extractErrorMessage(from data: Data?) -> String? {
        guard let data = data else { return nil }
        if let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            return (json["message"] as? String)
            ?? (json["error"] as? String)
            ?? (json["error_description"] as? String)
        }
        guard let raw = String(data: data, encoding: .utf8), !raw.isEmpty else { return nil }
        let cleaned = raw
            .replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return String(cleaned.prefix(200))
    }
    
    private func extractApiError(from json: [String: Any]) -> String? {
        let code = json["code"] as? String
        let message = json["message"] as? String
        let error = json["error"] as? String
        
        // The API reports errors such as NoRoute or ZERO_RESULTS with HTTP 200.
        if let code = code, DirectionsRequest.isFailure(code: code, routeCount: (json["routes"] as? [Any])?.count ?? 0) {
            return DirectionsRequest.failureMessage(code: code, message: message)
        }
        if let error = error { return error }
        if message != nil && code == nil && json["routes"] == nil { return message }
        
        return nil
    }
    
    private func parseWaypoints(from json: [String: Any], options: RouteOptions) -> [Waypoint]? {
        guard let jsonWaypoints = json["waypoints"] as? [[String: Any]] else { return nil }
        return zip(jsonWaypoints, options.waypoints).map { api, local in
            let location = api["location"] as! [Double]
            let coordinate = CLLocationCoordinate2D(latitude: location[1], longitude: location[0])
            let name = (api["name"] as? String)?.isEmpty == false ? api["name"] as? String : nil
            return Waypoint(coordinate: coordinate, name: local.name ?? name)
        }
    }
}

public class FlutterMapNavigationView : NavigationFactory, FlutterPlatformView
{
    let frame: CGRect
    let viewId: Int64
    let debouncer = Debouncer(delay: 0.5)
    let throttler = Throttler(minimumDelay: 1.0)
    let messenger: FlutterBinaryMessenger
    let channel: FlutterMethodChannel
    let eventChannel: FlutterEventChannel
    var markerId:Int = 0
    var apiKey: String? = Bundle.main.object(forInfoDictionaryKey: "VietMapAccessToken") as? String
    var navigationMapView: NavigationMapView! {
        didSet {
            oldValue?.removeFromSuperview()
            // A capturer holds the map view it was made for.
            mapViewCapturer = nil
            if let mapView = navigationMapView {
                configureMapView(mapView)
            }
        }
    }
    var routes: [Route]? {
        didSet {
            guard let routes = routes,
                  let current = routes.first else {
                navigationMapView?.removeRoutes()
                return
            }
            navigationMapView?.showRoutes(routes)
            ensureRouteLayersAboveRoads()
            navigationMapView?.showWaypoints(current)
            
            // Auto-restore markers after showWaypoints (which may remove annotations)
            for (_, annotation) in listMarker {
                if let ann = annotation as? MLNAnnotation {
                    navigationMapView?.addAnnotation(ann)
                }
            }
        }
    }
    var currentLocation: CLLocation?
    var routeController: RouteController?
    var arguments: NSDictionary?
    var wayPoints = [Waypoint]()
    var routeResponse: Route?
    var selectedRouteIndex = 0
    var routeOptions: NavigationRouteOptions?
    /// Vehicle parameters (`capacity`, `container_feet`) for the truck / container profiles.
    /// Replaced on every buildRoute (empty for other profiles); reroutes reuse them through `directions`.
    var _vehicleQueryParams: [String: String] = [:]
    var locationManager = CLLocationManager()
    var coordinates: [CLLocationCoordinate2D]?
    var isClickOnRoute:Bool=false
    var dataCustomImage: Data?
    var markerWidth: Int?
    var markerHeight: Int?
    var listMarker = [Int : Any]()
    var markerImageData = [Int : (data: Data, width: Int?, height: Int?)]()
    var directions: Directions?
    /// Traffic API client: congestion + closures / incidents (`TrafficOptions.congestion`) of the route being
    /// driven, and of the selected route on the route preview (`schedulePreviewTraffic`). Toll stations come
    /// from the route response (`showRouteTolls`).
    private let routeTraffic = RouteTrafficManager()
    private lazy var tollStationLayer = TollStationLayer { [weak self] in self?.navigationMapView?.style }
    private lazy var routeIncidentLayer = RouteIncidentLayer { [weak self] in self?.navigationMapView?.style }
    /// Closures / incidents still ahead on the route being driven, from the last traffic call.
    private var routeClosures: [RouteClosure] = []
    private var routeIncidents: [RouteIncident] = []
    /// `RouteIncident.key` of the incidents alerted during this trip: each incident is alerted once.
    private var alertedIncidents = Set<String>()
    /// Geometry meters → the route's distance unit, at the last traffic call.
    private var trafficScale = 1.0
    /// Toll stations sent to Dart: tell Dart they are gone when the route changes or navigation stops.
    private var tollsReported = false
    /// Congestion of each segment of `originalRoutePoints`, kept while the route line is redrawn
    /// during navigation; nil when the route has none.
    private var originalRouteCongestion: [String]?
    /// Routes of the last buildRoute in response order: `routes` is reordered when a route is
    /// selected, so the response index (`routeIndex` of `onNewRouteSelected`) is looked up here.
    private var builtRoutes: [Route] = []
    /// Periodic traffic call while navigating (`TrafficOptions.refreshInterval`).
    private var trafficRefreshTimer: Timer?
    /// The one pending retry of a traffic call skipped while the route line was frozen (off-route).
    private var trafficRetry: DispatchWorkItem?
    /// Bumped whenever the route changes or navigation stops: a refresh of an older generation is dropped.
    private var trafficRefreshGeneration = 0
    /// Route preview: the traffic call waiting for the debounce, and the call running. Both are cancelled
    /// when another route is selected, the route is cleared or navigation starts.
    private var previewTrafficWork: DispatchWorkItem?
    private var previewTrafficTask: URLSessionDataTask?
    /// Congestion of the selected route from the route preview's traffic call: the route line keeps it
    /// when navigation starts on that route.
    private var previewCongestion: (route: Route, levels: [String])?
    /// True while `buildRoute` / `requestRoute` hand their request to `directions`: the request log calls
    /// it a route build even during navigation.
    private var sendingRouteBuild = false
    
    // MARK: - Marker Drag Properties
    // var isDraggingMarker: Bool = false
    // var draggedMarker: MLNPointAnnotation? = nil
    // var draggedMarkerId: Int? = nil
    
    // MARK: - Voice Navigation Properties
    /// Guidance sentences and app WAV clips (`enqueueVoice`) play through one queue,
    /// one at a time — see `NavVoiceQueue`.
    private let voicePlayer = NavVoicePlayer()
    private lazy var voiceQueue: NavVoiceQueue = {
        let queue = NavVoiceQueue(player: voicePlayer)
        // A clip queued outside navigation activated (and ducked) the audio session;
        // give it back once the queue drains. During navigation the session stays up
        // and is released at the end of navigation as before.
        queue.onIdle = { [weak self] in
            guard let self = self, !self.isEmbeddedNavigation else { return }
            self.deactivateAudioSession()
        }
        return queue
    }()
    /// Last guidance sentence queued — the same sentence twice in a row is dropped.
    private var lastSpokenGuidance: String?
    /// Remaining time from the actual speed rather than the planned average.
    private let remainingTime = RemainingTimeEstimator()
    private var isMuted: Bool = false
    private var currentStepIndex: Int = -1
    private var announcedCountPerStep: Int = 0
    private var hasAnnouncedStepEntry: Bool = false
    
    // MARK: - Wrong Way Detection State
    private var wrongWayCount: Int = 0
    private var lastWrongWayEventTime: Date = .distantPast
    
    // MARK: - Waypoint Arrival State
    /// Timestamp of the last intermediate-waypoint arrival. Used to suppress the spurious
    /// userOffRoute event that a proactive reroute fires immediately after a leg transition.
    /// See Constants.waypointArrivalRerouteSuppressionWindow and rerouted().
    private var lastWaypointArrivalTime: Date = .distantPast
    
    // MARK: - GPS Stuck Detection State
    private var lastGpsLatitude: Double = .nan
    private var lastGpsLongitude: Double = .nan
    private var stuckLocationCount: Int = 0
    private var engineResetCount: Int = 0
    private var lastProgressTimestamp: TimeInterval = 0
    /// Wall-clock time of the previous course-tracking camera update, used to animate each
    /// camera move over the real GPS tick interval instead of a hardcoded duration.
    private var lastCameraUpdateTime: TimeInterval = 0
    
    // MARK: - Route Vertex Tracking State
    private var originalRoutePoints: [CLLocationCoordinate2D]?
    private var currentSegmentIndex: Int = 0
    
    // MARK: - Route Line Freeze State
    /// When true, updateRouteProgress() is skipped to prevent route line flicker during off-route/reroute.
    /// Set to true when off-route is detected (shouldRerouteFrom), reset when reroute completes or navigation restarts.
    private var isRouteLineFrozen: Bool = false
    
    // MARK: - Deferred Final Arrival State
    private var pendingArrivalDestination: CLLocationCoordinate2D? = nil
    
    // MARK: - Deferred Waypoint Arrival State
    private var pendingWaypointArrival: CLLocationCoordinate2D? = nil
    
    // MARK: - Handle Flutter method
    init(messenger: FlutterBinaryMessenger, frame: CGRect, viewId: Int64, args: Any?)
    {
        self.frame = frame
        self.viewId = viewId
        self.arguments = args as! NSDictionary?
        if(self.arguments != nil && self.arguments?["apikey"] != nil && (self.arguments?["apikey"] as? String)?.isEmpty == false)
        {
            self.apiKey = self.arguments?["apikey"] as? String
        }
        
        self.messenger = messenger
        self.channel = FlutterMethodChannel(name: "navigation_plugin/\(viewId)", binaryMessenger: messenger)
        self.eventChannel = FlutterEventChannel(name: "navigation_plugin/\(viewId)/events", binaryMessenger: messenger)
        
        super.init()
        
        self.eventChannel.setStreamHandler(self)
        //        self.navigationMapView.logoView.isHidden = false
        self.channel.setMethodCallHandler { [weak self](call, result) in
            
            guard let strongSelf = self else { return }
            
            let arguments = call.arguments as? NSDictionary
            
            if(call.method == "getPlatformVersion")
            {
                result("iOS " + UIDevice.current.systemVersion)
            }
            else if(call.method == "buildRoute")
            {
                strongSelf.buildRoute(arguments: arguments, flutterResult: result)
            }
            else if(call.method == "clearRoute")
            {
                strongSelf.clearRoute(arguments: arguments, result: result)
            }
            else if(call.method == "getDistanceRemaining")
            {
                result(strongSelf._distanceRemaining ?? 0.0)
            }
            else if(call.method == "getDurationRemaining")
            {
                result(strongSelf._durationRemaining ?? 0.0)
            }
            else if(call.method == "finishNavigation")
            {
                //                strongSelf.endNavigation(result: result)
                strongSelf.cancelNavigation()
            }
            else if(call.method == "moveCamera"){
                guard let arguments = call.arguments as? [String: Any] else { return }
                let latitude = arguments["latitude"] as? Double
                let longitude = arguments["longitude"] as? Double
                if(latitude != nil && longitude != nil)
                {
                    strongSelf.moveCameraToCoordinates(latitude: latitude!, longitude: longitude!)
                    
                    strongSelf.navigationMapView.tracksUserCourse = false
                    
                    strongSelf.navigationMapView.showsUserLocation = false
                }
            }
            else if (call.method == "animateCamera"){
                guard let arguments = call.arguments as? [String: Any] else { return }
                let latitude = arguments["latitude"] as? Double
                let longitude = arguments["longitude"] as? Double
                let zoom = arguments["zoom"] as? Double
                let bearing = arguments["bearing"] as? Double
                let tilt = arguments["tilt"] as? Double
                let altitude = self?.altitudeFromZoomLevel(zoom)
                if(latitude != nil && longitude != nil   )
                {
                    let camera = MLNMapCamera(lookingAtCenter: CLLocationCoordinate2D(latitude: latitude!, longitude: longitude!), acrossDistance:  altitude ?? 250, pitch: tilt ?? 0, heading: bearing ?? 0)
                    
                    strongSelf.navigationMapView.setCamera(camera, withDuration: 1, animationTimingFunction: nil)
                    strongSelf.navigationMapView.tracksUserCourse = false
                    
                    
                    strongSelf.navigationMapView.showsUserLocation = false
                    //                    strongSelf.navigationMapView.setOverheadCameraView(from: strongSelf._wayPoints.first!.coordinate, along: strongSelf.coordinates ?? [], for: strongSelf.overheadInsets)
                }
            }
            else if(call.method == "endNavigation")
            {
                strongSelf.endNavigationEmbedded(result: result)
            }
            else if(call.method == "startFreeDrive")
            {
                //                strongSelf.startEmbeddedFreeDrive(arguments: arguments, result: result)
            }
            else if(call.method == "startNavigation")
            {
                UIApplication.shared.isIdleTimerDisabled = true
                strongSelf.startNavigationEmbedded(result: result)
            }
            else if(call.method == "queryRenderedFeatures")
            {
                
                guard let arguments = call.arguments as? [String: Any] else { return }
                var styleLayerIdentifiers: Set<String>?
                if let layerIds = arguments["layerIds"] as? [String] {
                    if(!layerIds.isEmpty){
                        styleLayerIdentifiers = Set<String>(layerIds)
                    }
                }
                var filterExpression: NSPredicate?
                if let filter = arguments["filter"] as? [Any] {
                    filterExpression = NSPredicate(mglJSONObject: filter)
                }
                var reply = [String: NSObject]()
                var features: [MLNFeature] = []
                if let x = arguments["x"] as? Double, let y = arguments["y"] as? Double {
                    features = self!.navigationMapView.visibleFeatures(
                        at: CGPoint(x: x, y: y),
                        styleLayerIdentifiers: styleLayerIdentifiers,
                        predicate: filterExpression
                    )
                }
                if let top = arguments["top"] as? Double,
                   let bottom = arguments["bottom"] as? Double,
                   let left = arguments["left"] as? Double,
                   let right = arguments["right"] as? Double
                {
                    var width = right - left
                    var height = bottom - top
                    features = self!.navigationMapView.visibleFeatures(in: CGRect(x: left, y: top, width: width, height: height), styleLayerIdentifiers: styleLayerIdentifiers, predicate: filterExpression)
                }
                var featuresJson = [String]()
                for feature in features {
                    let dictionary = feature.geoJSONDictionary()
                    let geometry = dictionary["geometry"] as? [String:Any]
                    if((geometry?["type"] as? String) == "Point")
                    {
                        if let theJSONData = try? JSONSerialization.data(
                            withJSONObject: dictionary,
                            options: []
                        ),
                           let theJSONText = String(data: theJSONData, encoding: .utf8)
                        {
                            featuresJson.append(theJSONText)
                        }
                    }
                }
                reply["features"] = featuresJson as NSObject
                result(reply)
            }
            else if(call.method == "recenter")
            {
                // `routeController` outlives a finished navigation, so the
                // embedded-navigation flag is what says a route is running.
                if strongSelf.isEmbeddedNavigation && strongSelf.routeController != nil {
                    // Before the first progress update there is nothing to
                    // centre on yet; course tracking picks it up on its own.
                    if let location = strongSelf.currentLocation {
                        strongSelf.navigationMapView.tracksUserCourse = true
                        strongSelf.navigationMapView.showsUserLocation = true
                        strongSelf.navigationMapView.setCenter(location.coordinate, zoomLevel: strongSelf._zoom, animated: true)
                        strongSelf.navigationMapView.recenterMap()
                    }
                } else {
                    // No route: course tracking has no progress feed, so follow
                    // the GPS position with MapLibre's own tracking, north-up.
                    // A pan gesture stops it; recenter resumes it.
                    // Drop the last navigation fix first: while the map view
                    // still holds a course-tracking location it hides MapLibre's
                    // puck and keeps re-centring on that stale fix.
                    strongSelf.currentLocation = nil
                    strongSelf.navigationMapView.updateCourseTracking(location: nil)
                    strongSelf.navigationMapView.tracksUserCourse = false
                    strongSelf.navigationMapView.showsUserLocation = true
                    strongSelf.navigationMapView.setDirection(0, animated: false)
                    strongSelf.navigationMapView.setUserTrackingMode(.follow, animated: true, completionHandler: nil)
                }
                result(nil)
            }
            else if(call.method == "overview")
            {
                //used to recenter map from user action during navigation
                strongSelf.navigationMapView.setOverheadCameraView(from: strongSelf._wayPoints.first!.coordinate, along: strongSelf.coordinates ?? [], for: strongSelf.overheadInsets)
            }
            else if(call.method == "navigationCancelled")
            {
                UIApplication.shared.isIdleTimerDisabled = false
                strongSelf.cancelNavigation()
            }
            else if(call.method == "buildAndStartNavigation")
            {
                UIApplication.shared.isIdleTimerDisabled = true
                strongSelf.buildAndStartNavigation(arguments: arguments, flutterResult: result)
            }
            else if(call.method == "mute")
            {
                strongSelf.mute(arguments: arguments, result: result)
            }
            else if(call.method == "addMarkers")
            {
                strongSelf.addMarker(arguments: arguments, result: result)
            }
            else if(call.method == "removeMarkers"){
                strongSelf.removeMarkers(arguments: arguments, result: result)
            }
            else if(call.method == "removeAllMarkers"){
                strongSelf.removeAllMarkers(arguments: arguments, result: result)
            }
            else if(call.method == "changeNavigationIcon"){
                strongSelf.changeNavigationIcon(arguments: arguments, result: result)
            }
            else if(call.method == "setSpeedMultiplier")
            {
                strongSelf.setSpeedMultiplier(arguments: arguments, result: result)
            }
            else if(call.method == "enqueueVoice")
            {
                strongSelf.enqueueVoice(arguments: arguments, result: result)
            }
            else if(call.method == "clearExternalVoices")
            {
                strongSelf.voiceQueue.clear(.alert, stopCurrent: false)
                result(nil)
            }
            else if(call.method == "map#captureView")
            {
                strongSelf.captureMapView(arguments: arguments, result: result)
            }
            else if(call.method == "setVoiceSpeed")
            {
                let speed = arguments?["speed"] as? Double ?? 1.0
                strongSelf.voiceQueue.speed = Float(speed)
                result(nil)
            }
            else
            {
                result("method is not implemented");
            }
            
        }
    }
    
    /// Created on the first capture; captures need a map view.
    private var mapViewCapturer: MapViewCapturer?

    private func captureMapView(arguments: NSDictionary?, result: @escaping FlutterResult) {
        guard let mapView = navigationMapView else {
            result(FlutterError(code: "MAP_NOT_READY", message: "NavigationMapView is not initialized yet", details: nil))
            return
        }
        let capturer = mapViewCapturer ?? MapViewCapturer(mapView: mapView)
        mapViewCapturer = capturer
        capturer.capture(
            width: arguments?["width"] as? Int ?? 0,
            height: arguments?["height"] as? Int ?? 0,
            quality: arguments?["quality"] as? Int ?? 80,
            fit: arguments?["fit"] as? String ?? "contain",
            skipIfUnchanged: arguments?["skipIfUnchanged"] as? Bool ?? true,
            result: result
        )
    }

    public func view() -> UIView
    {
        setupMapView()
        return navigationMapView
    }
    
    // MARK: - Create Directions with Custom Parameters
    /// Creates the `CustomDirections` every route request goes through (route build and reroutes):
    /// directions v6 path, `annotations` and `mode` (always), custom baseUrl, query params and headers, and the
    /// server's message on errors.
    ///
    /// The full `baseUrl` (including path) is preserved. For example, if the user passes
    /// `https://maps.vietmap.vn/api/v1/`, the final route request URL will be:
    /// `https://maps.vietmap.vn/api/v1/directions/v6/mapbox/driving-traffic/coords.json?...`
    /// Without a `baseUrl`, an Info.plist `VietMapAPIBaseURL` is the base (a GET to it, by the
    /// directions client); without either, the request is a POST to the MapZone gateway.
    func createDirections() -> Directions {
        // The app's baseUrl always wins, then the Info.plist base; otherwise the MapZone gateway.
        let plistBaseUrl = Bundle.main.object(forInfoDictionaryKey: "VietMapAPIBaseURL") as? String
        let postsToGateway = _customBaseUrl == nil && (plistBaseUrl ?? "").isEmpty
        var customBaseUrl = _customBaseUrl ?? (postsToGateway ? CustomDirections.mapZoneGatewayUrl : nil)

        // Extract host for Directions constructor (it only accepts host, not full URL)
        var host: String? = nil
        if let base = customBaseUrl, !base.isEmpty {
            if let url = URL(string: base), url.host != nil {
                host = url.host
            } else {
                NSLog("[VietMapNav] Invalid custom URL provided, falling back to the default value.")
                customBaseUrl = nil
            }
        }

        // Vehicle parameters of the current route win over a same-named custom query param.
        let queryParams = (_customQueryParams ?? [:]).merging(_vehicleQueryParams) { _, vehicle in vehicle }

        let dirs = CustomDirections(accessToken: self.apiKey, host: host)
        dirs.customBaseUrl = customBaseUrl  // Pass full URL including path
        dirs.customQueryParams = queryParams
        dirs.customHeaders = _customHeaders
        dirs.postsToGateway = postsToGateway
        // A request while a route is being driven is a reroute (`originalRoutePoints` is set only then),
        // unless it is the app's own route build.
        dirs.requestKind = { [weak self] in
            guard let self = self, !self.sendingRouteBuild else { return "build" }
            return self.originalRoutePoints != nil ? "reroute" : "build"
        }

        // Update storedApiEndpoint to the full base URL for route metadata
        if let baseUrl = customBaseUrl, let fullUrl = URL(string: baseUrl) {
            dirs.storedApiEndpoint = fullUrl
        }
        return dirs
    }
    // MARK: - Zoom level to altitude
    func altitudeFromZoomLevel(_ zoomLevel: Double?) -> Double {
        if(zoomLevel == nil ){ return 250}
        let maxZoom: Double = 21  // Maximum zoom level
        let minAltitude: Double = 100  // Minimum altitude in meters
        let maxAltitude: Double = 20000000  // Maximum altitude in meters (roughly Earth's circumference)
        
        // Reverse the zoom level (higher zoom = lower altitude)
        let reversedZoom = maxZoom - zoomLevel!
        
        // Calculate the altitude using an exponential function
        let altitude = minAltitude * pow(maxAltitude / minAltitude, reversedZoom / maxZoom)
        
        return altitude
    }
    deinit {
        trafficRefreshTimer?.invalidate()
    }

    /// Traffic options changed during navigation (on / off, interval): apply them right away.
    override func parseFlutterArguments(arguments: NSDictionary?) {
        let before = trafficOptions
        let tollsBefore = _tolls
        super.parseFlutterArguments(arguments: arguments)
        // Toll stations on / off: applied now to the selected / driven route (its stations are already known).
        if _tolls != tollsBefore {
            if _tolls {
                showRouteTolls(isEmbeddedNavigation ? routeController?.routeProgress.route : routes?.first)
            } else {
                clearTolls()
            }
        }
        guard isEmbeddedNavigation, routeController != nil, before != trafficOptions else { return }
        if !_traffic { clearIncidents() }
        restartTrafficRefresh()
    }

    private var trafficOptions: [String] {
        ["\(_traffic)", "\(_trafficRefreshInterval)"]
    }

    // MARK: - configureMapView
    private func configureMapView(_ mapView: NavigationMapView) {
        mapView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        mapView.delegate = self
        mapView.navigationMapDelegate = self
        mapView.userTrackingMode = .follow
        mapView.logoView.isHidden = false
    }
    // MARK: - Setup MapView
    private func setupMapView()
    {
        if(self.arguments != nil)
        {
            parseFlutterArguments(arguments: arguments)
        }
        navigationMapView = NavigationMapView(frame: frame,styleURL: URL(string: _url))
        navigationMapView.delegate = self
        if(self.arguments != nil)
        {
            var currentLocation: CLLocation!
            locationManager.requestWhenInUseAuthorization()
            if(CLLocationManager.authorizationStatus() == .authorizedWhenInUse ||
               CLLocationManager.authorizationStatus() == .authorizedAlways) {
                currentLocation = locationManager.location
                
            }
            let initialLatitude = arguments?["initialLatitude"] as? Double ?? currentLocation?.coordinate.latitude
            let initialLongitude = arguments?["initialLongitude"] as? Double ?? currentLocation?.coordinate.longitude
            if(initialLatitude != nil && initialLongitude != nil)
            {
                moveCameraToCoordinates(latitude: initialLatitude!, longitude: initialLongitude!)
            }
            
        }
        
        if _longPressDestinationEnabled
        {
            let longClick = UILongPressGestureRecognizer(target: self, action: #selector(handleLongPress(_:)))
            longClick.delegate = self
            // Only fire long press if marker drag gesture fails (no marker found)
            // longClick.require(toFail: markerDragGesture)
            navigationMapView?.addGestureRecognizer(longClick)
        }
        
        let onClick = UITapGestureRecognizer(target: self, action: #selector(handlePress(_:)))
        onClick.delegate = self
        navigationMapView?.addGestureRecognizer(onClick)
        
        let gestureRecognizers = navigationMapView.gestureRecognizers
        for gestureRecognizer in gestureRecognizers ?? [] where !(gestureRecognizer is UILongPressGestureRecognizer) && !(gestureRecognizer is UITapGestureRecognizer) {
            gestureRecognizer.addTarget(self, action: #selector(handlePanGesture(_:)))
        }
    }
    // MARK: - moveCameraToCoordinates
    func moveCameraToCoordinates(latitude: Double, longitude: Double) {
        navigationMapView.setCenter(CLLocationCoordinate2D(latitude: latitude, longitude: longitude), zoomLevel: self._zoom, animated: true)
    }
    
    fileprivate lazy var defaultSuccess: RouteRequestSuccess = { [weak self] (routes) in
        guard let strongSelf = self else { return }
        guard let current = routes.first else { return }
        strongSelf.routeResponse = current
        strongSelf.sendEvent(eventType: MapEventType.routeBuilt, data: encodeRoute(route: current))
        strongSelf.builtRoutes = routes
        strongSelf.routes = routes
        strongSelf._routes = routes
        strongSelf._wayPoints = current.routeOptions.waypoints
        strongSelf.coordinates = current.coordinates
    }
    
    fileprivate lazy var defaultFailure: RouteRequestFailure = { [weak self] (error) in
        guard let strongSelf = self else { return }
        strongSelf._routes = nil //clear routes from the map
    }
    // MARK: - buildRoute
    func buildRoute(arguments: NSDictionary?, flutterResult: @escaping FlutterResult, startNavigation: Bool = false)
    {
        _wayPoints.removeAll()
        sendEvent(eventType: MapEventType.routeBuilding)
        
        guard let oWayPoints = arguments?["wayPoints"] as? NSDictionary else {return}
        guard let profile = arguments?["profile"] as? String else {return}
        
        let sortedWayPoints = oWayPoints.allValues.compactMap{ $0 as? NSDictionary }
            .sorted { (dict1,dict2) in
                let order1 = dict1["Order"] as? Int ?? Int.max
                let order2 = dict2["Order"] as? Int ?? Int.max
                return order1 < order2
            }
        
        for point in sortedWayPoints
        {
            //            let point = item.value as! NSDictionary
            guard point["Name"] is String else {return }
            guard let oLatitude = point["Latitude"] as? Double else {return}
            guard let oLongitude = point["Longitude"] as? Double else {return}
            _ = point["IsSilent"] as? Bool ?? false
            _ = point["Order"] as? Int
            let coordinate = CLLocationCoordinate2D(latitude: oLatitude, longitude: oLongitude)
            let waypoint = Waypoint(coordinate: coordinate)
            _wayPoints.append(waypoint)
        }
        
        parseFlutterArguments(arguments: arguments)

        // Vehicle parameters belong to this route only: replace (never keep) the previous ones.
        let vehicleParams = arguments?["vehicleParams"] as? [String: Any] ?? [:]
        _vehicleQueryParams = vehicleParams.reduce(into: [String: String]()) { result, pair in
            result[pair.key] = "\(pair.value)"
        }

        // Re-create directions with potentially updated custom params (baseUrl, queryParams, headers, vehicle params).
        self.directions = createDirections()
        var mode: MBDirectionsProfileIdentifier = .automobileAvoidingTraffic
        
        _navigationMode = profile
        
        if (_navigationMode == "cycling")
        {
            mode = .cycling
        }
        else if(_navigationMode == "driving-traffic")
        {
            mode = .automobileAvoidingTraffic
        }
        else if(_navigationMode == "walking")
        {
            mode = .walking
        }
        else if(_navigationMode == "motorcycle")
        {
            mode = .init("mapbox/motorcycle")
        }
        else if(_navigationMode == "truck")
        {
            mode = .init("mapbox/truck")
        }
        else if(_navigationMode == "container")
        {
            mode = .init("mapbox/container")
        }

        let routeOptions = NavigationRouteOptions(waypoints: _wayPoints, profileIdentifier: mode)
        routeOptions.shapeFormat = .polyline6
        
        if (_allowsUTurnAtWayPoints != nil)
        {
            routeOptions.allowsUTurnAtWaypoint = _allowsUTurnAtWayPoints!
        }
        
        routeOptions.distanceMeasurementSystem = _voiceUnits == "imperial" ? .imperial : .metric
        routeOptions.locale = Locale(identifier: _language)
        self.routeOptions = routeOptions
        
        // Generate the route object and draw it on the map
        sendingRouteBuild = true
        defer { sendingRouteBuild = false }
        _ = directions?.calculate(routeOptions) { [weak self] (session, result, error) in
            guard let strongSelf = self else { return }
            if let response = result?.first {
                // Handle success case
                strongSelf.builtRoutes = result ?? []
                strongSelf.routes = result
                strongSelf._routes = result
                strongSelf._wayPoints = response.routeOptions.waypoints
                strongSelf.routeResponse = response
                strongSelf.coordinates = response.coordinates
                strongSelf.navigationMapView.setOverheadCameraView(from: strongSelf._wayPoints.first!.coordinate, along: response.coordinates!, for: strongSelf.overheadInsets)
                strongSelf.sendEvent(eventType: MapEventType.routeBuilt, data: encodeRoute(route: response))
                flutterResult(true)
                if startNavigation {
                    strongSelf.startNavigationEmbedded(result: flutterResult)
                } else {
                    strongSelf.schedulePreviewTraffic()
                }
            } else {
                // Handle failure case
                flutterResult(false)
                strongSelf.sendEvent(eventType: MapEventType.routeBuildFailed, data: error?.localizedDescription ?? "Unknown error")
            }
        }
    }
    // MARK: - buildAndStartNavigation
    func buildAndStartNavigation(arguments: NSDictionary?, flutterResult: @escaping FlutterResult) {
        buildRoute(arguments: arguments, flutterResult: flutterResult, startNavigation: true)
    }
    
    @objc var overheadInsets: UIEdgeInsets {
        return UIEdgeInsets(top: 20, left: 20, bottom: 70, right: 20)
    }
    
    func clearRoute(arguments: NSDictionary?, result: @escaping FlutterResult) {
        if routeResponse == nil
        {
            result(true)
            return
        }
        navigationMapView.removeRoutes()
        navigationMapView.removeWaypoints()
        stopTrafficRefresh()
        resetTrafficOverlays()
        previewCongestion = nil
        _wayPoints.removeAll()
        routeResponse = nil
        routes = nil
        _routes = nil
        coordinates = nil
        sendEvent(eventType: MapEventType.navigationCancelled)
        UIApplication.shared.isIdleTimerDisabled = false
        result(true)
    }
    
    /// Change the speed multiplier of the fake LocationManager
    func setSpeedMultiplier(arguments: NSDictionary?, result: @escaping FlutterResult) {
        if let multiplier = arguments?["multiplier"] as? Double {
            self.speedMultiplier = multiplier
            result(true)
        } else {
            result(false)
        }
    }
    
    // MARK: - endNavigationEmbedded
    func endNavigationEmbedded(result: FlutterResult?) {
        if (routeController != nil) {
            routeController?.endNavigation()
            navigationMapView.recenterMap()
            suspendNotifications()
            sendEvent(eventType: MapEventType.navigationCancelled)
            
            // Stop voice and reset state; empty the queue before the session goes inactive
            stopAllVoice()
            currentStepIndex = -1
            hasAnnouncedStepEntry = false
            announcedCountPerStep = 0
            deactivateAudioSession()
            
            // Reset wrong way state
            wrongWayCount = 0
            lastWrongWayEventTime = .distantPast
            
            // Reset waypoint arrival suppression window
            lastWaypointArrivalTime = .distantPast
            
            // Reset GPS stuck state
            resetGpsStuckState()
            
            // Reset vertex tracking state
            resetVertexTracking()
            stopTrafficRefresh()
            resetTrafficOverlays()
            
            UIApplication.shared.isIdleTimerDisabled = false
            if(result != nil)
            {
                result!(true)
            }
        }
    }
    // MARK: - startNavigationEmbedded
    func startNavigationEmbedded(result: @escaping FlutterResult) {
        isEmbeddedNavigation = true
        guard let route = self.routes?.first else {
            result(false)
            return
        }
        
        // Initialize voice navigation state
        lastSpokenGuidance = nil
        remainingTime.reset()
        currentStepIndex = -1
        hasAnnouncedStepEntry = false
        announcedCountPerStep = 0
        
        // Reset wrong way state
        wrongWayCount = 0
        lastWrongWayEventTime = .distantPast
        
        // Reset waypoint arrival suppression window
        lastWaypointArrivalTime = .distantPast
        
        // Reset GPS stuck state
        resetGpsStuckState()
        
        // Reset route line freeze state
        isRouteLineFrozen = false
        
        // Reset deferred arrival state for the new session
        pendingArrivalDestination = nil
        pendingWaypointArrival = nil
        
        routeController = RouteController(along: route, directions: self.directions ?? createDirections(), locationManager: getNavigationLocationManager(simulated: _simulateRoute))
        routeController?.delegate = self
        routeController?.reroutesProactively = true
        routeController?.resume()
        navigationMapView.tracksUserCourse = true
        navigationMapView.showsUserLocation = true
        
        // Initialize vertex tracking for route redraw
        initializeRouteVertices(route: route)
        // The route preview already fetched this route's congestion: keep it on the line until the first
        // traffic call of the trip answers.
        if let preview = previewCongestion, preview.route === route,
           preview.levels.count == (originalRoutePoints?.count ?? 0) - 1 {
            originalRouteCongestion = preview.levels
        }
        previewCongestion = nil
        // A new trip: incidents alerted on the previous one are alerted again.
        alertedIncidents.removeAll()
        showRouteTolls(route)
        restartTrafficRefresh()
        
        resumeNotifications()
        result(true)
    }
    // MARK: - startNavigationNewRoute
    func startNavigationNewRoute(route: Route) {
        isEmbeddedNavigation = true
        
        // Pending guidance belongs to the old route; a sentence already playing finishes.
        voiceQueue.clear(.guidance, stopCurrent: false)
        lastSpokenGuidance = nil
        remainingTime.reset()
        currentStepIndex = -1
        hasAnnouncedStepEntry = false
        announcedCountPerStep = 0
        
        // Reset wrong way state
        wrongWayCount = 0
        lastWrongWayEventTime = .distantPast
        
        // Reset waypoint arrival suppression window
        lastWaypointArrivalTime = .distantPast
        
        // Reset GPS stuck state (partial: keep engineResetCount for reroute)
        lastGpsLatitude = .nan
        lastGpsLongitude = .nan
        stuckLocationCount = 0
        
        // Reset route line freeze state
        isRouteLineFrozen = false
        
        // Reset deferred arrival state for the new route
        pendingArrivalDestination = nil
        pendingWaypointArrival = nil
        
        routeController?.endNavigation()
        routeController = RouteController(along: route, directions: self.directions ?? createDirections(), locationManager: getNavigationLocationManager(simulated: _simulateRoute))
        routeController?.delegate = self
        routeController?.reroutesProactively = true
        routeController?.resume()
        navigationMapView.tracksUserCourse = true
        navigationMapView.showsUserLocation = true
        
        // Re-initialize vertex tracking for the new route
        initializeRouteVertices(route: route)
        // Closures / toll stations of the old route no longer hold: clear the closures, replace the stations
        // with the new route's (no `null` in between) and call the API now.
        resetIncidentOverlays()
        showRouteTolls(route)
        restartTrafficRefresh()
    }
    
    func resumeNotifications() {
        NotificationCenter.default.addObserver(self, selector: #selector(progressDidChange(_ :)), name: .routeControllerProgressDidChange, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(rerouted(_:)), name: .routeControllerDidReroute, object: nil)
    }
    
    // MARK: - add a marker
    func removeAllMarkers(arguments: NSDictionary?, result: @escaping FlutterResult){
        for(_,element) in listMarker{
            navigationMapView.removeAnnotation(element as! MLNAnnotation)
        }
        listMarker.removeAll()
        markerImageData.removeAll()
        result(true)
    }
    
    func removeMarkers(arguments: NSDictionary?, result: @escaping FlutterResult) {
        
        let data:[Int]? = arguments?["markerIds"] as? [Int]
        for( _,element) in data!.enumerated(){
            if(listMarker[(element )] != nil){
                navigationMapView.removeAnnotation(listMarker[(element )] as! MLNAnnotation )
                listMarker.removeValue(forKey:  (element ) )
                markerImageData.removeValue(forKey: (element))
            }
        }
        result(true)
    }
    
    // Function to resize the UIImage
    func resizeImage(image: UIImage, targetSize: CGSize) -> UIImage {
        let size = image.size
        
        let widthRatio  = targetSize.width  / size.width
        let heightRatio = targetSize.height / size.height
        
        // Determine the scale factor that preserves aspect ratio
        let scaleFactor = min(widthRatio, heightRatio)
        
        // Calculate the new size that preserves aspect ratio
        let scaledImageSize = CGSize(width: size.width * scaleFactor, height: size.height * scaleFactor)
        
        // Create a new context for the resized image
        UIGraphicsBeginImageContextWithOptions(scaledImageSize, false, 0.0)
        image.draw(in: CGRect(origin: .zero, size: scaledImageSize))
        let resizedImage = UIGraphicsGetImageFromCurrentImageContext()
        UIGraphicsEndImageContext()
        return resizedImage ?? image
    }
    
    func addMarker(arguments: NSDictionary?, result: @escaping FlutterResult) {
        let data = arguments?.allValues
        var listMarkerId = [Int]()
        for (_, element) in data!.enumerated() {
            let el: NSDictionary? = (element as? NSDictionary?) ?? nil
            let myFlutterData = (el?["imageBase64"]) as? String
            let myData = Data(base64Encoded:myFlutterData!)!
            let width = el?["width"] as? Int
            let height = el?["height"] as? Int
            let markerImage = UIImage(data: myData)
            var resizedImage : UIImage? = nil
            if(width != nil && height != nil){
                resizedImage = resizeImage(image: markerImage!, targetSize: CGSize(width: width!, height: height!))
            }
            else{
                resizedImage = markerImage
            }
            
            // Create a custom MLNPointAnnotation
            let customMarker = MLNPointAnnotation()
            customMarker.coordinate = CLLocationCoordinate2D(latitude: el!["latitude"]! as! CLLocationDegrees, longitude: el!["longitude"] as! CLLocationDegrees)
            
            customMarker.title = el!["title"] as? String
            customMarker.subtitle = el!["snippet"] as? String
            
            // Store marker and its image data with current markerId
            listMarker.updateValue(customMarker, forKey: markerId)
            markerImageData.updateValue((data: myData, width: width, height: height), forKey: markerId)
            
            // Add the annotation to the map
            navigationMapView.addAnnotation(customMarker)
            listMarkerId.append(markerId)
            markerId+=1
        }
        result(listMarkerId)
    }
    
    // MARK: - Change Navigation Icon
    func changeNavigationIcon(arguments: NSDictionary?, result: @escaping FlutterResult) {
        guard let mapView = navigationMapView else {
            result(FlutterError(code: "MAP_NOT_READY", message: "NavigationMapView is not initialized yet", details: nil))
            return
        }
        
        guard let imageBase64 = arguments?["imageBase64"] as? String,
              !imageBase64.isEmpty,
              let imageData = Data(base64Encoded: imageBase64),
              let image = UIImage(data: imageData) else {
            result(FlutterError(code: "INVALID_IMAGE", message: "Cannot decode image from base64", details: nil))
            return
        }
        
        let width = max(1, min(arguments?["width"] as? Int ?? 60, 200))
        let height = max(1, min(arguments?["height"] as? Int ?? 60, 200))
        let size = CGSize(width: width, height: height)
        
        let resizedImage = resizeImage(image: image, targetSize: size)
        let customCourseView = CustomNavigationCourseView(image: resizedImage, size: size)
        mapView.userCourseView = customCourseView
        
        result(true)
    }
    
    //    func snapLocationToRoute(){
    //        let options = SnapToRouteOptions(route: routeController!.routeProgress.route, location: currentLocation!, distance: 50)
    //        let snappedCoordinate = navigationMapView.mapView.mapboxMap.coordinate(for: currentLocation!.coordinate)
    //        let snappedLocation = CLLocation(latitude: snappedCoordinate.latitude, longitude: snappedCoordinate.longitude)
    //        routeController?.locationManager.updateLocation(snappedLocation)
    //    }
    func suspendNotifications() {
        NotificationCenter.default.removeObserver(self, name: .routeControllerProgressDidChange, object: nil)
        NotificationCenter.default.removeObserver(self, name: .routeControllerDidReroute, object: nil)
    }
    // MARK: - onProgressChange
    @objc func progressDidChange(_ notification: NSNotification) {
        guard let userInfo = notification.userInfo,
              let routeProgress = userInfo[RouteControllerNotificationUserInfoKey.routeProgressKey] as? RouteProgress,
              let location = userInfo[RouteControllerNotificationUserInfoKey.locationKey] as? CLLocation else {
            return
        }
        let rawLocation = userInfo[RouteControllerNotificationUserInfoKey.rawLocationKey] as? CLLocation ?? location
        // When off-route (frozen), store raw GPS position so that
        // mapViewRegionIsChanging won't override SDK's userLocationForCourseTracking
        // with the stale snapped-to-old-route location.
        currentLocation = isRouteLineFrozen ? rawLocation : location
        
        // Update progress timestamp for GPS stuck watchdog
        lastProgressTimestamp = Date().timeIntervalSince1970 * 1000
        
        // GPS Stuck Detection — only run during active navigation
        if isEmbeddedNavigation && routeController != nil {
            let isStuck = detectGpsStuck(location: rawLocation)
            if isStuck && stuckLocationCount >= Constants.maxStuckCount {
                attemptEngineRecovery(lastKnownLocation: rawLocation)
            }
        }
        
        // Detect wrong way driving
        detectWrongWay(location: location, rawLocation: rawLocation, routeProgress: routeProgress)
        
        // Update the user puck
        let trackingLocation = isRouteLineFrozen ? rawLocation : location
        let camera = MLNMapCamera(lookingAtCenter: trackingLocation.coordinate, altitude: Constants.courseTrackingCameraAltitude, pitch: Constants.courseTrackingCameraPitch, heading: trackingLocation.course)
        
        // Update route line to show only remaining portion.
        // Skip when frozen (off-route/rerouting) to prevent route line flicker.
        if !isRouteLineFrozen {
            updateRouteProgress(location: location)
        }
        
        // Add maneuver arrow
        if routeProgress.currentLegProgress.followOnStep != nil {
            navigationMapView.addArrow(route: routeProgress.route, legIndex: routeProgress.legIndex, stepIndex: routeProgress.currentLegProgress.stepIndex + 1)
        } else {
            navigationMapView.removeArrow()
        }
        // Move camera explicitly to GPS on every tick.
        // The Pods SDK's setCamera() lives in RouteMapViewController which we bypass.
        // updateCourseTracking() ignores its camera param; only setCamera() moves the viewport.
        // Guard on tracksUserCourse so the camera stops following when user explores the map.
        if navigationMapView.tracksUserCourse {
            let content = navigationMapView.bounds.inset(by: navigationMapView.safeAreaInsets)
            let edgePaddingTop = max(0, (2 * Constants.courseTrackingUserAnchorRatio - 1)) * content.height
            let edgePadding = UIEdgeInsets(top: edgePaddingTop, left: 0, bottom: 0, right: 0)
            
            let now = Date().timeIntervalSince1970
            let duration: TimeInterval
            if lastCameraUpdateTime > 0 {
                let delta = now - lastCameraUpdateTime
                duration = min(Constants.courseTrackingMaxCameraDuration, max(Constants.courseTrackingMinCameraDuration, delta))
            } else {
                duration = Constants.courseTrackingDefaultCameraDuration
            }
            lastCameraUpdateTime = now
            
            navigationMapView.setCamera(camera, withDuration: duration, animationTimingFunction: CAMediaTimingFunction(name: .linear), edgePadding: edgePadding, completionHandler: nil)
        }
        // Sets userLocationForCourseTracking (required by frame-by-frame) and updates puck bearing.
        navigationMapView.updateCourseTracking(location: trackingLocation, camera: camera, animated: true)
        _distanceRemaining = routeProgress.distanceRemaining
        _durationRemaining = remainingTime.estimate(
            distanceRemaining: routeProgress.distanceRemaining,
            sdkDuration: routeProgress.durationRemaining,
            now: ProcessInfo.processInfo.systemUptime
        )
        sendEvent(eventType: MapEventType.navigationRunning)
        let routeProgressData = encodeRouteProgress(routeProgress: routeProgress, location: location, rawLocation: rawLocation, durationRemaining: _durationRemaining)
        sendEvent(eventType: MapEventType.progressChange, data: routeProgressData)
        
        if let destination = pendingArrivalDestination,
           let distance = distanceToDestination(from: rawLocation, destination: destination),
           distance <= Constants.finalArrivalDistanceThreshold {
            pendingArrivalDestination = nil
            handleFinalArrival()
            return
        }
        
        // Deferred intermediate-waypoint arrival: the SDK fired a premature non-final
        // didArriveAt, so fire the real onWaypointArrival once the user is genuinely close to
        // the stop. Unlike the final arrival we do not return — navigation keeps running.
        if let waypointCoordinate = pendingWaypointArrival,
           let distance = distanceToDestination(from: rawLocation, destination: waypointCoordinate),
           distance <= Constants.waypointArrivalDistanceThreshold {
            pendingWaypointArrival = nil
            sendEvent(eventType: MapEventType.onWaypointArrival, data: "{\"latitude\":\(waypointCoordinate.latitude),\"longitude\":\(waypointCoordinate.longitude)}")
        }
        
        // Handle voice announcements
        handleVoiceAnnouncement(routeProgress: routeProgress, location: location)
    }
    
    // MARK: - reroute
    @objc func rerouted(_ notification: NSNotification) {
        guard let route = routeController?.routeProgress.route else { return }
        self.navigationMapView.showRoutes([route])
        ensureRouteLayersAboveRoads()
        self.navigationMapView.tracksUserCourse = true
        self.navigationMapView.recenterMap()
        
        // Re-initialize vertex tracking for the new rerouted route
        initializeRouteVertices(route: route)
        // Unfreeze route line — new route is ready for progressive updates (before the traffic call,
        // which waits while the line is frozen)
        isRouteLineFrozen = false
        // Closures / toll stations of the old route no longer hold: clear the closures, replace the stations
        // with the new route's (no `null` in between) and call the API now.
        resetIncidentOverlays()
        showRouteTolls(route)
        restartTrafficRefresh()

        // Per-route voice and remaining-time state starts over on the new route.
        voiceQueue.clear(.guidance, stopCurrent: false)
        lastSpokenGuidance = nil
        remainingTime.reset()
        
        // Suppress the userOffRoute event when this reroute is the proactive recalculation
        // that fires right after arriving at an intermediate waypoint — the user is on the
        // waypoint, not off-route, so the Flutter "searching for a new route" overlay would
        // be wrong here. The route line above is still refreshed; we only skip the event.
        if Date().timeIntervalSince(lastWaypointArrivalTime) >= Constants.waypointArrivalRerouteSuppressionWindow,
           let userInfo = notification.object as? RouteController,
           let coordinate = userInfo.locationManager.location?.coordinate {
            sendEvent(eventType: MapEventType.userOffRoute, data: encodeLocation(location: coordinate))
        }

        // Hand the new route (with its geometry) to Dart, as Android does with
        // `routeBuilt` when a reroute response arrives.
        sendEvent(eventType: MapEventType.routeBuilt, data: encodeRoute(route: route))
    }
    
    // MARK: - cancelNavigation
    func cancelNavigation() {
        isEmbeddedNavigation = false
        routeController?.endNavigation()
        navigationMapView.recenterMap()
        suspendNotifications()
        UIApplication.shared.isIdleTimerDisabled = false
        
        // Stop voice and reset state; empty the queue before the session goes inactive
        stopAllVoice()
        currentStepIndex = -1
        hasAnnouncedStepEntry = false
        announcedCountPerStep = 0
        deactivateAudioSession()
        
        // Drop any deferred arrival so it can't fire after cancel
        pendingArrivalDestination = nil
        pendingWaypointArrival = nil
        
        // Reset wrong way state
        wrongWayCount = 0
        lastWrongWayEventTime = .distantPast
        
        // Reset waypoint arrival suppression window
        lastWaypointArrivalTime = .distantPast
        
        // Reset GPS stuck state
        resetGpsStuckState()
        
        // Reset route line freeze state
        isRouteLineFrozen = false
        
        // Reset vertex tracking state
        resetVertexTracking()
        stopTrafficRefresh()
        resetTrafficOverlays()
        
        sendEvent(eventType: MapEventType.navigationCancelled)
    }
    
    // MARK: - Wrong Way Detection
    /// Detect if user is driving in the opposite direction of the route.
    ///
    /// Anti-noise measures:
    /// 1. Consecutive count: require `wrongWayConsecutiveCount` consecutive detections
    /// 2. Speed filter: ignore when speed < `wrongWayMinSpeed` (stationary/slow walk)
    /// 3. Accuracy filter: ignore when GPS accuracy > `wrongWayMaxAccuracy`
    /// 4. Cooldown: only fire event every `wrongWayCooldown` seconds
    /// 5. Auto-reset: reset counter when bearing returns to normal
    ///
    /// - Parameters:
    ///   - location: Snapped location (from RouteController notification) — contains route bearing
    ///   - rawLocation: Raw GPS location — contains user's actual bearing
    ///   - routeProgress: Current route progress
    private func detectWrongWay(location: CLLocation, rawLocation: CLLocation, routeProgress: RouteProgress) {
        
        // 1. Guard: only run during active navigation
        guard isEmbeddedNavigation, routeController != nil else { return }
        
        // 2. Filter noise: skip if GPS accuracy is poor
        guard rawLocation.horizontalAccuracy <= Constants.wrongWayMaxAccuracy, rawLocation.horizontalAccuracy >= 0, rawLocation.course >= 0 else {
            wrongWayCount = 0
            return
        }
        
        // 4. Calculate route bearing independently from step coordinates
        guard let stepCoordinates = routeProgress.currentLegProgress.currentStep.coordinates,
              stepCoordinates.count >= 2 else {
            wrongWayCount = 0
            return
        }
        
        // Find the nearest segment by checking distance from user to each segment
        var bestSegmentIndex = 0
        var bestDistance = CLLocationDistance.greatestFiniteMagnitude
        
        for i in 0..<(stepCoordinates.count - 1) {
            let a = stepCoordinates[i]
            let b = stepCoordinates[i + 1]
            let dist = perpendicularDistance(point: rawLocation.coordinate, segStart: a, segEnd: b)
            if dist < bestDistance {
                bestDistance = dist
                bestSegmentIndex = i
            }
        }
        
        let segStart = stepCoordinates[bestSegmentIndex]
        let segEnd = stepCoordinates[bestSegmentIndex + 1]
        
        // direction(to:) returns -180..180 (atan2 range), normalize to 0..360
        let userBearing = rawLocation.course
        let routeBearing = segStart.direction(to: segEnd).wrap(min: 0, max: 360)
        
        // 6. Calculate shortest angular difference using SDK's built-in method
        let shortestAngle = userBearing.difference(from: routeBearing)
        if shortestAngle > Constants.wrongWayBearingThreshold {
            wrongWayCount += 1
            
            if wrongWayCount >= Constants.wrongWayConsecutiveCount {
                let now = Date()
                if now.timeIntervalSince(lastWrongWayEventTime) > Constants.wrongWayCooldown && rawLocation.speed >= 1.0 {
                    lastWrongWayEventTime = now
                    wrongWayCount = 0
                    sendEvent(
                        eventType: .wrongWayDetected,
                        data: "{\"latitude\":\(rawLocation.coordinate.latitude),\"longitude\":\(rawLocation.coordinate.longitude),\"userBearing\":\(userBearing),\"routeBearing\":\(routeBearing),\"angleDiff\":\(shortestAngle)}"
                    )
                    // Voice feedback: announce wrong way (matching Android voiceWrongWay behavior)
                    if !isMuted {
                        // Not deduplicated: the cooldown above already spaces these out.
                        speakAnnouncement("Bạn đã đi chệch hướng, vui lòng quay lại lộ trình.", deduplicate: false)
                    }
                }
            }
        } else {
            wrongWayCount = 0
        }
    }
    
    /// Calculate perpendicular distance from a point to a line segment
    private func perpendicularDistance(point: CLLocationCoordinate2D, segStart: CLLocationCoordinate2D, segEnd: CLLocationCoordinate2D) -> CLLocationDistance {
        let d = segStart.distance(to: segEnd)
        guard d > 0 else { return point.distance(to: segStart) }
        
        // Project point onto the segment line using parameter t
        let dx = segEnd.latitude - segStart.latitude
        let dy = segEnd.longitude - segStart.longitude
        var t = ((point.latitude - segStart.latitude) * dx + (point.longitude - segStart.longitude) * dy) / (dx * dx + dy * dy)
        t = max(0, min(1, t))  // Clamp to segment
        
        let projected = CLLocationCoordinate2D(
            latitude: segStart.latitude + t * dx,
            longitude: segStart.longitude + t * dy
        )
        return point.distance(to: projected)
    }
    
    // MARK: - GPS Stuck Detection
    
    /// Detect if the GPS engine is stuck (returning stale/frozen location data).
    ///
    /// Distinguishes between:
    /// - **User stationary** (good accuracy, fresh timestamp) → NOT stuck
    /// - **Engine stuck** (position unchanged but frozen timestamp, or poor accuracy) → STUCK
    ///
    /// - Parameter location: Raw GPS location (not snapped)
    /// - Returns: `true` if the location appears stuck this tick
    private func detectGpsStuck(location: CLLocation) -> Bool {
        // Bước 1: First GPS data point — just record and return
        if lastGpsLatitude.isNaN || lastGpsLongitude.isNaN {
            lastGpsLatitude = location.coordinate.latitude
            lastGpsLongitude = location.coordinate.longitude
            return false
        }
        
        // Bước 2: Calculate distance moved
        let lastLocation = CLLocation(latitude: lastGpsLatitude, longitude: lastGpsLongitude)
        let distanceMoved = location.distance(from: lastLocation)
        
        // Bước 3: Check if location.timestamp is frozen (> 2 seconds old)
        let locationTimeAge = Date().timeIntervalSince(location.timestamp)
        let isLocationTimeFrozen = locationTimeAge > 2.0
        
        // Bước 4: Position unchanged?
        let positionUnchanged = distanceMoved < Constants.stuckDistanceThreshold
        
        // Bước 5: If position unchanged, distinguish stuck vs stationary
        var suspectEngineStuck = false
        
        if positionUnchanged {
            // CLLocation.speed returns -1 when invalid, so check >= 0 first
            if isLocationTimeFrozen {
                suspectEngineStuck = true
            } else if location.horizontalAccuracy > 50 {
                suspectEngineStuck = true
            }
            
            if suspectEngineStuck {
                stuckLocationCount += 1
            }
        } else {
            // Position changed → GPS working, reset counter
            stuckLocationCount = 0
        }
        
        // Bước 6: Always update last known position
        lastGpsLatitude = location.coordinate.latitude
        lastGpsLongitude = location.coordinate.longitude
        
        // Bước 7: Return result
        return positionUnchanged
        && stuckLocationCount > 0
        && (isLocationTimeFrozen || location.horizontalAccuracy > 50)
    }
    
    /// Attempt to recover the navigation engine by recreating the RouteController.
    ///
    /// If recovery has been attempted `MAX_ENGINE_RESETS` times, sends `userOffRoute` and stops.
    /// After a successful reset, a 10-second watchdog timer checks whether GPS data has resumed.
    ///
    /// - Parameter lastKnownLocation: The last raw GPS location before the stuck was detected
    private func attemptEngineRecovery(lastKnownLocation: CLLocation) {
        // Safety check 1: Max resets reached
        if engineResetCount >= Constants.maxEngineResets {
            stuckLocationCount = 0
            return
        }
        
        // Safety check 2: Don't reset if navigation is not active
        guard isEmbeddedNavigation, routeController != nil else {
            return
        }
        
        // Begin reset
        engineResetCount += 1
        stuckLocationCount = 0
        
        // Capture current route before tearing down
        guard let currentRoute = routeController?.routeProgress.route else {
            return
        }
        
        // Step 1: Detach notification listeners
        suspendNotifications()
        
        // Step 2: End current navigation
        routeController?.endNavigation()
        
        // Step 3: Create new RouteController with fresh location manager
        routeController = RouteController(
            along: currentRoute,
            directions: self.directions ?? createDirections(),
            locationManager: getNavigationLocationManager(simulated: _simulateRoute)
        )
        routeController?.delegate = self
        routeController?.reroutesProactively = true
        routeController?.resume()
        
        // Step 4: Re-attach notification listeners
        resumeNotifications()
        
        // Step 5: Reset GPS tracking state
        lastGpsLatitude = .nan
        lastGpsLongitude = .nan
        lastProgressTimestamp = 0
        
        // Step 6: Watchdog timer — check GPS resumes within 10 seconds
        let watchdogLat = lastKnownLocation.coordinate.latitude
        let watchdogLng = lastKnownLocation.coordinate.longitude
        DispatchQueue.main.asyncAfter(deadline: .now() + 10) { [weak self] in
            guard let self = self else { return }
            guard self.isEmbeddedNavigation, self.routeController != nil else { return }
            
            let timeSinceReset = Date().timeIntervalSince1970 * 1000 - self.lastProgressTimestamp
            if self.lastProgressTimestamp == 0 || timeSinceReset > 8000 {
                self.sendEvent(
                    eventType: .userOffRoute,
                    data: "{\"latitude\":\(watchdogLat),\"longitude\":\(watchdogLng)}"
                )
            }
        }
    }
    
    /// Reset all GPS stuck detection state. Call when navigation starts, ends, or is cancelled.
    private func resetGpsStuckState() {
        lastGpsLatitude = .nan
        lastGpsLongitude = .nan
        stuckLocationCount = 0
        engineResetCount = 0
        lastProgressTimestamp = 0
        lastCameraUpdateTime = 0
    }
    
    // MARK: - mute
    func mute(arguments: NSDictionary?, result: @escaping FlutterResult) {
        guard let muted = arguments?["isMute"] as? Bool else { return }
        isMuted = muted
        NavigationSettings.shared.voiceMuted = muted
        
        // Muting stops and drops guidance only; app clips are muted by their producer.
        if muted {
            voiceQueue.clear(.guidance, stopCurrent: true)
            lastSpokenGuidance = nil
        }
        result(true)
    }
    
    // MARK: - Voice Announcement Handling
    
    /// Configure audio session for voice playback
    private func configureAudioSession() {
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .voicePrompt, options: [.duckOthers, .mixWithOthers])
            try session.setActive(true)
        } catch {
            NSLog("Audio session error: \(error)")
        }
    }
    
    private func calculateEndStepThreshold(speedMps: Double) -> Double {
        if speedMps < 1.0 { return Constants.endStepThreshold }
        let threshold = speedMps * Constants.announcementLeadTimeSeconds
        return max(Constants.minEndStepThreshold, min(threshold, Constants.maxEndStepThreshold))
    }
    
    /// Handle voice announcement based on route progress
    private func handleVoiceAnnouncement(routeProgress: RouteProgress, location: CLLocation) {
        guard !isMuted else { return }
        
        let currentStep = routeProgress.currentLegProgress.currentStep
        let stepIndex = routeProgress.currentLegProgress.stepIndex
        let distanceRemaining = routeProgress.currentLegProgress.currentStepProgress.distanceRemaining
        
        // Skip steps that have no instruction data (e.g. degenerate or arrival steps)
        guard let instructions = currentStep.instructionsDisplayedAlongStep,
              !instructions.isEmpty,
              instructions.first?.primaryInstruction != nil else {
            return
        }
        
        // Detect step change - reset flags
        if stepIndex != currentStepIndex {
            currentStepIndex = stepIndex
            hasAnnouncedStepEntry = false
            announcedCountPerStep = 0
        }
        
        // Announcement 1: Step entry (with distance) - announce once when entering a new step
        if !hasAnnouncedStepEntry {
            hasAnnouncedStepEntry = true
            
            // Only play start-of-step voice when the step is long enough (≥ MIN_STEP_DISTANCE_FOR_START_VOICE)
            // Short steps (alleys, quick turns) only get end-of-step announcement
            if currentStep.distance >= Constants.minStepDistanceForStartVoice {
                let announcement = buildAnnouncementText(
                    step: currentStep,
                    exit: routeProgress.currentLegProgress.upComingStep?.exitIndex,
                    distanceRemaining: distanceRemaining,
                    includeDistance: true
                )
                
                if !announcement.isEmpty {
                    speakAnnouncement(announcement)
                }
            }
            return
        }
        
        // Speed-adaptive threshold: faster speed → earlier announcement
        let dynamicThreshold = calculateEndStepThreshold(speedMps: location.speed)
        
        // Announcement 2: Turn now (no distance) - announce once when near maneuver
        if distanceRemaining <= dynamicThreshold && announcedCountPerStep == 0 {
            announcedCountPerStep += 1
            
            let announcement = buildAnnouncementText(
                step: currentStep,
                exit: routeProgress.currentLegProgress.upComingStep?.exitIndex,
                distanceRemaining: distanceRemaining,
                includeDistance: distanceRemaining > Constants.minEndStepThreshold
            )
            if !announcement.isEmpty {
                speakAnnouncement(announcement)
            }
        }
    }
    
    /// Build announcement text for the maneuver at the end of `step`, VietMap mode:
    /// the street is the banner's primary text and the roundabout exit comes from the
    /// step the maneuver leads into (`exit`).
    private func buildAnnouncementText(step: RouteStep, exit: Int?, distanceRemaining: Double, includeDistance: Bool) -> String {
        let primaryInstruction = step.instructionsDisplayedAlongStep?.first?.primaryInstruction
        // `.none` is the SDK's "unknown"; treat it like a missing field, as Android does.
        let type = primaryInstruction?.maneuverType.description
        let modifier = primaryInstruction?.maneuverDirection.description
        return SpokenInstruction.build(
            type: type == "none" ? nil : type,
            modifier: modifier == "none" ? nil : modifier,
            street: primaryInstruction?.text,
            exit: exit,
            distanceMeters: includeDistance ? distanceRemaining : nil
        )
    }

    /// Queues a sentence. The queue never cuts what is playing, so a sentence is not
    /// interrupted by the next one; a newer guidance sentence replaces a pending one.
    private func speakAnnouncement(_ text: String, deduplicate: Bool = true) {
        if deduplicate {
            if text == lastSpokenGuidance { return }
            lastSpokenGuidance = text
        }
        configureAudioSession()
        voicePlayer.language = _language
        voiceQueue.enqueue(.speech(text))
    }

    /// Queues a WAV clip from the app (e.g. `mapzone_nav_speed_alert`). Returns false
    /// to Dart when there is no clip, so the app can play it itself.
    func enqueueVoice(arguments: NSDictionary?, result: @escaping FlutterResult) {
        guard let typed = arguments?["wav"] as? FlutterStandardTypedData, !typed.data.isEmpty else {
            result(false)
            return
        }
        let priority = min(max(arguments?["priority"] as? Int ?? 1, 0), 2)
        configureAudioSession()
        voiceQueue.enqueue(.wav(typed.data, priority: priority))
        result(true)
    }

    /// Stops what is playing and drops everything queued.
    private func stopAllVoice() {
        voiceQueue.clear(nil, stopCurrent: true)
        lastSpokenGuidance = nil
    }

    /// Deactivate audio session when navigation ends to allow other apps to resume audio
    private func deactivateAudioSession() {
        do {
            try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        } catch {
            NSLog("Audio session deactivation error: \(error)")
        }
    }
    
    // MARK: - Route Vertex Tracking
    
    /// Initialize vertex tracking state from a route's coordinates.
    /// Call when navigation starts or a new route is received.
    private func initializeRouteVertices(route: Route) {
        guard let coords = route.coordinates, !coords.isEmpty else {
            originalRoutePoints = nil
            originalRouteCongestion = nil
            return
        }
        originalRoutePoints = coords
        currentSegmentIndex = 0
        originalRouteCongestion = routeCongestionLevels(route)
    }

    /// Congestion of each segment of `route.coordinates` from the route response; nil when it has none.
    private func routeCongestionLevels(_ route: Route) -> [String]? {
        guard let coords = route.coordinates else { return nil }
        // Legs join end to start, so their segments add up to the segments of the whole route.
        let legLevels = route.legs.map { $0.segmentCongestionLevels }
        guard legLevels.allSatisfy({ $0 != nil }) else { return nil }
        let levels = legLevels.flatMap { $0! }.map { String(describing: $0) }
        return levels.count == coords.count - 1 ? levels : nil
    }
    
    /// Reset vertex tracking state. Call when navigation ends.
    private func resetVertexTracking() {
        originalRoutePoints = nil
        originalRouteCongestion = nil
        currentSegmentIndex = 0
    }
    
    /// Project a point onto a segment and return the projected coordinate and squared distance.
    ///
    /// Uses vector dot-product math. The `t` parameter is clamped to [0,1] so the
    /// projected point always lies on the segment.
    ///
    /// - Parameters:
    ///   - point: The point to project (user location)
    ///   - segStart: Start of the segment
    ///   - segEnd: End of the segment
    /// - Returns: Tuple of (projected coordinate, squared distance from point to projection)
    private func projectPointOnSegment(
        point: CLLocationCoordinate2D,
        segStart: CLLocationCoordinate2D,
        segEnd: CLLocationCoordinate2D
    ) -> (CLLocationCoordinate2D, Double) {
        let ax = segEnd.longitude - segStart.longitude
        let ay = segEnd.latitude - segStart.latitude
        let bx = point.longitude - segStart.longitude
        let by = point.latitude - segStart.latitude
        
        let dotAA = ax * ax + ay * ay
        
        // Degenerate segment (zero length)
        if dotAA == 0 {
            let dx = point.longitude - segStart.longitude
            let dy = point.latitude - segStart.latitude
            return (segStart, dx * dx + dy * dy)
        }
        
        let dotAB = ax * bx + ay * by
        let t = max(0.0, min(1.0, dotAB / dotAA))
        
        let projLng = segStart.longitude + t * ax
        let projLat = segStart.latitude + t * ay
        
        let dx = point.longitude - projLng
        let dy = point.latitude - projLat
        let sqDist = dx * dx + dy * dy
        
        return (CLLocationCoordinate2D(latitude: projLat, longitude: projLng), sqDist)
    }
    
    /// Update the route line on the map to show only the remaining portion.
    ///
    /// Algorithm:
    /// 1. Search a small window around `currentSegmentIndex` for the nearest segment
    /// 2. Project user location onto that segment (snap point)
    /// 3. Enforce strict forward progress
    /// 4. Slice originalRoutePoints from currentSegmentIndex+1 to end, prepend snap point
    /// 5. Update the MLNShapeSource on the map style
    private func updateRouteProgress(location: CLLocation) {
        guard let points = originalRoutePoints, points.count >= 2 else { return }
        
        let userCoord = location.coordinate
        let totalSegments = points.count - 1
        
        // Step 1: Search window (anti-jitter)
        let searchStart = max(0, currentSegmentIndex - Constants.routeBackWindow)
        let searchEnd = min(totalSegments - 1, currentSegmentIndex + Constants.routeSearchWindow)
        
        // Step 2: Find nearest segment in the window
        var bestSqDist = Double.greatestFiniteMagnitude
        var bestIndex = currentSegmentIndex
        var bestProj = userCoord  // fallback
        
        for i in searchStart...searchEnd {
            let (proj, sqDist) = projectPointOnSegment(
                point: userCoord,
                segStart: points[i],
                segEnd: points[i + 1]
            )
            if sqDist < bestSqDist {
                bestSqDist = sqDist
                bestIndex = i
                bestProj = proj
            }
        }
        
        // Step 3: Strict forward progress
        if bestIndex < currentSegmentIndex {
            // GPS jitter — re-project on current segment instead
            let safeEnd = min(currentSegmentIndex + 1, totalSegments)
            let (proj, _) = projectPointOnSegment(
                point: userCoord,
                segStart: points[currentSegmentIndex],
                segEnd: points[safeEnd]
            )
            bestProj = proj
        } else {
            currentSegmentIndex = bestIndex
        }
        updateIncidents()
        
        // Step 4: Build remaining route coordinates
        let sliceStartIndex = currentSegmentIndex + 1
        guard sliceStartIndex <= totalSegments else { return }
        
        var remainingCoords = [bestProj]
        remainingCoords.append(contentsOf: points[sliceStartIndex...])
        
        // Step 5: Update the map source shapes
        guard let style = navigationMapView.style else { return }
        
        // Update main route source
        if let source = style.source(withIdentifier: "routeSource") as? MLNShapeSource {
            if let congestion = originalRouteCongestion {
                source.shape = MLNShapeCollectionFeature(
                    shapes: congestionPolylines(remainingCoords, levels: Array(congestion[currentSegmentIndex...]))
                )
            } else {
                let polyline = MLNPolylineFeature(coordinates: remainingCoords, count: UInt(remainingCoords.count))
                polyline.attributes["isAlternateRoute"] = false
                source.shape = MLNShapeCollectionFeature(shapes: [polyline])
            }
        }
        
        // Update casing source
        if let casingSource = style.source(withIdentifier: "routeCasingSource") as? MLNShapeSource {
            let casingPolyline = MLNPolylineFeature(coordinates: remainingCoords, count: UInt(remainingCoords.count))
            casingPolyline.attributes["isCurrentLeg"] = true
            casingSource.shape = MLNShapeCollectionFeature(shapes: [casingPolyline])
        }
    }
    
    // MARK: - Route Traffic
    /// Calls the traffic API now for the route being driven, then every interval; a call still in flight
    /// for the previous route is dropped.
    private func restartTrafficRefresh() {
        stopTrafficRefresh()
        // `originalRoutePoints` is set only while a route is being driven (nil after the end of navigation).
        guard _traffic, isEmbeddedNavigation, originalRoutePoints != nil else { return }
        let timer = Timer(timeInterval: _trafficRefreshInterval, repeats: true) { [weak self] _ in
            self?.refreshTraffic()
        }
        RunLoop.main.add(timer, forMode: .common)
        trafficRefreshTimer = timer
        refreshTraffic()
    }

    /// Stops calling the API: the periodic call while navigating, and the route preview's pending / running
    /// call. A result still on its way is dropped.
    private func stopTrafficRefresh() {
        trafficRefreshGeneration += 1
        trafficRefreshTimer?.invalidate()
        trafficRefreshTimer = nil
        trafficRetry?.cancel()
        trafficRetry = nil
        previewTrafficWork?.cancel()
        previewTrafficWork = nil
        previewTrafficTask?.cancel()
        previewTrafficTask = nil
    }

    /// Route preview (not navigating): draws / reports the toll stations of the selected route now, then
    /// calls the traffic API for it after `Constants.previewTrafficDebounce`. Selecting another route while
    /// waiting or while the API runs cancels the previous call, so quick taps send only the last route. The
    /// previous route's data is cleared right away. No periodic call.
    private func schedulePreviewTraffic() {
        // `originalRoutePoints` is set only while a route is being driven.
        guard originalRoutePoints == nil else { return }
        stopTrafficRefresh()
        // The new route's toll stations replace the previous ones (no `null` in between).
        resetIncidentOverlays()
        previewCongestion = nil
        showRouteTolls(routes?.first)
        guard _traffic, routes?.first != nil else { return }
        let work = DispatchWorkItem { [weak self] in self?.fetchPreviewTraffic() }
        previewTrafficWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + Constants.previewTrafficDebounce, execute: work)
    }

    /// One traffic call for the route selected on the route preview: the window starts at the route start.
    private func fetchPreviewTraffic() {
        previewTrafficWork = nil
        guard _traffic, originalRoutePoints == nil,
              let route = routes?.first, let coords = route.coordinates, coords.count >= 2 else { return }
        let profile = route.routeOptions.profileIdentifier.rawValue.replacingOccurrences(of: "mapbox/", with: "")
        guard RouteTrafficApi.supportsProfile(profile) else { return }
        let line = coords.map { GeoPoint(lat: $0.latitude, lng: $0.longitude) }
        let cum = RouteTrafficApi.cumulativeLengths(line)
        guard let to = RouteTrafficApi.windowEnd(cum: cum, fromVertex: 0) else { return }
        let generation = trafficRefreshGeneration
        previewTrafficTask = routeTraffic.fetch(url: RouteTrafficApi.url, line: line, cum: cum, fromVertex: 0, toVertex: to,
                                                purpose: "preview") { [weak self] update in
            // Another route selected, the route cleared or navigation started while the API was running.
            guard let self = self, generation == self.trafficRefreshGeneration,
                  self.originalRoutePoints == nil, self.routes?.first === route else { return }
            self.previewTrafficTask = nil
            guard let update = update else { return }
            self.applyTrafficUpdate(route: route, cum: cum, update: update, navigating: false)
        }
    }

    /// Route preview: draws `levels` (one per segment of `route.coordinates`) on the selected route,
    /// with the other routes under it as the SDK draws them (`NavigationMapView.shape(for:legIndex:)`).
    private func drawPreviewCongestion(route: Route, levels: [String]) {
        guard let routes = routes, routes.first === route, let coords = route.coordinates,
              let source = navigationMapView?.style?.source(withIdentifier: "routeSource") as? MLNShapeSource else { return }
        let alternates: [MLNPolylineFeature] = routes.dropFirst().compactMap { alternate in
            guard let coordinates = alternate.coordinates, coordinates.count >= 2 else { return nil }
            let polyline = MLNPolylineFeature(coordinates: coordinates, count: UInt(coordinates.count))
            polyline.attributes["isAlternateRoute"] = true
            return polyline
        }
        source.shape = MLNShapeCollectionFeature(shapes: alternates + congestionPolylines(coords, levels: levels))
    }

    /// One traffic call: sends the route from the current segment up to `RouteTrafficApi.maxWindowMeters`
    /// ahead. While off-route / rerouting it tries again shortly instead, without calling the API.
    private func refreshTraffic() {
        guard _traffic, isEmbeddedNavigation,
              let points = originalRoutePoints, points.count >= 2,
              let route = routeController?.routeProgress.route else { return }
        let profile = route.routeOptions.profileIdentifier.rawValue.replacingOccurrences(of: "mapbox/", with: "")
        guard RouteTrafficApi.supportsProfile(profile) else { return }
        let generation = trafficRefreshGeneration
        guard !isRouteLineFrozen else {
            // One retry at a time: the interval timer may fire again while still off-route.
            guard trafficRetry == nil else { return }
            let retry = DispatchWorkItem { [weak self] in
                guard let self = self, generation == self.trafficRefreshGeneration else { return }
                self.trafficRetry = nil
                self.refreshTraffic()
            }
            trafficRetry = retry
            DispatchQueue.main.asyncAfter(deadline: .now() + 3, execute: retry)
            return
        }
        let line = points.map { GeoPoint(lat: $0.latitude, lng: $0.longitude) }
        let cum = RouteTrafficApi.cumulativeLengths(line)
        let from = min(currentSegmentIndex, line.count - 2)
        guard let to = RouteTrafficApi.windowEnd(cum: cum, fromVertex: from) else { return }
        routeTraffic.fetch(url: RouteTrafficApi.url, line: line, cum: cum, fromVertex: from, toVertex: to,
                           purpose: "navigation") { [weak self] update in
            // The route changed or navigation stopped while the API was running.
            // Off-route meanwhile: the reroute that follows calls the API again for its own route.
            guard let self = self, let update = update,
                  generation == self.trafficRefreshGeneration, !self.isRouteLineFrozen,
                  self.originalRoutePoints?.count == line.count else { return }
            self.applyTrafficUpdate(route: route, cum: cum, update: update)
        }
    }

    /// Draws / reports one traffic call: closures / incidents, and the congestion the next
    /// `updateRouteProgress` draws. With `navigating` false (route preview) it counts from the route start,
    /// alerts nothing and draws the congestion on the route line now.
    private func applyTrafficUpdate(route: Route, cum: [Double], update: TrafficUpdate, navigating: Bool = true) {
        // Distances sent to Dart in the unit of RouteProgressEvent.distanceTraveled (route.distance).
        let length = cum[cum.count - 1]
        let scale = length > 0 && route.distance > 0 ? route.distance / length : 1
        // On the preview the route controller may still hold the previous trip.
        let along = navigating ? alongOnLine(scale: scale) ?? cum[min(currentSegmentIndex, cum.count - 1)] : 0
        guard _traffic else { return }
        trafficScale = scale
        routeClosures = RouteTrafficApi.closuresAhead(update.closures, alongMeters: along)
        routeIncidents = RouteTrafficApi.incidentsAhead(update.incidents, alongMeters: along)
        routeIncidentLayer.show(routeClosures, routeIncidents)
        guard navigating else {
            let levels = RouteTrafficApi.mergeCongestion(
                previous: routeCongestionLevels(route), segments: cum.count - 1, update: update
            )
            previewCongestion = (route, levels)
            drawPreviewCongestion(route: route, levels: levels)
            return
        }
        alertIncidents(alongMeters: along)
        originalRouteCongestion = RouteTrafficApi.mergeCongestion(
            previous: originalRouteCongestion, segments: cum.count - 1, update: update
        )
    }

    /// As the user drives: takes the closures / incidents driven past off the map, then alerts the
    /// incidents now near.
    private func updateIncidents() {
        guard !routeIncidents.isEmpty, let along = alongOnLine(scale: trafficScale) else { return }
        if routeIncidents.contains(where: { $0.distanceToEnd <= along }) || routeClosures.contains(where: { $0.distanceToEnd <= along }) {
            routeClosures = RouteTrafficApi.closuresAhead(routeClosures, alongMeters: along)
            routeIncidents = RouteTrafficApi.incidentsAhead(routeIncidents, alongMeters: along)
            routeIncidentLayer.show(routeClosures, routeIncidents)
        }
        alertIncidents(alongMeters: along)
    }

    /// Distance (m) driven along the route geometry: the SDK's distance traveled (route unit) turned into
    /// geometry meters with `scale`, like Android. Exact within a segment, unlike the current vertex.
    private func alongOnLine(scale: Double) -> Double? {
        guard scale > 0, let progress = routeController?.routeProgress else { return nil }
        return progress.distanceTraveled / scale
    }

    /// Sends `routeIncidentsAhead` for the nearest cluster of incidents within `incidentAlertDistance` not
    /// alerted yet (when the app turned `incidentAlerts` on). One cluster at a time: a next one that is near
    /// too is sent at a later progress update.
    private func alertIncidents(alongMeters along: Double) {
        guard _incidentAlerts, !routeIncidents.isEmpty, trafficScale > 0,
              let cluster = RouteTrafficApi.nextIncidentAlert(routeIncidents, alongMeters: along,
                                                              alertMeters: _incidentAlertDistance / trafficScale,
                                                              alerted: alertedIncidents) else { return }
        cluster.forEach { alertedIncidents.insert($0.key) }
        sendEvent(eventType: MapEventType.routeIncidentsAhead,
                  data: RouteTrafficApi.incidentsEventJson(cluster, alongMeters: along, scale: trafficScale))
    }

    /// Clears the closures, incidents and toll stations drawn (route changed, navigation stopped); when
    /// Dart was sent toll stations, tells it they are gone (`currentRouteTollsChanged` null).
    private func resetTrafficOverlays() {
        resetIncidentOverlays()
        clearTolls()
    }

    /// Clears the closures / incidents drawn when the route changes; `showRouteTolls` replaces the stations.
    private func resetIncidentOverlays() {
        clearIncidents()
        trafficScale = 1
    }

    private func clearIncidents() {
        routeClosures = []
        routeIncidents = []
        routeIncidentLayer.clear()
    }

    private func clearTolls() {
        tollStationLayer.clear()
        if tollsReported {
            tollsReported = false
            sendEvent(eventType: MapEventType.currentRouteTollsChanged,
                      data: RouteTolls.eventJson(routeIndex: 0, tolls: nil))
        }
    }

    /// Draws the toll stations of `route` (from its route response, the whole route) and reports them to
    /// Dart (`currentRouteTollsChanged`) when the app turned `TrafficOptions.tolls` on. Stations of `route`
    /// unknown (no `tolls` in the response): clears the stations drawn and reports them unknown when some
    /// were reported.
    private func showRouteTolls(_ route: Route?) {
        guard _tolls else { return }
        guard let route = route, let tolls = route.tollStations else {
            clearTolls()
            return
        }
        // Distances sent to Dart in the unit of RouteProgressEvent.distanceTraveled (route.distance).
        let scale = tolls.lineLength > 0 && route.distance > 0 ? route.distance / tolls.lineLength : 1
        let routeIndex = builtRoutes.firstIndex { $0 === route } ?? 0
        tollStationLayer.show(tolls.stations)
        sendEvent(eventType: MapEventType.currentRouteTollsChanged,
                  data: RouteTolls.eventJson(routeIndex: routeIndex, tolls: tolls.stations, scale: scale))
        tollsReported = true
    }

    /// Main route colour: the congestion colours of the SDK when `traffic` is on
    /// (unknown / low keep the route colour), otherwise the plain route colour.
    private func routeLineColorExpression() -> NSExpression {
        let mapView = navigationMapView
        let main = NSExpression(forConstantValue: mapView?.routeLineColor ?? UIColor(red: 0.214, green: 0.559, blue: 0.985, alpha: 1))
        var color = main
        if _traffic, let mapView = mapView {
            let levels: [(String, UIColor)] = [
                ("moderate", mapView.trafficModerateColor),
                ("heavy", mapView.trafficHeavyColor),
                ("severe", mapView.trafficSevereColor),
            ]
            for (level, levelColor) in levels.reversed() {
                color = NSExpression(
                    forConditional: NSPredicate(format: "congestion == %@", level),
                    trueExpression: NSExpression(forConstantValue: levelColor),
                    falseExpression: color
                )
            }
        }
        return NSExpression(
            forConditional: NSPredicate(format: "isAlternateRoute == true"),
            trueExpression: NSExpression(forConstantValue: mapView?.routeLineAlternativeColor ?? UIColor.gray),
            falseExpression: color
        )
    }

    /// The remaining route as one polyline per run of equal congestion (`levels[i]` is the level of
    /// segment `coords[i]` → `coords[i + 1]`), the same attributes as the SDK's route shape.
    private func congestionPolylines(_ coords: [CLLocationCoordinate2D], levels: [String]) -> [MLNPolylineFeature] {
        var features: [MLNPolylineFeature] = []
        var start = 0
        let count = min(levels.count, coords.count - 1)
        guard count > 0 else { return [] }
        for i in 1...count where i == count || levels[i] != levels[start] {
            let run = Array(coords[start...i])
            let polyline = MLNPolylineFeature(coordinates: run, count: UInt(run.count))
            polyline.attributes = [MBCongestionAttribute: levels[start], "isAlternateRoute": false]
            features.append(polyline)
            start = i
        }
        return features
    }

    // MARK: - Ensure Route Layers Above Roads
    /// Ensures route line layers are properly positioned above road layers.
    ///
    /// The SDK's `showRoutes()` hardcodes `layer.identifier == "vmadmin_province"`
    /// for layer insertion. When a map style (e.g. dark style) does not contain
    /// this layer, the route layers are never inserted into the style.
    ///
    /// This method checks if route layers exist; if not, it creates and inserts
    /// them just below the first `MLNSymbolStyleLayer`, ensuring visibility above
    /// all road/fill/line layers regardless of map style.
    private func ensureRouteLayersAboveRoads() {
        guard let style = navigationMapView?.style else { return }
        
        let routeLayerId = "routeLayer"
        let routeCasingLayerId = "routeLayerCasing"
        let routeSourceId = "routeSource"
        let routeCasingSourceId = "routeCasingSource"
        
        // If route layer already exists, the SDK inserted it successfully
        if let existing = style.layer(withIdentifier: routeLayerId) as? MLNLineStyleLayer {
            if _traffic { existing.lineColor = routeLineColorExpression() }
            return
        }
        
        // Route layer doesn't exist — need to manually create and insert it
        guard let routeSource = style.source(withIdentifier: routeSourceId) as? MLNShapeSource else { return }
        
        // Create the route line layer (matching SDK's routeStyleLayer)
        let line = MLNLineStyleLayer(identifier: routeLayerId, source: routeSource)
        line.lineWidth = NSExpression(
            forMLNInterpolating: .zoomLevelVariable,
            curveType: .linear,
            parameters: nil,
            stops: NSExpression(forConstantValue: MBRouteLineWidthByZoomLevel)
        )
        line.lineColor = routeLineColorExpression()
        line.lineOpacity = NSExpression(
            forConditional: NSPredicate(format: "isAlternateRoute == true"),
            trueExpression: NSExpression(forConstantValue: 1.0),
            falseExpression: NSExpression(forConstantValue: 1.0)
        )
        line.lineCap = NSExpression(forConstantValue: "round")
        line.lineJoin = NSExpression(forConstantValue: "round")
        
        // Create the route casing layer (matching SDK's routeCasingStyleLayer)
        let lineCasing: MLNLineStyleLayer
        if let casingSource = style.source(withIdentifier: routeCasingSourceId) as? MLNShapeSource {
            lineCasing = MLNLineStyleLayer(identifier: routeCasingLayerId, source: casingSource)
        } else {
            // Fallback: use route source for casing if casing source doesn't exist
            lineCasing = MLNLineStyleLayer(identifier: routeCasingLayerId, source: routeSource)
        }
        lineCasing.lineWidth = NSExpression(
            forMLNInterpolating: .zoomLevelVariable,
            curveType: .linear,
            parameters: nil,
            stops: NSExpression(forConstantValue: MBRouteLineWidthByZoomLevel.multiplied(by: 1.5))
        )
        lineCasing.lineColor = NSExpression(
            forConditional: NSPredicate(format: "isAlternateRoute == true"),
            trueExpression: NSExpression(forConstantValue: navigationMapView?.routeLineCasingAlternativeColor ?? UIColor.gray),
            falseExpression: NSExpression(forConstantValue: navigationMapView?.routeLineCasingColor ?? UIColor(red: 0.149, green: 0.388, blue: 0.686, alpha: 1))
        )
        lineCasing.lineOpacity = NSExpression(
            forConditional: NSPredicate(format: "isAlternateRoute == true"),
            trueExpression: NSExpression(forConstantValue: 1.0),
            falseExpression: NSExpression(forConstantValue: 1.0)
        )
        lineCasing.lineCap = NSExpression(forConstantValue: "round")
        lineCasing.lineJoin = NSExpression(forConstantValue: "round")
        
        // Find the first MLNSymbolStyleLayer to insert route layers below it.
        // This places route lines above all road/fill layers but below labels/POIs.
        var inserted = false
        for layer in style.layers {
            if layer is MLNSymbolStyleLayer {
                style.insertLayer(lineCasing, below: layer)
                style.insertLayer(line, above: lineCasing)
                inserted = true
                break
            }
        }
        
        // Fallback: if no symbol layer found, just add on top
        if !inserted {
            style.addLayer(lineCasing)
            style.addLayer(line)
        }
    }
}

// MARK: - NavigationMapViewDelegate
extension FlutterMapNavigationView : NavigationMapViewDelegate {
    public func navigationMapView(_ mapView: NavigationMapView, didSelect route: Route) {
        isClickOnRoute = true
        guard let routes = routes else { return }
        // Before `routes` is reordered below: the position in the response, as Android sends it.
        let responseIndex = builtRoutes.firstIndex { $0 === route }
        guard let index = routes.firstIndex(where: { $0 == route }) else { return }
        // The SDK reports a tap on the selected route too: on the preview, keep its line and traffic data
        // (reordering redraws the routes without congestion), as Android does.
        let reselected = index == 0 && !isEmbeddedNavigation
        if !reselected {
            self.routes!.remove(at: index)
            self.routes!.insert(route, at: 0)
            self._routes!.remove(at: index)
            self._routes!.insert(route, at: 0)
        }
        if isEmbeddedNavigation {
            self.startNavigationNewRoute(route: route)
        } else if !reselected {
            schedulePreviewTraffic()
        }
        
        sendEvent(eventType: MapEventType.onNewRouteSelected, data: encodeRoute(route: route, routeIndex: responseIndex))
    }
}

extension FlutterMapNavigationView : MLNMapViewDelegate {
    public func mapViewDidFinishLoadingMap(_ mapView: MLNMapView) {
        sendEvent(eventType: MapEventType.mapReady)
    }

    private func buildRoadLayerIds(_ style: MLNStyle) -> [String] {
        style.layers
            .compactMap { $0 as? MLNLineStyleLayer }
            .filter { $0.sourceLayerIdentifier == "road" || $0.sourceLayerIdentifier == "transportation" }
            .map { $0.identifier }
            .filter { id in
                !id.contains("casing") && !id.contains("path") &&
                !id.contains("ferry") && !id.contains("construction") &&
                !id.contains("rail")
            }
    }
    
    public func mapViewDidFinishRenderingMap(_ mapView: MLNMapView, fullyRendered: Bool) {
        sendEvent(eventType: MapEventType.onMapRendered)
    }
    
    // Mirror what Pods SDK's updateCourseTrackingAfterDidFinishRenderingFrame() does internally.
    // On every rendered frame, convert the GPS coordinate to the current screen point and place
    // the puck there. During camera animation, the screen point changes each frame so the puck
    // glides smoothly with the GPS instead of lagging behind.
    public func mapViewDidFinishRenderingFrame(_ mapView: MLNMapView, fullyRendered: Bool) {
        mapViewCapturer?.markFrameRendered()
        guard navigationMapView.tracksUserCourse,
              let location = currentLocation,
              let puck = navigationMapView.userCourseView else { return }
        puck.center = navigationMapView.convert(location.coordinate, toPointTo: navigationMapView)
    }
    
    public func mapView(_ mapView: MLNMapView, imageFor annotation: MLNAnnotation) -> MLNAnnotationImage? {
        // Find the markerId for this annotation
        var foundMarkerId: Int? = nil
        for (id, marker) in listMarker {
            if let markerAnnotation = marker as? MLNAnnotation,
               markerAnnotation.coordinate.latitude == annotation.coordinate.latitude,
               markerAnnotation.coordinate.longitude == annotation.coordinate.longitude {
                foundMarkerId = id
                break
            }
        }
        
        // Get image data for this specific marker
        guard let markerId = foundMarkerId,
              let imageInfo = markerImageData[markerId] else {
            return nil
        }
        
        guard let img = UIImage(data: imageInfo.data) else { return nil }
        
        var image: UIImage? = nil
        if let width = imageInfo.width, let height = imageInfo.height {
            image = resizeImage(image: img, targetSize: CGSize(width: width, height: height))
        } else {
            image = img
        }
        
        guard let finalImage = image else { return nil }
        
        // Use unique reuseIdentifier per marker to prevent image caching issues
        let annotationImage = MLNAnnotationImage(image: finalImage, reuseIdentifier: "customAnnotation\(markerId)")
        return annotationImage
    }
    
    public func mapView(_ mapView: MLNMapView, annotationCanShowCallout annotation: MLNAnnotation) -> Bool {
        for(markerId,element) in listMarker{
            if((element as! MLNAnnotation).hash == annotation.hash){
                let mk:String = "{'markerId':\(markerId)}"
                sendEvent(eventType: MapEventType.markerClicked,data:mk)
                return false
            }
        }
        return true
        
    }
    
    public  func mapView(_ mapView: MLNMapView, leftCalloutAccessoryViewFor annotation: MLNAnnotation) -> UIView? {
        
        let imageView = UIImageView(image: UIImage(named: "leftAccessoryImage"))
        
        return imageView
        
    }
    
    public  func mapView(_ mapView: MLNMapView, rightCalloutAccessoryViewFor annotation: MLNAnnotation) -> UIView? {
        
        let button = UIButton(type: .detailDisclosure)
        
        return button
        
    }
    
    public func mapView(_ mapView: MLNMapView, fillColorForPolygonAnnotation annotation: MLNPolygon) -> UIColor {
        
        return UIColor.red.withAlphaComponent(0.5)
        
    }
}
// MARK: - UIGestureRecognizerDelegate
extension FlutterMapNavigationView : UIGestureRecognizerDelegate {
    
    public func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        return true
    }
    
    @objc func handleLongPress(_ gesture: UILongPressGestureRecognizer) {
        guard gesture.state == .ended else { return }
        // Don't fire long press event if we just finished dragging a marker
        // guard !isDraggingMarker else { return }
        let location = navigationMapView.convert(gesture.location(in: navigationMapView), toCoordinateFrom: navigationMapView)
        
        let screenPosition = gesture.location(in: navigationMapView)
        sendEvent(eventType: MapEventType.onMapClick, data: encodeClickPosition(location: location,position: screenPosition))
    }
    
    @objc func handlePress(_ gesture: UITapGestureRecognizer) {
        guard gesture.state == .ended else { return }
        //        if(isClickOnRoute){
        //            isClickOnRoute = false
        //            return
        //        }
        let location = navigationMapView.convert(gesture.location(in: navigationMapView), toCoordinateFrom: navigationMapView)
        let screenPosition = gesture.location(in: navigationMapView)
        sendEvent(eventType: MapEventType.onMapClick, data: encodeClickPosition(location: location,position: screenPosition))
    }
    
    @objc public func mapViewRegionIsChanging(_ mapView: MLNMapView) {
        navigationMapView.updateCourseTracking(location: currentLocation, animated: false)
        //        throttler.throttle {
        //            print("Map is changinggggg")
        //            self.sendEvent(eventType: MapEventType.onMapMove)
        //        }
        //        debouncer.debounce {
        //            print("Map is changed")
        //            self.sendEvent(eventType: MapEventType.onMapMoveEnd)
        //        }
        
    }
    
    @objc func handlePanGesture(_ gestureRecognizer: UIPanGestureRecognizer) {
        if gestureRecognizer.state == .began {
            
        } else if gestureRecognizer.state == .changed {
            navigationMapView.updateCourseTracking(location: currentLocation, animated: true)
            sendEvent(eventType: MapEventType.onMapMove)
        } else if gestureRecognizer.state == .ended {
            sendEvent(eventType: MapEventType.onMapMoveEnd)
        }
    }
    
    // MARK: - requestRoute
    func requestRoute(destination: CLLocationCoordinate2D) {
        sendEvent(eventType: MapEventType.routeBuilding)
        
        guard let userLocation = navigationMapView.userLocation?.location else { return }
        let location = CLLocation(latitude: userLocation.coordinate.latitude,
                                  longitude: userLocation.coordinate.longitude)
        let userWaypoint = Waypoint(location: location, name: "Vị trí của bạn")
        let destinationWaypoint = Waypoint(coordinate: destination, name: "Điểm đến của bạn")
        
        let routeOptions = NavigationRouteOptions(waypoints: [userWaypoint, destinationWaypoint])
        routeOptions.shapeFormat = .polyline6
        
        
        routeOptions.locale = Locale(identifier: "vi")
        requestRoute(with: routeOptions, success: defaultSuccess, failure: defaultFailure)
    }
    
    fileprivate func requestRoute(with options: RouteOptions, success: @escaping RouteRequestSuccess, failure: RouteRequestFailure?) {
        let handler: Directions.RouteCompletionHandler = {(waypoints, potentialRoutes, potentialError) in
            if let error = potentialError, let fail = failure { return fail(error) }
            guard let routes = potentialRoutes else { return }
            return success(routes)
        }
        sendingRouteBuild = true
        defer { sendingRouteBuild = false }
        directions?.calculate(options, completionHandler: handler)
    }
}

// MARK: - RouteControllerDelegate
extension FlutterMapNavigationView: RouteControllerDelegate {
    public func routeController(_ routeController: RouteController, shouldRerouteFrom location: CLLocation) -> Bool {
        // Freeze route line to prevent flicker during reroute transition.
        // updateRouteProgress() will be skipped while frozen, keeping the
        // last known good route line visible until the new route arrives.
        isRouteLineFrozen = true
        return true
    }
    
    public func routeController(_ routeController: RouteController, didArriveAt waypoint: Waypoint) -> Bool {
        let isFinalLeg = routeController.routeProgress.isFinalLeg
        
        if isFinalLeg {
            // The SDK triggers this purely from step/voice consumption with no distance
            // check, so on short routes it can fire while the user is still far away.
            // Accept only when the user is genuinely near the destination (straight-line
            // distance); otherwise defer and let progressDidChange fire it once the user
            // closes in. We measure Euclidean distance to the destination coordinate, not
            // routeProgress.distanceRemaining, because the SDK credits the full step distance
            // the moment the user enters the final step's 40m maneuver zone — collapsing
            // distanceRemaining to 0 while tens of meters still remain.
            let destination = waypoint.coordinate
            let distance = distanceToDestination(from: routeController.locationManager.location, destination: destination)
            if let distance = distance, distance <= Constants.finalArrivalDistanceThreshold {
                handleFinalArrival()
            } else {
                pendingArrivalDestination = destination
            }
        } else {
            // Mark the arrival so the proactive reroute that fires on the upcoming leg
            // transition does not get reported to Flutter as a userOffRoute event. This is
            // keyed off the SDK leg-transition moment (now), independent of when the dialog
            // event below actually fires.
            lastWaypointArrivalTime = Date()
            
            // Same premature-arrival guard as the final leg: the SDK fires didArriveAt from
            // step/voice consumption with no distance check, so on a short leg this can arrive
            // while the user is still far from the stop. Fire onWaypointArrival immediately only
            // when genuinely near (straight-line distance from the raw GPS); otherwise defer and
            // let progressDidChange fire it once the user closes in. We still return true so the
            // SDK advances to the next leg right away.
            let waypointCoordinate = waypoint.coordinate
            let distance = distanceToDestination(from: routeController.locationManager.location, destination: waypointCoordinate)
            if let distance = distance, distance > Constants.waypointArrivalDistanceThreshold {
                pendingWaypointArrival = waypointCoordinate
            } else {
                sendEvent(eventType: MapEventType.onWaypointArrival, data: "{\"latitude\":\(waypointCoordinate.latitude),\"longitude\":\(waypointCoordinate.longitude)}")
            }
        }
        
        return true
    }
    
    /// Straight-line distance (meters) from a GPS fix to the destination, or nil if no fix.
    private func distanceToDestination(from location: CLLocation?, destination: CLLocationCoordinate2D) -> CLLocationDistance? {
        guard let location = location else { return nil }
        let dest = CLLocation(latitude: destination.latitude, longitude: destination.longitude)
        return location.distance(from: dest)
    }
    
    // MARK: - Final Arrival Cleanup
    private func handleFinalArrival() {
        UIApplication.shared.isIdleTimerDisabled = false
        isEmbeddedNavigation = false
        
        // Stop voice and reset state to prevent duplication on next navigation
        stopAllVoice()
        currentStepIndex = -1
        hasAnnouncedStepEntry = false
        announcedCountPerStep = 0
        suspendNotifications()
        routeController?.endNavigation()
        deactivateAudioSession()
        
        // Reset GPS stuck state
        resetGpsStuckState()
        
        // Reset route line freeze state
        isRouteLineFrozen = false
        
        // Reset vertex tracking state
        resetVertexTracking()
        stopTrafficRefresh()
        resetTrafficOverlays()
        
        sendEvent(eventType: MapEventType.onArrival)
    }
    
    //    public override func navigationViewControllerDidDismiss(_ navigationViewController: NavigationViewController, byCanceling canceled: Bool) {
    //        if(canceled)
    //        {
    //            UIApplication.shared.isIdleTimerDisabled = false
    //            sendEvent(eventType: MapEventType.navigationCancelled)
    //            sendEvent(eventType: MapEventType.navigationFinished)
    //        }
    //    }
}

extension UIColor {
    convenience init(hex: String) {
        var hexSanitized = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        hexSanitized = hexSanitized.replacingOccurrences(of: "#", with: "")
        
        var rgb: UInt64 = 0
        Scanner(string: hexSanitized).scanHexInt64(&rgb)
        
        let r = CGFloat((rgb & 0xFF0000) >> 16) / 255.0
        let g = CGFloat((rgb & 0x00FF00) >> 8) / 255.0
        let b = CGFloat(rgb & 0x0000FF) / 255.0
        
        self.init(red: r, green: g, blue: b, alpha: 1.0)
    }
}

// MARK: - Custom Navigation Course View
public class CustomNavigationCourseView: UIView, UserCourseView {
    private let imageView: UIImageView
    
    public init(image: UIImage, size: CGSize) {
        self.imageView = UIImageView(image: image)
        super.init(frame: CGRect(origin: .zero, size: size))
        
        imageView.contentMode = .scaleAspectFit
        imageView.frame = bounds
        imageView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        backgroundColor = .clear
        addSubview(imageView)
    }
    
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }
    
    public func update(location: CLLocation, pitch: CGFloat, direction: CLLocationDegrees, animated: Bool, tracksUserCourse: Bool) {
        let duration: TimeInterval = animated ? 1 : 0
        
        // Guard against invalid course (-1 means no course data)
        let courseValue = location.course >= 0 ? location.course : direction
        
        UIView.animate(withDuration: duration, delay: 0, options: [.beginFromCurrentState, .curveLinear], animations: {
            let angle = tracksUserCourse ? 0 : CLLocationDegrees(direction - courseValue)
            self.imageView.layer.setAffineTransform(CGAffineTransform.identity.rotated(by: -CGFloat(angle.toRadians())))
            
            var transform = CATransform3DRotate(CATransform3DIdentity, CGFloat(CLLocationDegrees(pitch).toRadians()), 1.0, 0, 0)
            transform = CATransform3DScale(transform, tracksUserCourse ? 1 : 0.5, tracksUserCourse ? 1 : 0.5, 1)
            transform.m34 = -1.0 / 1000
            self.layer.sublayerTransform = transform
        }, completion: nil)
    }
}

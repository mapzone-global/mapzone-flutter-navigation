import Flutter
import UIKit
import VietMap
import VietMapDirections
import VietMapCoreNavigation
import VietMapNavigation

private typealias RouteRequestSuccess = (([Route]) -> Void)
private typealias RouteRequestFailure = ((NSError) -> Void)

public class NavigationFactory : NSObject, FlutterStreamHandler
{
    var _url: String = Bundle.main.object(forInfoDictionaryKey: "VietMapURL") as? String ?? ""
    var _navigationViewController: NavigationViewController? = nil
    var _eventSink: FlutterEventSink? = nil
    
    let ALLOW_ROUTE_SELECTION = false
    let IsMultipleUniqueRoutes = false
    var isEmbeddedNavigation = false
    
    var _distanceRemaining: Double?
    var _durationRemaining: Double?
    var _navigationMode: String?
    var _routes: [Route]?
    var _wayPointOrder = [Int:Waypoint]()
    var _wayPoints = [Waypoint]()
    var _lastKnownLocation: CLLocation?
    
    var _options: NavigationRouteOptions?
    var _simulateRoute = false
    var _allowsUTurnAtWayPoints: Bool?
    var _isOptimized = false
    var _language = "en"
    var _voiceUnits = "imperial"
    var _mapStyleUrlDay: String?
    var _mapStyleUrlNight: String?
    var _zoom: Double = 13.0
    var _tilt: Double = 0.0
    var _bearing: Double = 0.0
    var _animateBuildRoute = true
    var _longPressDestinationEnabled = true
    var _shouldReRoute = true
    var _showReportFeedbackButton = true
    var _showEndOfRouteFeedback = true
    var navigationDirections: Directions?
    var _distanceToOffRoute: Double? {
        didSet {
            if let distance = _distanceToOffRoute {
                RouteControllerMaximumDistanceBeforeRecalculating = distance
            }
        }
    }
    
    /// Custom base URL for the routing API (e.g. "https://maps.vietmap.vn").
    /// If nil or empty, the default URL is used.
    var _customBaseUrl: String?

    /// `TrafficOptions.congestion`: colour the route by congestion and draw its closures while navigating.
    var _traffic = false
    /// `TrafficOptions.tolls`: draw and report the toll stations of the route (from the route response).
    var _tolls = false
    /// `TrafficOptions.refreshInterval`, seconds (at least 60).
    var _trafficRefreshInterval: TimeInterval = 300
    /// `TrafficOptions.incidentAlertDistance` set: send `routeIncidentsAhead` when an incident of the route gets near.
    var _incidentAlerts = false
    /// `TrafficOptions.incidentAlertDistance`, meters before an incident to alert it.
    var _incidentAlertDistance = RouteTrafficApi.defaultIncidentAlertMeters

    /// Custom query parameters to append to all route requests.
    var _customQueryParams: [String: String]?
    
    /// Custom HTTP headers to include in all route requests.
    var _customHeaders: [String: String]?
    
    /// Custom speed multiplier for the simulated location manager. Higher values will result in faster simulation. Default is 0.5 (half real-time speed).
    var speedMultiplier: Double = 0.5
    
    // MARK: Directions Request Handlers

    fileprivate lazy var defaultSuccess: RouteRequestSuccess = { [weak self] (routes) in
        guard let strongSelf = self else { return }
        guard let current = routes.first else { return }
        strongSelf._routes = routes
        strongSelf._wayPoints = current.routeOptions.waypoints
        strongSelf.startNavigationWithRoute(simulated: false)
    }

    fileprivate lazy var defaultFailure: RouteRequestFailure = { [weak self] (error) in
        guard let strongSelf = self else { return }
        strongSelf._routes = nil //clear routes from the map
    }

    func getLocationsFromFlutterArgument(arguments: NSDictionary?) {
        _ = [Route]()
        guard let oWayPoints = arguments?["wayPoints"] as? NSDictionary else {return}
        for item in oWayPoints as NSDictionary
        {
            let point = item.value as! NSDictionary
            guard point["Name"] is String else {return }
            guard let oLatitude = point["Latitude"] as? Double else {return}
            guard let oLongitude = point["Longitude"] as? Double else {return}
            _ = point["IsSilent"] as? Bool ?? false
            _ = point["Order"] as? Int
            let coordinate = CLLocationCoordinate2D(latitude: oLatitude, longitude: oLongitude)
            let waypoint = Waypoint(coordinate: coordinate)
            _wayPoints.append(waypoint)
        }
        
        let routeOptions = NavigationRouteOptions(waypoints: _wayPoints, profileIdentifier: .automobile)
        routeOptions.shapeFormat = .polyline6
        routeOptions.locale = Locale(identifier: "vi")
        requestRoute(with: routeOptions, success: defaultSuccess, failure: defaultFailure)
    }
    
    // MARK: - Public Methods
    // MARK: Route Requests
    fileprivate func requestRoute(with options: RouteOptions, success: @escaping RouteRequestSuccess, failure: RouteRequestFailure?) {
        let handler: Directions.RouteCompletionHandler = {(waypoints, potentialRoutes, potentialError) in
            if let error = potentialError, let fail = failure { return fail(error) }
            guard let routes = potentialRoutes else { return }
            return success(routes)
        }
        let apiUrl = Directions.shared.url(forCalculating: options)
        Directions.shared.calculate(options, completionHandler: handler)
    }
    
    func startNavigation(arguments: NSDictionary?, result: @escaping FlutterResult) {
        parseFlutterArguments(arguments: arguments)
        _wayPoints.removeAll()
        getLocationsFromFlutterArgument(arguments: arguments)
        registerNotifications()
    }
    
    func startNavigationWithRoute(simulated: Bool = false) {
        guard let route = _routes?.first else { return }
        
//        _navigationViewController = NavigationViewController(
//            for: route,
//            styles: [NightStyle()],
//            locationManager: getNavigationLocationManager(simulated: simulated)
//        )
        _navigationViewController = NavigationViewController(dayStyle:DayStyle(mapStyleURL:URL(string: _url)!))
        _navigationViewController?.delegate = self
        configureMapView()
        let flutterViewController = UIApplication.shared.delegate?.window??.rootViewController as! FlutterViewController
        flutterViewController.present(_navigationViewController!, animated: true, completion: nil)
    }
    
    private func configureMapView() {
        _navigationViewController?.mapView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        _navigationViewController?.routeController?.reroutesProactively = true
        _navigationViewController?.mapView.styleURL = URL(string: _url);
        _navigationViewController?.mapView.userTrackingMode = .follow
        _navigationViewController?.mapView.showsUserHeadingIndicator = true
    }
    
    func getNavigationLocationManager(simulated: Bool) -> NavigationLocationManager {
        guard let route = _routes?.first else { return NavigationLocationManager() }
        let simulatedLocationManager = SimulatedLocationManager(route: route)
        simulatedLocationManager.speedMultiplier = speedMultiplier
        return simulated ? simulatedLocationManager : NavigationLocationManager()
    }
    
    func parseFlutterArguments(arguments: NSDictionary?) {
        if let mapStyle = arguments?["mapStyle"] as? String, !mapStyle.isEmpty {
            _url = mapStyle
        }
        _language = arguments?["language"] as? String ?? _language
        _voiceUnits = arguments?["units"] as? String ?? _voiceUnits
        _simulateRoute = arguments?["simulateRoute"] as? Bool ?? _simulateRoute
        _isOptimized = arguments?["isOptimized"] as? Bool ?? _isOptimized
        _allowsUTurnAtWayPoints = arguments?["allowsUTurnAtWayPoints"] as? Bool
        _navigationMode = arguments?["mode"] as? String ?? "drivingWithTraffic"
        _showReportFeedbackButton = arguments?["showReportFeedbackButton"] as? Bool ?? _showReportFeedbackButton
        _showEndOfRouteFeedback = arguments?["showEndOfRouteFeedback"] as? Bool ?? _showEndOfRouteFeedback
        _mapStyleUrlDay = arguments?["mapStyleUrlDay"] as? String
        _mapStyleUrlNight = arguments?["mapStyleUrlNight"] as? String
        _zoom = arguments?["zoom"] as? Double ?? _zoom
        _bearing = arguments?["bearing"] as? Double ?? _bearing
        _tilt = arguments?["tilt"] as? Double ?? _tilt
        _animateBuildRoute = arguments?["animateBuildRoute"] as? Bool ?? _animateBuildRoute
        _longPressDestinationEnabled = arguments?["longPressDestinationEnabled"] as? Bool ?? _longPressDestinationEnabled
        _distanceToOffRoute = arguments?["distanceToOffRoute"] as? Double ?? (_distanceToOffRoute ?? 50.0)
        
        // Parse custom route request parameters
        if let baseUrl = arguments?["baseUrl"] as? String, !baseUrl.isEmpty {
            // Only an absolute URL with a host, like Android (`java.net.URL`): anything else is ignored,
            // so route requests keep going to the gateway instead of the directions client's fallback host.
            if let url = URL(string: baseUrl), url.scheme != nil, url.host != nil {
                _customBaseUrl = baseUrl
            } else {
                NSLog("[VietMapNav] Invalid baseUrl ignored: %@", baseUrl)
            }
        }
        
        _traffic = arguments?["traffic"] as? Bool ?? _traffic
        _tolls = arguments?["tolls"] as? Bool ?? _tolls
        if let seconds = (arguments?["trafficRefreshIntervalSeconds"] as? NSNumber)?.doubleValue {
            _trafficRefreshInterval = max(60, seconds)
        }
        _incidentAlerts = arguments?["incidentAlerts"] as? Bool ?? _incidentAlerts
        if let meters = (arguments?["incidentAlertDistance"] as? NSNumber)?.doubleValue, meters > 0 {
            _incidentAlertDistance = meters
        }

        if let queryParams = arguments?["queryParams"] as? [String: Any], !queryParams.isEmpty {
            // Safely cast all values to String
            _customQueryParams = queryParams.reduce(into: [String: String]()) { result, pair in
                result[pair.key] = "\(pair.value)"
            }
        }
        
        if let headers = arguments?["headers"] as? [String: Any], !headers.isEmpty {
            _customHeaders = headers.reduce(into: [String: String]()) { result, pair in
                result[pair.key] = "\(pair.value)"
            }
        }
    }
    
    func sendEvent(eventType: MapEventType, data: String = "") {
        let routeEvent = MapRouteEvent(eventType: eventType, data: data)
        
        let jsonEncoder = JSONEncoder()
        let jsonData = try! jsonEncoder.encode(routeEvent)
        let eventJson = String(data: jsonData, encoding: String.Encoding.utf8)
        if(_eventSink != nil) {
            _eventSink!(eventJson)
        }
    }
    
    func endNavigation(result: FlutterResult?)
    {
        sendEvent(eventType: MapEventType.navigationFinished)
        if(self._navigationViewController != nil)
        {
            endNotifications()
            self._navigationViewController?.routeController?.endNavigation()
            self._navigationViewController?.dismiss(animated: true, completion: {
                self._navigationViewController = nil
                if(result != nil)
                {
                    result!(true)
                }
            })
        }
    }

    func registerNotifications() {
        NotificationCenter.default.addObserver(self, selector: #selector(reRouted(_:)), name: .routeControllerDidReroute, object: nil)
    }
    
    func endNotifications() {
        NotificationCenter.default.removeObserver(self, name: .routeControllerWillReroute, object: nil)
    }
    
    @objc func reRouted(_ notification: NSNotification) {
        if let userInfo = notification.object as? RouteController {
            self._navigationViewController?.mapView.showRoutes([userInfo.routeProgress.route])
            self._navigationViewController?.mapView.tracksUserCourse = true
            self._navigationViewController?.mapView.recenterMap()
        }
    }
    
    //MARK: EventListener Delegates
    public func onListen(withArguments arguments: Any?, eventSink events: @escaping FlutterEventSink) -> FlutterError? {
        _eventSink = events
        return nil
    }
    
    public func onCancel(withArguments arguments: Any?) -> FlutterError? {
        _eventSink = nil
        return nil
    }
}

extension NavigationFactory: NavigationViewControllerDelegate {
    public func navigationViewController(_ navigationViewController: NavigationViewController, didUpdate progress: RouteProgress, with location: CLLocation, rawLocation: CLLocation) {
        _lastKnownLocation = location
        _distanceRemaining = progress.distanceRemaining
        _durationRemaining = progress.durationRemaining
        sendEvent(eventType: MapEventType.navigationRunning)
        //_currentLegDescription =  progress.currentLeg.description
        if(_eventSink != nil)
        {
            let routeDictionary: [String: Any] = [
                "description": progress.description
            ]
            var progressEventJson = "{}"
            if let jsonData = try? JSONSerialization.data(withJSONObject: routeDictionary, options: []) {
                if let jsonData = String(data: jsonData, encoding: .utf8) {
                    progressEventJson = jsonData
                }
            }
            
            _eventSink!(progressEventJson)
            
            if(progress.isFinalLeg && progress.currentLegProgress.userHasArrivedAtWaypoint && !_showEndOfRouteFeedback)
            {
                _eventSink = nil
            }
        }
    }

    public func navigationViewController(_ navigationViewController: NavigationViewController, didArriveAt waypoint: Waypoint) -> Bool {
        sendEvent(eventType: MapEventType.onArrival)
        return true
    }
    
    // Called when the user hits the exit button.
    // If implemented, you are responsible for also dismissing the UI.
    public func navigationViewControllerDidDismiss(_ navigationViewController: NavigationViewController, byCanceling canceled: Bool) {
        if(canceled)
        {
           sendEvent(eventType: MapEventType.navigationCancelled)
        }
        endNavigation(result: nil)
    }
}

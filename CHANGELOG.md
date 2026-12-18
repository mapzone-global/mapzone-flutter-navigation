## 4.2.1
* Change: the package is published as `mapzone_flutter_navigation` (it was `vietmap_flutter_navigation`). Import `package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart`; `VietMapNavigationPlugin` is now `MapZoneNavigationPlugin` and `VietmapHelper` is now `MapZoneHelper`. `MapZonePolylineDecoder` is exported, so decoding a route geometry no longer needs an import of `vietmap_gl_platform_interface`. Debug request logs use the tag `MapZoneRequest` (was `VietMapRequest`). Info.plist keys, `MapOptions` and the other classes keep their names. Remove `vietmap_flutter_navigation` from the app: the two packages cannot be used together (Android, iOS).
* Change: routes are requested from directions **v6** (`.../directions/v6/mapbox/<profile>/...`) instead of v5; the response is read as before. Walking and cycling routes depend on the API adding those profiles. A server set with `MapOptions.baseUrl` must now serve `/directions/v6/` (Android, iOS).
* Change: every route request (route build and reroutes) carries `annotations=congestion,congestion_distance,toll` (the native clients used to send `congestion,distance` on Android and `congestion,duration` on iOS). The SDK reads only the routes' toll stations (`routes[].tolls`, see `TrafficOptions.tolls`); an `annotations` entry in `queryParams` is sent as given instead (Android, iOS).
* Change: every route request (route build and reroutes) also carries the query parameter `mode=complex_turn` (not `MapOptions.mode`), through the gateway or a `baseUrl` alike, with no app setting. A `mode` entry in `queryParams` is sent as given instead (Android, iOS).
* Change: without `MapOptions.baseUrl`, route requests go through the MapZone gateway: `POST https://driving.map.zone/routing/api/navigations` with `{"mapbox_subpath": "directions/v6/...", "parameters": {...}}` (the `annotations` above included). With a `baseUrl` they stay a `GET` to it. On iOS an Info.plist `VietMapAPIBaseURL` entry acts as a base URL too: remove it to use the gateway (the README no longer asks for it); `baseUrl` wins over it (Android, iOS).
* Migration (iOS): remove `VietMapAPIBaseURL` from Info.plist (earlier versions of the README asked for it), or route requests keep going to that URL instead of the MapZone gateway. A `baseUrl` without a scheme or host is now ignored, as on Android (it used to send route requests to the directions client's fallback host).
* Fix: when the route API answers HTTP 200 with an error `code` (`NoRoute`, `ZERO_RESULTS`…), `onRouteBuildFailed` receives the server's `message`. Android used to send "No routes found"; iOS sent a generic error without a `baseUrl`, and "The operation couldn’t be completed. <message>" with one (Android, iOS).
* Change (iOS): every route request of `NavigationView` (route build and reroutes) goes through the SDK's own request code (it was used only with `baseUrl`, `queryParams`, `headers`, MapZone or in debug builds). The plugin-level `VietmapNavigationPlugin.startNavigation` is unchanged.
* Feature: `MapOptions.traffic: TrafficOptions?` (null by default: off, no traffic request). `TrafficOptions.congestion` (on by default) colours the route line by congestion **while navigating and on the route preview** and draws the incidents of the route: closed stretches (red and white dashed line with a no-entry icon), construction, accidents and other incidents (one icon each, the most important one on top where they overlap). The data comes from the traffic API `https://driving.map.zone/api/traffic/route` (MapZone proxy, not configurable) called when navigation starts, when the route changes, and every `TrafficOptions.refreshInterval` (default 5 minutes, at least 60 s), with the route from the current position up to 290 km ahead (the API takes at most 300 km). On the route preview the API is called once for the selected route, when the route is built and each time another route is selected (400 ms after the last selection; a call still running for the previous route is cancelled); the preview is not refreshed periodically and the other routes are not fetched (Android, iOS).
* Feature: `TrafficOptions.incidentAlertDistance` (null by default: no alerts; needs `congestion`) calls `NavigationView.onRouteIncidentsAhead(List<RouteIncident>)` once the user is within that many meters of an incident of the route (road closure, construction, accident…). Each incident is alerted once per trip; incidents within 100 m of each other come in one call, the most important first (road closure, accident, construction, others). `RouteIncident.type` is the traffic API's type as is (Android, iOS).
* Feature: `TrafficOptions.tolls` (off by default, works without `congestion`) draws the toll stations of the route selected on the route preview or being driven and reports them through `NavigationView.onCurrentRouteTollsChanged(RouteTolls?)`, with `TollStation.distanceFromStart`. They come with the route (`routes[].tolls` of the directions v6 response), not from the traffic API: all the stations of the route, known as soon as the route is built, selected or rerouted, with no traffic call and no refresh; `tollCost` is the sum of their `price`. A toll-free route is reported with an empty list; nothing is drawn or reported when the route response has no `tolls` field (Android, iOS).
* Change: in debug builds every route request of `NavigationView` (build, reroute) and traffic API call is logged once, just before it is sent, with running totals and the request URL (tag `VietMapRequest`; a route sent through the MapZone gateway shows its GET equivalent: gateway + `directions/v6/...` + parameters); a failed traffic call is logged too. The previous debug logs of each traffic response and of plugin lifecycle callbacks are removed (Android, iOS).
* Fix: `onNewRouteSelected` now carries `routeIndex` (the position of the route in the route response, matching `RouteTolls.routeIndex`); it was empty on iOS and null on Android.

## 4.2.1-pre.9
* Feature: `MapNavigationViewController.captureMapView(width, height, quality, fit, skipIfUnchanged)` returns a JPEG of the navigation map as shown (route, puck, native markers) at the requested size, for mirroring to an external display. Same contract as `vietmap_flutter_gl` `captureMapView`; `MapCaptureFit` is exported. Requires `vietmap_gl_platform_interface` 1.1.0-pre.2 (Android, iOS).
* Feature: `NavigationView.onManeuverChanged(ManeuverInfo)`, called only when the upcoming maneuver changes, with `iconName` / `roadName` of the upcoming maneuver and `nextIconName` / `nextRoadName` of the one after it. Icon names always match a file of the instruction icon set; `ManeuverIcons.resolve` maps maneuver types without an icon (`exit roundabout`, `use lane`, …) to the closest one (Android, iOS).
* Change: the instruction icon `notificaiton_sharp_right.svg` is renamed `notification_sharp_right.svg`; replace it in your app's copy of the icon set.
* Change: route progress now carries `stepIndex` (it was always `null`).
* Fix (iOS): on the final "arrive" step, `currentModifierType` / `currentModifier` were empty; they now carry the arrival maneuver from the previous step's banner, like Android.
* Fix (Android): a reroute now requests the same `DrivingProfile` as the route it replaces. It used to fall back to `driving-traffic` (or to `MapOptions.mode`), so a `motorcycle`, `cycling` or `walking` route was rerouted as a car route. `MapOptions.mode` no longer changes the route profile on Android, matching iOS.
* Feature: `DrivingProfile.truck` and `DrivingProfile.container`, with vehicle parameters passed through the new `vehicle: VehicleOptions(...)` argument of `buildRoute` / `buildAndStartNavigation`: `capacity` (gross weight in kg, required for `truck`) and `containerFeet` (sent as `container_feet`). Names and units match VietMap Route v4. The parameters apply to that route and its reroutes only (Android, iOS).
* Change: debug builds log every route request URL, with the API key masked (Android `Log.d`, iOS `NSLog`).
* Note: `DrivingProfile` has two new values; an exhaustive `switch` over it without a `default` needs the new cases.

## 4.2.1-pre.8
* Fix (Android): the location puck, route line and destination icon were sometimes missing when the map opened. If the first style request failed temporarily (for example a timeout) and the SDK's automatic retry then loaded the style, the map setup was skipped. It now runs once the style finishes loading, including after a retry.

## 4.2.1-pre.7
* Fix: `recenter()` no longer crashes on `iOS` when no route is active (including after a navigation has finished). Without a route it now follows the real GPS position, starting north-up, on both platforms; a pan gesture or an explicit camera move stops it and `recenter()` resumes it. `recenter()` now completes its `Future` on both platforms.
* Feature: navigation voice queue shared with other SDKs — `enqueueVoice`, `clearExternalVoices`, `setVoiceSpeed` on `MapNavigationViewController` (Android, iOS). Guidance sentences no longer cut each other off.
* Feature: `RouteProgressEvent.upcomingBannerText`, `upcomingManeuverType`, `upcomingManeuverModifier` for a "then …" sign (Android, iOS).
* Change: `durationRemaining` is now estimated from the speed actually driven (never below the route estimate) (Android, iOS).
* Change: Vietnamese voice sentences no longer append the server announcement; roundabouts read the exit number; consecutive duplicates are skipped (Android, iOS).
* Change (Android): off-route detection rebuilt on real-drive data — heading-based entry, snapping onto the current and next step, reroute measured from where the user left the route; `distanceToOffRoute` is now that distance (default 25 m).
* Change (Android): reroute, faster route and route selection swap the route on the running session (no stop/start, no overview flight); the reroute starts from the off-route fix and heading.
* Change (Android): route line trimmed with the snapped location and frozen only during a confirmed off-route; display location switches between snapped and raw GPS with hysteresis and snaps to the road carrying the route.
* Change (Android): camera no longer re-animates every tick near a turn — it switches to the turn view once and back once; the navigation camera is zoom 17 / tilt 45 (was zoom 19 / maximum tilt); heading is held while stopped; picking another route while navigating keeps following the user.
* Fix (iOS): `DirectionRoute.geometry` and `legs[].steps[].geometry` were always empty; they now carry the polyline6-encoded shape like Android.
* Fix (iOS): a reroute now emits `routeBuilt` with the new route, like Android.
* Fix (Android): the route overview after building or picking a route fits the route's shape instead of only its waypoints, so curved roads are no longer cut off.
* Upgrade `maps-sdk-navigation-android` / `maps-sdk-navigation-ui-android` to `2.6.6`.
## 4.2.1-pre.6
* Upgrade `vietmap_gl_platform_interface` to version `1.1.0-pre.1`
## 4.2.1-pre.5
* Fix: snap navigation puck to nearest road when off-route to prevent GPS drift showing on tilemap vector_default.
## 4.2.1-pre.4
* Fix: snap navigation puck to nearest road when off-route to prevent GPS drift showing.
## 4.2.1-pre.3
* Fix: Fix `Android` off-route not triggering reroute when GPS bearing is unreliable (low speed / no bearing), causing route progress to freeze.
* Fix: Fix empty banner instruction on the final `arrive` step of short routes on `Android` by falling back to the previous step's banner.
* Fix: Fix premature/false arrival on `iOS` by deferring `onArrival` and `onWaypointArrival` until the user is genuinely near the destination/stop.
## 4.2.1-pre.2
* Fix: Fix iOS user location puck not snapping to GPS position on navigation start and during movement.
## 4.2.1-pre.1
* Fix: Fix fire wrong event when user arrive at waypoint. If the route has more than 1 waypoint, the event `VietMapEvents.ON_WAYPOINT_ARRIVAL` will be fired when user arrive at the waypoint, the event `VietMapEvents.ON_ARRIVAL` will be fired when user arrive at the destination.
* Fix: Fix reroute wrong with multi waypoint.
* Feat: Add `onWaypointArrival` callback in `MapNavigationViewController` to notify when user arrives at a waypoint. 
## 4.2.0
* Feat: Add wrong-way voice feedback, adjust detection thresholds
* Feat: Improve route line trimming on `Android` and `iOS`
## 4.1.1-pre.15
* Feat: Add `baseUrl`, `headers`, `queryParams` parameters to `MapOptions`, allow user to customize route building.
## 4.1.1-pre.14
* Feat: Added `distanceToOffRoute` parameter to `MapOptions`, allowing customization of off-route detection distance.
* Chore: Enhanced route building on iOS to support multiple tile maps: `vector_light`, `vector_dark`, `vector_default`, and `hybrid`.
* Chore: Improved wrong-way detection logic on iOS.
## 4.1.1-pre.13
* Feat: Display user's current GPS position when off-route is detected
## 4.1.1-pre.12
* Fix: Fix wrong gps location on Android
## 4.1.1-pre.11
* Feat: Redraw the route when the navigation progress updates
* Feat: Implement detection for when the GPS becomes stuck
## 4.1.1-pre.10
* Feat: Implement wrong-way detection on Android, iOS.
## 4.1.1-pre.9
* Feat: Enhance iOS navigation when restart after arrival.
* Chore: Update Android TTS locale.
## 4.1.1-pre.8
* Feat: Add method `changeNavigationIcon` for `MapNavigationViewController` allow custom navigation icon
* Chore: Update library maps-sdk-navigation to version 2.6.1
## 4.1.1-pre.7
* Feat: Improve iOS custom marker management.
* Fix: Correct direction route coordinate order.
* Chore: Adjust Android map layer ID.
* Chore: Update library maps-sdk-navigation to version 2.6.0
## 4.1.0
* Fix 16kb page size error on Android
* Support multi stop navigation for iOS and Android
## 4.0.0
* Upgrade `vietmap_gl_platform_interface` to `1.0.0`
* Migrate to new Flutter Gradle configuration 
## 3.3.2
* Bump `vietmap_gl_platform_interface` to `0.3.0`
## 3.3.1
* Upgrade to latest AGP
## 3.3.0
* Draw route arrow maneuver below road name on `iOS` and `Android`
## 3.2.0
* Draw route arrow maneuver on `iOS` and `Android`
## 3.1.1
* Improve navigation UX on iOS
* Add width and height for `NavigationMarker`.
* Fix required iOS version
* Snap user location to map
* Add `moveCamera` and `animateCamera` method for `MapNavigationViewController`
## 3.0.0
* Fix route not build on android 12 and above
* Fix navigation not working on android 12 and above
* Fix crash on android 14
* Migration to `Metal` render for `iOS`
## 2.2.0 
* Upgrade `vietmap_gl_platform_interface` to version `0.2.0`
## 2.1.2
* Fix error when fetch route on android 9 and below
* Update navigation instruction icon for example project
## 2.1.1
* Fix `NavigationView` display over another widget while hide the app and open the app again
* Optimize `NavigationView` performance
* Fix memory leaks while hide the app and open the app again with android 10 and above
## 2.1.0
* Add example project
## 2.0.0
* Release v2.0.0
* Fix navigation view not show on first load with android 10
## 2.0.0-beta-4
* Upgrade `targetSDK` and `compileSDK` to 34
## 2.0.0-beta-3
* Fix `buildAndStartNavigation` ios not working
## 2.0.0-beta-2
* Add `RECEIVER_EXPORTED` for android `BroadCast Receive`
## 2.0.0-beta-1
* Fix iOS routing - motorcycle profile

## 2.0.0-beta
* Created a new feature to ensure that the API key provided by Vietmap can only be used by the application(s) that register with our system.
* Add encrypted data for API key verification that cannot be used by 3rd parties without consent from Vietmap or your organization
## 1.5.4
* Fix android `LocationComponent` overload
## 1.5.3
* Upgrade `vietmap_gl_platform_interface` to version `0.1.5`
## 1.5.2 
* Fix `NavigationView` display over another widget, when the user pushes from the navigation view to another screen, then hide the app and open the app again
## 1.5.1
* Deprecate `WayPoint` class, use `LatLng` instead
* Upgrade `vietmap_gl_platform_interface` to `0.1.4`
## 1.5.0
* Upgrade `vietmap_gl_platform_interface` to `0.1.3`
## 1.4.8
* Provide `queryRenderedFeatures` method to get point data from map
* Provide user clicked point data to `onMapClick` and `onMapLongClick` callback
## 1.4.7
* Update `README.md` document
## 1.4.5
* Upgrade `vietmap_gl_platform_interface` to `0.1.2`
## 1.4.4
* Update `README.md` document
* Refactor `Marker` to `NavigationMarker`
## 1.4.1
* Fix screen not keep awake when navigation on `iOS`
* Update `README.md` document
* Update `License` to `BSD 3-Clause License`

## 1.4.0
* Update response data for `onProgressChange` callback
* Upgrade `vietmap_gl_platform_interface` to `0.1.0`

## 1.3.2
* Update draw route below road name for `iOS`
* Update document for `pod install` error when build `iOS`
## 1.3.1
* Update android mapview SDK
## 1.3.0
* Update iOS native SDK to `1.1.0`
* Update android native SDK to `2.1.0`
## 1.2.8
* Update draw route below road name for android
## 1.2.7
* Remove unnecessary library
* Update README.md document
## 1.2.6
* Update target development to `12` for iOS
## 1.2.5
* Update `xcode 15`
## 1.2.4
* Fix crash when build route
## 1.2.3
* Update `README.md `document
* Update map style url
## 1.2.2
- Optimize UX when user direction to next turn on `Android`
## 1.2.1
- Add `addMarkers` from image or flutter widget feature
## 1.2.0
- Update overview route padding
- Fix `onProgressChange` crash in android
- Remove unused code
- Update  [vietmap](https://vietmap.vn/maps-api) homepage
## 1.1.9
- Update auto overview route when the route built success
## 1.1.8
- Fix `onProgressChange` response data when start selected route ios
## 1.1.7
- Update route info when user selected new route while navigation is running
## 1.1.6
- Fix `VietMapEvents.ON_NEW_ROUTE_SELECTED` event
## 1.1.5
- Add `onNewRouteSelected` callback
## 1.1.4
- Update `README.md` document
## 1.1.3
- Update `README.md` document
## 1.1.2
- Fix warning on load drawable image
## 1.1.1
- Optimize navigation performance
## 1.1.0
- Optimize navigation performance
## 1.0.6
- Fix crash on android when click finish navigation
## 1.0.5
- Migrate to vietmap android navigation sdk version 2.0.0
- Fix android overview route
## 1.0.4
- Fix cancel navigation iOS
## 1.0.3
- Update `readme.md` document
## 1.0.2
- Remove dead code
- Update document 
- Optimize android navigation performance
## 1.0.1
- Fix simulate route on iOS
## 1.0.0
- Optimize iOS navigation performance
- Fix android crash when open navigation
## 0.0.9
- Add `onMapRendered` callback
## 0.0.8
- Remove unnecessary library
## 0.0.7
- Optimize Android navigation config 
- Fix android crash when open navigation
## 0.0.6
- Update Readme.md to support custom vector tile
## 0.0.5
- Support Vietmap custom vector tile
## 0.0.4
- Fix build route and follow location iOS
## 0.0.3
- Fix calculate arrival time
## 0.0.2
- Update code sample and guide to README.MD
## 0.0.1
- Release stable flutter version

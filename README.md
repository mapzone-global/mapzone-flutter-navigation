# MapZone Flutter Navigation

[<img src="https://bizweb.dktcdn.net/100/415/690/themes/804206/assets/logo.png?1689561872933" height="40"/> </p>](https://vietmap.vn/maps-api)

Contact [vietmap.vn](https://maps.vietmap.vn/web) to register a valid key.

<!-- [Tài liệu tiếng Việt](./README.vi.md) -->

## Getting started

Add library to `pubspec.yaml` file
```yaml
  mapzone_flutter_navigation: latest_version
```

Check the latest version at [https://pub.dev/packages/mapzone_flutter_navigation](https://pub.dev/packages/mapzone_flutter_navigation)
 
or run this command in the terminal to add the library to the project:
```bash
  flutter pub add mapzone_flutter_navigation
```
## If you are using Xcode below 26.0, please install the version 4.1.0-pre.5 and below of vietmap_flutter_navigation library
## Android config


Add the below code to the build.gradle (project) file at path **android/build.gradle**

```gradle
 maven { url "https://jitpack.io" }
```


at the repositories block


```gradle
  allprojects {
      repositories {
          google()
          mavenCentral()
          maven { url "https://jitpack.io" }
      }
  }
```

Add below code to AndroidManifest (for android 14 and above)
```xml
<application>
...
  <!-- Add this code block -->
  <service
      android:name="vn.vietmap.services.android.navigation.v5.navigation.NavigationService"
      android:foregroundServiceType="location"
      android:exported="false">
  </service>
</application>
```
Add below permission to AndroidManifest.xml
```xml
 <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
    <uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
```
Upgrade the minSdkVersion to a minimum is 24 in the build.gradle (app) file, at path **android/app/build.gradle**
```gradle
  minSdkVersion 24
```

## iOS config
Add the below codes to the Info.plist file. Replace the **`YOUR_API_KEY_HERE`** with your API key. `VietMapURL` and `VietMapAccessToken` come with default values. You can override them by configuring `MapOptions` in `NavigationView`.

Do **not** add a `VietMapAPIBaseURL` entry: route requests then go through the MapZone gateway, like on Android. An app that has one (earlier versions of this guide added it) sends its route requests to that URL instead; remove it. To use your own routing server, set `MapOptions.baseUrl` (see below).
```ruby
  <key>VietMapURL</key>
  <string>https://maps.vietmap.vn/api/maps/light/styles.json?apikey=YOUR_API_KEY_HERE</string>
  <key>VietMapAccessToken</key>
  <string>YOUR_API_KEY_HERE</string>  
  <key>NSLocationAlwaysAndWhenInUseUsageDescription</key>
  <string>Your request location description</string>
  <key>NSLocationAlwaysUsageDescription</key>
  <string>Your request location description</string>
  <key>NSLocationWhenInUseUsageDescription</key>
  <string>Your request location description</string>
```

Upgrade min ios version to 12.0 in the Podfile (iOS) file, at path **ios/Podfile** (uncomment the line below)

```ruby
  platform :ios, '12.0' 
```

In your terminal, cd to the ios folder and run the command below to install the pod file `(you can skip this step if you only build for Android or run the app on the Windows/Linux PC)`
```bash
  cd ios && pod install
```

- If the project shows an issue when upgrading to the new version when running the `pod install` command, please remove the `ios/.symlinks`, `ios/Pods` folders, and `Podfile.lock` file, then run the `pod install --repo-update` command to update the pod file. 


## Main characteristics
### Import the library
```dart
  import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';
```
### Define necessary variables
```dart
  // Define the map options
  late MapOptions _navigationOption;

  final _mapZoneNavigationPlugin = MapZoneNavigationPlugin();

  List<LatLng> waypoints = const [
    LatLng(10.759091, 106.675817),
    LatLng(10.762528, 106.653099)
  ];
  /// Display the guide instruction image to the next turn 
  Widget instructionImage = const SizedBox.shrink();

  Widget recenterButton = const SizedBox.shrink();
  
  /// RouteProgressEvent contains the route information, current location, next turn, distance, duration,...
  /// This variable is update real time when the navigation is started
  RouteProgressEvent? routeProgressEvent;
  
  /// The controller to control the navigation, such as start, stop, recenter, overview,... 
  MapNavigationViewController? _navigationController;
```
Add the `initialize` function to `initState` function to initialize the map options
```dart
  @override
  void initState() {
    super.initState();
    initialize();
  }

  Future<void> initialize() {
    if (!mounted) return;
    _navigationOption = _mapZoneNavigationPlugin.getDefaultOptions();
    /// set the simulate route to true to test the navigation without the real location
    _navigationOption.simulateRoute = false;

    _navigationOption.apiKey =
        'YOUR_API_KEY_HERE';
    _navigationOption.mapStyle =
        "https://maps.vietmap.vn/api/maps/light/styles.json?apikey=YOUR_API_KEY_HERE";

    _mapZoneNavigationPlugin.setDefaultOptions(_navigationOption);
  }
```
- Replace `your apikey` which is provided by VietMap with `YOUR_API_KEY_HERE` tag to the application works normally

### Use a custom endpoint for routing

By default every route request (route build and reroutes) goes through the MapZone gateway: `POST https://driving.map.zone/routing/api/navigations` with `{"mapbox_subpath": "directions/v6/mapbox/<profile>/<coordinates>", "parameters": {...}}`. `headers` and `queryParams` apply to it as well.

You can configure the SDK to request directions from your own custom server by overriding the `baseUrl`, `headers`, and `queryParams` properties in your `MapOptions`. With a `baseUrl` the request is a `GET` to that server, as below; it always wins over the gateway (and, on iOS, over an Info.plist `VietMapAPIBaseURL`).

```dart
  Future<void> initialize() {
    if (!mounted) return;
    _navigationOption = _mapZoneNavigationPlugin.getDefaultOptions();
    _navigationOption.baseUrl = "YOUR_BASE_URL";
    _navigationOption.headers = {"Authorization": "ACCESS_TOKEN"};
    _navigationOption.queryParams = {"key": "value"}; 

    _mapZoneNavigationPlugin.setDefaultOptions(_navigationOption);
  }
```

> **Note:** The final target URL constructed by the native SDKs varies between platforms. The iOS SDK automatically appends `.json` to the path, whereas the Android SDK does not. Keep this in mind when designing your server API.

**Examples of the generated URL:**
- **iOS:** `https://maps.vietmap.vn/api/navigations/route/directions/v6/mapbox/driving-traffic/106.6759662949824,10.759163930007166;106.65615584800008,10.800956324000026.json?geometries=polyline6...`
- **Android:** `https://maps.vietmap.vn/api/navigations/route/directions/v6/mapbox/driving-traffic/106.6759662949824,10.759163930007166;106.65615584800008,10.800956324000026?geometries=polyline6...`

Routes are requested from directions **v6**, so a custom `baseUrl` server must serve `/directions/v6/`. Every route request carries `annotations=congestion,congestion_distance,toll` and the query parameter `mode=complex_turn` (not `MapOptions.mode`) (query parameters, or entries of `parameters` for the gateway); the SDK reads only the toll stations of each route (`routes[].tolls`, see `TrafficOptions.tolls` below); traffic comes from the traffic API below. An `annotations` or `mode` entry in `queryParams` is sent as given instead.

When the API answers HTTP 200 with an error `code` (`NoRoute`, `ZERO_RESULTS`…), `NavigationView.onRouteBuildFailed` receives the server's `message`.
  
### Display the Navigation view, including map view, route, and navigation
```dart
  NavigationView(
    mapOptions: _navigationOption,
    onMapCreated: (controller) {
      _navigationController = controller;
    },
    onRouteProgressChange: (RouteProgressEvent routeProgressEvent) {
      setState(() {
        this.routeProgressEvent = routeProgressEvent;
      });
    },
    onManeuverChanged: (ManeuverInfo maneuver) {
      setState(() {
        instructionImage = SvgPicture.asset(
            'assets/navigation_symbol/${maneuver.iconName}.svg',
            color: Colors.white);
      });
    },
  ),
```
- In the `routeProgressEvent` response, we provide the `currentLocation` and `snappedLocation`, which are the raw location of the device and the snapped location on the route, respectively. You can use one of them to track the location of the device.

### Maneuver arrows and road names (`onManeuverChanged`)
`onManeuverChanged` is called only when the upcoming maneuver changes: on the first progress update of a navigation, when a turn is passed, and when a reroute changes what comes next. It is not called on every location update, so it suits forwarding to another screen (for example a car display):

| `ManeuverInfo` field | Meaning |
|---|---|
| `iconName` | Arrow of the upcoming maneuver |
| `roadName` | Road entered by the upcoming maneuver (`null` when unnamed) |
| `nextIconName` | Arrow of the maneuver after it (`null` when there is none) |
| `nextRoadName` | Road entered by the maneuver after it (`null` when unnamed or none) |

The distance to the upcoming maneuver changes on every location update: read it from `RouteProgressEvent.distanceToNextTurn` (meters).

`iconName` / `nextIconName` are always one of `ManeuverIcons.all` and match a file of the instruction icon set (`<iconName>.svg`, see [example/assets/navigation_symbol](example/assets/navigation_symbol)). Copy the set into your app and size or color the icons as you need. We use [flutter_svg](https://pub.dev/packages/flutter_svg) to display them in the example.

Instruction icon [here](https://vietmapcorp-my.sharepoint.com/:u:/g/personal/thanhdt_vietmap_vn/EU0Heb0gMh1KtgCaoy5oih8BrOL6YKPWJUO-vXeGBp99hA?e=woyAvH), download, extract, and add to the assets folder. Copies made before `notification_sharp_right.svg` was renamed (from `notificaiton_sharp_right.svg`) need that file renamed.

Figma design for the instruction [here](https://www.figma.com/file/rWyQ5TNtt6E5l8tPEE9Tkl/VietMap-navigation-symbol?type=design&node-id=1%3A457&mode=design&t=yszRZCTouxAdYXXJ-1), please copy and design your own icon.
### Traffic, incidents and toll stations (`MapOptions.traffic`)
The navigation API returns no traffic. With `traffic: TrafficOptions()` the SDK calls the traffic API `https://driving.map.zone/api/traffic/route` (MapZone proxy) **while navigating and on the route preview** and, with `congestion` (on by default):

- colours the route line by congestion (moderate / heavy / severe);
- draws the closed stretches of the route as a red and white dashed line with a no-entry icon halfway along;
- draws the other incidents of the route with one icon each: construction (orange diamond), accident (red disc with a car), other types (yellow triangle). Where icons overlap, the most important one shows: road closure, accident, construction, then the others.

With `incidentAlertDistance` set as well (meters along the route; null, 0 or less: no alerts), `NavigationView.onRouteIncidentsAhead(List<RouteIncident>)` is called once the user is within that distance of an incident:

- each incident is alerted once per trip, even though every traffic call reports it again;
- incidents close to each other (within 100 m along the route, or inside the same closed stretch) come in **one** call, the most important first (same order as the icons); when two such groups are both near, they come at two successive progress updates, not at once; an incident that shows up later at a place already alerted comes alone;
- `RouteIncident.type` is the API's type as is (`road_closed`, `construction`, …); what to show for each type is up to the app. A closed stretch the API sends without an incident is reported as a `road_closed` incident without a title.

With `tolls: true` (works without `congestion`) the toll stations of the route are drawn on it and reported through `NavigationView.onCurrentRouteTollsChanged`. They come with the route itself (`routes[].tolls` of the route response, with `annotations=...toll`), not from the traffic API: they are known as soon as the route is (on the route preview, when the route is built and each time another route is selected; when navigation starts; after a reroute), cover the whole route and are not refreshed. `tollCost` is the sum of the stations' `price`; stations already driven past stay in the list (keep the ones with `distanceFromStart` above `RouteProgressEvent.distanceTraveled`). A toll-free route is reported with an empty list. When the route response has no `tolls` field (a `baseUrl` server without them, or `annotations` in `queryParams` without `toll`), nothing is drawn or reported.

```dart
  _navigationOption = MapOptions(
    apiKey: 'YOUR_API_KEY_HERE',
    mapStyle: '...',
    // Leave traffic null to turn all of this off: no traffic request is made.
    traffic: const TrafficOptions(
      tolls: true,
      incidentAlertDistance: 1000,
      refreshInterval: Duration(minutes: 5), // the default
    ),
  );

  NavigationView(
    mapOptions: _navigationOption,
    // The incidents at one place, the most important first.
    onRouteIncidentsAhead: (List<RouteIncident> incidents) {
      final next = incidents.first;
      print('${next.type} in ${next.distanceAhead} m: ${next.text ?? next.title ?? ''}');
    },
    // null = toll stations unknown (route cleared, navigation stopped, new route without them).
    onCurrentRouteTollsChanged: (RouteTolls? route) {
      if (route != null) print('Toll: ${route.tollCost} VND, ${route.tolls.length} stations');
    },
  ),
```

- The API is called when navigation starts, when the route changes (reroute, another route selected, faster route) and then every `refreshInterval` (default 5 minutes, the rate at which the traffic data is updated; at least 60 s). One call per interval.
- On the route preview (route built, navigation not started) the API is called once for the selected route, from its start: when the route is built and each time the user selects another route. The call goes out 400 ms after the last selection and a call still running for the previous route is cancelled, so quick taps send only the last route. The preview is not refreshed periodically, the other routes are not fetched, and no incident alert is sent before navigation starts. When navigation starts the SDK calls the API again for the trip, keeping the preview's colours and incidents until it answers (an incident already within `incidentAlertDistance` can be alerted from them).
- Each call sends `POST {"polyline6": ...}` with the route from the current position up to 290 km ahead (the API takes at most 300 km). A longer route is fetched piece by piece as the trip goes on; beyond that window the route keeps its previous colours.
- In debug builds the SDK logs every route request of `NavigationView` (build, reroute) and every traffic call just before it is sent, numbered with the totals so far, e.g. `traffic #12 preview vertices 0..523/523 | total route=3 traffic=12`; a traffic call that fails is logged too. Filter on the `MapZoneRequest` tag (Logcat) or `[MapZoneRequest]` (Xcode console). These lines are not printed in release builds. The full-screen `MapZoneNavigationPlugin.startNavigation` (iOS) is not counted.
- No call for `walking` and `cycling` routes, while off-route or rerouting (retried a few seconds later), or once less than 300 m is left. If a call fails while navigating the previous colours and incidents are kept.
- When the route changes, another route is selected, the route is cleared or navigation stops, the incidents are removed from the map. The toll stations of the new route replace the previous ones; when the route is cleared, navigation stops or the new route has no toll stations they are removed, and if toll stations were reported, `onCurrentRouteTollsChanged` gets `null`. Incidents driven past are removed as the user drives.
- `RouteIncident.distanceAhead` is measured at the time of the alert; for a live distance use `distanceFromStart - RouteProgressEvent.distanceTraveled` (same unit). For a road closure, `distanceFromStart` is the start of the closed stretch and `length` its length; other incidents are points (`length` 0). `title` / `text` / `until` come from the API (currently in English). `TollStation.distanceFromStart` works the same way. Distances are measured on the route line, so they are approximate.
- Only the stations of the selected route are reported; to compare the toll of several routes on the preview, select each one (its stations are reported at once, no request is made). The SDK no longer calls Route v4.

### Build a route between two locations
- We provide the `buildRoute` function to build a route between two locations. You can add more than 2 locations to the `waypoints` list.
<div style="width:100%; text-align:center" >
  <img src="https://github.com/vietmap-company/vietmap-flutter-navigation/raw/main/images/navigation.gif"  alt="Vietmap navigation demo gif" width="400"/>
</div>

- We're adding the `onMapLongClick` callback to the `NavigationView` to build a route when the user long clicks on the map.

```dart
  NavigationView(

        ...
  
        onMapLongClick: (LatLng? latLng, Point? point) {
          if (latLng == null) return;
          _navigationController?.buildRoute(waypoints: [
            /// Replace the latitude and longitude with your origin location
            LatLng(10.759173, 106.675879),
            latLng
          ], profile: DrivingProfile.cycling);
        },
      ),
```
- `profile` is one of `drivingTraffic` (default), `cycling`, `walking`, `motorcycle`, `truck`, `container`. `truck` and `container` take vehicle parameters through `vehicle`, with the same names and units as VietMap Route v4:
  - `capacity`: gross vehicle weight in kg (query `capacity`). Required for `truck`.
  - `containerFeet`: container length in feet (query `container_feet`), used with `container`.
```dart
  _navigationController?.buildRoute(
      waypoints: [origin, destination],
      profile: DrivingProfile.truck,
      vehicle: const VehicleOptions(capacity: 2000));

  _navigationController?.buildRoute(
      waypoints: [origin, destination],
      profile: DrivingProfile.container,
      vehicle: const VehicleOptions(containerFeet: 40));
```
  Vehicle parameters belong to that route only (reroutes keep them; the next `buildRoute` replaces them) and are ignored for other profiles.
### Start navigation when the route is built successfully
- We provide the `onRouteBuilt` callback which responds the route when it is built successfully. Only the first route of the response list will be returned. It is also called with the new route after every reroute while navigating, so do not reset the navigation UI (markers, panels) in it unconditionally.
- We provide the `onNewRouteSelected` callback which responds the route while the user selects another route from the map.
- `DirectionRoute.geometry` (and `legs[].steps[].geometry`) is the route shape encoded as polyline6, on both Android and iOS. Decode it to get the coordinates:
```dart
  final points = MapZonePolylineDecoder.decodePolyline(route.geometry!, true);
```
```dart
  NavigationView(

    ...

    onRouteBuilt: (DirectionRoute route) {
      
    },
    onNewRouteSelected: (DirectionRoute route) {
      
    },
  ),
```
-  You can start the navigation when the route is built successfully by calling the `_navigationController?.startNavigation` function.
```dart
  _navigationController?.startNavigation();
```
### Handle the user off route event
- We provide the `userOffRoute` callback, you can use this callback to handle the user off route event.
- Additionally, we provide a callback function `onWrongWayDetected` to handle cases where the user is moving in the opposite direction of the original route.
```dart
  NavigationView(

    ...

    userOffRoute: (p0) {
      
    },
    onWrongWayDetected: () {

    }
  ),
```

 
### Add banner instructions to display icon, route name, next turn guide,...
```dart
  BannerInstructionView(
    routeProgressEvent: routeProgressEvent,
    instructionIcon: instructionImage,
  )
```
![Banner instruction view](https://github.com/vietmap-company/vietmap-flutter-navigation/raw/main/images/banner_instruction_en.png)
### Add the bottom view, which contains the overview route, recenter, and the stop navigation button.
```dart
  BottomActionView(
    recenterButton: recenterButton,
    controller: _navigationController, 
    routeProgressEvent: routeProgressEvent
  )
```
![Bottom action](https://github.com/vietmap-company/vietmap-flutter-navigation/raw/main/images/bottom_action_en.png)
You can customize all of the widgets above to fit your design.
All data is provided by the `routeProgressEvent` variable.
### Add the dispose function for the navigation controller
```dart
  @override
  void dispose() {
    _navigationController?.onDispose();
    super.dispose();
  }
```
### Useful function
- Build a route and start navigation. The below functions are used to build a route to start navigation.
```dart
  /// Find a new route between two locations (you can add more than 2 locations)
  _navigationController?.buildRoute(waypoints: <LatLng>[currentLocation, destinationLocation]);

  /// Start navigation, call after the buildRoute have a response.
  _navigationController?.startNavigation();

  /// Find route and start when the api response at least 1 route
  _navigationController?.buildAndStartNavigation(
      waypoints: <LatLng>[currentLocation, destinationLocation],
      profile: DrivingProfile.drivingTraffic);
```

- Recenter to the current location, overview the route, turn on/off the navigation voice guide, and stop the navigation. Except `recenter`, the below functions are used to control the navigation and call after the navigation is started.
```dart
  /// Recenter to the user location. While navigating it returns to the navigation
  /// camera; without a route it follows the GPS position north-up until the user
  /// pans the map (call recenter() again to resume).
  _navigationController?.recenter();

  /// Overview the route
  _navigationController?.overview();

  /// Turn off (true) / on (false) the navigation voice guide
  _navigationController?.mute(true);

  /// Stop the navigation
  _navigationController?.finishNavigation();
```
- Move the camera to the specific location
```dart
  /// Move the camera to the specific location
  _navigationController?.moveCamera(
      latLng: const LatLng(22.762528, 106.653099),
      zoom: 8,
      tilt: 0,
      bearing: 0);
```
- Animate the camera to the specific location
```dart
  /// Animate the camera to the specific location 
  _navigationController?.animateCamera(
    latLng: const LatLng(22.762528, 106.653099),
    zoom: 8,
    tilt: 0,
    bearing: 0);
```
### Voice queue (share the speaker with `mapzone_nav_speed_alert`)
Guidance sentences play through one native queue, one at a time. Another SDK's voice can join that queue, so the two never talk over each other — for example the alerts of `mapzone_nav_speed_alert`:
```dart
  // While this stream has a listener the speed-alert SDK stops playing by itself.
  alert.onVoice.listen((v) => _navigationController?.enqueueVoice(v.wav, priority: v.priority));

  /// Drop clips that have not started yet, e.g. when the trip ends
  _navigationController?.clearExternalVoices();

  /// Reading speed of guidance and queued clips (0.5 - 2.0, 1.0 = natural)
  _navigationController?.setVoiceSpeed(1.2);
```
Rules:
- Queued clips play before pending guidance; nothing that is playing gets cut.
- A newer guidance sentence replaces a pending one (its distance is stale).
- When clips arrive faster than they can play (over ~6 s backlog), priority `0` is dropped first, then `1`. Priority `2` and guidance are never dropped.
- `mute()` silences guidance only; queued clips are muted by the SDK that produced them.
- `enqueueVoice` returns `false` when the navigation view is not available — play the clip yourself in that case.

Without `enqueueVoice` calls the queue only holds guidance sentences, which now also play one after another instead of cutting each other off.

### Capture the visible map (mirroring to an external display)
`captureMapView` returns a JPEG of what the navigation map shows now, at the size of the external display (for example an HMI of 800x480 or 1024x600). The image has everything the native map draws: style, route line, native markers and the location puck. Flutter widgets on top of the map (banner, bottom action bar, `MarkerWidget`) are not in it.
```dart
  final Uint8List? jpeg = await _navigationController?.captureMapView(
    width: 1024,
    height: 600,
    quality: 80,                 // JPEG quality, 1 - 100
    fit: MapCaptureFit.contain,  // contain (black bars) | cover (crop) | fill (stretch)
  );
  if (jpeg != null) sendToDisplay(jpeg); // null: the map has not changed since the last capture
```
- The SDK never captures on its own: the app decides when and how often. Await each call before the next one; a call made while another runs fails with `PlatformException` code `CAPTURE_BUSY`. Other codes: `MAP_NOT_READY`, `INVALID_ARGUMENT`, `CAPTURE_ERROR`.
- Recommended loop: capture, send, wait until the display has received it, then capture again, with a frame-rate cap (for example 25-30 fps). The rate then follows the slowest link instead of queueing frames.
- Pass `skipIfUnchanged: false` to always get an image.
- On iOS the image also has the map's own UIKit views (logo, attribution, compass when shown); on Android it has only the map surface.
- Android 7.0+ (the map surface is copied with `PixelCopy`). The example app has an "HMI capture" page that shows capture timing with the phone's CPU, memory and thermal state.

### Navigation tuning notes
- Android off-route detection uses the heading against the route and the cross-track distance, tuned on real drives for cars and motorbikes. Below ~14 km/h the heading signal is ignored, so walking/cycling profiles rely on the cross-track fallback (35 m).
- `distanceToOffRoute`: on Android, the distance driven after leaving the route before a reroute is requested (default 25 m); on iOS, the maximum distance from the route before rerouting (default 50 m).
- Navigation camera: while navigating the camera follows the user at zoom 17 / tilt 45 and switches once to a flat view when entering a turn, then back after it. `MapOptions.zoom` / `tilt` only set the camera when the map opens.
- `RouteProgressEvent.durationRemaining` is estimated from the speed actually driven over the last ~500 m and never drops below the route's own estimate.
- `RouteProgressEvent.upcomingBannerText` / `upcomingManeuverType` / `upcomingManeuverModifier` describe the maneuver after the next one ("then …" sign).

## Add a marker to the map
We provide the `addImageMarkers` function to add multiple markers to the map
- Add a marker from the asset image  

### Marker from assets image
```dart
  /// Add a marker to the map
  List<NavigationMarker>? markers = await _navigationController?.addImageMarkers([
    NavigationMarker(
        imagePath: 'assets/50.png',
      latLng: const LatLng(10.762528, 106.653099)),
    NavigationMarker(
        imagePath: 'assets/40.png',
        latLng: const LatLng(10.762528, 106.753099),
        width: 80,
        height: 80),
  ]);
``` 
- NOTE: The width and height must be both null or both have a value. If one of them has a value, the other must have a value too.

## Troubleshooting
- We strongly recommend you call the **_navigationController?.buildAndStartNavigation()** in a `button` or `onMapRendered` callback, which is called when the map is rendered successfully to ensure that the application does not crash while executing some function while our SDK is rendering the map. 
```dart
  onMapRendered: () {
    _navigationController?.buildAndStartNavigation(
    waypoints: <LatLng>[origin, destination],
    profile: DrivingProfile.drivingTraffic);  
  }
```
- Please ensure that the location permission has been granted before navigating. We recommend you use the [geolocator](https://pub.dev/packages/geolocator) package to handle the location permission and get the current location of the device.

- Demo code [here](./example/lib/main.dart).
- We also provide a demo app to see how it works. You can test it [here](https://vmnavigation.page.link/navigation_demo).
  - [Android](https://play.google.com/store/apps/details?id=vn.vietmap.vietmap_map)
  - [iOS](https://apps.apple.com/vn/app/mapzone-b%E1%BA%A3n-%C4%91%E1%BB%93-s%E1%BB%91-vi%E1%BB%87t-nam/id6458734855?l=vi)


## Note: Replace apikey which is provided by VietMap to all `YOUR_API_KEY_HERE` tag to the application work normally



[<img src="https://bizweb.dktcdn.net/100/415/690/themes/804206/assets/logo.png?1689561872933" height="40"/> </p>](https://vietmap.vn/maps-api)
Email us: [maps-api.support@vietmap.vn](mailto:maps-api.support@vietmap.vn)

Vietmap API and price [here](https://vietmap.vn/maps-api)

Contact for [support](https://vietmap.vn/lien-he)

Vietmap API document [here](https://maps.vietmap.vn/docs/map-api/overview/)

Have a bug to report? [Open an issue](https://github.com/vietmap-company/flutter-map-sdk/issues). If possible, include a full log and information that shows the issue.


Have a feature request? [Open an issue](https://github.com/vietmap-company/flutter-map-sdk/issues). Tell us what the feature should do and why you want the feature.
 
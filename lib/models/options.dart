// ignore_for_file: public_member_api_docs

import 'dart:typed_data';

import 'package:flutter/services.dart';
import 'package:mapzone_flutter_navigation/models/voice_units.dart';
import 'package:flutter/widgets.dart';

import 'navmode.dart';
import 'traffic_options.dart';

/// Configuration options for the MapBoxNavigation.
///
/// When used to change configuration, null values will be interpreted as
/// 'do not change this configuration option'.
///
class MapOptions {
  MapOptions(
      {this.initialLatitude,
      this.initialLongitude,
      this.language,
      this.zoom,
      required this.apiKey,
      required this.mapStyle,
      this.bearing,
      this.tilt,
      this.alternatives,
      this.mode,
      this.units,
      this.allowsUTurnAtWayPoints,
      this.enableRefresh,
      this.voiceInstructionsEnabled,
      this.bannerInstructionsEnabled,
      this.longPressDestinationEnabled,
      this.simulateRoute,
      this.customLocationCenterIcon,
      this.isOptimized,
      this.mapStyleUrlDay,
      this.mapStyleUrlNight,
      this.padding,
      this.animateBuildRoute,
      this.trackCameraPosition,
      this.showReportFeedbackButton = true,
      this.showEndOfRouteFeedback = true,
      this.isCustomizeUI = false,
      this.distanceToOffRoute,
      this.baseUrl,
      this.queryParams,
      this.headers,
      this.traffic});

  /// Vietmap routing api key, contact vietmap.vn to get a key
  String apiKey;

  /// Vietmap map style url, contact vietmap.vn to get a map style url
  String mapStyle;

  /// The initial Latitude of the Map View
  double? initialLatitude;

  /// The initial Longitude of the Map View
  double? initialLongitude;

  /// If true, the map will continuously update the user location
  /// when the location changes. Defaults to true.
  bool? trackCameraPosition;

  /// 2-letter ISO 639-1 code for language. This property affects the sentence
  /// contained within the RouteStep.instructions property, but it does not
  /// affect any road names contained in that property or other properties
  /// such as RouteStep.name. Defaults to 'en' if an unsupported language
  /// is specified. The languages in this link are supported:
  String? language;

  /// Zoom controls the scale of the map and consumes any value between 0
  /// and 22. At zoom level 0, the viewport shows continents and other world
  /// features. A middle value of 11 will show city level details, and at a
  ///  higher zoom level, the map will begin to show buildings and
  /// points of interest.
  double? zoom;

  /// Bearing is the direction that the camera is pointing in and
  /// measured in degrees clockwise from north.
  ///
  /// The camera's default bearing is 0 degrees (i.e. 'true north') causing the
  /// map compass to hide until the camera bearing becomes a non-zero value.
  /// The mapbox_uiCompass boolean XML attribute allows adjustment of
  /// the compass' visibility. Bearing levels use six decimal point precision,
  /// which enables you to restrict/set/lock a map's bearing with
  /// extreme precision. Besides programmatically adjusting the camera bearing,
  ///  the user can place two fingertips on the map and rotate their fingers.
  double? bearing;

  /// Tilt is the camera's angle from the nadir (directly facing the Earth)
  /// and uses unit degrees. The camera's minimum (default) tilt is 0 degrees,
  /// and the maximum tilt is 60. Tilt levels use six decimal point of
  /// precision, which enables you to restrict/set/lock a map's bearing
  /// with extreme precision.
  ///
  /// The map camera tilt can also adjust by placing two fingertips on the map
  /// and moving both fingers up and down in parallel at the same time or
  double? tilt;

  ///
  /// When true, alternate routes will be presented
  bool? alternatives;

  ///
  /// The navigation mode desired. Defaults to drivingWithTraffic
  MapNavigationMode? mode;

  /// The unit of measure said in voice instructions
  VoiceUnits? units;

  /// If the value of this property is true, a returned route may require an
  /// immediate U-turn at an intermediate waypoint. At an intermediate waypoint,
  ///  if the value of this property is false, each returned route may continue
  /// straight ahead or turn to either side but may not U-turn. This property
  /// has no effect if only two waypoints are specified.
  /// same as 'not continueStraight' on Android
  bool? allowsUTurnAtWayPoints;

  final bool? enableRefresh;
  // if true voice instruction is enabled
  bool? voiceInstructionsEnabled;
  //if true, banner instruction is shown and returned
  bool? bannerInstructionsEnabled;

  /// if true will simulate the route as if you were driving.
  /// Always true on iOS Simulator
  bool? simulateRoute;

  /// The Url of the style the Navigation MapView should use during the day
  String? mapStyleUrlDay;

  /// The Url of the style the Navigation MapView should use at night
  String? mapStyleUrlNight;

  /// if true, will reorder the routes to optimize navigation for time and
  /// shortest distance using the Travelling Salesman Algorithm.
  /// Always false for now
  bool? isOptimized;

  /// Padding applied to the MapView when embedded
  EdgeInsets? padding;

  /// Should animate the building of the Route. Default is True
  bool? animateBuildRoute;

  /// When the user long presses on a point on the map, set that
  ///  as the destination
  bool? longPressDestinationEnabled;

  /// In iOS this will show/hide the feedback button. Default to True.
  bool? showReportFeedbackButton;

  /// In iOS this will show/hide the end of route page when navigation is done. Default to True.
  bool? showEndOfRouteFeedback;

  bool? isCustomizeUI;

  ///  Location center custom icon, get by call [MapZoneHelper.getBytesFromAsset('assetsPath')]
  Uint8List? customLocationCenterIcon;

  /// How far the user must travel after leaving the route before a reroute is
  /// requested. Unit: meters (m).
  ///
  /// Android: leaving the route is detected from heading and cross-track
  /// distance (tuned on real drives for cars and motorbikes); this value is the
  /// distance driven from that point. Default: 25 m.
  /// iOS: the maximum distance from the route before rerouting. Default: 50 m.
  double? distanceToOffRoute;

  /// Custom base URL for the routing API: route requests (route build and
  /// reroutes) are then sent as `GET {baseUrl}directions/v6/mapbox/<profile>/...`.
  ///
  /// If null or empty, route requests go through the MapZone gateway:
  /// `POST https://driving.map.zone/routing/api/navigations` with
  /// `{"mapbox_subpath": "directions/v6/...", "parameters": {...}}`. On iOS a
  /// `VietMapAPIBaseURL` entry in Info.plist acts as a base URL too, so remove
  /// it to use the gateway; this option wins over it.
  ///
  /// Every route request carries
  /// `annotations=congestion,congestion_distance,toll` and
  /// the query parameter `mode=complex_turn` (not related to [mode]) (as
  /// query parameters, or in `parameters` for the gateway); an entry of the
  /// same name in [queryParams] is sent instead.
  /// The SDK does not read the annotation fields from the response.
  String? baseUrl;

  /// Custom query parameters to append to the route request URL.
  /// If null or empty, no extra query parameters are added.
  Map<String, dynamic>? queryParams;

  /// Custom HTTP headers to include in the route request.
  /// If null or empty, no extra headers are added.
  Map<String, dynamic>? headers;

  /// Traffic, incidents and toll stations of the route: congestion and
  /// incidents from the traffic API the SDK calls while navigating and on the
  /// route preview, toll stations from the route response. See
  /// [TrafficOptions]. Null (the default) turns them all off: no traffic
  /// request is made.
  TrafficOptions? traffic;

  Map<String, dynamic> toMap() {
    final optionsMap = <String, dynamic>{};
    void addIfNonNull(String fieldName, dynamic value) {
      if (value != null) {
        optionsMap[fieldName] = value;
      }
    }

    addIfNonNull('apikey', apiKey);
    addIfNonNull('mapStyle', mapStyle);
    addIfNonNull('initialLatitude', initialLatitude);
    addIfNonNull('initialLongitude', initialLongitude);
    addIfNonNull('trackCameraPosition', trackCameraPosition);
    addIfNonNull('language', language);
    addIfNonNull('animateBuildRoute', animateBuildRoute);
    addIfNonNull('longPressDestinationEnabled', longPressDestinationEnabled);
    if (customLocationCenterIcon != null) {
      optionsMap['customLocationCenterIcon'] = customLocationCenterIcon;
    }

    if (zoom != null) optionsMap['zoom'] = zoom;
    if (bearing != null) optionsMap['bearing'] = bearing;
    if (tilt != null) optionsMap['tilt'] = tilt;
    if (alternatives != null) {
      optionsMap['alternatives'] = alternatives;
    }
    if (mode != null) {
      optionsMap['mode'] = mode?.toString().split('.').last;
    }
    if (units != null) {
      optionsMap['units'] = units?.toString().split('.').last;
    }
    if (allowsUTurnAtWayPoints != null) {
      optionsMap['allowsUTurnAtWayPoints'] = allowsUTurnAtWayPoints;
    }
    if (enableRefresh != null) {
      optionsMap['enableRefresh'] = enableRefresh;
    }

    addIfNonNull('voiceInstructionsEnabled', voiceInstructionsEnabled);
    addIfNonNull('bannerInstructionsEnabled', bannerInstructionsEnabled);

    if (mapStyleUrlDay != null) {
      optionsMap['mapStyleUrlDay'] = mapStyleUrlDay;
    }
    if (mapStyleUrlNight != null) {
      optionsMap['mapStyleUrlNight'] = mapStyleUrlNight;
    }
    if (simulateRoute != null) {
      optionsMap['simulateRoute'] = simulateRoute;
    }
    if (isOptimized != null) optionsMap['isOptimized'] = isOptimized;

    addIfNonNull('padding', <double?>[
      padding?.top,
      padding?.left,
      padding?.bottom,
      padding?.right,
    ]);

    addIfNonNull('showReportFeedbackButton', showReportFeedbackButton);
    addIfNonNull('showEndOfRouteFeedback', showEndOfRouteFeedback);

    addIfNonNull('isCustomizeUI', isCustomizeUI);
    addIfNonNull('distanceToOffRoute', distanceToOffRoute);

    if (baseUrl != null && baseUrl!.isNotEmpty) {
      optionsMap['baseUrl'] = baseUrl;
    }
    if (queryParams != null && queryParams!.isNotEmpty) {
      // Ensure all keys and values are strings for safe native parsing
      optionsMap['queryParams'] = queryParams!.map(
        (key, value) => MapEntry(key.toString(), value.toString()),
      );
    }
    if (headers != null && headers!.isNotEmpty) {
      optionsMap['headers'] = headers!.map(
        (key, value) => MapEntry(key.toString(), value.toString()),
      );
    }
    optionsMap.addAll(traffic?.toMap() ?? TrafficOptions.offMap);

    return optionsMap;
  }

  Map<String, dynamic> updatesMap(MapOptions newOptions) {
    final prevOptionsMap = toMap();

    return newOptions.toMap()
      ..removeWhere(
        (String key, dynamic value) => prevOptionsMap[key] == value,
      );
  }
}

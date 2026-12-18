import 'dart:async';
import 'dart:convert';
import 'dart:developer';
import 'dart:io';
import 'dart:math' hide log;

import 'package:mapzone_flutter_navigation/extension.dart';
import 'package:mapzone_flutter_navigation/models/events.dart';
import 'package:mapzone_flutter_navigation/models/method_channel_event.dart';
import 'package:mapzone_flutter_navigation/models/navmode.dart';
import 'package:mapzone_flutter_navigation/models/options.dart';
import 'package:mapzone_flutter_navigation/models/route_event.dart';
import 'package:mapzone_flutter_navigation/models/vehicle_options.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:vietmap_gl_platform_interface/vietmap_gl_platform_interface.dart'
    show MapCaptureFit;

import '../models/marker.dart';

/// Route profile sent to the routing server.
///
/// [truck] and [container] take vehicle parameters through `VehicleOptions`
/// (`buildRoute(vehicle: ...)`); [truck] requires `VehicleOptions.capacity`.
enum DrivingProfile {
  drivingTraffic,
  cycling,
  walking,
  motorcycle,
  truck,
  container
}

/// Controller for a single Map Navigation instance running on the host platform.
class MapNavigationViewController {
  late MethodChannel _methodChannel;
  late EventChannel _eventChannel;

  ValueSetter<RouteEvent>? _routeEventNotifier;

  Stream<RouteEvent>? _onRouteEvent;
  late StreamSubscription<RouteEvent> _routeEventSubscription;

  MapNavigationViewController(int id, ValueSetter<RouteEvent>? eventNotifier) {
    _methodChannel = MethodChannel('navigation_plugin/$id');
    _methodChannel.setMethodCallHandler(_handleMethod);

    _eventChannel = EventChannel('navigation_plugin/$id/events');
    _routeEventNotifier = eventNotifier;
  }

  ///Current Device OS Version
  Future<String> get platformVersion => _methodChannel
      .invokeMethod(MethodChannelEvent.getPlatformVersion)
      .then<String>((dynamic result) => result);

  ///Total distance remaining in meters along route.
  Future<double> get distanceRemaining => _methodChannel
      .invokeMethod<double>(MethodChannelEvent.getDistanceRemaining)
      .then<double>((dynamic result) => result);

  ///Total seconds remaining on all legs.
  Future<double> get durationRemaining => _methodChannel
      .invokeMethod<double>(MethodChannelEvent.getDurationRemaining)
      .then<double>((dynamic result) => result);

  ///Build the Route Used for the Navigation
  ///
  /// [waypoints] must not be null. A collection of [LatLng](longitude, latitude and name). Must be at least 2 or at most 25. Cannot use drivingWithTraffic mode if more than 3-waypoints.
  /// [options] options used to generate the route and used while navigating
  /// [vehicle] vehicle parameters for [DrivingProfile.truck] / [DrivingProfile.container]; ignored for other profiles
  ///
  Future<bool> buildRoute(
      {required List<LatLng> waypoints,
      MapOptions? options,
      DrivingProfile profile = DrivingProfile.drivingTraffic,
      VehicleOptions? vehicle}) async {
    assert(waypoints.length > 1);
    List<Map<String, Object?>> pointList = [];

    for (int i = 0; i < waypoints.length; i++) {
      var latLng = waypoints[i];

      final pointMap = <String, dynamic>{
        "Order": i,
        "Name": i.toString(),
        "Latitude": latLng.latitude,
        "Longitude": latLng.longitude,
      };
      pointList.add(pointMap);
    }
    var i = 0;
    var wayPointMap = {for (var e in pointList) i++: e};

    Map<String, dynamic> args = <String, dynamic>{};
    if (options != null) args = options.toMap();
    args["wayPoints"] = wayPointMap;

    args['profile'] = profile.getValue();
    args['vehicleParams'] = _vehicleParams(profile, vehicle);
    return await _methodChannel
        .invokeMethod(MethodChannelEvent.buildRoute, args)
        .then<bool>((dynamic result) => result);
  }

  /// Vehicle query parameters for this route. Always a map (empty for profiles
  /// without vehicle parameters) so the native side replaces the previous
  /// route's values instead of keeping them.
  Map<String, String> _vehicleParams(
      DrivingProfile profile, VehicleOptions? vehicle) {
    assert(profile != DrivingProfile.truck || vehicle?.capacity != null,
        'DrivingProfile.truck requires VehicleOptions.capacity (kg)');
    if (!profile.usesVehicleParams || vehicle == null) return {};
    return vehicle.toQueryParams();
  }

  /// starts listening for events
  Future<void> initialize() async {
    _routeEventSubscription = _streamRouteEvent!.listen(_onProgressData);
  }

  /// Clear the built route and resets the map
  Future<void> clearRoute() async {
    return _methodChannel.invokeMethod(MethodChannelEvent.clearRoute, null);
  }

  /// Starts Free Drive Mode
  // Future<bool?> startFreeDrive({MapOptions? options}) async {
  //   Map<String, dynamic>? args;
  //   if (options != null) args = options.toMap();
  //   return _methodChannel.invokeMethod(MethodChannelEvent.startFreeDrive, args);
  // }

  /// Starts the Navigation
  Future<bool?> startNavigation({MapOptions? options}) async {
    Map<String, dynamic>? args;
    if (options != null) args = options.toMap();

    final result = await _methodChannel.invokeMethod(
        MethodChannelEvent.startNavigation, args);
    if (result is bool) return result;
    log(result.toString());
    return result;
  }

  /// Add a Marker Group to the Map
  /// [imagePath] is the path to the image asset, allow only image in [png], [jpeg], [jpg] format
  Future<List<NavigationMarker>> addImageMarkers(
      List<NavigationMarker> markers) async {
    List<Map<String, dynamic>> markerList = [];
    await Future.forEach(markers, (NavigationMarker marker) async {
      try {
        ByteData data = await rootBundle.load(marker.imagePath);
        var jsonData = marker.toJson();
        if (Platform.isAndroid) {
          var bytes =
              data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes);

          jsonData['imageBytes'] = bytes;
        } else if (Platform.isIOS) {
          var base64String = base64Encode(
              data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes));
          jsonData['imageBase64'] = base64String;
        }

        markerList.add(jsonData);
      } catch (e) {
        debugPrint(e.toString());
      }
    });
    var i = 0;
    var markerMap = {for (var e in markerList) i++: e};

    List<Object?> listMarkerId = await _methodChannel.invokeMethod(
        MethodChannelEvent.addMarkers, markerMap);
    if (listMarkerId.isNotEmpty) {
      for (var element in markers) {
        element.markerId = listMarkerId[markers.indexOf(element)] as int?;
      }
      return markers;
    } else {
      return [];
    }
  }

  Future<bool?> removeMarkers(List<int> markerIds) async {
    return _methodChannel.invokeMethod(
        MethodChannelEvent.removeMarkers, {'markerIds': markerIds});
  }

  Future<bool?> removeAllMarkers() async {
    return _methodChannel.invokeMethod(MethodChannelEvent.removeAllMarkers);
  }

  /// Set Center Icon for Navigation, get by call [MapZoneHelper.getBytesFromAsset('assetsPath')]
  Future<bool?> setCenterIcon(Uint8List? centerIcon) {
    return Future.value(false);
    // return _methodChannel.invokeMethod(
    //     MethodChannelEvent.setCenterIcon, centerIcon);
  }

  // move camera to a specific location
  Future<void> moveCamera(
      {required LatLng latLng,
      double? bearing,
      double? zoom,
      double? tilt}) async {
    return _methodChannel.invokeMethod(MethodChannelEvent.moveCamera, {
      'latitude': latLng.latitude,
      'longitude': latLng.longitude,
      'bearing': bearing,
      'zoom': zoom,
      'tilt': tilt
    });
  }

  // animate camera to a specific location
  Future<void> animateCamera(
      {required LatLng latLng,
      double? bearing,
      Duration duration = const Duration(milliseconds: 1000),
      double? zoom,
      double? tilt}) async {
    return _methodChannel.invokeMethod(MethodChannelEvent.animateCamera, {
      'latitude': latLng.latitude,
      'longitude': latLng.longitude,
      'bearing': bearing,
      'zoom': zoom,
      'tilt': tilt,
      'duration': duration.inMilliseconds
    });
  }

  Future<void> recenter({MapOptions? options}) async {
    Map<String, dynamic>? args;
    if (options != null) args = options.toMap();

    return _methodChannel.invokeMethod(MethodChannelEvent.recenter, args);
  }

  Future<void> overview({MapOptions? options}) async {
    Map<String, dynamic>? args;
    if (options != null) args = options.toMap();

    return _methodChannel.invokeMethod(MethodChannelEvent.overview, args);
  }

  Future<bool?> mute(bool isMute) async {
    return _methodChannel
        .invokeMethod(MethodChannelEvent.mute, {'isMute': isMute});
  }

  /// Builds a route and starts navigating on it.
  ///
  /// [vehicle] vehicle parameters for [DrivingProfile.truck] / [DrivingProfile.container]; ignored for other profiles
  Future<bool> buildAndStartNavigation(
      {required List<LatLng> waypoints,
      MapOptions? options,
      DrivingProfile profile = DrivingProfile.drivingTraffic,
      VehicleOptions? vehicle}) async {
    assert(waypoints.length > 1);
    if (Platform.isIOS && waypoints.length > 3 && options?.mode != null) {
      assert(options!.mode != MapNavigationMode.drivingWithTraffic,
          "Error: Cannot use drivingWithTraffic Mode when you have more than 3 Stops");
    }
    List<Map<String, Object?>> pointList = [];

    for (int i = 0; i < waypoints.length; i++) {
      var wayPoint = waypoints[i];

      final pointMap = <String, dynamic>{
        "Name": i.toString(),
        "Order": i,
        "Latitude": wayPoint.latitude,
        "Longitude": wayPoint.longitude,
      };
      pointList.add(pointMap);
    }
    var i = 0;
    var wayPointMap = {for (var e in pointList) i++: e};

    Map<String, dynamic> args = <String, dynamic>{};
    if (options != null) args = options.toMap();
    args["wayPoints"] = wayPointMap;
    args['profile'] = profile.getValue();
    args['vehicleParams'] = _vehicleParams(profile, vehicle);

    return await _methodChannel
        .invokeMethod(MethodChannelEvent.buildAndStartNavigation, args)
        .then<bool>((dynamic result) => result);
  }

  /// Query the map for rendered features
  /// We only response the data of [Point] while click on the map.
  Future<List> queryRenderedFeatures(
      {required Point<double> point,
      List<String>? layerIds,
      List<Object>? filter}) async {
    try {
      final Map<dynamic, dynamic> reply = await _methodChannel.invokeMethod(
        MethodChannelEvent.queryRenderedFeatures,
        <String, Object?>{
          'x': point.x,
          'y': point.y,
          'layerIds': layerIds,
          'filter': filter,
        },
      );
      return reply['features'].map((feature) => jsonDecode(feature)).toList();
    } on PlatformException catch (e) {
      return Future.error(e);
    }
  }

  ///Ends Navigation and Closes the Navigation View
  Future<bool?> finishNavigation() async {
    var success = await _methodChannel.invokeMethod(
        MethodChannelEvent.finishNavigation, null);
    return success;
  }

  Future<dynamic> onDispose() async {
    var success =
        await _methodChannel.invokeMethod(MethodChannelEvent.onDispose, null);
    return success;
  }

  /// Generic Handler for Messages sent from the Platform
  Future<dynamic> _handleMethod(MethodCall call) async {
    switch (call.method) {
      case 'sendFromNative':
        String? text = call.arguments as String?;
        return Future.value("Text from native: $text");
    }
  }

  void _onProgressData(RouteEvent event) {
    if (_routeEventNotifier != null) _routeEventNotifier!(event);

    if (event.eventType == MapEvent.onArrival) {
      _routeEventSubscription.cancel();
    }
  }

  Stream<RouteEvent>? get _streamRouteEvent {
    _onRouteEvent ??= _eventChannel
        .receiveBroadcastStream()
        .map((dynamic event) => _parseRouteEvent(event));
    return _onRouteEvent;
  }

  RouteEvent _parseRouteEvent(String jsonString) {
    RouteEvent event;
    var map = json.decode(jsonString);
    event = RouteEvent.fromJson(map);
    return event;
  }

  Future<bool?> changeNavigationIcon({
    required String imagePath,
    double? width,
    double? height,
  }) async {
    Map<String, dynamic> args = {};
    try {
      ByteData data = await rootBundle.load(imagePath);
      if (Platform.isAndroid) {
        var bytes =
            data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes);

        args['imageBytes'] = bytes;
      } else if (Platform.isIOS) {
        var base64String = base64Encode(
            data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes));
        args['imageBase64'] = base64String;
      }
      args['width'] = width;
      args['height'] = height;
    } catch (e) {
      return false;
    }
    final result = await _methodChannel.invokeMethod(
        MethodChannelEvent.changeNavigationIcon, args);
    if (result is bool) return result;
    return result;
  }

  /// Queues a WAV clip in the navigation voice queue, so it never plays over a
  /// guidance sentence (and a sentence never plays over it).
  ///
  /// Use it to route another SDK's voice through navigation, for example the
  /// alerts of `mapzone_nav_speed_alert`:
  /// ```dart
  /// alert.onVoice.listen((v) => controller.enqueueVoice(v.wav, priority: v.priority));
  /// ```
  /// Without calls to this method the queue only holds guidance sentences.
  ///
  /// Rules: clips play before pending guidance; nothing that is playing gets cut;
  /// clips arriving faster than they can play are dropped by [priority] — `0`
  /// first, then `1`; `2` and guidance are never dropped. [wav] may be any
  /// WAV/PCM clip; its duration is read from the header. [mute] silences
  /// guidance only, not these clips.
  ///
  /// Returns `false` when the navigation view is not available (not created yet
  /// or disposed); play the clip yourself in that case.
  Future<bool> enqueueVoice(Uint8List wav, {int priority = 1}) async {
    try {
      final result = await _methodChannel.invokeMethod<bool>(
        MethodChannelEvent.enqueueVoice,
        {'wav': wav, 'priority': priority.clamp(0, 2)},
      );
      return result ?? false;
    } on PlatformException catch (e) {
      log('enqueueVoice error: ${e.message}');
    } on MissingPluginException catch (e) {
      log('enqueueVoice error: ${e.message}');
    }
    return false;
  }

  /// Drops the clips queued with [enqueueVoice] that have not started yet,
  /// e.g. when a trip ends. A clip that is already playing finishes.
  Future<void> clearExternalVoices() async {
    try {
      await _methodChannel
          .invokeMethod<void>(MethodChannelEvent.clearExternalVoices);
    } on PlatformException catch (e) {
      log('clearExternalVoices error: ${e.message}');
    } on MissingPluginException catch (e) {
      log('clearExternalVoices error: ${e.message}');
    }
  }

  /// Playback speed of the voice queue — guidance sentences and [enqueueVoice]
  /// clips alike. `1.0` is the natural speed; the value is clamped to
  /// `0.5..2.0` and applies from the next item.
  Future<void> setVoiceSpeed(double speed) async {
    final value = speed.isNaN ? 1.0 : speed.clamp(0.5, 2.0).toDouble();
    try {
      await _methodChannel.invokeMethod<void>(
          MethodChannelEvent.setVoiceSpeed, {'speed': value});
    } on PlatformException catch (e) {
      log('setVoiceSpeed error: ${e.message}');
    } on MissingPluginException catch (e) {
      log('setVoiceSpeed error: ${e.message}');
    }
  }

  /// Adjust the navigation speed multiplier when simulateRoute mode is enabled.
  /// Default value is 0.5.
  Future<bool?> setSpeedMultiplier(double multiplier) async {
    try {
      final dynamic result = await _methodChannel.invokeMethod(
        MethodChannelEvent.setSpeedMultiplier,
        {'multiplier': multiplier},
      );
      return result as bool?;
    } on PlatformException catch (e) {
      log('setSpeedMultiplier error: ${e.message}');
    } catch (e) {
      log('setSpeedMultiplier error: $e');
    }
    return false;
  }

  /// Largest accepted [captureMapView] width or height, in pixels.
  static const int maxCaptureSize = 4096;

  /// Captures what the navigation map currently shows as a JPEG of
  /// [width] x [height] pixels, for example to mirror the map on an external
  /// display (HMI).
  ///
  /// The image contains everything the native map draws: style layers, the
  /// route line, native markers and the location puck. Flutter widgets drawn
  /// on top of the map (banner, bottom action bar, `MarkerWidget`) are not in
  /// it.
  ///
  /// The map is scaled into the requested size by [fit]: `contain` (default)
  /// keeps the whole map and fills the rest with black, `cover` fills the
  /// image and crops the center, `fill` stretches. [quality] is the JPEG
  /// quality, 1 to 100.
  ///
  /// Returns `null` when [skipIfUnchanged] is true, the arguments are the same
  /// as the previous capture and the map has not rendered a new frame since.
  ///
  /// The SDK never captures on its own: the app decides how often to call.
  /// Await each call before starting the next one; a call made while another
  /// is still running fails with a [PlatformException] whose code is
  /// `CAPTURE_BUSY`. Other codes: `MAP_NOT_READY`, `INVALID_ARGUMENT`,
  /// `CAPTURE_ERROR`.
  Future<Uint8List?> captureMapView({
    required int width,
    required int height,
    int quality = 80,
    MapCaptureFit fit = MapCaptureFit.contain,
    bool skipIfUnchanged = true,
  }) {
    RangeError.checkValueInInterval(width, 1, maxCaptureSize, 'width');
    RangeError.checkValueInInterval(height, 1, maxCaptureSize, 'height');
    RangeError.checkValueInInterval(quality, 1, 100, 'quality');
    return _methodChannel
        .invokeMethod<Uint8List>(MethodChannelEvent.captureMapView, {
      'width': width,
      'height': height,
      'quality': quality,
      'fit': fit.name,
      'skipIfUnchanged': skipIfUnchanged,
    });
  }
}

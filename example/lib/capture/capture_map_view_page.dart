import 'dart:async';
import 'dart:io';
import 'dart:math';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:geolocator/geolocator.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

import 'device_stats.dart';
import 'map_capture_loop.dart';

/// Measured result of a series of captures.
class CaptureStats {
  int frames = 0;
  int unchanged = 0;
  int busy = 0;
  int errors = 0;
  int totalBytes = 0;
  int totalMs = 0;
  int maxMs = 0;
  int elapsedMs = 0;
  String? lastError;

  int get avgKb => frames == 0 ? 0 : totalBytes ~/ frames ~/ 1024;

  double get avgMs => frames == 0 ? 0 : totalMs / frames;

  double get fps => elapsedMs == 0 ? 0 : frames * 1000 / elapsedMs;

  void record(int ms, Uint8List? bytes) {
    if (bytes == null) {
      unchanged++;
      return;
    }
    frames++;
    totalBytes += bytes.lengthInBytes;
    totalMs += ms;
    maxMs = max(maxMs, ms);
  }

  void recordError(PlatformException e) {
    if (e.code == 'CAPTURE_BUSY') {
      busy++;
    } else {
      errors++;
      lastError = '${e.code}: ${e.message}';
    }
  }

  @override
  String toString() => 'frames=$frames fps=${fps.toStringAsFixed(1)} '
      'capture avg=${avgMs.toStringAsFixed(1)}ms max=${maxMs}ms '
      'avg=${avgKb}KB unchanged=$unchanged busy=$busy errors=$errors'
      '${lastError != null ? ' lastError=$lastError' : ''}';
}

/// Navigation map on top, the JPEG captured from it below, to evaluate
/// mirroring the map onto an external display (HMI).
///
/// Needs a routing API key ([CaptureMapViewPage.apiKey] or
/// `--dart-define=VIETMAP_API_KEY=<key>`) and a style URL with its key.
///
/// Every [_reportPeriod] the page shows, and logs as one `HMI_STATS` line,
/// capture numbers next to the phone's load: app memory and CPU, thermal
/// state and temperatures. The phone configuration is logged once as
/// `HMI_DEVICE`.
class CaptureMapViewPage extends StatefulWidget {
  const CaptureMapViewPage({super.key, this.onExit, this.apiKey});

  /// Called by the app bar's back button.
  final VoidCallback? onExit;

  /// VietMap API key for the route and the navigation SDK.
  final String? apiKey;

  @override
  State<CaptureMapViewPage> createState() => CaptureMapViewPageState();
}

class CaptureMapViewPageState extends State<CaptureMapViewPage> {
  static const _envApiKey = String.fromEnvironment('VIETMAP_API_KEY');

  /// Routing / navigation key: the one given to the page, else
  /// `--dart-define=VIETMAP_API_KEY`. The style has its own key in [styleUrl].
  String get apiKey {
    final key = widget.apiKey;
    return key != null && key.isNotEmpty ? key : _envApiKey;
  }

  static const styleUrl = String.fromEnvironment(
    'VIETMAP_STYLE_URL',
    defaultValue:
        'https://maps.vietmap.vn/api/maps/light/styles.json?apikey=API_KEY',
  );

  /// Simulated drive across central Hanoi, from Hoan Kiem lake to Cau Giay.
  static const routeStart = LatLng(21.0285, 105.8542);
  static const routeEnd = LatLng(21.0333, 105.7940);

  static const _reportPeriod = Duration(seconds: 2);
  static const _sizes = <String, Size>{
    '5" 800x480': Size(800, 480),
    '7" 1024x600': Size(1024, 600),
  };

  late final MapOptions _options;
  MapNavigationViewController? _controller;
  final _mapReady = Completer<void>();

  String _sizeKey = _sizes.keys.last;
  MapCaptureFit _fit = MapCaptureFit.contain;
  int _fps = 30;
  int _quality = 80;
  bool _capturing = false;
  bool _navigating = false;

  /// Incremented by each [runCapture], so a loop that was stopped and is
  /// still waiting for its last capture does not resume after a restart.
  int _captureRun = 0;

  /// Updated without rebuilding the page, so the map widget is left alone.
  final _preview = ValueNotifier<Uint8List?>(null);
  final _statsText = ValueNotifier<String>('');

  DeviceInfo? _deviceInfo;
  DeviceSample? _lastSample;
  final _sampleClock = Stopwatch()..start();
  int _lastSampleAtMs = 0;
  Timer? _reportTimer;
  CaptureStats _window = CaptureStats();
  final _windowClock = Stopwatch()..start();

  /// Completes once the map has rendered for the first time.
  Future<void> get mapReady => _mapReady.future;

  Completer<void> _driving = Completer<void>();

  /// Completes on the first route progress after [startRoute], i.e. once the
  /// route is built and the simulated drive moves.
  Future<void> get driving => _driving.future;

  MapNavigationViewController? get controller => _controller;

  bool get navigating => _navigating;

  Size get _size => _sizes[_sizeKey]!;

  @override
  void initState() {
    super.initState();
    _options = MapZoneNavigationPlugin().getDefaultOptions()
      ..apiKey = apiKey
      ..mapStyle = styleUrl
      ..simulateRoute = true
      ..initialLatitude = routeStart.latitude
      ..initialLongitude = routeStart.longitude
      ..zoom = 15;
    DeviceStats.info().then((info) {
      _deviceInfo = info;
      debugPrint('HMI_DEVICE $info');
    }).catchError((Object e) {
      debugPrint('HMI_DEVICE unavailable: $e');
    });
    _reportTimer = Timer.periodic(_reportPeriod, (_) => _report());
  }

  @override
  void dispose() {
    _capturing = false;
    _reportTimer?.cancel();
    _preview.dispose();
    _statsText.dispose();
    super.dispose();
  }

  /// Builds the route and starts the simulated drive.
  Future<bool> startRoute() async {
    _driving = Completer<void>();
    // Android builds the route only once it can read the last location.
    if (Platform.isAndroid &&
        await Geolocator.checkPermission() == LocationPermission.denied) {
      await Geolocator.requestPermission();
    }
    final ok = await _controller!.buildAndStartNavigation(
      waypoints: const [routeStart, routeEnd],
    );
    if (mounted) setState(() => _navigating = ok);
    return ok;
  }

  Future<void> stopRoute() async {
    // The iOS plugin never answers finishNavigation, so do not wait for it.
    await _controller
        ?.finishNavigation()
        .timeout(const Duration(seconds: 2), onTimeout: () => null);
    if (mounted) setState(() => _navigating = false);
  }

  /// Captures in a loop at the selected size, fit, quality and rate until
  /// [stopCapture] is called or, when given, [duration] has passed. Each call
  /// waits for the previous one, so the rate drops by itself when a capture
  /// takes longer than the interval.
  Future<CaptureStats> runCapture({Duration? duration}) async {
    final total = CaptureStats();
    if (_capturing) return total;
    setState(() => _capturing = true);
    final run = ++_captureRun;
    _window = CaptureStats();
    _windowClock.reset();
    final clock = Stopwatch()..start();
    await runCaptureLoop(
      controller: _controller!,
      width: _size.width.toInt(),
      height: _size.height.toInt(),
      quality: _quality,
      fit: _fit,
      fps: _fps,
      isActive: () =>
          _capturing &&
          mounted &&
          run == _captureRun &&
          (duration == null || clock.elapsed < duration),
      onFrame: (ms, bytes) {
        if (!mounted) return;
        total.record(ms, bytes);
        _window.record(ms, bytes);
        if (bytes != null) _preview.value = bytes;
      },
      onError: (e) {
        total.recordError(e);
        _window.recordError(e);
      },
    );
    total.elapsedMs = clock.elapsedMilliseconds;
    // A newer run owns the capturing state.
    if (mounted && run == _captureRun) setState(() => _capturing = false);
    debugPrint('HMI_CAPTURE_TOTAL ${_sizeKey.split(' ').last} ${_fit.name} '
        'q$_quality target=${_fps}fps $total');
    return total;
  }

  void stopCapture() => setState(() {
        _capturing = false;
        _captureRun++;
      });

  Future<void> _report() async {
    DeviceSample sample;
    try {
      sample = await DeviceStats.sample();
    } on Object catch (e) {
      if (mounted) _statsText.value = 'Device stats unavailable: $e';
      return;
    }
    if (!mounted) return;
    final nowMs = _sampleClock.elapsedMilliseconds;
    final previous = _lastSample;
    String cpu = 'n/a';
    final cores = _deviceInfo?.cpuCores;
    if (previous?.processCpuMs != null &&
        sample.processCpuMs != null &&
        cores != null) {
      final usedMs = sample.processCpuMs! - previous!.processCpuMs!;
      final wallMs = nowMs - _lastSampleAtMs;
      if (wallMs > 0) {
        // Share of the whole CPU (all cores) used by this app.
        cpu = '${(usedMs * 100 / wallMs / cores).toStringAsFixed(0)}%';
      }
    }
    _lastSample = sample;
    _lastSampleAtMs = nowMs;

    String temp(double? c) => c == null ? 'n/a' : '${c.toStringAsFixed(1)}C';
    final load = 'app rss=${sample.rssMb}MB cpu=$cpu | '
        'thermal=${sample.thermal ?? 'n/a'}'
        '${sample.thermalHeadroom != null ? ' headroom=${sample.thermalHeadroom!.toStringAsFixed(2)}' : ''} '
        'battery=${temp(sample.batteryTempC)} cpu=${temp(sample.cpuTempC)} '
        'gpu=${temp(sample.gpuTempC)} | ram free=${sample.ramAvailableMb ?? '?'}MB';

    var capture = 'capture: stopped';
    if (_capturing) {
      _window.elapsedMs = _windowClock.elapsedMilliseconds;
      capture = 'capture ${_sizeKey.split(' ').last} ${_fit.name} q$_quality '
          'target=${_fps}fps: $_window';
      _window = CaptureStats();
      _windowClock.reset();
    }
    final route = _navigating ? 'navigating' : 'no route';
    _statsText.value = '$capture\n$load\n$route | ${_deviceInfo ?? ''}';
    if (_capturing || _navigating) {
      debugPrint('HMI_STATS $route | $capture | $load');
    }
  }

  void _onMapReady() {
    if (!_mapReady.isCompleted) _mapReady.complete();
    if (mounted) setState(() {});
  }

  @override
  Widget build(BuildContext context) {
    final ready = _mapReady.isCompleted && _controller != null;
    final small = Theme.of(context).textTheme.bodySmall;
    return Scaffold(
      appBar: AppBar(
        title: const Text('HMI capture'),
        leading: widget.onExit == null
            ? null
            : IconButton(
                icon: const Icon(Icons.arrow_back),
                onPressed: widget.onExit,
              ),
      ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Expanded(
            child: Stack(
              children: [
                NavigationView(
                  mapOptions: _options,
                  onMapCreated: (c) => _controller = c,
                  onMapRendered: _onMapReady,
                  onMapReady: _onMapReady,
                  onRouteBuilding: () => debugPrint('HMI_ROUTE building'),
                  onRouteBuilt: (_) => debugPrint('HMI_ROUTE built'),
                  onRouteProgressChange: (_) {
                    if (!_driving.isCompleted) {
                      debugPrint('HMI_ROUTE running');
                      _driving.complete();
                    }
                  },
                  onNavigationFinished: () {
                    if (mounted) setState(() => _navigating = false);
                  },
                  onRouteBuildFailed: (message) {
                    debugPrint('HMI_ROUTE failed: $message');
                    if (mounted) setState(() => _navigating = false);
                    ScaffoldMessenger.of(context).showSnackBar(
                        SnackBar(content: Text('Route failed: $message')));
                  },
                ),
                if (apiKey.isEmpty)
                  const Positioned(
                    left: 8,
                    right: 8,
                    top: 8,
                    child: Material(
                      color: Colors.amber,
                      child: Padding(
                        padding: EdgeInsets.all(8),
                        child: Text('No API key: run with '
                            '--dart-define=VIETMAP_API_KEY=<key>'),
                      ),
                    ),
                  ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 8),
            child: Wrap(
              spacing: 8,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                FilledButton.tonal(
                  onPressed: !ready
                      ? null
                      : _navigating
                          ? stopRoute
                          : startRoute,
                  child: Text(_navigating ? 'Stop route' : 'Start route'),
                ),
                ElevatedButton(
                  onPressed: !ready
                      ? null
                      : _capturing
                          ? stopCapture
                          : runCapture,
                  child: Text(_capturing ? 'Stop capture' : 'Start capture'),
                ),
                _dropdown<String>(
                    _sizeKey, _sizes.keys, (v) => v, (v) => _sizeKey = v),
                _dropdown<MapCaptureFit>(
                    _fit, MapCaptureFit.values, (v) => v.name, (v) => _fit = v),
                _dropdown<int>(_fps, const [5, 15, 20, 25, 30], (v) => '$v fps',
                    (v) => _fps = v),
                _dropdown<int>(_quality, const [50, 60, 70, 80, 90],
                    (v) => 'q$v', (v) => _quality = v),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 8),
            child: ValueListenableBuilder<String>(
              valueListenable: _statsText,
              builder: (_, text, __) => Text(text, style: small),
            ),
          ),
          Container(
            height: 150,
            color: Colors.black,
            alignment: Alignment.center,
            child: ValueListenableBuilder<Uint8List?>(
              valueListenable: _preview,
              builder: (_, frame, __) => frame == null
                  ? const Text('No frame yet',
                      style: TextStyle(color: Colors.white70))
                  : AspectRatio(
                      aspectRatio: _size.width / _size.height,
                      child: Image.memory(frame, gaplessPlayback: true),
                    ),
            ),
          ),
        ],
      ),
    );
  }

  /// A dropdown that is locked while capturing, so one series of captures
  /// keeps the same settings.
  Widget _dropdown<T>(T value, Iterable<T> values, String Function(T) label,
      void Function(T) select) {
    return DropdownButton<T>(
      value: value,
      isDense: true,
      items: [
        for (final v in values)
          DropdownMenuItem(value: v, child: Text(label(v))),
      ],
      onChanged: _capturing ? null : (v) => setState(() => select(v as T)),
    );
  }
}

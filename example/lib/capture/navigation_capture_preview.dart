import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

import 'map_capture_loop.dart';

/// Small live preview of what [MapNavigationViewController.captureMapView]
/// produces from the navigation map, as it would be mirrored on an external
/// display (HMI).
///
/// Capturing runs for as long as the widget is mounted: it starts in
/// [State.initState] and stops in [State.dispose], so the screen only has to
/// show the widget while navigating.
class NavigationCapturePreview extends StatefulWidget {
  const NavigationCapturePreview({
    super.key,
    required this.controller,
    this.width = 160,
  });

  final MapNavigationViewController controller;

  /// Width of the preview on screen; the height follows the capture size.
  final double width;

  /// Size of the captured image: a 7" 1024x600 HMI.
  static const captureSize = Size(1024, 600);

  /// Kept lower than the capture page default, since the phone is also
  /// navigating for real.
  static const fps = 15;

  @override
  State<NavigationCapturePreview> createState() =>
      _NavigationCapturePreviewState();
}

class _NavigationCapturePreviewState extends State<NavigationCapturePreview> {
  /// Latest frame, decoded at the preview's on-screen width.
  final _frame = ValueNotifier<ImageProvider?>(null);
  bool _active = true;

  /// Preview width in physical pixels: frames are decoded at this width
  /// instead of the full capture size.
  int? _decodeWidth;

  /// Last logged error code, so a lasting error is logged once, not per frame.
  String? _lastErrorCode;

  @override
  void initState() {
    super.initState();
    runCaptureLoop(
      controller: widget.controller,
      width: NavigationCapturePreview.captureSize.width.toInt(),
      height: NavigationCapturePreview.captureSize.height.toInt(),
      quality: 80,
      fit: MapCaptureFit.contain,
      fps: NavigationCapturePreview.fps,
      isActive: () => _active,
      onFrame: (_, bytes) {
        if (!_active || bytes == null) return;
        _lastErrorCode = null;
        _show(bytes);
      },
      // MAP_NOT_READY while the route is building, CAPTURE_BUSY: the next
      // capture tries again.
      onError: (e) {
        if (e.code == _lastErrorCode) return;
        _lastErrorCode = e.code;
        debugPrint('Capture preview: ${e.code} ${e.message}');
      },
    ).catchError((Object error) {
      // Not a PlatformException, e.g. MissingPluginException: the loop ended.
      debugPrint('Capture preview stopped: $error');
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _decodeWidth =
        (widget.width * MediaQuery.devicePixelRatioOf(context)).round();
  }

  /// Shows [bytes] and drops the previous frame from the image cache: every
  /// frame is a new image, so the cache would otherwise fill up while
  /// navigating.
  void _show(Uint8List bytes) {
    final previous = _frame.value;
    _frame.value =
        ResizeImage.resizeIfNeeded(_decodeWidth, null, MemoryImage(bytes));
    previous?.evict();
  }

  @override
  void dispose() {
    _active = false;
    _frame.value?.evict();
    _frame.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    const size = NavigationCapturePreview.captureSize;
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: Container(
        width: widget.width,
        height: widget.width * size.height / size.width,
        color: Colors.black,
        alignment: Alignment.center,
        child: ValueListenableBuilder<ImageProvider?>(
          valueListenable: _frame,
          builder: (_, frame, __) => frame == null
              ? const SizedBox.square(
                  dimension: 20,
                  child: CircularProgressIndicator(
                      strokeWidth: 2, color: Colors.white70),
                )
              : Image(image: frame, gaplessPlayback: true, fit: BoxFit.fill),
        ),
      ),
    );
  }
}

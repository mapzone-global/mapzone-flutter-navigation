import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

/// Buttons to note what is seen while driving — one tap each — so a place in the trip's
/// recording can be found again. Shown while navigating; also records how smoothly Flutter
/// draws and when the app leaves the screen.
class NavigationTracePanel extends StatefulWidget {
  const NavigationTracePanel({super.key});

  @override
  State<NavigationTracePanel> createState() => _NavigationTracePanelState();
}

class _NavigationTracePanelState extends State<NavigationTracePanel>
    with WidgetsBindingObserver {
  static const _labels = ['Giật', 'Đứng', 'Sai vị trí', 'Reroute chậm'];

  /// Two 60 Hz frames: the eye sees the hitch.
  static const _lateFrame = Duration(microseconds: 33400);

  Timer? _frameTimer;
  int _frames = 0;
  int _lateFrames = 0;
  Duration _longestFrame = Duration.zero;
  String? _marked;
  Timer? _markedTimer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    SchedulerBinding.instance.addTimingsCallback(_onTimings);
    _frameTimer =
        Timer.periodic(const Duration(seconds: 5), (_) => _logFrames());
  }

  @override
  void dispose() {
    _frameTimer?.cancel();
    _markedTimer?.cancel();
    SchedulerBinding.instance.removeTimingsCallback(_onTimings);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    NavigationTrace.log('lifecycle', {'state': state.name});
  }

  void _onTimings(List<FrameTiming> timings) {
    for (final timing in timings) {
      _frames++;
      if (timing.totalSpan > _lateFrame) _lateFrames++;
      if (timing.totalSpan > _longestFrame) _longestFrame = timing.totalSpan;
    }
  }

  void _logFrames() {
    NavigationTrace.log('flutterFrames', {
      'frames': _frames,
      'late': _lateFrames,
      'maxMs': _longestFrame.inMilliseconds,
    });
    _frames = 0;
    _lateFrames = 0;
    _longestFrame = Duration.zero;
  }

  Future<void> _mark(String label) async {
    final recorded = await NavigationTrace.mark(label);
    if (!mounted) return;
    HapticFeedback.mediumImpact();
    if (!recorded) {
      ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Chưa ghi log chuyến này')));
      return;
    }
    setState(() => _marked = label);
    _markedTimer?.cancel();
    _markedTimer = Timer(const Duration(seconds: 1), () {
      if (mounted) setState(() => _marked = null);
    });
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        for (final label in _labels)
          ActionChip(
            avatar: _marked == label ? const Icon(Icons.check, size: 18) : null,
            label: Text(label),
            onPressed: () => _mark(label),
          ),
      ],
    );
  }
}

/// Opens the system share sheet with the latest recordings.
Future<void> shareNavigationTraces(BuildContext context) async {
  const channel = MethodChannel('demo_plugin_example/share_trace');
  final files = await NavigationTrace.files();
  if (files.isNotEmpty) {
    await channel.invokeMethod<void>('share', files.take(5).toList());
  } else if (context.mounted) {
    ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Chưa có log chuyến đi nào')));
  }
}

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';

/// Demo of the navigation voice queue while navigating.
///
/// A real app forwards the alerts of `mapzone_nav_speed_alert` instead of the
/// bundled clip:
/// ```dart
/// alert.onVoice.listen((v) => controller.enqueueVoice(v.wav, priority: v.priority));
/// ```
class VoiceQueueDemo extends StatefulWidget {
  const VoiceQueueDemo({super.key, required this.controller});

  final MapNavigationViewController? controller;

  @override
  State<VoiceQueueDemo> createState() => _VoiceQueueDemoState();
}

class _VoiceQueueDemoState extends State<VoiceQueueDemo> {
  static const _sampleAlert = 'assets/voice/sample_alert.wav';
  double _speed = 1.0;

  Future<void> _playSampleAlert({required int priority}) async {
    final data = await rootBundle.load(_sampleAlert);
    final accepted = await widget.controller?.enqueueVoice(
          data.buffer.asUint8List(),
          priority: priority,
        ) ??
        false;
    if (!accepted && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Navigation view not ready')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            // Tap: normal alert (priority 1). Long press: speeding (priority 2, never dropped).
            GestureDetector(
              onLongPress: () => _playSampleAlert(priority: 2),
              child: TextButton.icon(
                onPressed: () => _playSampleAlert(priority: 1),
                icon: const Icon(Icons.campaign),
                label: const Text('Phát cảnh báo mẫu'),
              ),
            ),
            SizedBox(
              width: 180,
              child: Row(
                children: [
                  Text('${_speed.toStringAsFixed(1)}x'),
                  Expanded(
                    child: Slider(
                      value: _speed,
                      min: 0.5,
                      max: 2.0,
                      divisions: 6,
                      onChanged: (value) => setState(() => _speed = value),
                      onChangeEnd: (value) =>
                          widget.controller?.setVoiceSpeed(value),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

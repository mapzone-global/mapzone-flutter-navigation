import 'dart:io';

import 'package:flutter/services.dart';

/// Device configuration and live load readings, from the example app's own
/// native code (`DeviceStatsChannel` on Android, `AppDelegate` on iOS). Used
/// by the capture page to put capture numbers next to what the phone is.
///
/// Values the platform does not expose are `null`: iOS has no temperature
/// reading (only a thermal state), and Android may deny reading CPU/GPU
/// sensors.
class DeviceStats {
  static const _channel = MethodChannel('vietmap_example/device_stats');

  /// Fixed configuration: model, OS, CPU, GPU, RAM.
  static Future<DeviceInfo> info() async {
    final map = await _channel.invokeMapMethod<String, Object?>('info');
    return DeviceInfo(map ?? const {});
  }

  /// Current readings: thermal state, temperatures, free RAM, process CPU
  /// time.
  static Future<DeviceSample> sample() async {
    final map = await _channel.invokeMapMethod<String, Object?>('sample');
    return DeviceSample(map ?? const {}, ProcessInfo.currentRss);
  }
}

class DeviceInfo {
  DeviceInfo(this._map);

  final Map<String, Object?> _map;

  String? get model => _map['model'] as String?;
  String? get os => _map['os'] as String?;
  String? get cpu => _map['cpu'] as String?;
  int? get cpuCores => (_map['cpuCores'] as num?)?.toInt();
  double? get cpuMaxGHz => (_map['cpuMaxGHz'] as num?)?.toDouble();
  String? get gpu => _map['gpu'] as String?;
  int? get ramTotalMb => (_map['ramTotalMb'] as num?)?.toInt();

  @override
  String toString() => '$model | $os | CPU $cpu ${cpuCores ?? '?'} cores'
      '${cpuMaxGHz != null ? ' ${cpuMaxGHz!.toStringAsFixed(2)}GHz' : ''}'
      ' | GPU ${gpu ?? 'n/a'} | RAM ${ramTotalMb ?? '?'}MB';
}

class DeviceSample {
  DeviceSample(this._map, this.rssBytes);

  final Map<String, Object?> _map;

  /// Resident memory of this app process.
  final int rssBytes;

  /// Android: none/light/moderate/severe/critical/emergency/shutdown.
  /// iOS: nominal/fair/serious/critical.
  String? get thermal => _map['thermal'] as String?;

  /// Android 11+: how close the device is to severe throttling (1.0 = severe).
  double? get thermalHeadroom => (_map['thermalHeadroom'] as num?)?.toDouble();
  double? get batteryTempC => (_map['batteryTempC'] as num?)?.toDouble();
  double? get cpuTempC => (_map['cpuTempC'] as num?)?.toDouble();
  double? get gpuTempC => (_map['gpuTempC'] as num?)?.toDouble();
  int? get ramAvailableMb => (_map['ramAvailableMb'] as num?)?.toInt();

  /// CPU time used by this process since it started, all threads.
  int? get processCpuMs => (_map['processCpuMs'] as num?)?.toInt();

  int get rssMb => rssBytes ~/ (1024 * 1024);
}

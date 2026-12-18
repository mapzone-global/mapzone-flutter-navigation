import UIKit
import Flutter
import Metal
import os

@main
@objc class AppDelegate: FlutterAppDelegate {
  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    GeneratedPluginRegistrant.register(with: self)
    if let registrar = registrar(forPlugin: "DeviceStats") {
      DeviceStats.register(messenger: registrar.messenger())
    }
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }
}

/// Device configuration and live load readings for the HMI capture page of
/// the example app. Not part of the plugin. iOS exposes no temperature, only a
/// thermal state.
enum DeviceStats {
  static func register(messenger: FlutterBinaryMessenger) {
    let channel = FlutterMethodChannel(name: "vietmap_example/device_stats", binaryMessenger: messenger)
    channel.setMethodCallHandler { call, result in
      switch call.method {
      case "info": result(info())
      case "sample": result(sample())
      default: result(FlutterMethodNotImplemented)
      }
    }
  }

  private static func info() -> [String: Any?] {
    var system = utsname()
    uname(&system)
    let machine = withUnsafeBytes(of: system.machine) { bytes in
      String(decoding: bytes.prefix(while: { $0 != 0 }), as: UTF8.self)
    }
    let device = UIDevice.current
    return [
      "model": "\(device.model) \(machine)",
      "os": "\(device.systemName) \(device.systemVersion)",
      // The chip name is only exposed through the GPU name (e.g. "Apple A13 GPU").
      "cpu": machine,
      "cpuCores": ProcessInfo.processInfo.activeProcessorCount,
      "cpuMaxGHz": nil,
      "gpu": MTLCreateSystemDefaultDevice()?.name,
      "ramTotalMb": Int(ProcessInfo.processInfo.physicalMemory / 1_048_576),
    ]
  }

  private static func sample() -> [String: Any?] {
    var usage = rusage()
    getrusage(RUSAGE_SELF, &usage)
    let cpuMs = (Int(usage.ru_utime.tv_sec) + Int(usage.ru_stime.tv_sec)) * 1000
      + (Int(usage.ru_utime.tv_usec) + Int(usage.ru_stime.tv_usec)) / 1000
    return [
      "thermal": thermalName(ProcessInfo.processInfo.thermalState),
      "thermalHeadroom": nil,
      "batteryTempC": nil,
      "cpuTempC": nil,
      "gpuTempC": nil,
      // Memory this app can still allocate before the system terminates it.
      "ramAvailableMb": Int(os_proc_available_memory() / 1_048_576),
      "processCpuMs": cpuMs,
    ]
  }

  private static func thermalName(_ state: ProcessInfo.ThermalState) -> String {
    switch state {
    case .nominal: return "nominal"
    case .fair: return "fair"
    case .serious: return "serious"
    case .critical: return "critical"
    @unknown default: return "unknown"
    }
  }
}

import 'package:flutter_test/flutter_test.dart';
// import 'package:mapzone_flutter_navigation/navigation_plugin.dart';
import 'package:mapzone_flutter_navigation/navigation_plugin_platform_interface.dart';
import 'package:mapzone_flutter_navigation/navigation_plugin_method_channel.dart';

void main() {
  final VietmapNavigationPluginPlatform initialPlatform =
      VietmapNavigationPluginPlatform.instance;

  test('$MethodChannelVietmapNavigationPlugin is the default instance', () {
    expect(
        initialPlatform, isInstanceOf<MethodChannelVietmapNavigationPlugin>());
  });

  // test('getPlatformVersion', () async {
  //   MapZoneNavigationPlugin demoPlugin = MapZoneNavigationPlugin();

  //   expect(await demoPlugin.getPlatformVersion(), '42');
  // });
}

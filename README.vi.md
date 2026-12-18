# MapZone Flutter Navigation

[<img src="https://bizweb.dktcdn.net/100/415/690/themes/804206/assets/logo.png?1689561872933" height="40"/> </p>](https://vietmap.vn/maps-api)

Liên hệ [vietmap.vn](https://bit.ly/vietmap-api) để đăng kí key hợp lệ.

[English document](./README.md)

## Getting started

Thêm thư viện vào file pubspec.yaml
```yaml
  mapzone_flutter_navigation: latest_version
```

Kiểm tra phiên bản của thư viện tại [https://pub.dev/packages/mapzone_flutter_navigation](https://pub.dev/packages/mapzone_flutter_navigation)
 
hoặc chạy lệnh sau để thêm thư viện vào project:
```bash
  flutter pub add mapzone_flutter_navigation
```
## Cấu hình cho Android


Thêm đoạn code sau vào build.gradle (project) tại đường dẫn **android/build.gradle**

```gradle
  maven { url "https://jitpack.io" }
```


như sau


```gradle

  allprojects {
      repositories {
          google()
          mavenCentral()
          maven { url "https://jitpack.io" }
      }
  }
```


## Cấu hình cho iOS
Thêm đoạn code sau vào file Info.plist. **Không** thêm khoá `VietMapAPIBaseURL`: khi không có khoá này, request tuyến đi qua gateway MapZone như Android. App đang có khoá này (bản hướng dẫn cũ có thêm) sẽ gửi request tuyến tới URL đó, nên hãy xoá đi. Muốn dùng server dẫn đường riêng thì đặt `MapOptions.baseUrl`.
```ruby
  <key>VietMapURL</key>
  <string>https://maps.vietmap.vn/api/maps/light/styles.json?apikey=YOUR_API_KEY_HERE</string>
  <key>VietMapAccessToken</key>
  <string>YOUR_API_KEY_HERE</string>
  <key>NSLocationAlwaysAndWhenInUseUsageDescription</key>
  <string>This app requires location permission to working normally</string>
  <key>NSLocationAlwaysUsageDescription</key>
  <string>This app requires location permission to working normally</string>
  <key>NSLocationWhenInUseUsageDescription</key>
  <string>This app requires location permission to working normally</string>
```


Nâng min ios version lên 12.0 tại file `Podfile` (iOS), đường dẫn **ios/Podfile** (Bỏ comment dòng bên dưới)

```ruby
  platform :ios, '12.0' 
```

Tại terminal, cd vào thư mục ios và chạy lệnh sau để cài đặt pod file `(bỏ qua bước này nếu chỉ build cho Android hoặc chạy app trên Windows/Linux PC)`
```bash
  cd ios && pod install
```

- Nếu project hiển thị lỗi khi nâng version mới khi chạy lệnh `pod install`, vui lòng xóa các thư mục `ios/.symlinks`, `ios/Pods` và file `Podfile.lock`, sau đó chạy lệnh `pod install --repo-update` để cập nhật lại pod file.

## Các tính năng chính


### Import thư viện
```dart
  import 'package:mapzone_flutter_navigation/mapzone_flutter_navigation.dart';
```
### Khai báo các biến cần thiết và hàm cấu hình khởi tạo
```dart
  late MapOptions _navigationOption;
  final _mapZoneNavigationPlugin = MapZoneNavigationPlugin();


  List<LatLng> waypoints = const [
    LatLng(10.759091, 106.675817),
    LatLng(10.762528, 106.653099)
  ];

  /// Hiển thị hình ảnh dẫn đường vào ngã rẽ tiếp theo
  Widget instructionImage = const SizedBox.shrink();

  Widget recenterButton = const SizedBox.shrink();
  RouteProgressEvent? routeProgressEvent;
 /// The controller to control the navigation, such as start, stop, recenter, overview,... 
  MapNavigationViewController? _navigationController;
```
Thêm hàm `initialize` vào `initState` để khởi tạo các tùy chọn cho bản đồ
```dart
  @override
  void initState() {
    super.initState();
    initialize();
  }

  Future<void> initialize() {
    if (!mounted) return;
    _navigationOption = _mapZoneNavigationPlugin.getDefaultOptions();
    _navigationOption.simulateRoute = false;

    _navigationOption.apiKey =
        'YOUR_API_KEY_HERE';
    _navigationOption.mapStyle =
        "https://maps.vietmap.vn/api/maps/light/styles.json?apikey=YOUR_API_KEY_HERE";

    _mapZoneNavigationPlugin.setDefaultOptions(_navigationOption);
  }
``` 
- Thay `YOUR_API_KEY_HERE` bằng apikey được cung cấp bởi VietMap 

### Hiển thị Navigation view, bao gồm bản đồ và đường đi, điều hướng dẫn đường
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
      _setInstructionImage(routeProgressEvent.currentModifier,
          routeProgressEvent.currentModifierType);
    },
  ),
```

### Hàm hiển thị hình ảnh dẫn đường
```dart
  _setInstructionImage(String? modifier, String? type) {
    if (modifier != null && type != null) {
      List<String> data = [
        type.replaceAll(' ', '_'),
        modifier.replaceAll(' ', '_')
      ];
      String path = 'assets/navigation_symbol/${data.join('_')}.svg';
      setState(() {
        instructionImage = SvgPicture.asset(path, color: Colors.white);
      });
    }
  }
``` 
Chúng tôi sử dụng [flutter_svg](https://pub.dev/packages/flutter_svg) để hiển thị hình ảnh SVG.

Icon điều hướng dẫn đường được lưu trong thư mục [này](https://vietmapcorp-my.sharepoint.com/:u:/g/personal/thanhdt_vietmap_vn/EU0Heb0gMh1KtgCaoy5oih8BrOL6YKPWJUO-vXeGBp99hA?e=woyAvH), tải về, giải nén và thêm vào thư mục assets.

File thiết kế figma có thể tham khảo [tại đây](https://www.figma.com/file/rWyQ5TNtt6E5l8tPEE9Tkl/VietMap-navigation-symbol?type=design&node-id=1%3A457&mode=design&t=yszRZCTouxAdYXXJ-1)
 

### Thêm banner widget chỉ dẫn điều hướng 
```dart
  BannerInstructionView(
    routeProgressEvent: routeProgressEvent,
    instructionIcon: instructionImage,
  )
```
![Banner instruction view](https://github.com/vietmap-company/vietmap-flutter-navigation/raw/main/images/banner_instruction.png)

### Thêm các nút như xem tổng quan đường đi, về giữa để điều hướng dẫn đường
```dart
  BottomActionView(
    recenterButton: recenterButton,
    controller: _navigationController,
    routeProgressEvent: routeProgressEvent
  )
```

![Bottom action](https://github.com/vietmap-company/vietmap-flutter-navigation/raw/main/images/bottom_action.png)
Bạn có thể tuỳ chỉnh các widget này theo ý muốn.
Toàn bộ data sử dụng để hiển thị 2 widget này được lưu trong biến `routeProgressEvent`.
### Thêm hàm dispose cho controller
```dart
  @override
  void dispose() {
    _navigationController?.dispose();
    super.dispose();
  }
```
Các hàm thường sử dụng
```dart
  /// Tìm đường mới từ 2 điểm, waypoint1 là điểm bắt đầu, 
  /// waypoint2 là điểm kết thúc.
  _navigationController?.buildRoute(waypoints: <LatLng>[currentLocation, destinationLocation]);

  /// profile: drivingTraffic (mặc định), cycling, walking, motorcycle, truck, container.
  /// truck / container nhận tham số xe qua `vehicle` (cùng tên, đơn vị với Route v4):
  /// capacity = tổng trọng lượng xe (kg, bắt buộc với truck),
  /// containerFeet = chiều dài container (feet, dùng với container).
  /// Tham số xe chỉ thuộc tuyến này: reroute giữ nguyên, lần buildRoute sau thay thế.
  _navigationController?.buildRoute(
      waypoints: <LatLng>[currentLocation, destinationLocation],
      profile: DrivingProfile.truck,
      vehicle: const VehicleOptions(capacity: 2000));

  /// Bắt đầu dẫn đường, gọi sau khi đã gọi hàm buildRoute phía trên
  _navigationController?.startNavigation();

  /// Hàm tìm đường và bắt đầu dẫn đường khi tìm được đường đi
  _navigationController?.buildAndStartNavigation(
      waypoints: <LatLng>[currentLocation, destinationLocation],
      profile: DrivingProfile.drivingTraffic);
  
  /// Hàm về giữa sau khi nhấn xem tổng quan đường đi
  /// hoặc người dùng di chuyển bản đồ tới vị trí khác. Đang dẫn đường thì
  /// trở về camera dẫn đường; chưa có tuyến thì bám theo GPS, hướng bắc lên
  /// trên, tới khi người dùng kéo bản đồ (gọi lại recenter() để bám tiếp).
  _navigationController?.recenter();

  /// Hàm xem tổng quát đường đi
  _navigationController?.overview();

  /// Hàm tắt (true) / bật (false) tiếng khi dẫn đường
  _navigationController?.mute(true);

  /// Hàm kết thúc dẫn đường
  _navigationController?.finishNavigation();
```

### API dẫn đường (directions v6, gateway MapZone)
Mặc định mọi request tuyến (dựng tuyến, tìm lại tuyến) đi qua gateway MapZone: `POST https://driving.map.zone/routing/api/navigations` với `{"mapbox_subpath": "directions/v6/mapbox/<profile>/<toạ độ>", "parameters": {...}}`; `headers`, `queryParams` vẫn áp dụng. Đặt `MapOptions.baseUrl` thì request là `GET {baseUrl}directions/v6/...` tới server đó (server phải phục vụ `/directions/v6/`); `baseUrl` luôn thắng gateway (và trên iOS thắng cả khoá Info.plist `VietMapAPIBaseURL`).

Mọi request tuyến luôn có `annotations=congestion,congestion_distance,toll` và tham số query `mode=complex_turn` (không liên quan `MapOptions.mode`) (tham số query, hoặc các mục trong `parameters` khi qua gateway); SDK chỉ đọc trạm thu phí của từng tuyến (`routes[].tolls`, xem `TrafficOptions.tolls` bên dưới); kẹt xe lấy từ API traffic bên dưới. Đặt `annotations` hoặc `mode` trong `queryParams` thì SDK gửi giá trị đó thay thế.

Khi API trả HTTP 200 kèm `code` lỗi (`NoRoute`, `ZERO_RESULTS`…), `NavigationView.onRouteBuildFailed` nhận đúng `message` của server.

### Kẹt xe, sự cố trên tuyến và trạm thu phí (`MapOptions.traffic`)
API navigation không trả kẹt xe. Khi đặt `traffic: TrafficOptions()`, SDK gọi API traffic `https://driving.map.zone/api/traffic/route` (proxy MapZone) **trong lúc dẫn đường và ở màn xem trước tuyến** và, với `congestion` (mặc định bật):

- tô màu tuyến theo mức kẹt (vừa / nặng / rất nặng);
- vẽ các đoạn đường cấm trên tuyến bằng nét đứt đỏ-trắng, kèm icon cấm ở giữa đoạn;
- vẽ các sự cố khác trên tuyến, mỗi sự cố một icon: công trường (thoi cam), tai nạn (tròn đỏ, hình ô tô), loại khác (tam giác vàng). Icon trùng chỗ thì chỉ hiện icon quan trọng nhất: đường cấm, tai nạn, công trường, rồi các loại khác.

Đặt thêm `incidentAlertDistance` (mét, đo dọc tuyến; null, 0 hoặc âm: không cảnh báo) thì SDK gọi `NavigationView.onRouteIncidentsAhead(List<RouteIncident>)` khi người dùng còn cách sự cố không quá khoảng đó:

- mỗi sự cố chỉ được cảnh báo một lần trong chuyến, dù lần gọi API sau vẫn trả lại nó;
- các sự cố gần nhau (cách nhau không quá 100 m dọc tuyến, hoặc nằm trong cùng một đoạn cấm) được gửi trong **một** lần gọi, sự cố quan trọng nhất đứng đầu (cùng thứ tự với icon); hai nhóm như vậy cùng tới gần thì được gửi ở hai lần cập nhật tiến độ liên tiếp, không dồn một lúc; sự cố mới xuất hiện sau ở chỗ đã cảnh báo thì được gửi riêng;
- `RouteIncident.type` giữ nguyên loại API trả (`road_closed`, `construction`, …); hiển thị gì cho từng loại là việc của app. Đoạn cấm API trả mà không kèm sự cố nào được báo là một sự cố `road_closed` không có tiêu đề.

Khi bật `tolls: true` (không cần `congestion`), trạm thu phí của tuyến được vẽ lên tuyến và báo qua `NavigationView.onCurrentRouteTollsChanged`. Trạm đi kèm chính tuyến (`routes[].tolls` trong response tuyến, nhờ `annotations=...toll`), không lấy từ API traffic: có ngay khi có tuyến (ở màn xem tuyến: khi dựng tuyến xong và mỗi lần chọn tuyến khác; khi bắt đầu dẫn đường; sau khi tìm lại tuyến), gồm cả tuyến và không làm mới theo chu kỳ. `tollCost` là tổng `price` của các trạm; trạm đã đi qua vẫn nằm trong danh sách (giữ các trạm có `distanceFromStart` lớn hơn `RouteProgressEvent.distanceTraveled`). Tuyến không có trạm nào được báo với danh sách rỗng. Response tuyến không có trường `tolls` (server `baseUrl` không trả, hoặc `annotations` trong `queryParams` không có `toll`) thì SDK không vẽ và không gọi callback.

```dart
  _navigationOption = MapOptions(
    apiKey: 'YOUR_API_KEY_HERE',
    mapStyle: '...',
    // Để traffic null là tắt hết: SDK không gọi API traffic.
    traffic: const TrafficOptions(
      tolls: true,
      incidentAlertDistance: 1000,
      refreshInterval: Duration(minutes: 5), // mặc định
    ),
  );

  NavigationView(
    mapOptions: _navigationOption,
    // Các sự cố ở cùng một chỗ, quan trọng nhất đứng đầu.
    onRouteIncidentsAhead: (List<RouteIncident> incidents) {
      final next = incidents.first;
      print('${next.type} sau ${next.distanceAhead} m: ${next.text ?? next.title ?? ''}');
    },
    // null = chưa biết trạm (xoá tuyến, dừng dẫn đường, tuyến mới không có trạm).
    onCurrentRouteTollsChanged: (RouteTolls? route) {
      if (route != null) print('Phí: ${route.tollCost} đ, ${route.tolls.length} trạm');
    },
  ),
```

- SDK gọi API khi bắt đầu dẫn đường, khi tuyến đổi (tìm lại tuyến, chọn tuyến khác, tuyến nhanh hơn), rồi cứ mỗi `refreshInterval` (mặc định 5 phút — đúng chu kỳ cập nhật dữ liệu kẹt xe; tối thiểu 60 giây). Mỗi chu kỳ một lần gọi.
- Ở màn xem trước tuyến (đã có tuyến, chưa dẫn đường), SDK gọi API một lần cho tuyến đang chọn, tính từ đầu tuyến: khi dựng tuyến xong và mỗi lần user chọn tuyến khác. Lần gọi được gửi 400 ms sau lần chọn cuối, lần gọi của tuyến trước còn đang chạy thì bị huỷ, nên chọn nhanh liên tục chỉ gửi tuyến cuối. Màn xem tuyến không gọi lại theo chu kỳ, không lấy dữ liệu cho các tuyến còn lại và không cảnh báo sự cố trước khi dẫn đường. Khi bắt đầu dẫn đường SDK gọi API lại cho chuyến đi, giữ màu và sự cố của màn xem tuyến tới khi API trả về (sự cố đã nằm trong `incidentAlertDistance` có thể được cảnh báo từ dữ liệu này).
- Mỗi lần gửi `POST {"polyline6": ...}` gồm phần tuyến từ vị trí hiện tại tới tối đa 290 km phía trước (API nhận tối đa 300 km). Tuyến dài hơn được lấy dần theo quãng đường đi; phần ngoài cửa sổ giữ màu cũ.
- Ở bản debug, SDK in một dòng ngay trước mỗi request tuyến của `NavigationView` (dựng tuyến, tìm lại tuyến) và mỗi lần gọi API traffic, có số thứ tự và tổng tới lúc đó, ví dụ `traffic #12 preview vertices 0..523/523 | total route=3 traffic=12`; lần gọi traffic lỗi cũng được in. Lọc theo tag `MapZoneRequest` (Logcat) hoặc `[MapZoneRequest]` (Xcode console). Bản release không in các dòng này. `MapZoneNavigationPlugin.startNavigation` (màn hình riêng, iOS) không được đếm.
- Không gọi với tuyến `walking`, `cycling`; khi đang lệch tuyến / đang tìm lại tuyến (thử lại sau vài giây); và khi còn dưới 300 m. Đang dẫn đường mà gọi lỗi thì giữ màu và sự cố cũ.
- Khi tuyến đổi, chọn tuyến khác, xoá tuyến hoặc dừng dẫn đường, sự cố được xoá khỏi bản đồ. Trạm thu phí của tuyến mới thay trạm cũ; khi xoá tuyến, dừng dẫn đường hoặc tuyến mới không có trạm thì trạm được xoá, và nếu đã báo trạm thu phí thì `onCurrentRouteTollsChanged` nhận `null`. Sự cố đã đi qua tự mất khỏi bản đồ.
- `RouteIncident.distanceAhead` tính tại lúc cảnh báo; muốn khoảng cách theo thời gian thực thì dùng `distanceFromStart - RouteProgressEvent.distanceTraveled` (cùng đơn vị). Với đường cấm, `distanceFromStart` là đầu đoạn cấm và `length` là chiều dài đoạn; sự cố khác là một điểm (`length` bằng 0). `title` / `text` / `until` lấy từ API (hiện bằng tiếng Anh). `TollStation.distanceFromStart` dùng tương tự. Khoảng cách đo trên đường tuyến nên chỉ gần đúng.
- SDK chỉ báo trạm của tuyến đang chọn; muốn so phí các tuyến ở màn xem tuyến thì chọn lần lượt từng tuyến (trạm được báo ngay, không gửi request nào). SDK không gọi Route v4 nữa.

### Hàng đợi giọng nói (dùng chung loa với `mapzone_nav_speed_alert`)
Câu chỉ đường phát qua một hàng đợi native, lần lượt từng câu. Giọng của SDK khác có thể vào cùng hàng đợi để hai bên không đọc đè nhau — ví dụ cảnh báo của `mapzone_nav_speed_alert`:
```dart
  // Khi stream này có listener, SDK cảnh báo tự ngừng phát.
  alert.onVoice.listen((v) => _navigationController?.enqueueVoice(v.wav, priority: v.priority));

  /// Bỏ các đoạn chưa phát, ví dụ khi kết thúc chuyến
  _navigationController?.clearExternalVoices();

  /// Tốc độ đọc cho cả câu chỉ đường lẫn đoạn WAV (0.5 - 2.0, 1.0 = tự nhiên)
  _navigationController?.setVoiceSpeed(1.2);
```
Luật:
- Đoạn WAV phát trước câu chỉ đường đang chờ; không cắt ngang thứ đang phát.
- Câu chỉ đường mới thay câu chỉ đường đang chờ (số mét của câu cũ đã sai).
- WAV dồn quá ~6 giây thì bỏ priority `0` trước, rồi `1`. Priority `2` và câu chỉ đường không bao giờ bị bỏ.
- `mute()` chỉ tắt câu chỉ đường; đoạn WAV do SDK tạo ra nó tự tắt.
- `enqueueVoice` trả `false` khi view dẫn đường chưa sẵn sàng — lúc đó app tự phát.

Không gọi `enqueueVoice` thì hàng đợi chỉ có câu chỉ đường; các câu này nay cũng đọc lần lượt, không còn cắt ngang nhau.

### Chụp ảnh bản đồ đang hiển thị (mirror lên màn hình ngoài)
`captureMapView` trả về ảnh JPEG của những gì bản đồ dẫn đường đang hiển thị, đúng kích thước màn hình ngoài (ví dụ HMI 800x480 hoặc 1024x600). Ảnh gồm mọi thứ bản đồ native vẽ: style, đường đi, marker native và icon vị trí. Các widget Flutter đè lên bản đồ (banner, thanh nút phía dưới, `MarkerWidget`) không có trong ảnh.
```dart
  final Uint8List? jpeg = await _navigationController?.captureMapView(
    width: 1024,
    height: 600,
    quality: 80,                 // chất lượng JPEG, 1 - 100
    fit: MapCaptureFit.contain,  // contain (viền đen) | cover (cắt giữa) | fill (kéo giãn)
  );
  if (jpeg != null) sendToDisplay(jpeg); // null: bản đồ chưa thay đổi kể từ lần chụp trước
```
- SDK không tự chụp: app quyết định chụp khi nào và bao nhiêu lần mỗi giây. Đợi lần gọi trước xong rồi mới gọi tiếp; gọi chồng sẽ trả `PlatformException` mã `CAPTURE_BUSY`. Các mã khác: `MAP_NOT_READY`, `INVALID_ARGUMENT`, `CAPTURE_ERROR`.
- Vòng lặp khuyến nghị: chụp, gửi, chờ màn hình nhận xong rồi chụp tiếp, có giới hạn tốc độ (ví dụ 25-30 fps). Tốc độ khi đó tự theo mắt xích chậm nhất thay vì dồn hàng đợi ảnh.
- Truyền `skipIfUnchanged: false` để luôn nhận ảnh.
- Trên iOS ảnh có cả các view UIKit của bản đồ (logo, attribution, la bàn nếu đang hiện); trên Android chỉ có bề mặt bản đồ.
- Android 7.0 trở lên (bề mặt bản đồ được sao chép bằng `PixelCopy`). App ví dụ có màn "HMI capture" hiển thị thời gian chụp cùng CPU, bộ nhớ và trạng thái nhiệt của máy.

### Ghi chú về thông số dẫn đường
- Android nhận lệch tuyến bằng hướng xe so với hướng tuyến và khoảng lệch ngang, ngưỡng đo trên đường thật cho ô tô/xe máy. Dưới ~14 km/h tín hiệu hướng bị bỏ qua, nên đi bộ/xe đạp chỉ còn ngưỡng lệch ngang dự phòng (35 m).
- `distanceToOffRoute`: trên Android là quãng phải đi sau khi rời tuyến mới tìm tuyến mới (mặc định 25 m); trên iOS là khoảng lệch tối đa khỏi tuyến trước khi tìm tuyến mới (mặc định 50 m).
- Camera dẫn đường: khi dẫn đường camera bám theo xe ở zoom 17 / tilt 45, vào gần ngã rẽ thì chuyển một lần sang góc nhìn phẳng rồi trở lại sau khi qua. `MapOptions.zoom` / `tilt` chỉ là camera lúc mở bản đồ.
- `onRouteBuilt` được gọi cả sau mỗi lần tìm tuyến mới khi đang dẫn đường, nên đừng xoá marker/đặt lại giao diện trong đó vô điều kiện.
- `DirectionRoute.geometry` (và `legs[].steps[].geometry`) là hình học tuyến mã hoá polyline6 trên cả Android và iOS. Giải mã để lấy toạ độ:
```dart
  final points = MapZonePolylineDecoder.decodePolyline(route.geometry!, true);
```
- `RouteProgressEvent.durationRemaining` ước lượng theo tốc độ thực ~500 m gần nhất, không nhỏ hơn dự tính của tuyến.
- `RouteProgressEvent.upcomingBannerText` / `upcomingManeuverType` / `upcomingManeuverModifier` mô tả ngã rẽ sau ngã rẽ kế tiếp (biển "Sau đó").

## Thêm marker lên bản đồ
Chúng tôi cung cấp hàm `addImageMarkers` để thêm marker từ hình ảnh từ thư mục asset lên bản đồ.

### Marker
```dart
  /// Add a marker to the map
  List<NavigationMarker>? markers = await _navigationController?.addImageMarkers([
    NavigationMarker(
        imagePath: 'assets/50.png',
      latLng: const LatLng(10.762528, 106.653099)),
    NavigationMarker(
        imagePath: 'assets/40.png',
        latLng: const LatLng(10.762528, 106.753099)),
  ]);
``` 
## Lưu ý khi sử dụng
- Hàm **_navigationController?.buildAndStartNavigation()** không nên để trong initState mà nên để trong hàm onPressed của button hoặc hàm onMapRendered của NavigationView để tránh crash app khi bản đồ chưa được khởi tạo hoàn toàn.
```dart
  onMapRendered: () {
    _navigationController?.buildAndStartNavigation(
    waypoints: <LatLng>[origin, destination],
    profile: DrivingProfile.drivingTraffic);  
  }
``` 

- Hãy chắc chắn rằng quyền truy cập vị trí đã được cấp trước khi điều hướng. Chúng tôi khuyến khích bạn sử dụng thư viện [geolocator](https://pub.dev/packages/geolocator) để xử lý quyền truy cập vị trí và lấy vị trí hiện tại của thiết bị.

Code mẫu màn hình dẫn đường [tại đây](./example/lib/main.dart)

Chúng tôi có một ứng dụng demo với [flutter_bloc](https://pub.dev/packages/flutter_bloc) và clean architecture pattern [tại đây](https://github.com/vietmap-company/flutter-navigation-example).
Vui lòng clone và chạy app để xem cách nó hoạt động. 

Bạn cũng có thể [tải ứng dụng demo](https://vmnavigation.page.link/navigation_demo) để xem cách nó hoạt động. 

## Lưu ý: Thay apikey được VietMap cung cấp vào toàn bộ tag _YOUR_API_KEY_HERE_ để ứng dụng hoạt động bình thường

Nếu có bất kỳ thắc mắc và hỗ trợ, vui lòng liên hệ:

[<img src="https://bizweb.dktcdn.net/100/415/690/themes/804206/assets/logo.png?1689561872933" height="40"/> </p>](https://vietmap.vn/maps-api)
Gửi email: [maps-api.support@vietmap.vn](mailto:maps-api.support@vietmap.vn)


Liên hệ [hỗ trợ](https://vietmap.vn/lien-he)

Tài liệu api [tại đây](https://maps.vietmap.vn/docs/map-api/overview/)


Có bug xảy ra? [Open an issue](https://github.com/vietmap-company/flutter-map-sdk/issues). Nếu có thể hãy đính kèm cả log lỗi.


Yêu cầu tính năng mới [Open an issue](https://github.com/vietmap-company/flutter-map-sdk/issues). Cho chúng tôi biết bạn muốn chúng tôi cải thiện điều gì.
 
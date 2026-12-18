import Flutter
import UIKit
import VietMap

/// Captures what the map view currently shows as a JPEG of a requested size.
///
/// The view hierarchy (Metal map surface plus UIKit annotation views such as
/// the user location indicator) is drawn straight into a renderer of the
/// target size with scale 1, so only target-size pixels are produced. JPEG
/// encoding runs on a background queue.
///
/// All methods must be called on the main thread. Only one capture runs at a
/// time.
final class MapViewCapturer {
    static let maxSize = 4096
    /// The frame callback fires when rendering ends, before the frame is on
    /// screen. A frame rendered less than this long before a capture may not
    /// be in that capture yet.
    private static let settleTime: CFTimeInterval = 0.1

    private weak var mapView: MLNMapView?
    private let encodeQueue = DispatchQueue(label: "vn.vietmap.vietmapgl.capture", qos: .userInitiated)
    /// When the map last finished rendering a frame.
    private var lastFrameAt = CACurrentMediaTime()
    /// When the last successful capture read the view.
    private var lastCaptureAt: CFTimeInterval = 0
    private var busy = false
    /// Arguments of the last successful capture, to detect an unchanged request.
    private var lastArgs: String?
    /// Reused while the requested size stays the same.
    private var renderer: UIGraphicsImageRenderer?
    private var rendererSize = CGSize.zero

    init(mapView: MLNMapView) {
        self.mapView = mapView
    }

    func markFrameRendered() {
        lastFrameAt = CACurrentMediaTime()
    }

    func capture(
        width: Int,
        height: Int,
        quality: Int,
        fit: String,
        skipIfUnchanged: Bool,
        result: @escaping FlutterResult
    ) {
        guard let mapView = mapView else {
            result(FlutterError(code: "MAP_NOT_READY", message: "Map view is disposed", details: nil))
            return
        }
        if busy {
            result(FlutterError(code: "CAPTURE_BUSY", message: "A capture is already running", details: nil))
            return
        }
        guard (1 ... Self.maxSize).contains(width), (1 ... Self.maxSize).contains(height),
              (1 ... 100).contains(quality)
        else {
            result(FlutterError(
                code: "INVALID_ARGUMENT",
                message: "Invalid capture arguments \(width)x\(height) quality \(quality)",
                details: nil
            ))
            return
        }

        let args = "\(width)x\(height):\(quality):\(fit)"
        // Unchanged only if no frame was rendered since the previous capture,
        // and that capture was taken late enough to contain the last frame.
        if skipIfUnchanged, args == lastArgs, lastFrameAt + Self.settleTime <= lastCaptureAt {
            result(nil)
            return
        }

        let source = mapView.bounds.size
        guard source.width > 0, source.height > 0 else {
            result(FlutterError(code: "CAPTURE_ERROR", message: "Map view is not laid out yet", details: nil))
            return
        }

        // Size of the map content inside the output image, and where it goes.
        let target = CGSize(width: width, height: height)
        var content = target
        if fit != "fill" {
            let scaleX = target.width / source.width
            let scaleY = target.height / source.height
            let scale = fit == "cover" ? max(scaleX, scaleY) : min(scaleX, scaleY)
            content = CGSize(width: source.width * scale, height: source.height * scale)
        }
        let contentRect = CGRect(
            x: (target.width - content.width) / 2,
            y: (target.height - content.height) / 2,
            width: content.width,
            height: content.height
        )

        if renderer == nil || rendererSize != target {
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            format.opaque = true
            renderer = UIGraphicsImageRenderer(size: target, format: format)
            rendererSize = target
        }

        let captureAt = CACurrentMediaTime()
        var drawn = false
        let image = renderer!.image { context in
            UIColor.black.setFill()
            context.fill(CGRect(origin: .zero, size: target))
            drawn = mapView.drawHierarchy(in: contentRect, afterScreenUpdates: false)
        }
        guard drawn else {
            result(FlutterError(code: "CAPTURE_ERROR", message: "Map view could not be drawn", details: nil))
            return
        }

        busy = true
        let compression = CGFloat(quality) / 100
        encodeQueue.async { [weak self] in
            let data = image.jpegData(compressionQuality: compression)
            DispatchQueue.main.async {
                self?.busy = false
                guard let data = data else {
                    self?.lastArgs = nil
                    result(FlutterError(code: "CAPTURE_ERROR", message: "JPEG encoding failed", details: nil))
                    return
                }
                self?.lastArgs = args
                self?.lastCaptureAt = captureAt
                result(FlutterStandardTypedData(bytes: data))
            }
        }
    }
}

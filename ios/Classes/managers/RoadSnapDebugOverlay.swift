import UIKit
import VietMap

/// DEBUG ONLY — draws the RoadSnapper internals onto the map:
///   • orange outline  = query bbox
///   • green lines     = all cached road geometry
///   • red circle      = best snap candidate (may be beyond threshold)
///
/// Hide all calls to this class before releasing the SDK.
class RoadSnapDebugOverlay {

    var isEnabled: Bool = true

    private var currentStyle: MLNStyle?

    private enum ID {
        static let srcBbox  = "road_snap_debug_bbox"
        static let srcLines = "road_snap_debug_lines"
        static let srcPoint = "road_snap_debug_point"
        static let lyrBbox  = "road_snap_debug_bbox_layer"
        static let lyrLines = "road_snap_debug_lines_layer"
        static let lyrPoint = "road_snap_debug_point_layer"
    }

    // MARK: - Public API

    /// Add sources and layers to [style]. Call from `mapViewDidFinishLoadingMap`.
    func initialize(style: MLNStyle) {
        currentStyle = style

        // Start with nil shape; update() sets real data.
        style.addSource(MLNShapeSource(identifier: ID.srcBbox, shape: nil, options: nil))
        style.addSource(MLNShapeSource(identifier: ID.srcLines, shape: nil, options: nil))
        style.addSource(MLNShapeSource(identifier: ID.srcPoint, shape: nil, options: nil))

        let bboxLayer = MLNLineStyleLayer(identifier: ID.lyrBbox, source: style.source(withIdentifier: ID.srcBbox)!)
        bboxLayer.lineColor = NSExpression(forConstantValue: UIColor(red: 1.0, green: 0.647, blue: 0.0, alpha: 1.0))
        bboxLayer.lineWidth = NSExpression(forConstantValue: 2)
        bboxLayer.lineOpacity = NSExpression(forConstantValue: 0.8)
        style.addLayer(bboxLayer)

        let linesLayer = MLNLineStyleLayer(identifier: ID.lyrLines, source: style.source(withIdentifier: ID.srcLines)!)
        linesLayer.lineColor = NSExpression(forConstantValue: UIColor(red: 0.0, green: 0.8, blue: 0.4, alpha: 1.0))
        linesLayer.lineWidth = NSExpression(forConstantValue: 3)
        linesLayer.lineOpacity = NSExpression(forConstantValue: 0.6)
        style.addLayer(linesLayer)

        let pointLayer = MLNCircleStyleLayer(identifier: ID.lyrPoint, source: style.source(withIdentifier: ID.srcPoint)!)
        pointLayer.circleRadius = NSExpression(forConstantValue: 8)
        pointLayer.circleColor = NSExpression(forConstantValue: UIColor.red)
        pointLayer.circleOpacity = NSExpression(forConstantValue: 0.9)
        pointLayer.circleStrokeWidth = NSExpression(forConstantValue: 2)
        pointLayer.circleStrokeColor = NSExpression(forConstantValue: UIColor.white)
        style.addLayer(pointLayer)
    }

    /// Push a new snapshot to the map. Must be called on the main thread.
    func update(_ snapshot: RoadSnapper.DebugSnapshot?) {
        guard isEnabled, let style = currentStyle else { return }

        // bbox — closed MLNPolylineFeature ring
        if let corners = snapshot?.bboxCorners, corners.count == 4 {
            var ring = corners + [corners[0]]
            let polyline = MLNPolylineFeature(coordinates: &ring, count: UInt(ring.count))
            setShape(MLNShapeCollectionFeature(shapes: [polyline]), on: style, sourceId: ID.srcBbox)
        } else {
            clearShape(on: style, sourceId: ID.srcBbox)
        }

        // cached road lines — one MLNPolylineFeature per line
        if let lines = snapshot?.cachedLines, !lines.isEmpty {
            let polylines: [MLNPolylineFeature] = lines.compactMap { coords in
                guard coords.count >= 2 else { return nil }
                var mutable = coords
                return MLNPolylineFeature(coordinates: &mutable, count: UInt(mutable.count))
            }
            if !polylines.isEmpty {
                setShape(MLNShapeCollectionFeature(shapes: polylines), on: style, sourceId: ID.srcLines)
            } else {
                clearShape(on: style, sourceId: ID.srcLines)
            }
        } else {
            clearShape(on: style, sourceId: ID.srcLines)
        }

        // best snap point — MLNPointFeature
        if let point = snapshot?.bestPoint {
            let feature = MLNPointFeature()
            feature.coordinate = point
            setShape(MLNShapeCollectionFeature(shapes: [feature]), on: style, sourceId: ID.srcPoint)
        } else {
            clearShape(on: style, sourceId: ID.srcPoint)
        }
    }

    /// Remove all drawn features without removing layers (overlay stays ready).
    func clear() {
        guard let style = currentStyle else { return }
        clearShape(on: style, sourceId: ID.srcBbox)
        clearShape(on: style, sourceId: ID.srcLines)
        clearShape(on: style, sourceId: ID.srcPoint)
    }

    /// Remove layers and sources. Call before the map view is destroyed.
    func dispose(style: MLNStyle) {
        currentStyle = nil
        for id in [ID.lyrPoint, ID.lyrLines, ID.lyrBbox] {
            if let layer = style.layer(withIdentifier: id) {
                style.removeLayer(layer)
            }
        }
        for id in [ID.srcPoint, ID.srcLines, ID.srcBbox] {
            if let source = style.source(withIdentifier: id) {
                style.removeSource(source)
            }
        }
    }

    // MARK: - Private

    private func setShape(_ shape: MLNShapeCollectionFeature, on style: MLNStyle, sourceId: String) {
        (style.source(withIdentifier: sourceId) as? MLNShapeSource)?.shape = shape
    }

    private func clearShape(on style: MLNStyle, sourceId: String) {
        (style.source(withIdentifier: sourceId) as? MLNShapeSource)?.shape = nil
    }
}

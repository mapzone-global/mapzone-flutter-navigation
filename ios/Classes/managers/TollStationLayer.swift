import UIKit
import VietMap

/// Draws the toll stations of the selected route: one shape source and one symbol layer of its own,
/// apart from the app's markers. Each station is a pre-rendered badge (price, or "Trạm thu phí" when
/// the price is 0), so it does not depend on the map style's fonts. Mirrors the Android `TollStationLayer`.
final class TollStationLayer {
    static let sourceId = "vietmap-toll-station-source"
    static let layerId = "vietmap-toll-station-layer"
    private static let imagePrefix = "vietmap-toll-station-"
    private static let badgeColor = UIColor(red: 0xEF / 255.0, green: 0x6C / 255.0, blue: 0x00 / 255.0, alpha: 1)

    private let styleProvider: () -> MLNStyle?

    init(styleProvider: @escaping () -> MLNStyle?) {
        self.styleProvider = styleProvider
    }

    /// Replaces every station drawn with `tolls`; empty clears them.
    func show(_ tolls: [TollStation]) {
        guard let style = styleProvider() else { return }
        guard !tolls.isEmpty else {
            // No stations: only empty a source already there, never add a source / layer to the app's style.
            (style.source(withIdentifier: TollStationLayer.sourceId) as? MLNShapeSource)?.shape = MLNShapeCollectionFeature(shapes: [])
            return
        }
        let features: [MLNPointFeature] = tolls.map { toll in
            let feature = MLNPointFeature()
            feature.coordinate = CLLocationCoordinate2D(latitude: toll.lat, longitude: toll.lng)
            feature.attributes = ["icon": ensureImage(style, price: toll.price), "name": toll.name]
            return feature
        }
        let shape = MLNShapeCollectionFeature(shapes: features)
        if let source = style.source(withIdentifier: TollStationLayer.sourceId) as? MLNShapeSource {
            source.shape = shape
        } else {
            style.addSource(MLNShapeSource(identifier: TollStationLayer.sourceId, shape: shape, options: nil))
        }
        if style.layer(withIdentifier: TollStationLayer.layerId) == nil,
           let source = style.source(withIdentifier: TollStationLayer.sourceId) {
            let layer = MLNSymbolStyleLayer(identifier: TollStationLayer.layerId, source: source)
            layer.iconImageName = NSExpression(forKeyPath: "icon")
            layer.iconAnchor = NSExpression(forConstantValue: "bottom")
            layer.iconAllowsOverlap = NSExpression(forConstantValue: true)
            layer.iconIgnoresPlacement = NSExpression(forConstantValue: true)
            style.addLayer(layer)
        }
    }

    func clear() {
        show([])
    }

    /// Badge image for one price, created once per price.
    private func ensureImage(_ style: MLNStyle, price: Int64) -> String {
        let name = "\(TollStationLayer.imagePrefix)\(price)"
        if style.image(forName: name) == nil {
            style.setImage(TollStationLayer.badge(TollStationLayer.label(price)), forName: name)
        }
        return name
    }

    private static func label(_ price: Int64) -> String {
        guard price > 0 else { return "Trạm thu phí" }
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        formatter.locale = Locale(identifier: "vi_VN")
        return (formatter.string(from: NSNumber(value: price)) ?? "\(price)") + " ₫"
    }

    /// Rounded orange badge with white text and a tail pointing down at the station.
    private static func badge(_ text: String) -> UIImage {
        let font = UIFont.boldSystemFont(ofSize: 12)
        let attributes: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.white]
        let textSize = (text as NSString).size(withAttributes: attributes)
        let padH: CGFloat = 8
        let padV: CGFloat = 4
        let tail: CGFloat = 6
        let boxHeight = ceil(textSize.height) + 2 * padV
        let size = CGSize(width: ceil(textSize.width) + 2 * padH, height: boxHeight + tail)
        return UIGraphicsImageRenderer(size: size).image { _ in
            badgeColor.setFill()
            UIBezierPath(roundedRect: CGRect(x: 0, y: 0, width: size.width, height: boxHeight), cornerRadius: 6).fill()
            let path = UIBezierPath()
            path.move(to: CGPoint(x: size.width / 2 - tail, y: boxHeight - 1))
            path.addLine(to: CGPoint(x: size.width / 2 + tail, y: boxHeight - 1))
            path.addLine(to: CGPoint(x: size.width / 2, y: size.height))
            path.close()
            path.fill()
            (text as NSString).draw(at: CGPoint(x: padH, y: padV), withAttributes: attributes)
        }
    }
}

import UIKit
import VietMap

/// Draws the incidents of the route being driven:
/// - closures: a dark red and white dashed line along each one and a no-entry icon (red disc, white bar)
///   halfway along it;
/// - point incidents: an icon by type — no entry, construction (orange diamond, cone), accident (red disc,
///   car), other (yellow triangle, exclamation mark).
///
/// Icons at the same place do not pile up: the one with the higher `RouteTrafficApi.incidentPriority` stays.
/// Own sources and layers, above the route line. The icons are drawn in code, so they do not depend on the
/// style's sprite. Mirrors the Android `RouteIncidentLayer`.
final class RouteIncidentLayer {
    private static let lineSourceId = "vietmap-route-closure-line-source"
    private static let iconSourceId = "vietmap-route-incident-icon-source"
    private static let baseLayerId = "vietmap-route-closure-base-layer"
    private static let dashLayerId = "vietmap-route-closure-dash-layer"
    private static let iconLayerId = "vietmap-route-incident-icon-layer"
    private static let closedImage = "vietmap-route-incident-closed"
    private static let constructionImage = "vietmap-route-incident-construction"
    private static let accidentImage = "vietmap-route-incident-accident"
    private static let otherImage = "vietmap-route-incident-other"
    private static let iconProperty = "icon"
    private static let rankProperty = "rank"
    private static let lineWidth: CGFloat = 6
    private static let iconSize: CGFloat = 24
    private static let rim: CGFloat = 2
    private static let dashColor = rgb(0xB7, 0x1C, 0x1C)
    private static let closedColor = rgb(0xE5, 0x39, 0x35)
    private static let constructionColor = rgb(0xF5, 0x7C, 0x00)
    private static let accidentColor = rgb(0xC6, 0x28, 0x28)
    private static let otherColor = rgb(0xFB, 0xC0, 0x2D)
    private static let darkColor = rgb(0x21, 0x21, 0x21)

    private let styleProvider: () -> MLNStyle?

    init(styleProvider: @escaping () -> MLNStyle?) {
        self.styleProvider = styleProvider
    }

    /// Replaces everything drawn with `closures` and `incidents`; both empty clears it.
    func show(_ closures: [RouteClosure], _ incidents: [RouteIncident]) {
        guard let style = styleProvider() else { return }
        guard !closures.isEmpty || !incidents.isEmpty else {
            // Nothing: only empty sources already there, never add a source / layer to the app's style.
            (style.source(withIdentifier: RouteIncidentLayer.lineSourceId) as? MLNShapeSource)?.shape = MLNShapeCollectionFeature(shapes: [])
            (style.source(withIdentifier: RouteIncidentLayer.iconSourceId) as? MLNShapeSource)?.shape = MLNShapeCollectionFeature(shapes: [])
            return
        }
        let lines: [MLNPolylineFeature] = closures.filter { $0.points.count >= 2 }.map { closure in
            let coordinates = closure.points.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lng) }
            return MLNPolylineFeature(coordinates: coordinates, count: UInt(coordinates.count))
        }
        let closureIcons: [MLNPointFeature] = closures.compactMap { closure in
            RouteTrafficApi.midpoint(closure.points).map { RouteIncidentLayer.iconFeature($0, RouteTrafficApi.roadClosed) }
        }
        // An incident of a closure goes with the closure's mid icon above.
        let incidentIcons = incidents.filter { !$0.onClosure }.map {
            RouteIncidentLayer.iconFeature(GeoPoint(lat: $0.lat, lng: $0.lng), $0.type)
        }
        let lineSource = setShape(style, RouteIncidentLayer.lineSourceId, MLNShapeCollectionFeature(shapes: lines))
        let iconSource = setShape(style, RouteIncidentLayer.iconSourceId,
                                  MLNShapeCollectionFeature(shapes: closureIcons + incidentIcons))
        addImages(style)
        if style.layer(withIdentifier: RouteIncidentLayer.baseLayerId) == nil {
            let base = MLNLineStyleLayer(identifier: RouteIncidentLayer.baseLayerId, source: lineSource)
            base.lineColor = NSExpression(forConstantValue: UIColor.white)
            base.lineWidth = NSExpression(forConstantValue: RouteIncidentLayer.lineWidth)
            base.lineJoin = NSExpression(forConstantValue: "round")
            style.addLayer(base)
        }
        if style.layer(withIdentifier: RouteIncidentLayer.dashLayerId) == nil {
            let dash = MLNLineStyleLayer(identifier: RouteIncidentLayer.dashLayerId, source: lineSource)
            dash.lineColor = NSExpression(forConstantValue: RouteIncidentLayer.dashColor)
            dash.lineWidth = NSExpression(forConstantValue: RouteIncidentLayer.lineWidth)
            dash.lineDashPattern = NSExpression(forConstantValue: [1.2, 0.8])
            dash.lineJoin = NSExpression(forConstantValue: "round")
            style.addLayer(dash)
        }
        if style.layer(withIdentifier: RouteIncidentLayer.iconLayerId) == nil {
            let icon = MLNSymbolStyleLayer(identifier: RouteIncidentLayer.iconLayerId, source: iconSource)
            icon.iconImageName = NSExpression(forKeyPath: RouteIncidentLayer.iconProperty)
            // Same place: the lower rank (higher priority) is placed first, a later icon that collides is hidden.
            icon.symbolSortKey = NSExpression(forKeyPath: RouteIncidentLayer.rankProperty)
            icon.iconAllowsOverlap = NSExpression(forConstantValue: false)
            icon.iconIgnoresPlacement = NSExpression(forConstantValue: false)
            style.addLayer(icon)
        }
    }

    func clear() {
        show([], [])
    }

    private static func iconFeature(_ point: GeoPoint, _ type: String) -> MLNPointFeature {
        let feature = MLNPointFeature()
        feature.coordinate = CLLocationCoordinate2D(latitude: point.lat, longitude: point.lng)
        feature.attributes = [iconProperty: imageName(of: type), rankProperty: RouteTrafficApi.incidentPriority(type)]
        return feature
    }

    private static func imageName(of type: String) -> String {
        if type == RouteTrafficApi.roadClosed { return closedImage }
        if RouteTrafficApi.accidentTypes.contains(type) { return accidentImage }
        return type == RouteTrafficApi.construction ? constructionImage : otherImage
    }

    private func setShape(_ style: MLNStyle, _ id: String, _ shape: MLNShape) -> MLNSource {
        if let source = style.source(withIdentifier: id) as? MLNShapeSource {
            source.shape = shape
            return source
        }
        let source = MLNShapeSource(identifier: id, shape: shape, options: nil)
        style.addSource(source)
        return source
    }

    private func addImages(_ style: MLNStyle) {
        let images: [(String, (CGFloat) -> Void)] = [
            (RouteIncidentLayer.closedImage, RouteIncidentLayer.drawClosed),
            (RouteIncidentLayer.constructionImage, RouteIncidentLayer.drawConstruction),
            (RouteIncidentLayer.accidentImage, RouteIncidentLayer.drawAccident),
            (RouteIncidentLayer.otherImage, RouteIncidentLayer.drawOther),
        ]
        for (name, draw) in images where style.image(forName: name) == nil {
            let s = RouteIncidentLayer.iconSize
            style.setImage(UIGraphicsImageRenderer(size: CGSize(width: s, height: s)).image { _ in draw(s) }, forName: name)
        }
    }

    /// No-entry sign: red disc with a white rim and a white bar across.
    private static func drawClosed(_ s: CGFloat) {
        let c = s / 2
        disc(s, inset: 0, UIColor.white)
        disc(s, inset: rim, closedColor)
        UIColor.white.setFill()
        let halfWidth = c * 0.55
        let halfHeight = c * 0.16
        UIBezierPath(roundedRect: CGRect(x: c - halfWidth, y: c - halfHeight, width: 2 * halfWidth, height: 2 * halfHeight),
                     cornerRadius: halfHeight / 2).fill()
    }

    /// Construction: orange diamond with a white rim, a white cone (orange stripe) on a base.
    private static func drawConstruction(_ s: CGFloat) {
        let c = s / 2
        UIColor.white.setFill()
        diamond(c, c).fill()
        constructionColor.setFill()
        diamond(c, c - rim * 1.4).fill()
        UIColor.white.setFill()
        polygon([CGPoint(x: c, y: s * 0.28), CGPoint(x: c + s * 0.17, y: s * 0.66), CGPoint(x: c - s * 0.17, y: s * 0.66)]).fill()
        UIBezierPath(rect: CGRect(x: c - s * 0.23, y: s * 0.65, width: s * 0.46, height: s * 0.07)).fill()
        // Stripe in the background colour: what overflows the cone does not show.
        constructionColor.setFill()
        UIBezierPath(rect: CGRect(x: c - s * 0.12, y: s * 0.44, width: s * 0.24, height: s * 0.07)).fill()
    }

    /// Accident: red disc with a white rim, a white car with dark wheels.
    private static func drawAccident(_ s: CGFloat) {
        disc(s, inset: 0, UIColor.white)
        disc(s, inset: rim, accidentColor)
        UIColor.white.setFill()
        polygon([CGPoint(x: s * 0.31, y: s * 0.48), CGPoint(x: s * 0.38, y: s * 0.32),
                 CGPoint(x: s * 0.62, y: s * 0.32), CGPoint(x: s * 0.69, y: s * 0.48)]).fill()
        UIBezierPath(roundedRect: CGRect(x: s * 0.22, y: s * 0.46, width: s * 0.56, height: s * 0.19), cornerRadius: s * 0.05).fill()
        darkColor.setFill()
        for x in [s * 0.35, s * 0.65] {
            UIBezierPath(ovalIn: CGRect(x: x - s * 0.065, y: s * 0.66 - s * 0.065, width: s * 0.13, height: s * 0.13)).fill()
        }
    }

    /// Other: yellow triangle with a white rim, a dark exclamation mark.
    private static func drawOther(_ s: CGFloat) {
        let c = s / 2
        UIColor.white.setFill()
        triangle(s, inset: 0).fill()
        otherColor.setFill()
        triangle(s, inset: rim * 1.6).fill()
        darkColor.setFill()
        UIBezierPath(roundedRect: CGRect(x: c - s * 0.045, y: s * 0.36, width: s * 0.09, height: s * 0.30), cornerRadius: s * 0.04).fill()
        UIBezierPath(ovalIn: CGRect(x: c - s * 0.05, y: s * 0.71, width: s * 0.10, height: s * 0.10)).fill()
    }

    private static func disc(_ s: CGFloat, inset: CGFloat, _ color: UIColor) {
        color.setFill()
        UIBezierPath(ovalIn: CGRect(x: inset, y: inset, width: s - 2 * inset, height: s - 2 * inset)).fill()
    }

    /// Diamond centred on (`c`, `c`), half diagonal `r`.
    private static func diamond(_ c: CGFloat, _ r: CGFloat) -> UIBezierPath {
        polygon([CGPoint(x: c, y: c - r), CGPoint(x: c + r, y: c), CGPoint(x: c, y: c + r), CGPoint(x: c - r, y: c)])
    }

    /// Upward triangle in a square of side `s`, moved in by `inset`.
    private static func triangle(_ s: CGFloat, inset: CGFloat) -> UIBezierPath {
        polygon([CGPoint(x: s / 2, y: s * 0.06 + inset * 1.6), CGPoint(x: s - inset * 1.3, y: s * 0.9 - inset * 0.7),
                 CGPoint(x: inset * 1.3, y: s * 0.9 - inset * 0.7)])
    }

    private static func polygon(_ points: [CGPoint]) -> UIBezierPath {
        let path = UIBezierPath()
        path.move(to: points[0])
        points.dropFirst().forEach { path.addLine(to: $0) }
        path.close()
        return path
    }

    private static func rgb(_ r: Int, _ g: Int, _ b: Int) -> UIColor {
        UIColor(red: CGFloat(r) / 255, green: CGFloat(g) / 255, blue: CGFloat(b) / 255, alpha: 1)
    }
}

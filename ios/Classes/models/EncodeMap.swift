//
//  Route.swift
//  demo_plugin
//
//  Created by NhatPV on 05/07/2023.
//

import Foundation
import VietMapDirections
import VietMapCoreNavigation
import VietMapNavigation
import VietMapPolyline

// MARK: encode route
/// Route/step shape as a polyline encoded at 1e6 precision — the same format the
/// Android plugin forwards from the routing response, so Dart decodes both with
/// `VietmapPolylineDecoder.decodePolyline(geometry, true)`. Empty when unknown.
func encodePolyline6(_ coordinates: [CLLocationCoordinate2D]?) -> String {
    guard let coordinates = coordinates, !coordinates.isEmpty else { return "" }
    return Polyline(coordinates: coordinates, precision: 1e6).encodedPolyline
}

/// - Parameter routeIndex: position of the route in its route response, so Dart can pair it with
///   `RouteTolls.routeIndex`; empty when unknown.
public func encodeRoute(route: Route, routeIndex: Int? = nil) -> String {
    // TODO: Add parameter on routeDictionary.
    let routeDictionary: [String: Any] = [
        "routeIndex": routeIndex.map { String($0) } ?? "",
        "distance": route.distance,
        "duration": route.expectedTravelTime,
        "geometry": encodePolyline6(route.coordinates),
        "weight": 0,
        "weight_name": "",
        "voiceLocale": route.speechLocale?.identifier ?? "",
        "legs": convertLeg(legs: route.legs),
        "routeOptions": convertRouteOption(route: route)
    ]

    if let jsonData = try? JSONSerialization.data(withJSONObject: routeDictionary, options: []) {
        if let jsonData = String(data: jsonData, encoding: .utf8) {
            return jsonData
        }
    }
    return "{}"
}
    
func convertRouteOption(route: Route) -> [String: Any] {
    return [
        "baseUrl": route.apiEndpoint?.description ?? "",
        "user": "vietmap",
        "profile": route.directionsOptions.profileIdentifier,
        "alternatives": true,
        "language": route.directionsOptions.locale.identifier,
        "bearings": "",
        "continue_straight": true,
        "roundabout_exits": true,
        "geometries": route.directionsOptions.shapeFormat.description,
        "overview": "",
        "annotations": "",
        "voice_instructions": true,
        "banner_instructions": true,
        "voice_units": "metric",
        "access_token": route.accessToken ?? "",
        "uuid": route.routeIdentifier ?? ""
    ] as [String: Any]
}

func convertLeg(legs: [VietMapDirections.RouteLeg]) -> Array<Any> {
    var result: [Any] = []
    
    for item in legs {
        let itemResult: [String: Any] = [
            "distance": item.distance,
            "duration": item.expectedTravelTime,
            "summary": item.name,
            "steps": convertSteps(steps: item.steps)
        ]
        result.append(itemResult)
    }

    return result
}

func convertSteps(steps: [VietMapDirections.RouteStep]) -> Array<Any> {
    var result: [Any] = []
    
    for item in steps {
        let itemResult: [String: Any] = [
            "distance": item.distance,
            "duration": item.expectedTravelTime,
            "geometry": encodePolyline6(item.coordinates),
            "name": item.instructions,
            "mode": item.transportType.description,
            "driving_side": item.drivingSide.description,
            "weight": 0,
            "exits": item.exitCodes?.first ?? "",
            "maneuver": [
                "location" : [item.maneuverLocation.longitude, item.maneuverLocation.latitude],
                "bearing_before": item.initialHeading ?? 0,
                "bearing_after": item.finalHeading ?? 0,
                "instruction": item.instructions,
                "type": item.maneuverType.description,
                "modifier": item.maneuverDirection.description,
                "exit": item.exitIndex ?? 0,
            ] as [String : Any],
            "voiceInstructions": convertVoiceInstructions(voices: item.instructionsSpokenAlongStep ?? []),
            "bannerInstructions": convertBannerInstructions(banners: item.instructionsDisplayedAlongStep ?? []),
            "intersections": convertIntersections(intersections: item.intersections ?? [])
        ]
        
        result.append(itemResult)
    }
    
    return result
}

func convertIntersections(intersections: [VietMapDirections.Intersection]) -> Array<Any> {
    var result: [Any] = []
    
    for item in intersections {
        let itemResult: [String: Any] = [
            "location": [
                item.location.longitude,
                item.location.latitude
             ],
            "bearings": [
                item.headings.first
              ],
//                "entry": [],
            "out": item.outletIndex
        ]
        
        result.append(itemResult)
    }
    
    return result
}

func convertVoiceInstructions(voices: [VietMapDirections.SpokenInstruction]) -> Array<Any> {
    var result: [Any] = []
    
    for item in voices {
        let itemResult: [String: Any]  = [
            "distanceAlongGeometry": item.distanceAlongStep,
            "announcement": item.text,
            "ssmlAnnouncement": item.ssmlText
        ]
        result.append(itemResult)
    }
    
    return result
}

func convertBannerInstructions(banners: [VietMapDirections.VisualInstructionBanner]) -> Array<Any> {
    var result: [Any] = []
    
    for item in banners {
        let itemResult: [String: Any] = [
              "distanceAlongGeometry": item.distanceAlongStep,
              "primary": [
                "text": item.primaryInstruction.text ?? "",
                "type": item.primaryInstruction.maneuverType.description,
                "modifier": item.primaryInstruction.maneuverDirection.description,
                "components": convertComponent(components: item.primaryInstruction.components)
              ] as [String: Any]
        ]
        result.append(itemResult)
    }
    
    return result
}

func convertComponent(components: [VietMapDirections.ComponentRepresentable]) -> Array<Any> {
    var result: [Any] = []
    
    for object in components {
        let item: VietMapDirections.VisualInstructionComponent = object as! VisualInstructionComponent
        let itemResult: [String: Any] = [
            "text": item.text ?? "",
            "type": item.type.description,
            "abbr_priority": item.abbreviationPriority
        ]
        
        result.append(itemResult)
    }
    
    return result
}

// MARK: encode route progress
/// - Parameter durationRemaining: seconds left estimated from the actual speed; nil
///   falls back to the SDK figure.
func encodeRouteProgress(routeProgress: RouteProgress, location: CLLocation, rawLocation: CLLocation, durationRemaining: Double? = nil) -> String {
    // TODO: Add parameter on routeDictionary.
    let locationDictionary:[String:Any] = [
        "latitude":location.coordinate.latitude
        ,"longitude":location.coordinate.longitude,
        "provider":location.description,
        "speed":location.speed,
        "bearing":location.course,
        "altitude":location.altitude,
        "accuracy":location.horizontalAccuracy,
        "speedAccuracyMetersPerSecond":location.speedAccuracy
    ]
    
    let rawLocationDictionary:[String:Any] = [
        "latitude":rawLocation.coordinate.latitude
        ,"longitude":rawLocation.coordinate.longitude,
        "provider":rawLocation.description,
        "speed":rawLocation.speed,
        "bearing":rawLocation.course,
        "altitude":rawLocation.altitude,
        "accuracy":rawLocation.horizontalAccuracy,
        "speedAccuracyMetersPerSecond":rawLocation.speedAccuracy
    ]
    // The maneuver after the upcoming one — source of a "then" banner. No fallback to
    // another leg: without one there is simply no "then" sign.
    let upcomingPrimary = routeProgress.currentLegProgress.upComingStep?.instructionsDisplayedAlongStep?.first?.primaryInstruction
    // The final "arrive" step carries no banner of its own: fall back to the previous
    // step's banner, like Android, so the arrival maneuver is still reported.
    let currentStepBanners = routeProgress.currentLegProgress.currentStepProgress.step.instructionsDisplayedAlongStep
    let shownBanners = currentStepBanners?.isEmpty == false
        ? currentStepBanners
        : routeProgress.currentLegProgress.priorStep?.instructionsDisplayedAlongStep
    let currentPrimary = shownBanners?.last?.primaryInstruction
    var routeDictionary: [String: Any] = [
        "location":rawLocationDictionary,
        "snappedLocation":locationDictionary,
        "distanceRemaining": routeProgress.distanceRemaining,
        "durationRemaining": durationRemaining ?? routeProgress.durationRemaining,
        "distanceTraveled": routeProgress.distanceTraveled,
        "legIndex": routeProgress.legIndex,
        "currentLegDistanceRemaining": routeProgress.currentLegProgress.distanceRemaining,
        "currentLegDistanceTraveled": routeProgress.currentLegProgress.distanceTraveled,
        "currentStepInstruction": getBannerInstruction(routeProgress: routeProgress),
        "distanceToNextTurn": routeProgress.currentLegProgress.currentStepProgress.distanceRemaining,
        "currentModifier": currentPrimary?.maneuverDirection.description ?? "",
        "currentModifierType": currentPrimary?.maneuverType.description ?? "",
        "currentLeg": [
            "distance": routeProgress.currentLeg.distance,
            "expectedTravelTime": routeProgress.currentLeg.expectedTravelTime,
            "steps": convertStep(steps: routeProgress.currentLeg.steps)
        ] as [String : Any]
    ]
    if let upcoming = upcomingPrimary {
        if let text = upcoming.text, !text.isEmpty { routeDictionary["upcomingBannerText"] = text }
        // `.none` means "unknown"; leave the key out like Android does.
        let type = upcoming.maneuverType.description
        let modifier = upcoming.maneuverDirection.description
        if type != "none" { routeDictionary["upcomingManeuverType"] = type }
        if modifier != "none" { routeDictionary["upcomingManeuverModifier"] = modifier }
    }
    routeDictionary["stepIndex"] = routeProgress.currentLegProgress.stepIndex
    // Road names around the next two maneuvers: the step entered by the upcoming
    // maneuver and the step entered by the maneuver after it. Left out when unnamed, like Android.
    if let name = roadName(of: routeProgress.currentLegProgress.upComingStep) {
        routeDictionary["upcomingStepName"] = name
    }
    if let name = roadName(of: routeProgress.currentLegProgress.followOnStep) {
        routeDictionary["followOnStepName"] = name
    }

    if let jsonData = try? JSONSerialization.data(withJSONObject: routeDictionary, options: []) {
        if let jsonData = String(data: jsonData, encoding: .utf8) {
            return jsonData
        }
    }
    return "{}"
}

/// Name of the road a step drives on — the first of its names, without the road ref.
/// Roundabout and rotary steps keep the roundabout's own name in `names` and the road
/// taken out of it in `exitNames`; the latter is the road entered, as on Android.
func roadName(of step: RouteStep?) -> String? {
    guard let step = step else { return nil }
    let isRoundabout = step.maneuverType == .takeRotary || step.maneuverType == .takeRoundabout
    return (isRoundabout ? step.exitNames : step.names)?.first
}

func getBannerInstruction(routeProgress: RouteProgress) -> String {
    let currentStep = routeProgress.currentLegProgress.currentStep
    let currentInstruction = currentStep.instructionsDisplayedAlongStep?.first?.primaryInstruction
    
    let currentBannerText = currentInstruction?.text
    let currentType = String(describing: currentInstruction?.maneuverType.description ?? "")
    
    var nextBannerText = "Đi đến điểm đến"
    
    if let upcomingStep = routeProgress.currentLegProgress.upComingStep {
        nextBannerText = upcomingStep.instructionsDisplayedAlongStep?.first?.primaryInstruction.text ?? "Đi tiếp"
    }
    
    if let validText = currentBannerText, !validText.isEmpty {
        return validText
    }
    
    if currentType.lowercased().contains("rotary") || currentType.lowercased().contains("roundabout") {
        return nextBannerText
    }
    
    return nextBannerText
}

func convertStep(steps: [VietMapDirections.RouteStep]) -> Array<Any> {
    var result: [Any] = []
    
    for item in steps {
        let itemResult : [String: Any] = [
              "instructions": "",
              "distance": item.distance,
              "expectedTravelTime":item.expectedTravelTime
        ]
        
        result.append(itemResult)
    }
    
    return result
}

// MARK: encode reroute
func encodeLocation(location: CLLocationCoordinate2D) -> String {
    // TODO: Add parameter on routeDictionary.
    let routeDictionary: [String: Any] = [
        "latitude": location.latitude,
        "longitude": location.longitude, 
    ]

    if let jsonData = try? JSONSerialization.data(withJSONObject: routeDictionary, options: []) {
        if let jsonData = String(data: jsonData, encoding: .utf8) {
            return jsonData
        }
    }
    return "{}"
}
// MARK: encode long click, click
func encodeClickPosition(location: CLLocationCoordinate2D, position: CGPoint) -> String {
    // TODO: Add parameter on routeDictionary.
    let routeDictionary: [String: Any] = [
        "latitude": location.latitude,
        "longitude": location.longitude,
        "x": position.x,
        "y": position.y
    ]

    if let jsonData = try? JSONSerialization.data(withJSONObject: routeDictionary, options: []) {
        if let jsonData = String(data: jsonData, encoding: .utf8) {
            return jsonData
        }
    }
    return "{}"
}

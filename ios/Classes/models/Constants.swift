//
//  Constants.swift
//  vietmap_flutter_navigation
//
//  Created by Nguyen Toan on 31/3/26.
//

import Foundation
import CoreGraphics
import CoreLocation

class Constants {
    // MARK: - Voice Navigation Constants
    static let endStepThreshold: Double = 30.0
    static let minStepDistanceForStartVoice: Double = 30.0
    static let announcementLeadTimeSeconds: Double = 3.0
    static let minEndStepThreshold: Double = 20.0
    static let maxEndStepThreshold: Double = 150.0
    
    // MARK: - Wrong Way Detection Constants
    static let wrongWayBearingThreshold: Double = 110.0
    static let wrongWayConsecutiveCount: Int = 3
    static let wrongWayCooldown: TimeInterval = 6.0
    static let wrongWayMinSpeed: Double = 2.0
    static let wrongWayMaxAccuracy: Double = 20.0
    
    // MARK: - Final Arrival Constants
    // The SDK's RouteController triggers didArriveAt purely from step/voice-instruction
    // consumption, with no distance check. On short routes (depart + arrive only), all
    // three trigger conditions are satisfied on the first GPS tick, producing a false
    // arrival while the user is still far from the destination. We defer the final-leg
    // arrival until the straight-line (Euclidean) distance from the raw GPS to the
    // destination drops within this radius. (We avoid routeProgress.distanceRemaining: the
    // SDK credits the full step distance the moment the user enters the final step's 40m
    // maneuver zone, collapsing it to 0 while tens of meters still remain.)
    // Tune for GPS accuracy: too small and a noisy fix may never get within range, so the
    // dialog never shows; ~15–20m is a safe default for car navigation.
    static let finalArrivalDistanceThreshold: Double = 15.0 // meters

    // Same false-arrival problem as finalArrivalDistanceThreshold, but for intermediate
    // waypoints (stops). The SDK fires didArriveAt for a waypoint as soon as the leg's last
    // step and its spoken instructions are consumed, with no distance check, so on a short
    // leg the "arrived at stop" dialog can pop while the user is still hundreds of meters
    // away. We defer the onWaypointArrival event until the straight-line distance from the
    // raw GPS to the waypoint drops within this radius. Same tuning trade-off applies: too
    // small and a noisy fix may never get within range, so the dialog never shows.
    static let waypointArrivalDistanceThreshold: Double = 15.0 // meters

    // MARK: - Waypoint Arrival Reroute Suppression
    // When the user arrives at an intermediate waypoint, RouteController advances to the next
    // leg and — because reroutesProactively is enabled — immediately fires a proactive reroute
    // (.routeControllerDidReroute). That reroute is NOT an off-route event: the user is sitting
    // right on the waypoint, not lost. Without this guard the rerouted() handler would emit a
    // userOffRoute event ~tens of ms after onWaypointArrival, making the Flutter UI show the
    // "searching for a new route" overlay on top of the "arrived at stop" dialog. We suppress
    // the userOffRoute emission for any reroute that lands within this window after a waypoint
    // arrival. Keep it long enough to cover the trigger→completion latency of a proactive
    // reroute (which may include a network round-trip) but short enough that a genuine off-route
    // shortly after the stop is still reported.
    static let waypointArrivalRerouteSuppressionWindow: TimeInterval = 5.0

    // MARK: - GPS Stuck Detection Constants
    static let maxStuckCount = 4
    static let maxEngineResets = 3
    static let stuckDistanceThreshold: Double = 1.0 // meters
    
    // MARK: - Route Vertex Tracking Constants
    static let routeSearchWindow: Int = 5
    static let routeBackWindow: Int = 2

    // MARK: - Route Traffic Constants
    /// Route preview: wait this long after the last route selection before calling the traffic API,
    /// so quick taps send only the last route.
    static let previewTrafficDebounce: TimeInterval = 0.4

    // MARK: - Snap-to-road (road network) tuning
    static let snapToRoadQueryRadiusM: Double = 150.0
    static let snapToRoadRequeryMarginM: Double = 40.0
    static let maxSnapToRoadMeters: Double = 50.0
    static let snapToRoadBearingPenaltyM: Double = 30.0
    static let snapToRoadZoomInvalidateDelta: Double = 1.0
    static let snapToRoadMinSpeedMps: Double = 1.5

    // MARK: - Course Tracking Camera Constants
    // NOTE: These mirror the Pods SDK's internal RouteMapViewController behavior, which we
    // bypass. Keep them in sync with the SDK if it ever changes its course-tracking layout.
    //
    // Fraction of the visible content height (top → bottom) where the GPS puck should sit.
    // Must match NavigationMapView's internal userAnchorPoint (contentFrame.height * 0.8).
    static let courseTrackingUserAnchorRatio: CGFloat = 0.8
    static let courseTrackingCameraAltitude: CLLocationDistance = 250
    static let courseTrackingCameraPitch: CGFloat = 60
    // Fallback camera animation duration (seconds) when the real GPS tick interval is unknown.
    static let courseTrackingDefaultCameraDuration: TimeInterval = 1.0
    // Clamp the dynamic per-tick camera duration so a long GPS gap (tunnel, signal loss)
    // doesn't produce a single multi-second crawl, and a burst of ticks doesn't stutter.
    static let courseTrackingMinCameraDuration: TimeInterval = 0.5
    static let courseTrackingMaxCameraDuration: TimeInterval = 2.0
}

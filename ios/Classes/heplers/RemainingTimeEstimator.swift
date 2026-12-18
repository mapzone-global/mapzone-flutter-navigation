import Foundation

/// Remaining time from the speed actually driven, instead of the SDK figure.
///
/// The SDK's `durationRemaining` is only the planned duration scaled by the share of
/// distance left — it stays put in a traffic jam. This keeps (metres, seconds) samples
/// of the ticks where the car **made progress**, over the last `windowMeters`, and
/// divides the distance left by that average speed. Ticks without progress (red
/// light, snapping noise) add no sample, so standing still for minutes does not send
/// the estimate to hours.
///
/// The result is never lower than the SDK figure: a fast stretch of highway says
/// nothing about the city streets still ahead. Until the window is full the SDK
/// figure is returned as is. Line-for-line port of the Android
/// `RemainingTimeEstimator.kt`, which carries the unit tests.
final class RemainingTimeEstimator {

    private struct Sample {
        let meters: Double
        let seconds: Double
    }

    private let windowMeters: Double
    private var samples: [Sample] = []
    private var windowDistance = 0.0
    private var windowSeconds = 0.0
    private var lastDistanceRemaining = Double.nan
    private var lastTime: TimeInterval = 0

    init(windowMeters: Double = 500) {
        self.windowMeters = windowMeters
    }

    /// Call on a new route or a reroute: the previous anchor belongs to the old route.
    func reset() {
        clearWindow()
        lastDistanceRemaining = .nan
        lastTime = 0
    }

    /// Feeds one tick and returns the seconds left to show.
    /// - Parameters:
    ///   - distanceRemaining: metres left on the whole route.
    ///   - sdkDuration: the SDK figure for this tick — the lower bound of the result.
    ///   - now: a monotonic timestamp in seconds (e.g. `ProcessInfo.systemUptime`).
    func estimate(distanceRemaining: Double, sdkDuration: Double, now: TimeInterval) -> Double {
        let previousDistance = lastDistanceRemaining
        let previousTime = lastTime
        lastDistanceRemaining = distanceRemaining
        lastTime = now

        if !previousDistance.isNaN {
            let meters = previousDistance - distanceRemaining
            let seconds = now - previousTime
            if meters > windowMeters {
                // A jump longer than the whole window is a discontinuity (the SDK snapping
                // ahead on rejoining the route), not a speed; start the window over.
                clearWindow()
            } else if meters > 0, seconds > 0 {
                push(Sample(meters: meters, seconds: seconds))
            }
        }

        if windowDistance < windowMeters || windowSeconds <= 0 { return sdkDuration }
        let averageSpeed = windowDistance / windowSeconds
        return max(sdkDuration, distanceRemaining / averageSpeed)
    }

    private func clearWindow() {
        samples.removeAll()
        windowDistance = 0
        windowSeconds = 0
    }

    /// Adds the sample, then drops the oldest ones while the window still spans `windowMeters`.
    private func push(_ sample: Sample) {
        samples.append(sample)
        windowDistance += sample.meters
        windowSeconds += sample.seconds
        while samples.count > 1, windowDistance - samples[0].meters >= windowMeters {
            let dropped = samples.removeFirst()
            windowDistance -= dropped.meters
            windowSeconds -= dropped.seconds
        }
    }
}

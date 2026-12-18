package vn.vietmap.models

import android.location.Location
import android.os.Build
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mapbox.api.directions.v5.models.BannerInstructions
import com.mapbox.api.directions.v5.models.LegStep
import org.json.JSONObject
import vn.vietmap.services.android.navigation.v5.routeprogress.RouteProgress

class VietMapRouteProgressEvent(
    progress: RouteProgress,
    location: Location,
    snappedLocation: Location,
    /** Seconds left, estimated from the actual speed — see RemainingTimeEstimator. */
    durationRemaining: Double?,
) {

    var arrived: Boolean? = null
    private var distanceRemaining: Float? = null
    private var durationRemaining: Double? = null
    private var distanceTraveled: Float? = null
    private var currentLegDistanceTraveled: Float? = null
    private var currentLegDistanceRemaining: Float? = null
    private var distanceToNextTurn: Float? = null
    private var currentStepInstruction: String? = null
    private var currentModifier: String? = null
    private var currentModifierType: String? = null

    // The maneuver right after the upcoming one — source of a "then" banner.
    private var upcomingBannerText: String? = null
    private var upcomingManeuverType: String? = null
    private var upcomingManeuverModifier: String? = null

    // Road names around the next two maneuvers: the step entered by the upcoming
    // maneuver and the step entered by the maneuver after it.
    private var upcomingStepName: String? = null
    private var followOnStepName: String? = null

    private var legIndex: Int? = null
    var stepIndex: Int? = null
    private var currentLeg: VietMapRouteLeg? = null
    var priorLeg: VietMapRouteLeg? = null
    lateinit var remainingLegs: List<VietMapRouteLeg>
    private val _location = location
    private val _snappedLocation = snappedLocation

    init {
        // Safely retrieve banner instructions — may be null or empty on some steps.
        // On very short routes the progress can already be sitting on the final
        // "arrive" step, which carries no bannerInstructions of its own. In that
        // case fall back to the previous step's banner so the UI still shows the
        // arrival instruction instead of an empty banner.
        val legProgress = progress.currentLegProgress()
        val bannerInstructionsList: List<BannerInstructions>? =
            (legProgress?.currentStep()?.bannerInstructions()
                ?.filterIsInstance<BannerInstructions>()
                ?.takeIf { it.isNotEmpty() })
                ?: (legProgress?.previousStep()?.bannerInstructions()
                    ?.filterIsInstance<BannerInstructions>()
                    ?.takeIf { it.isNotEmpty() })

        val firstBannerPrimary = bannerInstructionsList?.firstOrNull()?.primary()

        currentModifier = firstBannerPrimary?.modifier()
        currentModifierType = firstBannerPrimary?.type()
        currentStepInstruction = firstBannerPrimary?.text()
        // val util = RouteUtils()
        // arrived = util.isArrivalEvent(progress) && util.isLastLeg(progress)

        distanceRemaining = progress.distanceRemaining().toFloat()
        this.durationRemaining = durationRemaining ?: progress.durationRemaining()

        // No fallback to another leg's banner: without one there is simply no "then" sign.
        val upcomingPrimary = legProgress?.upComingStep()?.bannerInstructions()
            ?.firstOrNull()?.primary()
        upcomingBannerText = upcomingPrimary?.text()
        upcomingManeuverType = upcomingPrimary?.type()
        upcomingManeuverModifier = upcomingPrimary?.modifier()
        upcomingStepName = roadName(legProgress?.upComingStep())
        followOnStepName = roadName(legProgress?.followOnStep())
        stepIndex = legProgress?.stepIndex()
        distanceTraveled = progress.distanceTraveled().toFloat()
        legIndex = progress.currentLegProgress()?.stepIndex()

        val leg = progress.currentLeg()
        if (leg != null) currentLeg = VietMapRouteLeg(leg)

        currentLegDistanceTraveled = progress.currentLegProgress()?.distanceTraveled()?.toFloat()
        currentLegDistanceRemaining = progress.currentLegProgress()?.distanceRemaining()?.toFloat()
        distanceToNextTurn = progress.stepDistanceRemaining().toFloat()
    }

    /**
     * Name of the road a step drives on, read the way iOS reads it: the road ref is
     * removed from the name and only the first of several `;`-separated names is kept.
     */
    private fun roadName(step: LegStep?): String? {
        if (step == null) return null
        var name = step.name()?.takeIf { it.isNotBlank() } ?: return null
        val ref = step.ref()
        if (ref != null) {
            if (name == ref) return null
            name = name.replace("($ref)", "")
        } else {
            name = name.replace(Regex("\\(.+?\\)$"), "")
        }
        return name.split(";").map { it.trim() }.firstOrNull { it.isNotEmpty() }
    }

    fun toJson(): String {
        return Gson().toJson(toJsonObject())
    }

    private fun toJsonObject(): JsonObject {
        val json = JsonObject()
        addProperty(json, "distanceRemaining", distanceRemaining)
        addProperty(json, "durationRemaining", durationRemaining)
        addProperty(json, "distanceTraveled", distanceTraveled)
        addProperty(json, "legIndex", legIndex)
        addProperty(json, "currentLegDistanceRemaining", currentLegDistanceRemaining)
        addProperty(json, "currentLegDistanceTraveled", currentLegDistanceTraveled)
        addProperty(json, "currentStepInstruction", currentStepInstruction)
        addProperty(json, "distanceToNextTurn", distanceToNextTurn)
        addProperty(json, "currentModifier", currentModifier)
        addProperty(json, "currentModifierType", currentModifierType)
        addProperty(json, "upcomingBannerText", upcomingBannerText)
        addProperty(json, "upcomingManeuverType", upcomingManeuverType)
        addProperty(json, "upcomingManeuverModifier", upcomingManeuverModifier)
        addProperty(json, "upcomingStepName", upcomingStepName)
        addProperty(json, "followOnStepName", followOnStepName)
        addProperty(json, "stepIndex", stepIndex)
        if (currentLeg != null) {
            json.add("currentLeg", currentLeg!!.toJsonObject())
        }
        json.add("location", locationToJsonObject(_location))
        json.add("snappedLocation", locationToJsonObject(_snappedLocation))
        return json
    }

    private fun addProperty(json: JsonObject, prop: String, value: Double?) {
        if (value != null) {
            json.addProperty(prop, value)
        }
    }

    private fun addProperty(json: JsonObject, prop: String, value: Int?) {
        if (value != null) {
            json.addProperty(prop, value)
        }
    }

    private fun locationToJsonObject(location: Location): JsonElement {
        val json = JSONObject()
        json.put("latitude", location.latitude)
        json.put("longitude", location.longitude)
        json.put("provider", location.provider)
        json.put("speed", location.speed)
        json.put("bearing", location.bearing)
        json.put("altitude", location.altitude)
        json.put("accuracy", location.accuracy)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            json.put("speedAccuracyMetersPerSecond", location.speedAccuracyMetersPerSecond)
        }
        val jsonString = json.toString()
        return JsonParser.parseString(jsonString)

    }

    private fun addProperty(json: JsonObject, prop: String, value: String?) {
        if (value?.isNotEmpty() == true) {
            json.addProperty(prop, value)
        }
    }

    private fun addProperty(json: JsonObject, prop: String, value: Float?) {
        if (value != null) {
            json.addProperty(prop, value)
        }
    }
}

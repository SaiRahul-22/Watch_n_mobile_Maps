package com.sairahul.watchmaps.shared

import org.json.JSONArray
import org.json.JSONObject

/** One maneuver of a route. [cumulativeStartMeters] is the distance from the route start to this step. */
data class RouteStep(
    val instruction: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val location: LatLon,
    val type: String = "",
    val modifier: String = "",
    val name: String = "",
    val cumulativeStartMeters: Double = 0.0
)

/** A route sent from the phone to the watch. All points are in travel order. */
data class RouteData(
    val protocol: Int = Wire.PROTOCOL_VERSION,
    val version: Int,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val destinationName: String,
    val destination: LatLon,
    val points: List<LatLon>,
    val steps: List<RouteStep> = emptyList(),
    /** "foot" in this app. OSRM's normal time estimate, not live traffic. */
    val profile: String = "foot"
)

object RouteCodec {
    fun encode(route: RouteData): ByteArray = toJson(route).toString().toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): RouteData? = runCatching {
        fromJson(JSONObject(String(bytes, Charsets.UTF_8)))
    }.getOrNull()

    fun toJson(route: RouteData): JSONObject = JSONObject().apply {
        put("protocol", route.protocol)
        put("version", route.version)
        put("distanceMeters", route.distanceMeters)
        put("durationSeconds", route.durationSeconds)
        put("destinationName", route.destinationName)
        put("destination", JSONArray().put(route.destination.lat).put(route.destination.lon))
        put("profile", route.profile)
        put("points", JSONArray().apply {
            for (p in route.points) put(JSONArray().put(p.lat).put(p.lon))
        })
        put("steps", JSONArray().apply {
            for (s in route.steps) {
                put(JSONObject().apply {
                    put("instruction", s.instruction)
                    put("distanceMeters", s.distanceMeters)
                    put("durationSeconds", s.durationSeconds)
                    put("location", JSONArray().put(s.location.lat).put(s.location.lon))
                    put("type", s.type)
                    put("modifier", s.modifier)
                    put("name", s.name)
                    put("cumulativeStartMeters", s.cumulativeStartMeters)
                })
            }
        })
    }

    fun fromJson(json: JSONObject): RouteData {
        val version = json.optInt("version", 0)
        require(version > 0) { "route version must be positive" }
        val distance = json.getDouble("distanceMeters")
        val duration = json.getDouble("durationSeconds")
        require(distance.isFinite() && distance >= 0.0)
        require(duration.isFinite() && duration >= 0.0)
        val destArray = json.getJSONArray("destination")
        val destination = LatLon(destArray.getDouble(0), destArray.getDouble(1))
        require(destination.isValid)
        val pointsArray = json.getJSONArray("points")
        val points = ArrayList<LatLon>(pointsArray.length())
        for (i in 0 until pointsArray.length()) {
            val a = pointsArray.getJSONArray(i)
            val p = LatLon(a.getDouble(0), a.getDouble(1))
            require(p.isValid)
            points += p
        }
        require(points.size >= 2) { "route needs at least two points" }
        val steps = ArrayList<RouteStep>()
        val stepsArray = json.optJSONArray("steps") ?: JSONArray()
        for (i in 0 until stepsArray.length()) {
            val s = stepsArray.getJSONObject(i)
            val loc = s.getJSONArray("location")
            val location = LatLon(loc.getDouble(0), loc.getDouble(1))
            require(location.isValid)
            steps += RouteStep(
                instruction = s.optString("instruction"),
                distanceMeters = s.optDouble("distanceMeters", 0.0).coerceAtLeast(0.0),
                durationSeconds = s.optDouble("durationSeconds", 0.0).coerceAtLeast(0.0),
                location = location,
                type = s.optString("type"),
                modifier = s.optString("modifier"),
                name = s.optString("name"),
                cumulativeStartMeters = s.optDouble("cumulativeStartMeters", 0.0).coerceAtLeast(0.0)
            )
        }
        return RouteData(
            protocol = json.optInt("protocol", Wire.PROTOCOL_VERSION),
            version = version,
            distanceMeters = distance,
            durationSeconds = duration,
            destinationName = json.optString("destinationName", "Destination"),
            destination = destination,
            points = points,
            steps = steps,
            profile = json.optString("profile", "foot")
        )
    }
}

/** Result of projecting the current position onto the route polyline. */
data class RouteProgress(
    val distanceFromRouteMeters: Double,
    val distanceAlongRouteMeters: Double,
    val nearestPoint: LatLon,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val nextTurnText: String?,
    val nextTurnDistanceMeters: Double?,
    val nextTurnType: String = "",
    val nextTurnModifier: String = "",
    val nextTurnName: String = "",
    /** The maneuver after the next one, for a "Then ..." line. Null when none is left. */
    val thenTurnText: String? = null,
    val thenTurnModifier: String? = null,
    /** Compass bearing of the route segment at the projected position. 0 = north. */
    val travelBearingDegrees: Float = 0f
)

object RouteProjector {
    private const val EARTH_RADIUS_METERS = 6_371_008.8

    /**
     * Projects [point] onto the route and returns how far the point is from the route,
     * how far it has travelled along it, the remaining distance and time, and the next turn.
     * Uses a local flat projection, accurate enough for walking distances.
     */
    fun progress(point: LatLon, route: RouteData): RouteProgress {
        val pts = route.points
        require(pts.size >= 2) { "route needs at least two points" }
        val cosLat = Math.cos(Math.toRadians(point.lat))
        val rad = Math.PI / 180.0
        fun localX(p: LatLon): Double = (p.lon - point.lon) * rad * cosLat * EARTH_RADIUS_METERS
        fun localY(p: LatLon): Double = (p.lat - point.lat) * rad * EARTH_RADIUS_METERS

        var bestDistSq = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestLat = pts[0].lat
        var bestLon = pts[0].lon
        var bestBearing = bearingDegrees(pts[0], pts[1])
        var cumulative = 0.0

        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            val ax = localX(a)
            val ay = localY(a)
            val bx = localX(b)
            val by = localY(b)
            val dx = bx - ax
            val dy = by - ay
            val segLenSq = dx * dx + dy * dy
            val segLen = Math.sqrt(segLenSq)
            var t = 0.0
            if (segLenSq > 1e-9) {
                t = (-(ax * dx + ay * dy) / segLenSq).coerceIn(0.0, 1.0)
            }
            val px = ax + t * dx
            val py = ay + t * dy
            val distSq = px * px + py * py
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestAlong = cumulative + t * segLen
                bestLat = a.lat + (b.lat - a.lat) * t
                bestLon = a.lon + (b.lon - a.lon) * t
                if (segLen > 1e-6) bestBearing = bearingDegrees(a, b)
            }
            cumulative += segLen
        }

        val geometryTotal = cumulative
        val fraction = if (geometryTotal > 0.0) (bestAlong / geometryTotal).coerceIn(0.0, 1.0) else 0.0
        val remainingMeters = route.distanceMeters * (1.0 - fraction)
        val remainingSeconds = route.durationSeconds * (1.0 - fraction)
        val nextStep = nextStep(bestAlong, route.steps)
        val nextText: String
        val nextDist: Double
        if (nextStep == null) {
            nextText = "Follow the route"
            nextDist = remainingMeters
        } else {
            nextText = nextStep.instruction
            nextDist = (nextStep.cumulativeStartMeters - bestAlong).coerceAtLeast(0.0)
        }
        val thenStep = nextStep?.let { step ->
            val index = route.steps.indexOf(step)
            if (index >= 0) route.steps.getOrNull(index + 1) else null
        }

        return RouteProgress(
            distanceFromRouteMeters = Math.sqrt(bestDistSq),
            distanceAlongRouteMeters = bestAlong,
            nearestPoint = LatLon(bestLat, bestLon),
            remainingMeters = remainingMeters.coerceAtLeast(0.0),
            remainingSeconds = remainingSeconds.coerceAtLeast(0.0),
            nextTurnText = nextText,
            nextTurnDistanceMeters = nextDist,
            nextTurnType = nextStep?.type.orEmpty(),
            nextTurnModifier = nextStep?.modifier.orEmpty(),
            nextTurnName = nextStep?.name.orEmpty(),
            thenTurnText = thenStep?.instruction,
            thenTurnModifier = thenStep?.modifier,
            travelBearingDegrees = bestBearing
        )
    }

    /** The next maneuver after [alongMeters]. The departure step is never a "next turn". */
    internal fun nextStep(alongMeters: Double, steps: List<RouteStep>): RouteStep? {
        if (steps.isEmpty()) return null
        val candidates = steps.filterIndexed { index, step -> !(index == 0 && step.type == "depart") }
        if (candidates.isEmpty()) return steps.last()
        val next = candidates.firstOrNull { it.cumulativeStartMeters > alongMeters + 5.0 }
        return next ?: steps.last()
    }
}

enum class NavAction { NONE, REROUTE, ARRIVE }

/**
 * Pure decision logic for "keep going", "re-route" and "arrived".
 * Re-routing waits for a cooldown so a bad GPS fix cannot spam the routing server.
 */
object RerouteDecider {
    const val OFF_ROUTE_METERS = 30.0
    const val REROUTE_COOLDOWN_MS = 10_000L
    const val ARRIVAL_METERS = 25.0

    fun decide(
        navigating: Boolean,
        distanceToDestinationMeters: Double,
        distanceFromRouteMeters: Double,
        nowMs: Long,
        lastRerouteAtMs: Long,
        requestInFlight: Boolean
    ): NavAction {
        if (!navigating) return NavAction.NONE
        if (distanceToDestinationMeters <= ARRIVAL_METERS) return NavAction.ARRIVE
        if (requestInFlight) return NavAction.NONE
        val cooldownPassed = nowMs - lastRerouteAtMs >= REROUTE_COOLDOWN_MS
        if (distanceFromRouteMeters > OFF_ROUTE_METERS && cooldownPassed) return NavAction.REROUTE
        return NavAction.NONE
    }
}

package com.sairahul.watchmaps.shared

import org.json.JSONObject
import java.util.Locale

/**
 * Parses a response from an OSRM-compatible routing server into [RouteData].
 * Works with walking, cycling and driving profiles because the URL carries the profile.
 */
object OsrmRouteParser {
    fun parse(
        jsonText: String,
        destinationName: String,
        version: Int,
        profile: String = "foot",
        fallbackStart: LatLon? = null
    ): RouteData? {
        if (version <= 0) return null
        return runCatching {
            val root = JSONObject(jsonText)
            if (root.optString("code") != "Ok") return null
            val routes = root.getJSONArray("routes")
            if (routes.length() == 0) return null
            val first = routes.getJSONObject(0)
            val distance = first.getDouble("distance")
            val duration = first.getDouble("duration")
            if (!distance.isFinite() || distance < 0 || !duration.isFinite() || duration < 0) return null
            val geometry = first.getJSONObject("geometry")
            val coords = geometry.getJSONArray("coordinates")
            val points = ArrayList<LatLon>(coords.length())
            for (i in 0 until coords.length()) {
                val c = coords.getJSONArray(i)
                val p = LatLon(c.getDouble(1), c.getDouble(0))
                if (p.isValid) points += p
            }
            if (points.size < 2) return null
            val destination = points.last()

            val steps = ArrayList<RouteStep>()
            var stepDistance = 0.0
            val legs = first.optJSONArray("legs")
            if (legs != null && legs.length() > 0) {
                val legSteps = legs.getJSONObject(0).optJSONArray("steps")
                if (legSteps != null) {
                    for (i in 0 until legSteps.length()) {
                        val step = legSteps.getJSONObject(i)
                        val maneuver = step.optJSONObject("maneuver") ?: JSONObject()
                        val loc = maneuver.optJSONArray("location")
                        val location = if (loc != null && loc.length() >= 2) {
                            LatLon(loc.getDouble(1), loc.getDouble(0))
                        } else {
                            if (steps.isEmpty()) points.first() else points.last()
                        }
                        val type = maneuver.optString("type", "")
                        val modifier = maneuver.optString("modifier", "")
                        val name = step.optString("name", "")
                        val exit = maneuver.optInt("exit", 0)
                        val stepDist = step.optDouble("distance", 0.0).coerceAtLeast(0.0)
                        val stepDur = step.optDouble("duration", 0.0).coerceAtLeast(0.0)
                        steps += RouteStep(
                            instruction = instructionFor(type, modifier, name, exit),
                            distanceMeters = stepDist,
                            durationSeconds = stepDur,
                            location = location,
                            type = type,
                            modifier = modifier,
                            name = name,
                            cumulativeStartMeters = stepDistance
                        )
                        stepDistance += stepDist
                    }
                }
            }

            if (steps.isEmpty()) {
                val start = points.first()
                steps += RouteStep(
                    instruction = "Follow the route",
                    distanceMeters = distance,
                    durationSeconds = duration,
                    location = start,
                    type = "depart",
                    cumulativeStartMeters = 0.0
                )
                steps += RouteStep(
                    instruction = "Arrive at destination",
                    distanceMeters = 0.0,
                    durationSeconds = 0.0,
                    location = destination,
                    type = "arrive",
                    cumulativeStartMeters = distance
                )
            }

            RouteData(
                version = version,
                distanceMeters = distance,
                durationSeconds = duration,
                destinationName = destinationName.ifBlank { "Destination" },
                destination = destination,
                points = points,
                steps = steps,
                profile = profile
            )
        }.getOrNull()
    }

    /** Turns an OSRM maneuver into a short instruction suitable for a tiny watch screen. */
    fun instructionFor(type: String, modifier: String, name: String, exit: Int = 0): String {
        val mod = when (modifier) {
            "uturn" -> "a U-turn"
            "sharp right" -> "sharp right"
            "sharp left" -> "sharp left"
            "slight right" -> "slight right"
            "slight left" -> "slight left"
            "straight" -> "straight"
            "" -> ""
            else -> modifier
        }
        val road = name.trim()
        fun onto(prefix: String): String = if (road.isEmpty()) prefix else "$prefix onto $road"

        val raw = when (type) {
            "depart" -> when {
                modifier == "straight" && road.isNotEmpty() -> "Start on $road"
                modifier == "straight" -> "Start"
                road.isEmpty() && mod.isNotEmpty() -> "Head $mod"
                road.isEmpty() -> "Start"
                mod.isNotEmpty() -> "Head $mod on $road"
                else -> "Start on $road"
            }
            "arrive" -> "Arrive at destination"
            "turn" -> when {
                modifier == "uturn" -> onto("Make a U-turn")
                mod.isEmpty() -> onto("Turn")
                else -> onto("Turn $mod")
            }
            "new name" -> onto("Continue")
            "continue" -> when {
                modifier == "uturn" -> onto("Make a U-turn")
                mod.isEmpty() -> onto("Continue")
                else -> onto("Continue $mod")
            }
            "merge" -> if (mod.isEmpty()) onto("Merge") else onto("Merge $mod")
            "fork" -> if (mod.isEmpty()) onto("Keep going") else onto("Keep $mod")
            "roundabout", "rotary" -> {
                val base = if (exit > 0) "At the roundabout, take exit $exit" else "At the roundabout, continue"
                if (road.isEmpty()) base else "$base onto $road"
            }
            "exit roundabout", "exit rotary" -> onto("Exit the roundabout")
            "end of road" -> if (mod.isEmpty()) onto("Continue") else onto("At the end of the road, turn $mod")
            "on ramp" -> onto("Take the ramp")
            "off ramp" -> onto("Take the exit")
            "notification" -> if (road.isEmpty()) "Continue" else "Continue on $road"
            else -> if (mod.isEmpty()) onto("Continue") else onto("Continue $mod")
        }
        return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }
}

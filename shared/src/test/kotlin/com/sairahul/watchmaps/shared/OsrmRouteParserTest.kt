package com.sairahul.watchmaps.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsrmRouteParserTest {
    private val sampleJson = """
        {
          "code": "Ok",
          "routes": [
            {
              "distance": 530.0,
              "duration": 390.0,
              "geometry": {
                "type": "LineString",
                "coordinates": [
                  [13.3777, 52.5163],
                  [13.3800, 52.5180],
                  [13.3850, 52.5200],
                  [13.3900, 52.5210]
                ]
              },
              "legs": [
                {
                  "steps": [
                    {
                      "distance": 120.0, "duration": 90.0, "name": "Main Street",
                      "maneuver": {"type": "depart", "modifier": "north", "location": [13.3777, 52.5163]}
                    },
                    {
                      "distance": 210.0, "duration": 150.0, "name": "Second Ave",
                      "maneuver": {"type": "turn", "modifier": "right", "location": [13.3800, 52.5180]}
                    },
                    {
                      "distance": 150.0, "duration": 110.0, "name": "Ring Road",
                      "maneuver": {"type": "roundabout", "modifier": "straight", "exit": 2, "location": [13.3850, 52.5200]}
                    },
                    {
                      "distance": 50.0, "duration": 40.0, "name": "",
                      "maneuver": {"type": "arrive", "modifier": "right", "location": [13.3900, 52.5210]}
                    }
                  ]
                }
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesOsrmRouteWithSteps() {
        val route = OsrmRouteParser.parse(sampleJson, "Museum", version = 5, profile = "foot")
        assertNotNull(route)
        route!!
        assertEquals(5, route.version)
        assertEquals(530.0, route.distanceMeters, 0.0)
        assertEquals(390.0, route.durationSeconds, 0.0)
        assertEquals("Museum", route.destinationName)
        assertEquals("foot", route.profile)
        assertEquals(LatLon(52.5163, 13.3777), route.points.first())
        assertEquals(LatLon(52.5210, 13.3900), route.points.last())
        assertEquals(LatLon(52.5210, 13.3900), route.destination)
        assertEquals(4, route.points.size)
        assertEquals(4, route.steps.size)
        assertEquals("Head north on Main Street", route.steps[0].instruction)
        assertEquals("Turn right onto Second Ave", route.steps[1].instruction)
        assertEquals("At the roundabout, take exit 2 onto Ring Road", route.steps[2].instruction)
        assertEquals("Arrive at destination", route.steps[3].instruction)
        assertEquals(listOf(0.0, 120.0, 330.0, 480.0), route.steps.map { it.cumulativeStartMeters })
        assertEquals("depart", route.steps[0].type)
        assertEquals("turn", route.steps[1].type)
        assertEquals("right", route.steps[1].modifier)
        assertEquals(LatLon(52.5180, 13.3800), route.steps[1].location)

        // The parsed route must survive the channel codec unchanged.
        assertEquals(route, RouteCodec.decode(RouteCodec.encode(route)))
    }

    @Test
    fun noStepsGivesFallbackSteps() {
        val json = """
            {"code":"Ok","routes":[{"distance":1000.0,"duration":700.0,
            "geometry":{"coordinates":[[13.0,52.0],[13.01,52.01]]},"legs":[{"steps":[]}]}]}
        """.trimIndent()
        val route = OsrmRouteParser.parse(json, "", version = 1)
        assertNotNull(route)
        route!!
        assertEquals("Destination", route.destinationName)
        assertEquals(2, route.steps.size)
        assertEquals("depart", route.steps[0].type)
        assertEquals("arrive", route.steps[1].type)
        assertEquals(1000.0, route.steps[1].cumulativeStartMeters, 0.0)
    }

    @Test
    fun rejectsBadResponses() {
        assertNull(OsrmRouteParser.parse("", "X", 1))
        assertNull(OsrmRouteParser.parse("not json", "X", 1))
        assertNull(OsrmRouteParser.parse("{\"code\":\"NoRoute\",\"routes\":[]}", "X", 1))
        assertNull(OsrmRouteParser.parse("{\"code\":\"Ok\",\"routes\":[]}", "X", 1))
        assertNull(OsrmRouteParser.parse(sampleJson, "X", 0))
        val onePoint = """{"code":"Ok","routes":[{"distance":1,"duration":1,"geometry":{"coordinates":[[13.0,52.0]]}}]}"""
        assertNull(OsrmRouteParser.parse(onePoint, "X", 1))
        val negative = """{"code":"Ok","routes":[{"distance":-5,"duration":1,"geometry":{"coordinates":[[13.0,52.0],[13.1,52.1]]}}]}"""
        assertNull(OsrmRouteParser.parse(negative, "X", 1))
    }

    @Test
    fun instructionsHandleCommonManeuvers() {
        assertEquals("Turn left onto Oak Lane", OsrmRouteParser.instructionFor("turn", "left", "Oak Lane"))
        assertEquals("Turn slight right", OsrmRouteParser.instructionFor("turn", "slight right", ""))
        assertEquals("Make a U-turn onto Elm Road", OsrmRouteParser.instructionFor("turn", "uturn", "Elm Road"))
        assertEquals("Continue onto High Street", OsrmRouteParser.instructionFor("new name", "straight", "High Street"))
        assertEquals("Keep left onto A1", OsrmRouteParser.instructionFor("fork", "left", "A1"))
        assertEquals("Take the ramp onto A1", OsrmRouteParser.instructionFor("on ramp", "right", "A1"))
        assertEquals("At the end of the road, turn right onto Park Road", OsrmRouteParser.instructionFor("end of road", "right", "Park Road"))
        assertEquals("Merge left onto Motorway", OsrmRouteParser.instructionFor("merge", "left", "Motorway"))
        assertEquals("Start on Market Street", OsrmRouteParser.instructionFor("depart", "straight", "Market Street"))
        assertEquals("Arrive at destination", OsrmRouteParser.instructionFor("arrive", "left", "Whatever"))
        assertEquals("Continue", OsrmRouteParser.instructionFor("notification", "", ""))
        assertTrue(OsrmRouteParser.instructionFor("turn", "left", "Oak Lane").startsWith("Turn"))
    }
}

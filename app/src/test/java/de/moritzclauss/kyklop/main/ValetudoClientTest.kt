// Unit tests for the Valetudo API client.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Tests the client against a simulated Valetudo server. */
class ValetudoClientTest {
    private val server = MockWebServer()
    private val client = ValetudoClient()
    private lateinit var configuration: RobotConfiguration

    @Before
    fun setUp() {
        server.start()
        configuration = RobotConfiguration(server.url("/").toString(), "", "")
    }

    @After
    fun tearDown() = server.close()

    private fun respond(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun parsesSnapshot() = runTest {
        respond(
            """
            [
              {"__class":"StatusStateAttribute","value":"docked","flag":"none"},
              {"__class":"BatteryStateAttribute","level":120,"flag":"charging"},
              {"__class":"PresetSelectionStateAttribute","type":"fan_speed","value":"max"},
              {"__class":"DockStatusStateAttribute","value":"idle"},
              {"__class":"AttachmentStateAttribute","type":"mop","attached":true},
              {"__class":"UnknownAttribute","something":[1,2]}
            ]
            """,
        )
        val snapshot = client.fetchSnapshot(configuration)
        assertEquals(100, snapshot.batteryLevel)
        assertEquals("docked", snapshot.status)
        assertEquals("charging", snapshot.batteryState)
        assertEquals(mapOf("fan_speed" to "max"), snapshot.selectedPresets)
        assertEquals("idle", snapshot.dockStatus)
        assertTrue(snapshot.mopAttached)
        assertEquals("/api/v2/robot/state/attributes", server.takeRequest().url.encodedPath)
    }

    @Test(expected = ValetudoConnectionError.MissingBatteryState::class)
    fun requiresBattery() = runTest {
        respond("""[{"__class":"StatusStateAttribute","value":"idle"}]""")
        client.fetchSnapshot(configuration)
    }

    @Test(expected = ValetudoConnectionError.AuthenticationRequired::class)
    fun mapsUnauthorized() = runTest {
        respond("", code = 401)
        client.fetchCapabilities(configuration)
    }

    @Test
    fun mapsServerError() = runTest {
        respond("", code = 500)
        val error = runCatching { client.fetchCapabilities(configuration) }.exceptionOrNull()
        assertEquals(500, (error as ValetudoConnectionError.ServerError).statusCode)
    }

    @Test
    fun sortsTimersAndStripsPresetsWhenSaving() = runTest {
        respond(
            """
            {
              "b":{"id":"b","enabled":true,"dow":[1],"hour":9,"minute":0,"action":{"type":"full_cleanup","params":{}},"pre_actions":[]},
              "a":{"id":"a","enabled":false,"dow":[2],"hour":7,"minute":30,"action":{"type":"segment_cleanup","params":{"segment_ids":["1"],"iterations":2}},"pre_actions":[]}
            }
            """,
        )
        val timers = client.fetchTimers(configuration)
        assertEquals(listOf("a", "b"), timers.map { it.id })
        server.takeRequest()

        respond("")
        val timer = timers[1].copy(
            action = RobotTimerAction("full_cleanup", RobotTimerActionParameters(segmentIds = listOf("1"), fanSpeed = "max")),
        )
        client.saveTimer(timer, isNew = false, configuration)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/v2/timers/b", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals(JsonObject(emptyMap()), body["action"]!!.jsonObject["params"])
        assertNull(body["label"])
    }

    @Test
    fun readsEventsAsObjectOrList() = runTest {
        val event = """{"__class":"ErrorStateValetudoEvent","id":"1","timestamp":"2026-11-18T10:00:00.000Z","processed":false}"""
        respond("""{"1":$event}""")
        assertEquals("1", client.fetchEvents(configuration).single().id)
        respond("[$event]")
        val parsed = client.fetchEvents(configuration).single()
        assertEquals(2026, parsed.date!!.atZone(java.time.ZoneOffset.UTC).year)
    }

    @Test
    fun fillsMissingQuirkFields() = runTest {
        respond("""[{"id":"q1","options":["on","off"]}]""")
        val quirk = client.fetchQuirks(configuration).single()
        assertEquals("q1", quirk.title)
        assertEquals("", quirk.description)
        assertEquals(listOf("on", "off"), quirk.options)
    }

    @Test
    fun decodesOptionValues() = runTest {
        respond("""{"enabled":true,"level":2,"mode":"auto"}""")
        val state = client.fetchRobotOptionState("SomeCapability", configuration)
        assertEquals(RobotOptionValue.BooleanValue(true), state["enabled"])
        assertEquals(2.0, state["level"]!!.doubleValue)
        assertEquals("auto", state["mode"]!!.rawValue)
    }

    @Test
    fun startsSegmentCleaningWithValetudoFieldNames() = runTest {
        respond("")
        client.cleanSegments(listOf("3", "5"), iterations = 2, configuration)
        val body = server.takeRequest().body!!.utf8()
        assertEquals("""{"action":"start_segment_action","segment_ids":["3","5"],"iterations":2}""", body)
    }

    @Test
    fun startsZoneCleaningWithTheCleanAction() = runTest {
        respond("")
        val zone = CleaningZone(
            CleaningZonePoints(
                pA = MapCoordinate(100.0, 200.0),
                pB = MapCoordinate(300.0, 200.0),
                pC = MapCoordinate(300.0, 400.0),
                pD = MapCoordinate(100.0, 400.0),
            ),
        )
        client.cleanZone(zone, iterations = 1, configuration)
        val request = server.takeRequest()
        assertEquals("/api/v2/robot/capabilities/ZoneCleaningCapability", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        // Valetudo answers any other action with HTTP 400.
        assertEquals("\"clean\"", body["action"].toString())
        assertEquals(1, body["zones"]!!.jsonArray.size)
        assertEquals("1", body["iterations"].toString())
    }

    @Test
    fun readsAndWritesDoNotDisturbWithoutValetudoMetadata() = runTest {
        respond("""{"__class":"ValetudoDNDConfiguration","metaData":{},"enabled":true,"start":{"hour":22,"minute":0},"end":{"hour":8,"minute":15}}""")
        val dnd = client.fetchDoNotDisturb(configuration)
        assertEquals(DoNotDisturbConfiguration(true, DoNotDisturbConfiguration.Time(22, 0), DoNotDisturbConfiguration.Time(8, 15)), dnd)
        server.takeRequest()

        respond("")
        client.setDoNotDisturb(dnd.copy(enabled = false), configuration)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("""{"enabled":false,"start":{"hour":22,"minute":0},"end":{"hour":8,"minute":15}}""", request.body!!.utf8())
    }
}

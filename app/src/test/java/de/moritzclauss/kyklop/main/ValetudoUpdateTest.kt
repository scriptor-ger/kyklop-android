// Unit tests for the Valetudo update check via the robot's updater.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import de.moritzclauss.kyklop.R
import java.util.UUID
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ValetudoUpdateTest {
    private fun snapshot(status: String) = RobotSnapshot(
        batteryLevel = 80,
        status = status,
        statusFlag = null,
        batteryState = "charging",
        selectedPresets = emptyMap(),
        dockStatus = "idle",
        dockComponents = emptyList(),
        mopAttached = false,
    )

    private fun json(body: String) = MockResponse.Builder().code(200).body(body).build()

    @Test
    fun searchOutsideTheDockExplainsItselfWithoutAskingTheRobot() = runTest {
        val server = MockWebServer().apply { start() }
        val connection = RobotConnection(UUID.randomUUID(), RobotConfiguration(server.url("/").toString(), "", ""), AppDefaults.inMemory(), this)
        connection.setPreviewState(snapshot = snapshot("cleaning"))

        connection.checkForValetudoUpdate()

        assertEquals(UiText.Resource(R.string.updater_error_notDocked), connection.updaterErrorMessage)
        assertEquals(0, server.requestCount)
        server.close()
    }

    @Test
    fun searchAsksTheRobotsUpdaterAndKeepsTheFoundVersion() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(json("""{"__class":"ValetudoUpdaterIdleState","busy":false}"""))
        server.enqueue(json(""))
        server.enqueue(json("""{"__class":"ValetudoUpdaterApprovalPendingState","busy":false,"version":"2026.12.0","changelog":"Neu"}"""))
        val connection = RobotConnection(UUID.randomUUID(), RobotConfiguration(server.url("/").toString(), "", ""), AppDefaults.inMemory(), this)
        connection.setPreviewState(snapshot = snapshot("docked"))

        connection.checkForValetudoUpdate()

        assertNull(connection.updaterErrorMessage)
        assertEquals("2026.12.0", connection.nextValetudoVersion)
        assertEquals("Neu", connection.nextValetudoChangelog)
        assertEquals("PUT", server.takeRequest().let { server.takeRequest() }.method)
        server.close()
    }

    @Test
    fun automaticSearchIsOffByDefault() = runTest {
        val server = MockWebServer().apply { start() }
        val connection = RobotConnection(UUID.randomUUID(), RobotConfiguration(server.url("/").toString(), "", ""), AppDefaults.inMemory(), this)
        connection.setPreviewState(snapshot = snapshot("docked"))

        assertFalse(connection.isAutomaticUpdateCheckEnabled)
        connection.checkForValetudoUpdateIfNeeded()

        assertEquals(0, server.requestCount)
        server.close()
    }
}

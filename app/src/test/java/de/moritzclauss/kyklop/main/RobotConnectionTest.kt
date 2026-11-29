// Unit tests for how command errors affect the connection state.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import java.util.UUID
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RobotConnectionTest {
    @Test
    fun connectionFailureDuringCommandMarksRobotAsDisconnected() = runTest {
        // A port nobody listens on: the connection fails immediately.
        val server = MockWebServer().apply { start() }
        val address = server.url("/").toString()
        server.close()
        val connection = RobotConnection(UUID.randomUUID(), RobotConfiguration(address, "", ""), AppDefaults.inMemory(), this)

        connection.perform("start", "BasicControlCapability")

        assertEquals(UiText.Resource(de.moritzclauss.kyklop.R.string.error_connection_homeNetwork), connection.commandErrorMessage)
        assertNotNull(connection.errorMessage)
    }

    @Test
    fun serverErrorDuringCommandKeepsRobotConnected() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse.Builder().code(500).build())
        val connection = RobotConnection(UUID.randomUUID(), RobotConfiguration(server.url("/").toString(), "", ""), AppDefaults.inMemory(), this)

        connection.perform("start", "BasicControlCapability")

        assertNotNull(connection.commandErrorMessage)
        assertNull(connection.errorMessage)
        server.close()
    }
}

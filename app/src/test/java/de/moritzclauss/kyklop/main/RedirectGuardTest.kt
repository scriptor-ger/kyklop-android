// Unit tests for redirect handling and the rejection of credentials in robot addresses.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RedirectGuardTest {
    private fun redirect(location: String) = MockResponse.Builder().code(302).addHeader("Location", location).build()

    @Test
    fun followsRedirectsOnTheSameHost() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(redirect("/api/v2/other"))
        server.enqueue(MockResponse.Builder().code(200).body("ok").build())
        val configuration = RobotConfiguration(server.url("/").toString(), "user", "secret")

        val body = ValetudoHTTP.send(ValetudoHTTP.request("api/v2/robot", configuration))

        assertEquals("ok", body)
        assertEquals(2, server.requestCount)
        server.close()
    }

    @Test
    fun doesNotFollowRedirectsToAnotherHost() = runTest {
        val server = MockWebServer().apply { start() }
        val foreign = MockWebServer().apply { start() }
        // The same machine under a different name counts as a foreign host.
        val otherName = if (server.hostName == "localhost") "127.0.0.1" else "localhost"
        server.enqueue(redirect(foreign.url("/steal").newBuilder().host(otherName).build().toString()))
        val configuration = RobotConfiguration(server.url("/").toString(), "user", "secret")

        val result = runCatching { ValetudoHTTP.send(ValetudoHTTP.request("api/v2/robot", configuration)) }

        assertTrue(result.isFailure)
        assertEquals(0, foreign.requestCount)
        server.close()
        foreign.close()
    }

    @Test
    fun rejectsCredentialsInTheAddress() {
        assertFalse(RobotConfiguration("http://user:pass@192.168.1.50", "", "").isAddressValid)
        assertTrue(RobotConfiguration("http://192.168.1.50", "user", "pass").isAddressValid)
    }
}

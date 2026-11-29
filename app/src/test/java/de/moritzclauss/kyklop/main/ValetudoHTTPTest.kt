// Unit tests for URL building and authentication headers of Valetudo requests.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ValetudoHTTPTest {
    private fun url(address: String) =
        ValetudoHTTP.url("api/v2/robot", RobotConfiguration(address, "", "")).toString()

    @Test
    fun addsSchemeToBareAddress() {
        assertEquals("http://192.168.1.50/api/v2/robot", url(" 192.168.1.50 "))
    }

    @Test
    fun keepsPortAndBasePath() {
        assertEquals("https://robot.local:8443/valetudo/api/v2/robot", url("https://robot.local:8443/valetudo/"))
        assertEquals("http://robot/api/v2/robot", url("http://robot/"))
    }

    @Test(expected = ValetudoConnectionError.InvalidAddress::class)
    fun rejectsOtherSchemes() {
        url("ftp://robot")
    }

    @Test(expected = ValetudoConnectionError.InvalidAddress::class)
    fun rejectsEmptyAddress() {
        url("  ")
    }

    @Test
    fun addsBasicAuthOnlyWithCredentials() {
        val withoutCredentials = ValetudoHTTP.request("api", RobotConfiguration("robot", "", ""))
        assertNull(withoutCredentials.header("Authorization"))
        val withCredentials = ValetudoHTTP.request("api", RobotConfiguration("robot", "user", "pässword"))
        assertEquals("Basic dXNlcjpww6Rzc3dvcmQ=", withCredentials.header("Authorization"))
    }
}

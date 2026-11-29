// Unit tests for the robot store: adding, matching, removing robots and the settings key format.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stores without encryption, because the Android Keystore is not available in JVM tests. */
private object PlainCipher : SecretCipher {
    override fun encrypt(plain: ByteArray) = plain
    override fun decrypt(encrypted: ByteArray) = encrypted
}

class RobotStoreTest {
    private val defaults = AppDefaults.inMemory()
    private val credentials = CredentialStore(AppDefaults.inMemory(), PlainCipher)

    private fun store() = RobotStore(defaults, credentials)

    @Test
    fun treatsEquivalentAddressesAsSameEndpoint() {
        assertEquals(RobotStore.endpoint("http://Robot"), RobotStore.endpoint("robot:80/"))
        assertEquals("robot:443", RobotStore.endpoint("https://robot"))
        assertNull(RobotStore.endpoint("ftp://robot"))
    }

    @Test
    fun addsSelectsAndPersistsRobots() {
        val store = store()
        assertFalse(store.hasCompletedOnboarding)
        store.addRobot(NewRobot(RobotConfiguration("192.168.1.50", "user", "secret"), "Küche", "abc"))

        val reloaded = store()
        val robot = reloaded.selectedRobot!!
        assertTrue(reloaded.hasCompletedOnboarding)
        assertEquals("192.168.1.50", robot.address)
        assertEquals("secret", reloaded.configuration(robot).password)
        assertEquals(UiText.Raw("Küche"), reloaded.title(robot))
    }

    @Test
    fun matchesByValetudoIDAndDetectsChangedAddress() {
        val store = store()
        store.addRobot(NewRobot(RobotConfiguration("192.168.1.50", "", ""), "", "abc"))
        val moved = store.match(DiscoveredRobot(id = "x", valetudoID = "abc", address = "http://192.168.1.77"))!!
        assertFalse(moved.addressMatches)
        val byAddress = store.match(DiscoveredRobot(id = "y", address = "http://192.168.1.50"))!!
        assertTrue(byAddress.addressMatches)
    }

    @Test
    fun removingRobotDeletesItsSettingsAndSelectsNext() {
        val store = store()
        store.addRobot(NewRobot(RobotConfiguration("first", "", "pw"), "Eins"))
        val first = store.selectedRobot!!
        store.addRobot(NewRobot(RobotConfiguration("second", "", ""), "Zwei"))
        store.select(first.id)
        store.removeRobot(first.id)

        assertEquals("second", store.selectedRobot!!.address)
        assertNull(defaults.string(RobotDefaultsKey.CustomName.key(first.id)))
        assertEquals("", credentials.loadPassword(first.id))
    }

    @Test
    fun usesSameKeyFormatAsIOS() {
        val id = java.util.UUID.fromString("e621e1f8-c36c-495a-93fc-0c247a3e6e5f")
        assertEquals("hiddenSegmentIDs.E621E1F8-C36C-495A-93FC-0C247A3E6E5F", RobotDefaultsKey.HiddenSegments.key(id))
    }
}

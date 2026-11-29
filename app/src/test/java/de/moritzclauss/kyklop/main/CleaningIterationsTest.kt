// Unit tests for pass limits, the persisted cleaning selection and Do Not Disturb time conversion.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import de.moritzclauss.kyklop.karte.MapSelectionMode
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleaningIterationsTest {
    private val configuration = RobotConfiguration("http://robot.local", "", "")

    @Test
    fun limitsIterationsPerSelectionMode() = runTest {
        val connection = RobotConnection(UUID.randomUUID(), configuration, AppDefaults.inMemory(), this)
        connection.setPreviewState(
            snapshot = null,
            controls = RobotControls.empty.copy(maxSegmentIterations = 3, maxZoneIterations = 2),
        )
        connection.cleaningIterations = 3

        assertEquals(3, connection.cleaningIterations(MapSelectionMode.Rooms))
        assertEquals(2, connection.cleaningIterations(MapSelectionMode.Zone))
        assertEquals(1, connection.cleaningIterations(MapSelectionMode.Point))
    }

    @Test
    fun keepsSelectionAndIterationsPerRobotAndDropsStaleRooms() = runTest {
        val defaults = AppDefaults.inMemory()
        val robotID = UUID.randomUUID()
        val first = RobotConnection(robotID, configuration, defaults, this)
        first.selectedSegmentIDs = setOf("1", "2")
        first.cleaningIterations = 2

        val restored = RobotConnection(robotID, configuration, defaults, this)
        assertEquals(setOf("1", "2"), restored.selectedSegmentIDs)
        assertEquals(2, restored.cleaningIterations)

        // After joining, room 2 no longer exists.
        restored.setPreviewState(snapshot = null, segments = listOf(RobotSegment("1", "Küche")))
        assertEquals(setOf("1"), restored.selectedSegmentIDs)

        val other = RobotConnection(UUID.randomUUID(), configuration, defaults, this)
        assertTrue(other.selectedSegmentIDs.isEmpty())
        assertEquals(1, other.cleaningIterations)
    }

    @Test
    fun convertsDoNotDisturbBetweenUTCAndLocalTime() {
        val utc = DoNotDisturbConfiguration(true, DoNotDisturbConfiguration.Time(21, 30), DoNotDisturbConfiguration.Time(5, 0))
        val local = utc.convertedFromUTCToLocal(offsetMinutes = 120)
        assertEquals(DoNotDisturbConfiguration.Time(23, 30), local.start)
        assertEquals(DoNotDisturbConfiguration.Time(7, 0), local.end)
        assertEquals(utc, local.convertedFromLocalToUTC(offsetMinutes = 120))
        assertEquals(DoNotDisturbConfiguration.Time(19, 30), utc.convertedFromUTCToLocal(offsetMinutes = -120).start)
        assertTrue(local.endsNextDay)
        assertFalse(local.copy(start = DoNotDisturbConfiguration.Time(1, 0)).endsNextDay)
    }
}

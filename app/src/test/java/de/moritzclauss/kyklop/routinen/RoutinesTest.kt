// Unit tests for routines: weekday summaries, time zone conversion, presets and supported settings.
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.routinen

import de.moritzclauss.kyklop.main.RobotTimer
import de.moritzclauss.kyklop.main.RobotTimerAction
import de.moritzclauss.kyklop.main.RobotTimerActionParameters
import de.moritzclauss.kyklop.main.RobotTimerPreAction
import de.moritzclauss.kyklop.main.RobotTimerPreActionParameters
import de.moritzclauss.kyklop.main.convertedFromLocalToUTC
import de.moritzclauss.kyklop.main.convertedFromUTCToLocal
import de.moritzclauss.kyklop.main.new
import de.moritzclauss.kyklop.main.weekdaySummary
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoutinesTest {
    private fun timer(id: String, enabled: Boolean, dow: List<Int>, hour: Int, minute: Int = 0) =
        RobotTimer.new().copy(id = id, enabled = enabled, dow = dow, hour = hour, minute = minute)

    @Test
    fun summarizesWeekdaysInCalendarOrder() {
        // Monday to Wednesday and Saturday; in Germany the week starts on Monday.
        assertEquals("Mo. - Mi., Sa.", weekdaySummary(listOf(6, 3, 1, 2), Locale.GERMANY))
        assertEquals("Mo., Di.", weekdaySummary(listOf(1, 2), Locale.GERMANY))
        // In the US the week starts on Sunday, so Sun–Tue is a range.
        assertEquals("Sun - Tue", weekdaySummary(listOf(0, 1, 2), Locale.US))
    }

    @Test
    fun convertsTimezoneAcrossMidnight() {
        // 23:30 UTC on Sunday is Monday 01:30 in Berlin in summer (UTC+2).
        val utc = timer("a", true, listOf(0), 23, 30)
        val local = utc.convertedFromUTCToLocal(120)
        assertEquals(1, local.hour)
        assertEquals(30, local.minute)
        assertEquals(listOf(1), local.dow)
        assertEquals(utc, local.convertedFromLocalToUTC(120))
    }

    @Test
    fun movesPresetsIntoPreActionsForValetudo() {
        val draft = timer("a", true, listOf(1), 8).let {
            it.copy(action = it.action.copy(params = RobotTimerActionParameters(segmentIds = emptyList(), iterations = 2, fanSpeed = "max")))
        }
        val payload = timerForAPI(draft, offsetMinutes = 0)
        assertEquals("full_cleanup", payload.action.type)
        assertNull(payload.action.params.segmentIds)
        assertNull(payload.action.params.iterations)
        assertNull(payload.action.params.fanSpeed)
        assertEquals(listOf(RobotTimerPreAction("fan_speed_control", RobotTimerPreActionParameters("max"))), payload.preActions)

        val rooms = timerForAPI(draft.copy(action = draft.action.copy(params = draft.action.params.copy(segmentIds = listOf("3")))), 0)
        assertEquals("segment_cleanup", rooms.action.type)
        assertEquals(2, rooms.action.params.iterations)
    }

    @Test
    fun limitsIterationsToRobotMaximumOnlyWhenKnown() {
        val draft = timer("a", true, listOf(1), 8).let {
            it.copy(action = it.action.copy(params = RobotTimerActionParameters(segmentIds = listOf("3"), iterations = 5)))
        }
        assertEquals(3, timerForAPI(draft, 0, maxIterations = 3).action.params.iterations)
        // Without a known maximum, the stored value stays unchanged.
        assertEquals(5, timerForAPI(draft, 0).action.params.iterations)
    }

    @Test
    fun readsPresetsFromPreActionsForEditing() {
        val stored = RobotTimer(
            id = "a", enabled = true, dow = listOf(1), hour = 8, minute = 0,
            action = RobotTimerAction("full_cleanup", RobotTimerActionParameters()),
            preActions = listOf(RobotTimerPreAction("water_usage_control", RobotTimerPreActionParameters("low"))),
        )
        assertEquals("low", initialDraft(stored, isNew = true).action.params.waterGrade)
    }

    @Test
    fun sortsScheduledRoutinesFirstByWeekdayAndTime() {
        val timers = listOf(
            timer("manual", false, listOf(1), 6),
            timer("sunday", true, listOf(0), 7),
            timer("mondayLate", true, listOf(1), 18),
            timer("mondayEarly", true, listOf(1), 7),
        )
        assertEquals(listOf("mondayEarly", "mondayLate", "sunday", "manual"), sortedTimers(timers, offsetMinutes = 0).map { it.id })
    }

    @Test
    fun offersOnlyWhatValetudoSupportsForRoutines() {
        val controls = de.moritzclauss.kyklop.main.RobotControls(
            setOf("MapSegmentationCapability"), operationModes = emptyList(), fanSpeeds = listOf("max"), waterGrades = listOf("low"),
            maxSegmentIterations = 3,
        )
        // Without loaded properties, only the robot decides.
        val unknown = RoutineSupport(controls, null)
        assertEquals(true, unknown.roomSelection)
        assertEquals(false, unknown.operationMode)
        assertEquals(true, unknown.fanSpeed)

        val restricted = RoutineSupport(
            controls,
            de.moritzclauss.kyklop.main.RobotTimerProperties(supportedActions = listOf("full_cleanup"), supportedPreActions = listOf("fan_speed_control")),
        )
        assertEquals(false, restricted.roomSelection)
        assertEquals(true, restricted.fanSpeed)
        assertEquals(false, restricted.waterGrade)
        assertEquals(false, restricted.showsIterations(RobotTimerActionParameters(segmentIds = listOf("1"))))
        assertEquals(false, unknown.showsIterations(RobotTimerActionParameters(segmentIds = emptyList())))
        assertEquals(true, unknown.showsIterations(RobotTimerActionParameters(segmentIds = listOf("1"))))
        // If the robot allows only one pass, the selection is omitted.
        assertEquals(false, RoutineSupport(controls.copy(maxSegmentIterations = 1), null).showsIterations(RobotTimerActionParameters(segmentIds = listOf("1"))))
        assertEquals(3, unknown.displayedIterations(RobotTimerActionParameters(segmentIds = listOf("1"), iterations = 5)))
    }
}

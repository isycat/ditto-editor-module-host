package toolkit.frames

import kotlin.test.Test
import kotlin.test.assertEquals

/** The refresh as the gaps between ticks waited for show it ([RefreshCadence]). */
class RefreshCadenceTest {
    @Test
    fun theClocksOwnIntervalUntilMeasured() {
        val cadence = RefreshCadence()
        repeat(3) { cadence.refreshed(HZ_240) }
        assertEquals(RefreshClock.SIXTY_HERTZ, cadence.intervalNanos(RefreshClock.SIXTY_HERTZ))
        cadence.refreshed(HZ_240)
        assertEquals(HZ_240, cadence.intervalNanos(RefreshClock.SIXTY_HERTZ))
    }

    @Test
    fun missedRefreshesAndOneLateTickLeaveTheRefresh() {
        val cadence = RefreshCadence()
        // Frames that ran past a refresh, and a tick handed on late then one on time.
        listOf(HZ_240, 2 * HZ_240, HZ_240, 3 * HZ_240, HZ_240 + 900_000, HZ_240 - 900_000, HZ_240, 2 * HZ_240, HZ_240)
            .forEach(cadence::refreshed)
        assertEquals(HZ_240, cadence.intervalNanos(RefreshClock.SIXTY_HERTZ))
    }

    @Test
    fun neverLongerThanTheClockSaysNorFromRests() {
        val cadence = RefreshCadence()
        repeat(8) { cadence.refreshed(HZ_30) }
        assertEquals(RefreshClock.SIXTY_HERTZ, cadence.intervalNanos(RefreshClock.SIXTY_HERTZ), "the clock's own is the most")
        val rests = RefreshCadence()
        repeat(8) { rests.refreshed(2_000_000_000L) }
        repeat(8) { rests.refreshed(200_000L) }
        assertEquals(HZ_240, rests.intervalNanos(HZ_240), "rests and gaps shorter than any screen's measure nothing")
    }

    @Test
    fun aScreenThatChangesRateIsFollowed() {
        val cadence = RefreshCadence()
        repeat(16) { cadence.refreshed(HZ_240) }
        repeat(16) { cadence.refreshed(HZ_144) }
        assertEquals(HZ_144, cadence.intervalNanos(RefreshClock.SIXTY_HERTZ))
    }

    private companion object {
        const val HZ_240 = 4_166_667L
        const val HZ_144 = 6_944_444L
        const val HZ_30 = 33_333_333L
    }
}

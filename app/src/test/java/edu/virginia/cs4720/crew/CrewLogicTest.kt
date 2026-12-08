package edu.virginia.cs4720.crew

import edu.virginia.cs4720.crew.data.CrewRepository
import edu.virginia.cs4720.crew.data.Dates
import edu.virginia.cs4720.crew.data.StepCounterMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CrewLogicTest {

    @Test fun stepDelta_firstReadingIsBaseline() = assertEquals(0L, StepCounterMath.delta(null, 5_000))
    @Test fun stepDelta_normal() = assertEquals(120L, StepCounterMath.delta(1_000, 1_120))
    @Test fun stepDelta_afterReboot() = assertEquals(40L, StepCounterMath.delta(9_000, 40))

    @Test fun weekStartsMonday() {
        assertEquals("2026-11-09", Dates.weekId(LocalDate.of(2026, 11, 10))) // Tue
        assertEquals("2026-11-09", Dates.weekId(LocalDate.of(2026, 11, 15))) // Sun
        assertEquals("2026-11-16", Dates.weekId(LocalDate.of(2026, 11, 16))) // Mon
    }

    @Test fun inviteCodes_matchRulesFormat() {
        repeat(200) { assertTrue(Regex("^[A-Z0-9]{6}$").matches(CrewRepository.generateInviteCode())) }
    }

    @Test fun normalizeCode_stripsAndUppercases() =
        assertEquals("CRW246", CrewRepository.normalizeCode(" crw-246x "))
}

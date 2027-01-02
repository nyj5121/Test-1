package app.dandan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IgRulesTest {
    @Test fun trayAtRestIsNotScrolledAway() {
        assertFalse(IgRules.scrolledAway(true, 400, 400, 80))
        assertFalse(IgRules.scrolledAway(true, 380, 400, 80))
    }

    @Test fun trayMovedUpOrMissingCountsAsScrolledAway() {
        assertTrue(IgRules.scrolledAway(true, 300, 400, 80))
        assertTrue(IgRules.scrolledAway(true, -1, 400, 80))
        assertTrue(IgRules.scrolledAway(true, 95, 400, 80))
    }

    @Test fun notRecentNeverCountsAsScrolledAway() {
        assertFalse(IgRules.scrolledAway(false, -1, 400, 80))
    }

    @Test fun jumpsAreSpacedOut() {
        val jumps = ArrayList<Long>()
        assertTrue(IgRules.canJump(10_000, 0, jumps)); jumps.add(10_000)
        assertFalse(IgRules.canJump(11_000, 10_000, jumps))
        assertTrue(IgRules.canJump(12_600, 10_000, jumps))
    }

    @Test fun atMostThreeJumpsPerTenSeconds() {
        val jumps = ArrayList<Long>()
        var last = 0L
        var presses = 0
        var t = 1_000L
        while (t < 11_000L) {
            if (IgRules.canJump(t, last, jumps)) { last = t; jumps.add(t); presses++ }
            t += 150
        }
        assertTrue("presses=$presses", presses in 1..3)
    }

    @Test fun oldJumpsExpire() {
        val jumps = arrayListOf(1_000L, 2_000L, 3_000L)
        assertTrue(IgRules.canJump(20_000, 3_000, jumps))
    }
}

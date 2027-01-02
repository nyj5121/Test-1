package app.dandan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassTest {
    private val ten = Pass.DURATION_MS

    @Test fun validWithinTenMinutes() {
        assertTrue(Pass.valid(endE = 1_000_000 + ten, passBoot = 7, nowE = 1_000_000, curBoot = 7))
        assertTrue(Pass.valid(endE = 1_000_000 + 1, passBoot = 7, nowE = 1_000_000, curBoot = 7))
    }

    @Test fun expiresAtEnd() {
        assertFalse(Pass.valid(1_000_000, 7, 1_000_000, 7))
        assertFalse(Pass.valid(1_000_000, 7, 1_000_500, 7))
    }

    @Test fun rebootEndsThePass() {
        // 부팅 횟수가 달라지면 끝난 것
        assertFalse(Pass.valid(5 * 3600_000L + ten, 7, 60_000L, 8))
    }

    @Test fun rebootWithUnknownBootCountCannotLengthenPass() {
        // 부팅 횟수를 못 읽어도(-1) 남은 시간이 10분을 넘으면 무효
        assertFalse(Pass.valid(5 * 3600_000L + ten, -1, 60_000L, -1))
    }

    @Test fun wallClockChangesDoNotMatter() {
        // 벽시계를 쓰지 않으므로 같은 입력은 항상 같은 답이다
        assertTrue(Pass.valid(2_000_000 + ten, 3, 2_000_000, 3))
    }
}

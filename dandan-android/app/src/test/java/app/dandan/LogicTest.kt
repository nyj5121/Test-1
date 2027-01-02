package app.dandan

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        Calendar.getInstance().apply { clear(); set(y, mo, d, h, mi, 0) }.timeInMillis

    private fun sched(start: Int, end: Int, days: Int, once: Long = 0L, enabled: Boolean = true) =
        Schedule("t", start, end, days, enabled, false, "phone", emptySet(), once)

    // 2027-01-04는 월요일
    private val monBit = 1

    @Test fun durationWrapsPastMidnight() {
        assertEquals(480, sched(22 * 60, 6 * 60, 127).durMin)
        assertEquals(1440, sched(60, 60, 127).durMin)
        assertEquals(60, sched(60, 120, 127).durMin)
    }

    @Test fun windowInsideSameDay() {
        val s = sched(9 * 60, 10 * 60, monBit)
        assertNotNull(Engine.schedWindow(s, at(2027, Calendar.JANUARY, 4, 9, 30)))
        assertNull(Engine.schedWindow(s, at(2027, Calendar.JANUARY, 4, 10, 0)))
        assertNull(Engine.schedWindow(s, at(2027, Calendar.JANUARY, 5, 9, 30)))
    }

    @Test fun overnightWindowContinuesNextDay() {
        val s = sched(22 * 60, 6 * 60, monBit)
        val w = Engine.schedWindow(s, at(2027, Calendar.JANUARY, 5, 1, 0))
        assertNotNull(w)
        assertEquals(at(2027, Calendar.JANUARY, 4, 22, 0), w!!.first)
        assertNull(Engine.schedWindow(s, at(2027, Calendar.JANUARY, 5, 23, 0)))
    }

    @Test fun disabledScheduleNeverLocks() {
        val s = sched(0, 1439, 127, enabled = false)
        assertNull(Engine.schedWindow(s, at(2027, Calendar.JANUARY, 4, 12, 0)))
        assertNull(Engine.nextStart(s, at(2027, Calendar.JANUARY, 4, 12, 0)))
    }

    @Test fun onceScheduleUsesItsOwnStart() {
        val st = at(2027, Calendar.JANUARY, 4, 9, 0)
        val s = sched(9 * 60, 10 * 60, 0, once = st)
        assertNotNull(Engine.schedWindow(s, st + 1))
        assertNull(Engine.schedWindow(s, st + 60 * 60_000L))
        assertEquals(st, Engine.nextStart(s, st - 1))
        assertNull(Engine.nextStart(s, st))
    }

    @Test fun nextStartSkipsToNextMatchingDay() {
        val s = sched(9 * 60, 10 * 60, monBit)
        // 월요일 9시 30분이면 다음 시작은 다음 주 월요일
        assertEquals(at(2027, Calendar.JANUARY, 11, 9, 0), Engine.nextStart(s, at(2027, Calendar.JANUARY, 4, 9, 30)))
        assertEquals(at(2027, Calendar.JANUARY, 4, 9, 0), Engine.nextStart(s, at(2027, Calendar.JANUARY, 4, 8, 0)))
    }

    @Test fun nextOccurrenceRollsToTomorrow() {
        assertEquals(at(2027, Calendar.JANUARY, 5, 8, 0), Engine.nextOccurrence(8 * 60, at(2027, Calendar.JANUARY, 4, 8, 0)))
        assertEquals(at(2027, Calendar.JANUARY, 4, 8, 0), Engine.nextOccurrence(8 * 60, at(2027, Calendar.JANUARY, 4, 7, 59)))
    }

    @Test fun promiseWeekdays() {
        assertTrue(Promises.appliesOn("weekday", Calendar.MONDAY))
        assertFalse(Promises.appliesOn("weekday", Calendar.SUNDAY))
        assertFalse(Promises.appliesOn("weekday", Calendar.SATURDAY))
        assertTrue(Promises.appliesOn("weekend", Calendar.SATURDAY))
        assertTrue(Promises.appliesOn("weekend", Calendar.SUNDAY))
        assertFalse(Promises.appliesOn("weekend", Calendar.FRIDAY))
        assertTrue(Promises.appliesOn("daily", Calendar.WEDNESDAY))
    }

    @Test fun formatting() {
        assertEquals("01:01:01", Fmt.hms(3_661_000L))
        assertEquals("1시간 5분", Fmt.minutes(65))
        assertEquals("2시간", Fmt.minutes(120))
        assertEquals("매일", Fmt.days(127))
        assertEquals("월 수", Fmt.days(0b101))
        assertEquals("09:05", Fmt.clock(9 * 60 + 5))
    }
}

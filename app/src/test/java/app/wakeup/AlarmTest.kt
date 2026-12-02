package app.wakeup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

class AlarmTest {
    private val zone = ZoneId.of("America/New_York")
    // Friday 2026-11-13 06:30
    private val fri0630 = ZonedDateTime.of(2026, 11, 13, 6, 30, 0, 0, zone)

    @Test
    fun onceLaterToday() {
        val t = Alarm(hour = 7, minute = 0).nextTrigger(fri0630)
        assertEquals(ZonedDateTime.of(2026, 11, 13, 7, 0, 0, 0, zone), t)
    }

    @Test
    fun onceTomorrowWhenPassed() {
        val t = Alarm(hour = 6, minute = 0).nextTrigger(fri0630)
        assertEquals(ZonedDateTime.of(2026, 11, 14, 6, 0, 0, 0, zone), t)
    }

    @Test
    fun weekdaysSkipWeekend() {
        val a = Alarm(hour = 6, minute = 0, days = 0b0011111)
        val t = a.nextTrigger(fri0630)
        assertEquals(DayOfWeek.MONDAY, t.dayOfWeek)
        assertEquals(16, t.dayOfMonth)
    }

    @Test
    fun sameMinuteDoesNotRefire() {
        val a = Alarm(hour = 6, minute = 30, days = 0b1111111)
        val t = a.nextTrigger(fri0630)
        assertEquals(14, t.dayOfMonth)
    }

    @Test
    fun dayBits() {
        val a = Alarm().withDay(DayOfWeek.SUNDAY, true).withDay(DayOfWeek.MONDAY, true).withDay(DayOfWeek.MONDAY, false)
        assertTrue(a.hasDay(DayOfWeek.SUNDAY))
        assertEquals(0b1000000, a.days)
    }

    @Test
    fun mathAnswersAreRight() {
        val r = Random(1)
        repeat(200) {
            for (level in 0..3) {
                val p = makeProblem(level, r)
                val parts = p.text.split(" ")
                val v = if (parts.size == 3) parts[0].toInt() + parts[2].toInt()
                else parts[0].toInt() * parts[2].toInt() + parts[4].toInt()
                assertEquals(v, p.answer)
            }
        }
    }

    @Test
    fun durations() {
        assertEquals("7 h 32 min", durationText((7 * 60 + 32) * 60_000L))
        assertEquals("45 min", durationText(45 * 60_000L - 5_000))
        assertEquals("8 h", durationText(8 * 3_600_000L))
    }

    @Test
    fun typedTimes() {
        assertEquals(7 to 0, parseTyped("7"))
        assertEquals(12 to 0, parseTyped("12"))
        assertEquals(7 to 30, parseTyped("730"))
        assertEquals(12 to 34, parseTyped("1234"))
        assertEquals(19 to 5, parseTyped("1905"))
        assertEquals(null, parseTyped("1275"))
        assertEquals(null, parseTyped("2500"))
        assertEquals(19, typedTo24(7, pm = true, use24 = false))
        assertEquals(0, typedTo24(12, pm = false, use24 = false))
        assertEquals(12, typedTo24(12, pm = true, use24 = false))
        assertEquals(19, typedTo24(19, pm = false, use24 = false))
        assertEquals(7, typedTo24(7, pm = true, use24 = true))
    }

    @Test
    fun typingOverAWrongTime() {
        assertEquals("253", typeDigit("25", '3'))   // 25 is wrong, but 2:53 is real
        assertEquals("5", typeDigit("1275", '5'))   // dead end: start over
        assertEquals("8", typeDigit("975", '8'))    // 9:75 can't be fixed
        assertEquals("7", typeDigit("1234", '7'))   // full: start over
        assertEquals("123", typeDigit("12", '3'))
    }

    @Test
    fun bedtimeNudge() {
        // 6:30 weekday alarm, it's Fri 06:30 now, 8 h before → Sun 22:30 (for Mon 6:30)
        val a = Alarm(id = 1, hour = 6, minute = 30, days = 0b0011111)
        val (nudge, ring) = Bedtime.nextNudge(listOf(a), 480, fri0630)!!
        assertEquals(ZonedDateTime.of(2026, 11, 16, 6, 30, 0, 0, zone).toMillis(), ring)
        assertEquals(ZonedDateTime.of(2026, 11, 15, 22, 30, 0, 0, zone).toMillis(), nudge)
        // A one-time alarm in 3 h gets no nudge (its bedtime already passed).
        val soon = Alarm(id = 2, hour = 9, minute = 30)
        assertEquals(null, Bedtime.nextNudge(listOf(soon), 480, fri0630))
    }

    @Test
    fun shakeIsAlwaysPossible() {
        assertEquals(2.8f, shakeThreshold(78.4f), 0.001f)        // 8 g sensor: full strength
        assertTrue(shakeThreshold(19.6133f) < 2.0f)               // 2 g sensor: under its limit
        assertEquals(2.8f, shakeThreshold(0f), 0.001f)            // unknown range
    }
}

package app.wakeup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Whole mornings, played through the same rules the app uses. Each bug Ron hit has a test
 * here so it can't come back.
 */
class RingRulesTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(day: Int, h: Int, m: Int, s: Int = 0) = ZonedDateTime.of(2026, 12, day, h, m, s, 0, zone)
    private val weekdays = 0b0011111

    /** Ron's setup: an alarm every five minutes, 6:00 to 6:20, on weekdays. */
    private val everyFive = (0..4).map { i ->
        Alarm(id = i + 1, hour = 6, minute = i * 5, days = weekdays, wakeCheck = true)
    }

    private fun ringing(a: Alarm, check: Boolean = false, missedCheck: Boolean = false) =
        RingState(alarm = a, check = check, snoozesLeft = 2, missedCheck = missedCheck, ringingSince = 0L)

    // ---------------------------------------------------------------- Dec 4: alarms piling up

    @Test
    fun alarmsThatGoOffDuringAnotherJoinIt_neverQueueAsSnoozes() {
        // 6:00 is ringing, you're slow to get up; 6:05, 6:10, 6:15 and 6:20 go off meanwhile.
        var s = ringing(everyFive[0])
        for (a in everyFive.drop(1)) {
            val fire = RingRules.onFire(a, Scheduler.KIND_RING)
            assertTrue(fire is RingRules.OnFire.Ring)
            assertEquals(RingRules.WhileRinging.JOIN, RingRules.whileRinging(s, a.id, Scheduler.KIND_RING, a))
            s = s.copy(alsoRinging = s.alsoRinging + a.id)
        }
        // One ring screen holding all five. Nothing was pushed back, so nothing rings later.
        assertEquals(setOf(2, 3, 4, 5), s.alsoRinging)
    }

    @Test
    fun repeatingAlarmsComeBackTomorrowNotToday() {
        for (a in everyFive) {
            val fire = RingRules.onFire(a, Scheduler.KIND_RING) as RingRules.OnFire.Ring
            assertTrue(fire.scheduleFollowing)
            assertEquals(null, fire.save) // stays on
            // Re-arming right after it rang (app opened, time sync) picks the next weekday.
            val firedAt = at(4, 6, a.minute).toInstant().toEpochMilli()
            val next = RingRules.nextRegular(a, at(4, 6, a.minute, 20), firedAt)
            assertEquals(at(7, 6, a.minute), next) // Fri Dec 4 → Mon Dec 7
        }
    }

    // ---------------------------------------------------------------- Dec 2: wake-up check loop

    @Test
    fun aMissedWakeUpCheckNeverSchedulesAnotherCheck() {
        val a = everyFive[0]
        // Normal dismiss: one check 5 minutes later.
        assertTrue(RingRules.checkAfterDismiss(ringing(a)))
        // Dismissing the check itself ("I'm awake") or the alarm it escalated to: no more checks.
        assertFalse(RingRules.checkAfterDismiss(ringing(a, check = true)))
        assertFalse(RingRules.checkAfterDismiss(ringing(a, missedCheck = true)))
    }

    @Test
    fun aCheckThatFiresWhileAnAlarmRingsIsDropped() {
        // You dismissed 6:00 at 6:01; its check is due 6:06, but 6:05 is ringing.
        val s = ringing(everyFive[1])
        val first = everyFive[0]
        assertEquals(RingRules.WhileRinging.IGNORE, RingRules.whileRinging(s, first.id, Scheduler.KIND_CHECK, first))
    }

    @Test
    fun aRealAlarmTakesOverFromAQuietCheck() {
        val s = ringing(everyFive[0], check = true)
        val next = everyFive[1]
        assertEquals(RingRules.WhileRinging.TAKE_OVER, RingRules.whileRinging(s, next.id, Scheduler.KIND_RING, next))
    }

    // ---------------------------------------------------------------- one-time alarms

    @Test
    fun aOneTimeAlarmSwitchesOffTheMomentItFires() {
        val once = Alarm(id = 9, hour = 6, minute = 30)
        val fire = RingRules.onFire(once, Scheduler.KIND_RING) as RingRules.OnFire.Ring
        assertEquals(false, fire.save!!.enabled)
        assertFalse(fire.scheduleFollowing)
        // So if anything re-arms it afterwards (restart, update), it's off and doesn't ring.
        assertEquals(RingRules.OnFire.Ignore, RingRules.onFire(fire.save, Scheduler.KIND_RING))
    }

    @Test
    fun aSnoozeOfAOneTimeAlarmStillRings() {
        val usedUp = Alarm(id = 9, hour = 6, minute = 30, enabled = false)
        assertTrue(RingRules.onFire(usedUp, Scheduler.KIND_SNOOZE) is RingRules.OnFire.Ring)
    }

    // ---------------------------------------------------------------- things that must never ring

    @Test
    fun deletedOrSwitchedOffAlarmsNeverRing() {
        assertEquals(RingRules.OnFire.Ignore, RingRules.onFire(null, Scheduler.KIND_RING))
        assertEquals(RingRules.OnFire.Ignore, RingRules.onFire(null, Scheduler.KIND_SNOOZE))
        assertEquals(RingRules.OnFire.Ignore, RingRules.onFire(null, Scheduler.KIND_CHECK))
        val off = everyFive[0].copy(enabled = false)
        assertEquals(RingRules.OnFire.Ignore, RingRules.onFire(off, Scheduler.KIND_RING))
    }

    @Test
    fun theSameAlarmFiringTwiceDoesNothing() {
        val s = ringing(everyFive[0])
        assertEquals(RingRules.WhileRinging.IGNORE, RingRules.whileRinging(s, 1, Scheduler.KIND_RING, everyFive[0]))
    }

    @Test
    fun aClockSteppingBackCantRingTheSameAlarmTwice() {
        // 6:00 rang; network time then corrects the clock back to 5:59:45 and alarms re-arm.
        val a = everyFive[0]
        val firedAt = at(4, 6, 0).toInstant().toEpochMilli()
        val next = RingRules.nextRegular(a, at(4, 5, 59, 45), firedAt)
        assertEquals(at(7, 6, 0), next) // Monday, not 15 seconds from now
    }

    @Test
    fun rearmingBeforeTheAlarmStillRingsToday() {
        // Phone restarted at 3 a.m.: the 6:00 alarm is still on for today.
        val a = everyFive[0]
        val yesterday = at(3, 6, 0).toInstant().toEpochMilli()
        assertEquals(at(4, 6, 0), RingRules.nextRegular(a, at(4, 3, 0), yesterday))
        assertEquals(at(4, 6, 0), RingRules.nextRegular(a, at(4, 3, 0), 0L))
    }

    // ---------------------------------------------------------------- always a way out

    @Test
    fun mathIsOfferedAfterTenMinutesOnMissionsThatCanGetStuck() {
        val ten = RingRules.STUCK_AFTER_MS
        assertFalse(RingRules.offerMathInstead(Mission.BARCODE, 0L, ten - 1))
        assertTrue(RingRules.offerMathInstead(Mission.BARCODE, 0L, ten))
        assertTrue(RingRules.offerMathInstead(Mission.STEPS, 0L, ten))
        assertTrue(RingRules.offerMathInstead(Mission.SHAKE, 0L, ten))
        assertFalse(RingRules.offerMathInstead(Mission.MATH, 0L, ten * 3))
    }

    // ---------------------------------------------------------------- calendar edge cases

    @Test
    fun daylightSavingChanges() {
        // Spring forward 2027-03-14: 2:30 doesn't exist, rings at 3:30 instead of being skipped.
        val a = Alarm(id = 1, hour = 2, minute = 30, days = 0b1111111)
        val t = a.nextTrigger(ZonedDateTime.of(2027, 3, 14, 0, 0, 0, 0, zone))
        assertEquals(14, t.dayOfMonth)
        assertEquals(3, t.hour)
        // Fall back 2026-11-01: 1:30 happens twice, rings once (the first).
        val b = Alarm(id = 2, hour = 1, minute = 30, days = 0b1111111)
        val first = b.nextTrigger(ZonedDateTime.of(2026, 11, 1, 0, 0, 0, 0, zone))
        val after = b.nextTrigger(first)
        assertEquals(2, after.dayOfMonth)
    }
}

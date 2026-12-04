package app.wakeup

import java.time.Instant
import java.time.ZonedDateTime

/**
 * Every decision about whether something rings, kept free of Android so the unit tests can
 * run through whole mornings. The receiver, the ringing service and the scheduler all ask here.
 */
object RingRules {

    /** AlarmManager fired. What should happen? */
    sealed interface OnFire {
        data object Ignore : OnFire

        /**
         * Ring. Save [save] first if set (a one-time alarm switches itself off the moment it
         * fires), and arm the next regular ring if [scheduleFollowing].
         */
        data class Ring(val save: Alarm? = null, val scheduleFollowing: Boolean = false) : OnFire
    }

    fun onFire(alarm: Alarm?, kind: String): OnFire {
        if (alarm == null) return OnFire.Ignore // deleted
        return when (kind) {
            Scheduler.KIND_RING -> when {
                !alarm.enabled -> OnFire.Ignore
                alarm.repeats -> OnFire.Ring(scheduleFollowing = true)
                else -> OnFire.Ring(save = alarm.copy(enabled = false))
            }
            // Snoozes and wake-up checks are cancelled explicitly when you switch an alarm off
            // or delete it, so if one fires it's still wanted (even for a one-time alarm).
            else -> OnFire.Ring()
        }
    }

    /** Something fired while something else is already on screen. */
    enum class WhileRinging { IGNORE, JOIN, TAKE_OVER }

    fun whileRinging(current: RingState, id: Int, kind: String, other: Alarm?): WhileRinging = when {
        other == null || id == current.alarm.id || id == AlarmStore.TEST_ID -> WhileRinging.IGNORE
        // You're clearly up if an alarm is ringing; a wake-up check on top of it adds nothing.
        kind == Scheduler.KIND_CHECK -> WhileRinging.IGNORE
        // A real alarm beats a quiet "Still awake?" check or a test ring.
        current.check || current.test -> WhileRinging.TAKE_OVER
        // Otherwise it joins: one mission turns them all off. Never pushed back or queued.
        else -> WhileRinging.JOIN
    }

    /** At most one wake-up check per alarm, and never after a missed one (that looped forever). */
    fun checkAfterDismiss(s: RingState): Boolean =
        !s.test && !s.check && !s.missedCheck && s.alarm.wakeCheck

    /**
     * Next regular ring when re-arming on the system's behalf (reboot, time change, app opened).
     * Never within a minute after it last fired, so a clock that steps back a few seconds
     * (network time correction) can't make the same alarm ring twice.
     */
    fun nextRegular(a: Alarm, now: ZonedDateTime, lastFiredMs: Long): ZonedDateTime {
        val guard = Instant.ofEpochMilli(lastFiredMs + 61_000L).atZone(now.zone)
        return a.nextTrigger(if (lastFiredMs > 0 && guard.isAfter(now)) guard else now)
    }

    /** Missions that something outside your control (a lost barcode, a broken sensor) could block. */
    private val canGetStuck = setOf(Mission.BARCODE, Mission.STEPS, Mission.SHAKE, Mission.MEMORY)

    const val STUCK_AFTER_MS = 10 * 60_000L

    /** After 10 minutes of ringing, offer math instead, so no alarm can ring forever. */
    fun offerMathInstead(mission: Mission, ringingSince: Long, now: Long): Boolean =
        mission in canGetStuck && now - ringingSince >= STUCK_AFTER_MS
}

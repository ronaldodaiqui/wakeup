package app.wakeup

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class WakeupApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AlarmStore.init(this)
        Palettes.load(this)
        Notifications.createChannels(this)
        Bedtime.createChannel(this)
        Bedtime.refresh(this)
    }
}

/** AlarmManager fires this; it hands off to AlarmService, which does the ringing. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmStore.init(context)
        val id = intent.getIntExtra("id", -1)
        val kind = intent.getStringExtra("kind") ?: Scheduler.KIND_RING
        val alarm = AlarmStore.get(id) ?: return // deleted: never ring
        when (kind) {
            Scheduler.KIND_RING -> {
                if (!alarm.enabled) return
                if (alarm.repeats) {
                    Scheduler.scheduleFollowing(context, alarm)
                } else {
                    // One-time alarm: it's used up the moment it fires, so nothing (a reboot, an
                    // app update, a crash mid-ring) can bring it back tomorrow.
                    AlarmStore.put(alarm.copy(enabled = false))
                }
            }
            // Snoozes and wake-up checks are cancelled explicitly when you switch an alarm off,
            // so if one fires it's still wanted, even for a one-time alarm that's already off.
            Scheduler.KIND_SNOOZE -> AlarmStore.setSnoozeUntil(id, 0)
            Scheduler.KIND_CHECK -> AlarmStore.setCheckAt(id, 0)
        }
        AlarmService.start(context, id, kind)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Scheduler.rescheduleAll(context)
    }
}

fun startServiceCompat(context: Context, intent: Intent) {
    ContextCompat.startForegroundService(context, intent)
}

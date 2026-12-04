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
        val alarm = AlarmStore.get(id)
        val decision = RingRules.onFire(alarm, kind)
        if (decision !is RingRules.OnFire.Ring || alarm == null) return
        when (kind) {
            Scheduler.KIND_RING -> {
                AlarmStore.setLastFired(id, System.currentTimeMillis())
                decision.save?.let { AlarmStore.put(it) } // one-time alarm: used up now
                if (decision.scheduleFollowing) Scheduler.scheduleFollowing(context, alarm)
            }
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

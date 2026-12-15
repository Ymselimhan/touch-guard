package com.touchguard.wear

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.wearable.Wearable

class WatchBatteryRelayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        WatchBatteryRelay.sendAndSchedule(context.applicationContext) {
            pending.finish()
        }
    }
}

object WatchBatteryRelay {
    private const val TAG = "TouchGuardBat"
    const val ACTION_RELAY_BATTERY = "com.touchguard.wear.ACTION_RELAY_BATTERY"
    private const val PATH_WATCH_BATTERY = "/tg/watch_battery"
    private const val INTERVAL_CHARGING_MS = 3L * 60L * 1000L
    private const val INTERVAL_NORMAL_MS = 15L * 60L * 1000L

    fun sendAndSchedule(context: Context, onDone: (() -> Unit)? = null) {
        val (pct, charging) = readBattery(context)
        scheduleNext(context, if (charging) INTERVAL_CHARGING_MS else INTERVAL_NORMAL_MS)
        if (pct < 0) {
            onDone?.invoke()
            return
        }
        val payload = "$pct,${if (charging) 1 else 0}".toByteArray(Charsets.UTF_8)
        Wearable.getNodeClient(context).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) {
                    onDone?.invoke()
                    return@addOnSuccessListener
                }
                var remaining = nodes.size
                val msgClient = Wearable.getMessageClient(context)
                for (node in nodes) {
                    msgClient.sendMessage(node.id, PATH_WATCH_BATTERY, payload)
                        .addOnCompleteListener {
                            remaining -= 1
                            if (remaining <= 0) onDone?.invoke()
                        }
                }
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Node lookup failed: ${e.message}")
                onDone?.invoke()
            }
    }

    private fun readBattery(context: Context): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return -1 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            plugged != 0
        return pct to charging
    }

    private fun scheduleNext(context: Context, delayMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context,
            4041,
            Intent(context, WatchBatteryRelayReceiver::class.java).apply { action = ACTION_RELAY_BATTERY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        try {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        } catch (e: Exception) {
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        }
    }
}

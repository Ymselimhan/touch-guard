package com.touchguard.mobile

import android.util.Log
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

class PhoneCommandListenerService : WearableListenerService() {

    override fun onMessageReceived(messageEvent: MessageEvent) {
        val service = TouchGuardAccessibilityService.instance
        val arg = messageEvent.data?.toString(Charsets.UTF_8)?.trim()?.lowercase().orEmpty()
        Log.d(TAG, "Wear message: path=${messageEvent.path}, arg=$arg, serviceBound=${service != null}")

        when (messageEvent.path) {
            TouchGuardAccessibilityService.PATH_CMD_FREEZE -> {
                if (service != null) {
                    val target = when (arg) {
                        "on" -> GuardMode.FREEZE
                        "off" -> GuardMode.NONE
                        else -> if (TouchGuardAccessibilityService.state.value.mode != GuardMode.NONE) {
                            GuardMode.NONE
                        } else {
                            GuardMode.FREEZE
                        }
                    }
                    service.setMode(target)
                } else {
                    TouchGuardAccessibilityService.broadcastStateToWatch(applicationContext)
                }
            }

            TouchGuardAccessibilityService.PATH_CMD_BLACKOUT -> {
                if (service != null) {
                    val target = when (arg) {
                        "on" -> GuardMode.BLACKOUT
                        "off" -> GuardMode.NONE
                        else -> if (TouchGuardAccessibilityService.state.value.mode == GuardMode.BLACKOUT) {
                            GuardMode.NONE
                        } else {
                            GuardMode.BLACKOUT
                        }
                    }
                    service.setMode(target)
                } else {
                    TouchGuardAccessibilityService.broadcastStateToWatch(applicationContext)
                }
            }

            TouchGuardAccessibilityService.PATH_CMD_LOCK_SCREEN -> {
                if (service != null) {
                    service.lockScreenNow()
                } else {
                    TouchGuardAccessibilityService.broadcastStateToWatch(applicationContext)
                }
            }

            TouchGuardAccessibilityService.PATH_CMD_STATUS -> {
                TouchGuardAccessibilityService.broadcastStateToWatch(applicationContext)
            }

            PATH_WATCH_BATTERY -> {
                relayWatchBatteryToPc(arg)
            }
        }
    }

    private fun relayWatchBatteryToPc(payload: String) {
        val webhookUrl = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getString(KEY_BATTERY_WEBHOOK_URL, null)
            ?.trim()
            .orEmpty()
        if (webhookUrl.isEmpty()) return

        val parts = payload.split(",")
        val pct = parts.getOrNull(0)?.toIntOrNull() ?: return
        val charging = parts.getOrNull(1) == "1"
        val json = """{"pct":$pct,"charging":$charging}"""
        Thread {
            var conn: java.net.HttpURLConnection? = null
            try {
                conn = (java.net.URL(webhookUrl).openConnection() as java.net.HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 2000
                    readTimeout = 2000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode in 200..299) {
                    Log.d(TAG, "Relayed watch battery $pct% (chg=$charging) -> $webhookUrl")
                }
            } catch (e: Exception) {
                Log.d(TAG, "Watch battery relay failed ($webhookUrl): ${e.message}")
            } finally {
                conn?.disconnect()
            }
        }.start()
    }

    companion object {
        private const val TAG = "TouchGuard"
        private const val PATH_WATCH_BATTERY = "/tg/watch_battery"
        private const val PREFS_NAME = "touchguard_prefs"
        private const val KEY_BATTERY_WEBHOOK_URL = "watch_battery_webhook_url"
    }
}

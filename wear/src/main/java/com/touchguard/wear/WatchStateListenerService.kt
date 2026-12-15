package com.touchguard.wear

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService

class WatchStateListenerService : WearableListenerService() {
    override fun onMessageReceived(messageEvent: MessageEvent) {
        if (messageEvent.path == WatchGuardClient.PATH_STATE) {
            val payload = messageEvent.data?.toString(Charsets.UTF_8).orEmpty()
            WatchGuardClient.onStateReceivedFromPhone(applicationContext, payload)
        }
    }
}

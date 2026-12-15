package com.touchguard.mobile

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class GuardMode {
    NONE,
    FREEZE,
    BLACKOUT
}

data class GuardState(
    val mode: GuardMode = GuardMode.NONE,
    val serviceEnabled: Boolean = false
)

class TouchGuardAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null

    // Gizli acil açma: 2.5 saniye içinde Ses Kısma tuşuna art arda 5 kez basma
    private val volumeDownTimestamps = ArrayDeque<Long>()
    // Telefondan anında dondurma (1x) ve siyah perde (2x): Ses Artırma + Ses Kısma aynı anda basma
    private var volUpPressed = false
    private var volDownPressed = false
    private var lastVolUpDownMs = 0L
    private var lastVolDownDownMs = 0L
    private var lastComboTriggeredMs = 0L
    private var lockedForegroundPkg: String = ""
    private var lockActivatedAtMs: Long = 0L
    private var screenOffReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    volUpPressed = false
                    volDownPressed = false
                    lastVolUpDownMs = 0L
                    lastVolDownDownMs = 0L
                    lastComboTriggeredMs = 0L
                    Log.d(TAG, "Screen OFF (keeping mode=${_state.value.mode})")
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    val currentMode = _state.value.mode
                    if (currentMode != GuardMode.NONE) {
                        val km = getSystemService(KEYGUARD_SERVICE) as? KeyguardManager
                        if (intent.action == Intent.ACTION_SCREEN_ON && km?.isKeyguardLocked == true) {
                            Log.d(TAG, "Screen ON while keyguard locked -> skipping overlay")
                            return
                        }
                        mainHandler.post {
                            val keyguardLocked = (getSystemService(KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
                            val activeMode = _state.value.mode
                            if (!keyguardLocked &&
                                activeMode != GuardMode.NONE &&
                                (overlayView == null || overlayView?.isAttachedToWindow != true)
                            ) {
                                Log.d(TAG, "Screen ON/UNLOCK -> re-attaching overlay for mode=$activeMode")
                                showOverlayInternal(blackout = activeMode == GuardMode.BLACKOUT)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        instance = this
        if (!screenOffReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            screenOffReceiverRegistered = true
        }
        _state.value = _state.value.copy(serviceEnabled = true)
        Log.d(TAG, "AccessibilityService connected")
        TouchGuardBleServer.start(applicationContext)
        broadcastStateToWatch(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (_state.value.mode == GuardMode.NONE || event == null) return
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        if (pm?.isInteractive == false) return
        val km = getSystemService(KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked == true) return
        val now = System.currentTimeMillis()
        // Katman yeni eklendiğinde oluşan ilk sistem olaylarını yoksay
        if (now - lockActivatedAtMs < 450L) return

        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString().orEmpty()
        val activePkg = rootInActiveWindow?.packageName?.toString().orEmpty()

        // Kendi uygulamamız veya zararsız sistem/klavye/ses paneli pencerelerini yoksay
        if (cls.contains("Volume", ignoreCase = true)) return

        val ignoredPkgs = setOf(
            "",
            packageName,
            "android",
            "com.android.systemui",
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin"
        )

        val textJoined = buildString {
            event.text?.forEach { append(it).append(' ') }
            event.contentDescription?.let { append(it) }
        }

        val escapedToOtherApp = lockedForegroundPkg.isNotBlank() &&
            activePkg.isNotBlank() &&
            activePkg !in ignoredPkgs &&
            activePkg != lockedForegroundPkg

        val escapedByEventPkg = lockedForegroundPkg.isNotBlank() &&
            pkg.isNotBlank() &&
            pkg !in ignoredPkgs &&
            pkg != lockedForegroundPkg &&
            type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

        val openedRecentsOrShade = cls.contains("Recents", ignoreCase = true) ||
            cls.contains("Overview", ignoreCase = true) ||
            textJoined.contains("Son kullanılan", ignoreCase = true) ||
            textJoined.contains("Recent", ignoreCase = true) ||
            textJoined.contains("Bildirim", ignoreCase = true) ||
            textJoined.contains("Hızlı ayar", ignoreCase = true) ||
            (pkg == "com.android.systemui" &&
                (cls.contains("Shade", ignoreCase = true) ||
                    cls.contains("NotificationPanel", ignoreCase = true) ||
                    cls.contains("QuickSettings", ignoreCase = true)))

        var hasEscapeWindow = false
        try {
            windows?.forEach { win ->
                val title = win.title?.toString().orEmpty()
                if (title.contains("Son kullanılan", ignoreCase = true) ||
                    title.contains("Recent", ignoreCase = true) ||
                    title.contains("Overview", ignoreCase = true) ||
                    title.contains("Bildirim", ignoreCase = true) ||
                    title.contains("Hızlı ayar", ignoreCase = true)
                ) {
                    hasEscapeWindow = true
                }
            }
        } catch (_: Exception) {
        }

        if (escapedToOtherApp || escapedByEventPkg || openedRecentsOrShade || hasEscapeWindow) {
            Log.d(TAG, "Escape detected (pkg=$pkg, active=$activePkg, cls=$cls) -> locking screen & resetting guard mode")
            lockedForegroundPkg = ""
            lockActivatedAtMs = 0L
            removeOverlayInternal()
            _state.value = GuardState(mode = GuardMode.NONE, serviceEnabled = true)
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            broadcastStateToWatch(applicationContext)
        }
    }

    override fun onInterrupt() {
        removeOverlayInternal()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (screenOffReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            screenOffReceiverRegistered = false
        }
        removeOverlayInternal()
        if (instance === this) {
            instance = null
        }
        _state.value = GuardState(mode = GuardMode.NONE, serviceEnabled = false)
        Log.d(TAG, "AccessibilityService destroyed")
        broadcastStateToWatch(applicationContext)
        TouchGuardBleServer.stop()
        super.onDestroy()
    }

    private fun checkVolumeCombo(event: KeyEvent, evTime: Long): Boolean {
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    volUpPressed = true
                    lastVolUpDownMs = evTime
                    val otherStillHeld = volDownPressed && (evTime - lastVolDownDownMs <= 1500L)
                    val otherRecent = lastVolDownDownMs > 0L && (evTime - lastVolDownDownMs <= 500L)
                    if ((otherStillHeld || otherRecent) && evTime - lastComboTriggeredMs >= 80L) {
                        volUpPressed = false
                        volDownPressed = false
                        lastVolUpDownMs = 0L
                        lastVolDownDownMs = 0L
                        lastComboTriggeredMs = evTime
                        return true
                    }
                } else if (event.action == KeyEvent.ACTION_UP) {
                    volUpPressed = false
                }
            }

            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    volDownPressed = true
                    lastVolDownDownMs = evTime
                    val otherStillHeld = volUpPressed && (evTime - lastVolUpDownMs <= 1500L)
                    val otherRecent = lastVolUpDownMs > 0L && (evTime - lastVolUpDownMs <= 500L)
                    if ((otherStillHeld || otherRecent) && evTime - lastComboTriggeredMs >= 80L) {
                        volUpPressed = false
                        volDownPressed = false
                        lastVolUpDownMs = 0L
                        lastVolDownDownMs = 0L
                        lastComboTriggeredMs = evTime
                        return true
                    }
                } else if (event.action == KeyEvent.ACTION_UP) {
                    volDownPressed = false
                }
            }
        }
        return false
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val currentMode = _state.value.mode
        val evTime = event.eventTime

        // Kilit kapalıyken: 1. kez Ses Artırma + Ses Kısma -> anında DONDUR
        if (currentMode == GuardMode.NONE) {
            if (checkVolumeCombo(event, evTime)) {
                Log.d(TAG, "VolUp+VolDown combo (1x) -> FREEZE")
                setMode(GuardMode.FREEZE)
                vibrateShort()
                return true
            }
            return super.onKeyEvent(event)
        }

        // Kilitliyken geri / son uygulamalar / ana ekran tuşlarını engelle
        when (event.keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_HOME -> return true
        }

        // Dondurulmuşken: 2. kez Ses Artırma + Ses Kısma -> SİYAH PERDE indir
        if (currentMode == GuardMode.FREEZE &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (checkVolumeCombo(event, evTime)) {
                volumeDownTimestamps.clear()
                Log.d(TAG, "VolUp+VolDown combo (2x) -> BLACKOUT")
                setMode(GuardMode.BLACKOUT)
                vibrateDouble()
                return true
            }
        }

        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            return true
        }

        // Acil çıkış: Ses Kısma tuşuna 2.5 sn içinde 5 kez basma
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            volumeDownTimestamps.addLast(evTime)
            while (volumeDownTimestamps.isNotEmpty() && evTime - volumeDownTimestamps.first() > 2500L) {
                volumeDownTimestamps.removeFirst()
            }
            if (volumeDownTimestamps.size >= 5) {
                volumeDownTimestamps.clear()
                Log.d(TAG, "5x VolDown emergency unlock -> NONE")
                setMode(GuardMode.NONE)
                vibrateShort()
            }
            return true
        }

        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_UP) {
            return true
        }

        return super.onKeyEvent(event)
    }

    fun setMode(mode: GuardMode) {
        mainHandler.post {
            val appliedMode = when (mode) {
                GuardMode.NONE -> {
                    lockedForegroundPkg = ""
                    lockActivatedAtMs = 0L
                    removeOverlayInternal()
                    GuardMode.NONE
                }
                GuardMode.FREEZE -> {
                    lockedForegroundPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
                    lockActivatedAtMs = System.currentTimeMillis()
                    if (showOverlayInternal(blackout = false)) GuardMode.FREEZE else GuardMode.NONE
                }
                GuardMode.BLACKOUT -> {
                    lockedForegroundPkg = rootInActiveWindow?.packageName?.toString().orEmpty()
                    lockActivatedAtMs = System.currentTimeMillis()
                    if (showOverlayInternal(blackout = true)) GuardMode.BLACKOUT else GuardMode.NONE
                }
            }
            Log.d(TAG, "setMode requested=$mode applied=$appliedMode fgPkg=$lockedForegroundPkg")
            _state.value = GuardState(mode = appliedMode, serviceEnabled = true)
            broadcastStateToWatch(applicationContext)
        }
    }

    fun lockScreenNow() {
        mainHandler.post {
            lockedForegroundPkg = ""
            lockActivatedAtMs = 0L
            removeOverlayInternal()
            _state.value = GuardState(mode = GuardMode.NONE, serviceEnabled = true)
            val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            Log.d(TAG, "lockScreenNow performGlobalAction=$ok")
            broadcastStateToWatch(applicationContext)
        }
    }

    private fun showOverlayInternal(blackout: Boolean): Boolean {
        val wm = windowManager ?: (getSystemService(WINDOW_SERVICE) as? WindowManager)?.also {
            windowManager = it
        } ?: return false
        removeOverlayInternal()

        val blocker = View(this).apply {
            // 1/255 alpha prevents SurfaceFlinger/InputFlinger from optimizing away an empty transparent touch surface
            setBackgroundColor(if (blackout) Color.BLACK else Color.argb(1, 0, 0, 0))
            isClickable = true
            isFocusable = false
            setOnTouchListener { _, _ -> true }
        }

        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            screenBrightness = if (blackout) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }

        return try {
            wm.addView(blocker, params)
            overlayView = blocker
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add accessibility overlay (blackout=$blackout)", e)
            overlayView = null
            false
        }
    }

    private fun removeOverlayInternal() {
        val view = overlayView ?: return
        try {
            windowManager?.removeViewImmediate(view)
        } catch (_: Exception) {
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    private fun vibrateShort() {
        vibrateEffect(VibrationEffect.createOneShot(90L, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun vibrateDouble() {
        vibrateEffect(VibrationEffect.createWaveform(longArrayOf(0L, 65L, 70L, 65L), -1))
    }

    private fun vibrateEffect(effect: VibrationEffect) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val v = getSystemService(VIBRATOR_SERVICE) as Vibrator
                v.vibrate(effect)
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "TouchGuard"
        const val PATH_CMD_FREEZE = "/tg/cmd/freeze"
        const val PATH_CMD_BLACKOUT = "/tg/cmd/blackout"
        const val PATH_CMD_LOCK_SCREEN = "/tg/cmd/lock_screen"
        const val PATH_CMD_STATUS = "/tg/cmd/status"
        const val PATH_STATE = "/tg/state"

        @Volatile
        var instance: TouchGuardAccessibilityService? = null
            private set

        private val _state = MutableStateFlow(GuardState())
        val state: StateFlow<GuardState> = _state.asStateFlow()

        fun broadcastStateToWatch(context: Context) {
            val current = _state.value
            TouchGuardBleServer.notifyState(current.mode, current.serviceEnabled)
            val payload = "${current.mode.name}|${if (current.serviceEnabled) 1 else 0}".toByteArray(Charsets.UTF_8)
            Wearable.getNodeClient(context).connectedNodes
                .addOnSuccessListener { nodes ->
                    val messageClient = Wearable.getMessageClient(context)
                    nodes.forEach { node ->
                        messageClient.sendMessage(node.id, PATH_STATE, payload)
                    }
                }
        }
    }
}

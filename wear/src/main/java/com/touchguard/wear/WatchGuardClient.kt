package com.touchguard.wear

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class GuardMode {
    NONE,
    FREEZE,
    BLACKOUT
}

enum class GuardTarget {
    PHONE,
    TABLET
}

data class WatchGuardUiState(
    val target: GuardTarget = GuardTarget.PHONE,
    val mode: GuardMode = GuardMode.NONE,
    val serviceEnabled: Boolean = false,
    val phoneConnected: Boolean = false,
    val phoneName: String = "",
    val statusMessage: String = "Kontrol ediliyor..."
)

object WatchGuardClient {
    const val PATH_CMD_FREEZE = "/tg/cmd/freeze"
    const val PATH_CMD_BLACKOUT = "/tg/cmd/blackout"
    const val PATH_CMD_LOCK_SCREEN = "/tg/cmd/lock_screen"
    const val PATH_CMD_STATUS = "/tg/cmd/status"
    const val PATH_STATE = "/tg/state"

    private const val PREFS = "touchguard_wear_prefs"
    private const val KEY_TARGET = "active_target"

    private val _uiState = MutableStateFlow(WatchGuardUiState())
    val uiState: StateFlow<WatchGuardUiState> = _uiState.asStateFlow()

    fun loadTarget(context: Context): GuardTarget {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TARGET, GuardTarget.PHONE.name)
        val target = runCatching { GuardTarget.valueOf(raw ?: GuardTarget.PHONE.name) }
            .getOrDefault(GuardTarget.PHONE)
        if (_uiState.value.target != target) {
            _uiState.value = _uiState.value.copy(target = target)
        }
        return target
    }

    fun selectTarget(context: Context, target: GuardTarget) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TARGET, target.name)
            .apply()
        if (target == GuardTarget.PHONE) {
            WatchBleGuardClient.disconnect()
        }
        _uiState.value = WatchGuardUiState(
            target = target,
            statusMessage = if (target == GuardTarget.TABLET) "Tablet aranıyor..." else "Kontrol ediliyor..."
        )
        refreshConnectionAndStatus(context)
    }

    fun refreshConnectionAndStatus(context: Context) {
        val target = loadTarget(context)
        if (target == GuardTarget.TABLET) {
            WatchBleGuardClient.connectOrRefresh(context)
            return
        }

        Wearable.getNodeClient(context).connectedNodes
            .addOnSuccessListener { nodes ->
                if (_uiState.value.target != GuardTarget.PHONE) return@addOnSuccessListener
                val phone = nodes.firstOrNull()
                if (phone == null) {
                    _uiState.value = _uiState.value.copy(
                        phoneConnected = false,
                        phoneName = "",
                        statusMessage = "Telefon bağlı değil"
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        phoneConnected = true,
                        phoneName = phone.displayName,
                        statusMessage = if (_uiState.value.serviceEnabled) "Hazır" else "Durum alınıyor..."
                    )
                    Wearable.getMessageClient(context)
                        .sendMessage(phone.id, PATH_CMD_STATUS, ByteArray(0))
                }
                requestTileUpdate(context)
            }
            .addOnFailureListener {
                if (_uiState.value.target != GuardTarget.PHONE) return@addOnFailureListener
                _uiState.value = _uiState.value.copy(
                    phoneConnected = false,
                    statusMessage = "Bağlantı hatası"
                )
            }
    }

    fun sendCommand(context: Context, path: String, arg: String = "toggle") {
        val target = loadTarget(context)
        if (target == GuardTarget.TABLET) {
            WatchBleGuardClient.sendCommand(context, path, arg)
            return
        }

        val payload = arg.toByteArray(Charsets.UTF_8)
        Wearable.getNodeClient(context).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) {
                    _uiState.value = _uiState.value.copy(
                        phoneConnected = false,
                        statusMessage = "Telefon bulunamadı"
                    )
                    return@addOnSuccessListener
                }
                val client = Wearable.getMessageClient(context)
                val firstPhoneName = nodes.first().displayName
                var feedbackSent = false
                nodes.forEach { node ->
                    client.sendMessage(node.id, path, payload)
                        .addOnSuccessListener {
                            if (!feedbackSent) {
                                feedbackSent = true
                                vibrateClick(context)
                                val info = when (path) {
                                    PATH_CMD_LOCK_SCREEN -> "Ekran kilitlendi"
                                    PATH_CMD_FREEZE -> "Komut gönderildi..."
                                    PATH_CMD_BLACKOUT -> "Komut gönderildi..."
                                    else -> "Güncelleniyor..."
                                }
                                _uiState.value = _uiState.value.copy(
                                    phoneConnected = true,
                                    phoneName = firstPhoneName,
                                    statusMessage = info
                                )
                            }
                        }
                        .addOnFailureListener {
                            if (!feedbackSent) {
                                _uiState.value = _uiState.value.copy(
                                    statusMessage = "İletilemedi, tekrar dene"
                                )
                            }
                        }
                }
            }
            .addOnFailureListener {
                _uiState.value = _uiState.value.copy(statusMessage = "Gönderilemedi")
            }
    }

    fun onStateReceivedFromPhone(context: Context, rawPayload: String) {
        if (_uiState.value.target != GuardTarget.PHONE) {
            requestTileUpdate(context)
            return
        }
        applyParsedState(context, isTablet = false, deviceName = _uiState.value.phoneName, rawPayload = rawPayload)
    }

    fun onStateReceivedFromTablet(context: Context, deviceName: String, rawPayload: String) {
        if (_uiState.value.target != GuardTarget.TABLET) return
        applyParsedState(context, isTablet = true, deviceName = deviceName, rawPayload = rawPayload)
    }

    fun onTabletStatusUpdate(connected: Boolean, deviceName: String, statusMessage: String) {
        if (_uiState.value.target != GuardTarget.TABLET) return
        _uiState.value = _uiState.value.copy(
            phoneConnected = connected,
            phoneName = deviceName,
            statusMessage = statusMessage
        )
    }

    fun onTabletCommandSent(context: Context, path: String, deviceName: String) {
        if (_uiState.value.target != GuardTarget.TABLET) return
        vibrateClick(context)
        val info = when (path) {
            PATH_CMD_LOCK_SCREEN -> "Tablet kilitlendi"
            PATH_CMD_FREEZE, PATH_CMD_BLACKOUT -> "Tablete gönderildi..."
            else -> "Güncelleniyor..."
        }
        _uiState.value = _uiState.value.copy(
            phoneConnected = true,
            phoneName = deviceName,
            statusMessage = info
        )
    }

    private fun applyParsedState(
        context: Context,
        isTablet: Boolean,
        deviceName: String,
        rawPayload: String
    ) {
        val parts = rawPayload.split("|")
        val mode = runCatching { GuardMode.valueOf(parts.getOrNull(0) ?: "NONE") }
            .getOrDefault(GuardMode.NONE)
        val enabled = parts.getOrNull(1) == "1"

        val deviceLabel = if (isTablet) "Tablette" else "Telefonda"
        val msg = when {
            !enabled -> "$deviceLabel Erişilebilirlik kapalı!"
            mode == GuardMode.FREEZE -> "Dokunmatik DONDURULDU"
            mode == GuardMode.BLACKOUT -> "SİYAH PERDE AKTİF"
            else -> "Dokunmatik Açık"
        }

        _uiState.value = _uiState.value.copy(
            mode = mode,
            serviceEnabled = enabled,
            phoneConnected = true,
            phoneName = deviceName.ifBlank { if (isTablet) "Tablet" else "Telefon" },
            statusMessage = msg
        )
        requestTileUpdate(context)
    }

    private fun requestTileUpdate(context: Context) {
        try {
            TileService.getUpdater(context).requestUpdate(TouchGuardTileService::class.java)
        } catch (_: Exception) {
        }
    }

    private fun vibrateClick(context: Context) {
        try {
            val effect = VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(effect)
            }
        } catch (_: Exception) {
        }
    }
}

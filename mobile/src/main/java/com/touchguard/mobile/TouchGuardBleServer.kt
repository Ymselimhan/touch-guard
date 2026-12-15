package com.touchguard.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@SuppressLint("MissingPermission")
object TouchGuardBleServer {
    private const val TAG = "TouchGuardBLE"

    val SERVICE_UUID: UUID = UUID.fromString("7a6c1100-9b4f-4c8e-a210-7c0000000001")
    val CMD_CHAR_UUID: UUID = UUID.fromString("7a6c1101-9b4f-4c8e-a210-7c0000000001")
    val STATE_CHAR_UUID: UUID = UUID.fromString("7a6c1102-9b4f-4c8e-a210-7c0000000001")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var gattServer: BluetoothGattServer? = null
    private var stateChar: BluetoothGattCharacteristic? = null
    private var advertiser: BluetoothLeAdvertiser? = null

    private val connectedDevices = ConcurrentHashMap<String, BluetoothDevice>()
    private val subscribedDevices = ConcurrentHashMap.newKeySet<String>()

    private val _advertising = MutableStateFlow(false)
    val advertising: StateFlow<Boolean> = _advertising.asStateFlow()

    private val _connectedWatchName = MutableStateFlow<String?>(null)
    val connectedWatchName: StateFlow<String?> = _connectedWatchName.asStateFlow()

    fun hasBlePermissions(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val adv = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED
        val conn = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        return adv && conn
    }

    @Synchronized
    fun start(context: Context) {
        appContext = context.applicationContext
        if (!hasBlePermissions(context)) {
            Log.w(TAG, "Missing BLE permissions, skipping GATT server start")
            return
        }
        val bm = context.getSystemService(BluetoothManager::class.java) ?: return
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) {
            Log.w(TAG, "Bluetooth disabled, skipping GATT server start")
            return
        }
        if (gattServer != null) {
            if (!_advertising.value) {
                startAdvertising(adapter.bluetoothLeAdvertiser)
            }
            return
        }

        try {
            val server = bm.openGattServer(context.applicationContext, gattCallback) ?: return
            val service = BluetoothGattService(SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

            val cmd = BluetoothGattCharacteristic(
                CMD_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE
            )

            val state = BluetoothGattCharacteristic(
                STATE_CHAR_UUID,
                BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
            val cccd = BluetoothGattDescriptor(
                CCCD_UUID,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
            )
            state.addDescriptor(cccd)

            service.addCharacteristic(cmd)
            service.addCharacteristic(state)
            server.addService(service)

            gattServer = server
            stateChar = state
            startAdvertising(adapter.bluetoothLeAdvertiser)
            Log.i(TAG, "BLE GATT server started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start BLE GATT server", e)
            stop()
        }
    }

    @Synchronized
    fun stop() {
        runCatching { advertiser?.stopAdvertising(advertiseCallback) }
        advertiser = null
        _advertising.value = false
        runCatching { gattServer?.close() }
        gattServer = null
        stateChar = null
        connectedDevices.clear()
        subscribedDevices.clear()
        _connectedWatchName.value = null
    }

    fun notifyState(mode: GuardMode, serviceEnabled: Boolean) {
        val server = gattServer ?: return
        val characteristic = stateChar ?: return
        val payload = "${mode.name}|${if (serviceEnabled) 1 else 0}".toByteArray(Charsets.UTF_8)

        subscribedDevices.toList().forEach { addr ->
            val device = connectedDevices[addr] ?: return@forEach
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    server.notifyCharacteristicChanged(device, characteristic, false, payload)
                } else {
                    @Suppress("DEPRECATION")
                    characteristic.value = payload
                    @Suppress("DEPRECATION")
                    server.notifyCharacteristicChanged(device, characteristic, false)
                }
            }
        }
    }

    private fun startAdvertising(leAdvertiser: BluetoothLeAdvertiser?) {
        if (leAdvertiser == null) return
        advertiser = leAdvertiser
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(SERVICE_UUID))
            .build()

        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()

        runCatching { leAdvertiser.stopAdvertising(advertiseCallback) }
        runCatching { leAdvertiser.startAdvertising(settings, data, scanResponse, advertiseCallback) }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            _advertising.value = true
            Log.i(TAG, "BLE advertising active for $SERVICE_UUID")
        }

        override fun onStartFailure(errorCode: Int) {
            _advertising.value = false
            Log.e(TAG, "BLE advertising failed: $errorCode")
        }
    }

    private val gattCallback = object : BluetoothGattServerCallback() {
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            val addr = device.address
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connectedDevices[addr] = device
                val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Galaxy Watch"
                _connectedWatchName.value = name
                Log.i(TAG, "BLE watch connected: $name ($addr)")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connectedDevices.remove(addr)
                subscribedDevices.remove(addr)
                if (connectedDevices.isEmpty()) {
                    _connectedWatchName.value = null
                }
                Log.i(TAG, "BLE watch disconnected: $addr")
                val ctx = appContext ?: return
                val bm = ctx.getSystemService(BluetoothManager::class.java)
                startAdvertising(bm?.adapter?.bluetoothLeAdvertiser)
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (characteristic.uuid == STATE_CHAR_UUID) {
                val cur = TouchGuardAccessibilityService.state.value
                val payload = "${cur.mode.name}|${if (cur.serviceEnabled) 1 else 0}".toByteArray(Charsets.UTF_8)
                val slice = if (offset >= payload.size) ByteArray(0) else payload.copyOfRange(offset, payload.size)
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
            } else {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, 0, null)
            }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                val enabled = value != null && value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                if (enabled) {
                    subscribedDevices.add(device.address)
                } else {
                    subscribedDevices.remove(device.address)
                }
                if (responseNeeded) {
                    gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                }
                if (enabled) {
                    val cur = TouchGuardAccessibilityService.state.value
                    mainHandler.postDelayed({ notifyState(cur.mode, cur.serviceEnabled) }, 120L)
                }
            } else if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null)
            }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
            }
            if (characteristic.uuid != CMD_CHAR_UUID || value == null) return
            val raw = value.toString(Charsets.UTF_8).trim()
            Log.d(TAG, "BLE cmd received: $raw")
            handleCommand(raw)
        }
    }

    private fun handleCommand(raw: String) {
        val parts = raw.split("|")
        val cmd = parts.getOrNull(0)?.lowercase().orEmpty()
        val arg = parts.getOrNull(1)?.lowercase().orEmpty()
        val service = TouchGuardAccessibilityService.instance

        mainHandler.post {
            when (cmd) {
                "freeze" -> {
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
                        val cur = TouchGuardAccessibilityService.state.value
                        notifyState(cur.mode, cur.serviceEnabled)
                    }
                }

                "blackout" -> {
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
                        val cur = TouchGuardAccessibilityService.state.value
                        notifyState(cur.mode, cur.serviceEnabled)
                    }
                }

                "lock_screen" -> {
                    if (service != null) {
                        service.lockScreenNow()
                    } else {
                        val cur = TouchGuardAccessibilityService.state.value
                        notifyState(cur.mode, cur.serviceEnabled)
                    }
                }

                "status" -> {
                    val cur = TouchGuardAccessibilityService.state.value
                    notifyState(cur.mode, cur.serviceEnabled)
                }
            }
        }
    }
}

package com.touchguard.wear

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.UUID

@SuppressLint("MissingPermission")
object WatchBleGuardClient {
    private const val TAG = "TouchGuardWearBLE"

    val SERVICE_UUID: UUID = UUID.fromString("7a6c1100-9b4f-4c8e-a210-7c0000000001")
    val CMD_CHAR_UUID: UUID = UUID.fromString("7a6c1101-9b4f-4c8e-a210-7c0000000001")
    val STATE_CHAR_UUID: UUID = UUID.fromString("7a6c1102-9b4f-4c8e-a210-7c0000000001")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private val mainHandler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var scanner: BluetoothLeScanner? = null
    private var activeGatt: BluetoothGatt? = null
    private var cmdCharacteristic: BluetoothGattCharacteristic? = null
    private var connectedDeviceName: String = "Tablet"
    @Volatile
    private var isScanning = false
    @Volatile
    private var isConnecting = false
    @Volatile
    private var isReady = false
    @Volatile
    private var pendingCommand: String? = null

    private const val CONNECT_TIMEOUT_MS = 10_000L

    private val scanTimeoutRunnable = Runnable {
        if (isScanning && !isReady && !isConnecting) {
            stopScan()
            WatchGuardClient.onTabletStatusUpdate(
                connected = false,
                deviceName = "",
                statusMessage = "Tablet bulunamadı (TouchGuard açık mı?)"
            )
        }
    }

    private val connectTimeoutRunnable = Runnable {
        if (isConnecting && !isReady) {
            Log.w(TAG, "BLE GATT connect/discover timeout")
            closeGatt()
            WatchGuardClient.onTabletStatusUpdate(
                connected = false,
                deviceName = "",
                statusMessage = "Bağlantı zaman aşımı, tekrar dene"
            )
        }
    }

    fun hasBlePermissions(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val scan = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
            val conn = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            return scan && conn
        }
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun connectOrRefresh(context: Context) {
        appContext = context.applicationContext
        if (!hasBlePermissions(context)) {
            WatchGuardClient.onTabletStatusUpdate(
                connected = false,
                deviceName = "",
                statusMessage = "Bluetooth izni gerekli"
            )
            return
        }
        if (isReady && activeGatt != null && cmdCharacteristic != null) {
            writeRaw("status|")
            return
        }
        if (isConnecting || isScanning) return
        startScan(context.applicationContext)
    }

    fun sendCommand(context: Context, path: String, arg: String) {
        val cmdName = when (path) {
            WatchGuardClient.PATH_CMD_FREEZE -> "freeze"
            WatchGuardClient.PATH_CMD_BLACKOUT -> "blackout"
            WatchGuardClient.PATH_CMD_LOCK_SCREEN -> "lock_screen"
            WatchGuardClient.PATH_CMD_STATUS -> "status"
            else -> return
        }
        val raw = "$cmdName|$arg"
        if (isReady && activeGatt != null && cmdCharacteristic != null) {
            val ok = writeRaw(raw)
            if (ok) {
                WatchGuardClient.onTabletCommandSent(context, path, connectedDeviceName)
            } else {
                WatchGuardClient.onTabletStatusUpdate(
                    connected = false,
                    deviceName = "",
                    statusMessage = "Tablete iletilemedi, tekrar dene"
                )
            }
        } else {
            pendingCommand = raw
            connectOrRefresh(context)
        }
    }

    fun disconnect() {
        mainHandler.removeCallbacks(scanTimeoutRunnable)
        mainHandler.removeCallbacks(connectTimeoutRunnable)
        stopScan()
        closeGatt()
        pendingCommand = null
    }

    private fun startScan(context: Context) {
        val bm = context.getSystemService(BluetoothManager::class.java) ?: return
        val adapter = bm.adapter ?: return
        if (!adapter.isEnabled) {
            WatchGuardClient.onTabletStatusUpdate(false, "", "Bluetooth kapalı")
            return
        }
        val leScanner = adapter.bluetoothLeScanner ?: return
        scanner = leScanner

        try {
            val filters = listOf(
                ScanFilter.Builder()
                    .setServiceUuid(ParcelUuid(SERVICE_UUID))
                    .build()
            )
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            isScanning = true
            WatchGuardClient.onTabletStatusUpdate(false, "", "Tablet aranıyor...")
            leScanner.startScan(filters, settings, scanCallback)
            mainHandler.removeCallbacks(scanTimeoutRunnable)
            mainHandler.postDelayed(scanTimeoutRunnable, 9000L)
            Log.i(TAG, "Started BLE scan for TouchGuard Tablet")
        } catch (e: Exception) {
            isScanning = false
            Log.e(TAG, "BLE scan failed", e)
            WatchGuardClient.onTabletStatusUpdate(false, "", "BLE tarama hatası")
        }
    }

    private fun stopScan() {
        if (!isScanning) return
        isScanning = false
        mainHandler.removeCallbacks(scanTimeoutRunnable)
        runCatching { scanner?.stopScan(scanCallback) }
    }

    private fun closeGatt() {
        mainHandler.removeCallbacks(connectTimeoutRunnable)
        isConnecting = false
        isReady = false
        cmdCharacteristic = null
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            if (isConnecting || isReady) return
            stopScan()
            val ctx = appContext
            if (ctx == null) {
                isConnecting = false
                WatchGuardClient.onTabletStatusUpdate(false, "", "Bağlantı başlatılamadı")
                return
            }
            connectedDeviceName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Tablet"
            WatchGuardClient.onTabletStatusUpdate(false, connectedDeviceName, "Tablete bağlanıyor...")
            Log.i(TAG, "Connecting BLE GATT to $connectedDeviceName (${device.address})")
            closeGatt()
            isConnecting = true
            val gatt = runCatching {
                device.connectGatt(ctx, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
            }.getOrNull()
            if (gatt == null) {
                isConnecting = false
                WatchGuardClient.onTabletStatusUpdate(false, "", "Bağlantı başlatılamadı")
                return
            }
            activeGatt = gatt
            mainHandler.removeCallbacks(connectTimeoutRunnable)
            mainHandler.postDelayed(connectTimeoutRunnable, CONNECT_TIMEOUT_MS)
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            Log.e(TAG, "BLE scan error: $errorCode")
            WatchGuardClient.onTabletStatusUpdate(false, "", "Tarama hatası ($errorCode)")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== activeGatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                Log.i(TAG, "Connected to Tablet GATT, discovering services")
                if (!gatt.discoverServices()) {
                    closeGatt()
                    WatchGuardClient.onTabletStatusUpdate(false, "", "Servis keşfi başarısız")
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                Log.w(TAG, "Disconnected from Tablet GATT (status=$status)")
                closeGatt()
                WatchGuardClient.onTabletStatusUpdate(false, "", "Tablet bağlantısı koptu")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== activeGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                closeGatt()
                WatchGuardClient.onTabletStatusUpdate(false, "", "Servis bulunamadı")
                return
            }
            val service = gatt.getService(SERVICE_UUID)
            val cmd = service?.getCharacteristic(CMD_CHAR_UUID)
            val state = service?.getCharacteristic(STATE_CHAR_UUID)
            if (service == null || cmd == null || state == null) {
                closeGatt()
                WatchGuardClient.onTabletStatusUpdate(false, "", "TouchGuard servisi yok")
                return
            }
            cmdCharacteristic = cmd
            gatt.setCharacteristicNotification(state, true)
            val cccd = state.getDescriptor(CCCD_UUID)
            if (cccd != null) {
                val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(cccd)
                }
                if (!started) {
                    markReadyAndFlush(gatt)
                }
            } else {
                markReadyAndFlush(gatt)
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt !== activeGatt) return
            markReadyAndFlush(gatt)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt !== activeGatt || characteristic.uuid != STATE_CHAR_UUID) return
            val payload = value.toString(Charsets.UTF_8).trim()
            Log.d(TAG, "BLE state received: $payload")
            appContext?.let { WatchGuardClient.onStateReceivedFromTablet(it, connectedDeviceName, payload) }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            onCharacteristicChanged(gatt, characteristic, value)
        }
    }

    private fun markReadyAndFlush(gatt: BluetoothGatt) {
        mainHandler.removeCallbacks(connectTimeoutRunnable)
        isConnecting = false
        isReady = true
        WatchGuardClient.onTabletStatusUpdate(true, connectedDeviceName, "Tablet bağlı")
        val pending = pendingCommand
        pendingCommand = null
        if (pending != null) {
            writeRaw(pending)
        } else {
            writeRaw("status|")
        }
    }

    private fun writeRaw(raw: String): Boolean {
        val gatt = activeGatt ?: return false
        val char = cmdCharacteristic ?: return false
        val bytes = raw.toByteArray(Charsets.UTF_8)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(
                    char,
                    bytes,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                char.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                char.value = bytes
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(char)
            }
        }.getOrDefault(false)
    }
}

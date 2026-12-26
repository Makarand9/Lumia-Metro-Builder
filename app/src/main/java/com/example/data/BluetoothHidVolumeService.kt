package com.example.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.model.BluetoothDeviceItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Turns the Android phone into a standard Bluetooth HID Keyboard + Consumer Control remote
 * (Report ID 1: Boot Keyboard for Windows 10 Mobile HID Host compatibility;
 *  Report ID 2: Consumer Control for Volume Up, Volume Down, Mute, Play/Pause).
 */
class BluetoothHidVolumeService(private val context: Context) {

    interface Listener {
        fun onConnectionStateChanged(
            isConnected: Boolean,
            isConnecting: Boolean,
            connectedDeviceName: String?,
            connectedDeviceAddress: String?,
            statusText: String
        )

        fun onLog(tag: String, message: String, isError: Boolean = false)
    }

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val callbackExecutor = Executors.newSingleThreadScheduledExecutor()
    private val sendMutex = Mutex()

    @Volatile
    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var isAppRegistered: Boolean = false

    @Volatile
    private var isRegistering: Boolean = false

    @Volatile
    private var connectedDevice: BluetoothDevice? = null

    @Volatile
    private var pendingConnectAddress: String? = null

    @Volatile
    private var connectTimeoutTask: ScheduledFuture<*>? = null

    private var listener: Listener? = null

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun isSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && bluetoothAdapter != null
    }

    fun isBluetoothEnabled(): Boolean {
        return bluetoothAdapter?.isEnabled == true
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDeviceItem> {
        if (!isSupported() || !hasConnectPermission()) return emptyList()
        ensureHidRegistered()
        val bonded = bluetoothAdapter?.bondedDevices.orEmpty()
        return bonded.map { device ->
            val name = device.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Device"
            val lower = name.lowercase()
            val isLikelyLumia = lower.contains("lumia") ||
                lower.contains("nokia") ||
                lower.contains("windows") ||
                lower.contains("rm-1045") ||
                lower.contains("930")
            BluetoothDeviceItem(
                name = name,
                address = device.address,
                isLikelyLumia = isLikelyLumia
            )
        }.sortedWith(
            compareByDescending<BluetoothDeviceItem> { it.isLikelyLumia }
                .thenBy { it.name.lowercase() }
        )
    }

    @SuppressLint("MissingPermission")
    fun ensureHidRegistered() {
        if (!isSupported() || !hasConnectPermission() || !isBluetoothEnabled()) return
        val adapter = bluetoothAdapter ?: return
        val proxy = hidDevice
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (proxy == null) {
                val ok = runCatching {
                    adapter.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
                }.getOrDefault(false)
                listener?.onLog("BT-HID", "getProfileProxy(HID_DEVICE) -> $ok")
            } else if (!isAppRegistered && !isRegistering) {
                registerHidApp(proxy)
            }
        }
    }

    private fun cancelConnectTimeout() {
        connectTimeoutTask?.cancel(false)
        connectTimeoutTask = null
    }

    private fun scheduleConnectTimeout(targetLabel: String, address: String) {
        cancelConnectTimeout()
        connectTimeoutTask = callbackExecutor.schedule({
            if (pendingConnectAddress == address && connectedDevice == null) {
                pendingConnectAddress = null
                listener?.onConnectionStateChanged(
                    isConnected = false,
                    isConnecting = false,
                    connectedDeviceName = null,
                    connectedDeviceAddress = null,
                    statusText = "TIMED OUT • RE-PAIR AS HID"
                )
                listener?.onLog(
                    "BT-HID",
                    "Timeout (12s) connecting to $targetLabel. Check: proxy=${hidDevice != null}, registered=$isAppRegistered. Unpair on both phones, tap PAIR AS HID REMOTE, then pair from Lumia Bluetooth.",
                    isError = true
                )
            }
        }, 12L, TimeUnit.SECONDS)
    }

    @SuppressLint("MissingPermission")
    fun connectToDevice(address: String) {
        if (!isSupported()) {
            listener?.onLog("BT-HID", "Bluetooth HID requires Android 9+ with Bluetooth hardware.", isError = true)
            return
        }
        if (!hasConnectPermission()) {
            listener?.onLog("BT-HID", "BLUETOOTH_CONNECT permission not granted.", isError = true)
            return
        }
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            listener?.onLog("BT-HID", "Bluetooth adapter is OFF.", isError = true)
            return
        }

        pendingConnectAddress = address
        val target = adapter.bondedDevices?.firstOrNull { it.address == address }
        val targetLabel = target?.name ?: address

        listener?.onConnectionStateChanged(
            isConnected = false,
            isConnecting = true,
            connectedDeviceName = targetLabel,
            connectedDeviceAddress = address,
            statusText = "CONNECTING TO $targetLabel…"
        )
        listener?.onLog(
            "BT-HID",
            "Connect requested -> $targetLabel ($address) [proxy=${hidDevice != null}, registered=$isAppRegistered, registering=$isRegistering]"
        )
        scheduleConnectTimeout(targetLabel, address)

        val proxy = hidDevice
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && proxy != null && isAppRegistered) {
            initiateHidConnect(proxy, address)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && proxy != null && isRegistering) {
            listener?.onLog("BT-HID", "Waiting for in-flight HID registration callback…")
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && proxy != null) {
            registerHidApp(proxy)
        } else {
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                adapter.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
            } else {
                false
            }
            listener?.onLog("BT-HID", "getProfileProxy(HID_DEVICE) -> $ok")
            if (!ok) {
                cancelConnectTimeout()
                pendingConnectAddress = null
                listener?.onConnectionStateChanged(
                    isConnected = false,
                    isConnecting = false,
                    connectedDeviceName = null,
                    connectedDeviceAddress = null,
                    statusText = "HID PROFILE UNAVAILABLE"
                )
                listener?.onLog("BT-HID", "Android Bluetooth HID Device profile could not be opened.", isError = true)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        cancelConnectTimeout()
        pendingConnectAddress = null
        val proxy = hidDevice
        val device = connectedDevice
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && proxy != null && device != null && hasConnectPermission()) {
            val ok = runCatching { proxy.disconnect(device) }.getOrDefault(false)
            listener?.onLog("BT-HID", "hid.disconnect(${device.address}) -> $ok")
        }
        connectedDevice = null
        listener?.onConnectionStateChanged(
            isConnected = false,
            isConnecting = false,
            connectedDeviceName = null,
            connectedDeviceAddress = null,
            statusText = "DISCONNECTED"
        )
    }

    @SuppressLint("MissingPermission")
    fun release() {
        cancelConnectTimeout()
        pendingConnectAddress = null
        val proxy = hidDevice
        val adapter = bluetoothAdapter
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && proxy != null) {
            if (hasConnectPermission()) {
                connectedDevice?.let { dev -> runCatching { proxy.disconnect(dev) } }
                if (isAppRegistered) {
                    runCatching { proxy.unregisterApp() }
                }
            }
            if (adapter != null) {
                runCatching { adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy) }
            }
        }
        hidDevice = null
        isAppRegistered = false
        isRegistering = false
        connectedDevice = null
        callbackExecutor.shutdownNow()
    }

    suspend fun sendVolumeStep(up: Boolean, count: Int = 1): Boolean {
        val safeCount = count.coerceIn(1, 30)
        val mask = if (up) MASK_VOLUME_UP else MASK_VOLUME_DOWN
        return sendConsumerPulses(mask, safeCount)
    }

    suspend fun sendMuteToggle(): Boolean {
        return sendConsumerPulses(MASK_MUTE, 1)
    }

    suspend fun sendPlayPause(): Boolean {
        return sendConsumerPulses(MASK_PLAY_PAUSE, 1)
    }

    @SuppressLint("MissingPermission")
    private suspend fun sendConsumerPulses(mask: Byte, count: Int): Boolean = withContext(Dispatchers.IO) {
        if (!hasConnectPermission()) return@withContext false
        val proxy = hidDevice ?: return@withContext false
        val host = connectedDevice ?: return@withContext false

        sendMutex.withLock {
            var allOk = true
            repeat(count) {
                val downOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { proxy.sendReport(host, REPORT_ID_CONSUMER, byteArrayOf(mask)) }.getOrDefault(false)
                } else {
                    false
                }
                delay(32L)
                val upOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { proxy.sendReport(host, REPORT_ID_CONSUMER, byteArrayOf(0x00)) }.getOrDefault(false)
                } else {
                    false
                }
                if (!downOk || !upOk) {
                    allOk = false
                    listener?.onLog("BT-HID", "sendReport(id=2, mask=$mask) -> down=$downOk, up=$upOk", isError = true)
                }
                if (count > 1) {
                    delay(22L)
                }
            }
            allOk
        }
    }

    @SuppressLint("MissingPermission")
    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            listener?.onLog("BT-HID", "onServiceConnected(profile=$profile, isHid=${proxy is BluetoothHidDevice})")
            if (profile == BluetoothProfile.HID_DEVICE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val hid = proxy as? BluetoothHidDevice ?: return
                hidDevice = hid
                registerHidApp(hid)
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            listener?.onLog("BT-HID", "onServiceDisconnected(profile=$profile)", isError = true)
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = null
                isAppRegistered = false
                isRegistering = false
                connectedDevice = null
                listener?.onConnectionStateChanged(
                    isConnected = false,
                    isConnecting = false,
                    connectedDeviceName = null,
                    connectedDeviceAddress = null,
                    statusText = "DISCONNECTED"
                )
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    private fun registerHidApp(hid: BluetoothHidDevice, retryAfterUnregister: Boolean = true) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !hasConnectPermission()) return
        if (isAppRegistered || isRegistering) return
        isRegistering = true
        val sdpSettings = BluetoothHidDeviceAppSdpSettings(
            "Lumia Metro Remote",
            "Keyboard & Volume HID Remote",
            "Lumia Metro Builder",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            HID_REPORT_DESCRIPTOR
        )
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800,
            9,
            0,
            11250,
            BluetoothHidDeviceAppQosSettings.MAX
        )
        val registered = runCatching {
            hid.registerApp(sdpSettings, null, qos, callbackExecutor, createHidCallback())
        }.getOrDefault(false)
        listener?.onLog("BT-HID", "registerApp(SUBCLASS1_KEYBOARD, desc=${HID_REPORT_DESCRIPTOR.size}B) -> $registered")
        if (!registered) {
            if (retryAfterUnregister) {
                listener?.onLog("BT-HID", "Clearing stale HID registration & retrying in 400ms…")
                runCatching { hid.unregisterApp() }
                callbackExecutor.schedule({
                    isRegistering = false
                    registerHidApp(hid, retryAfterUnregister = false)
                }, 400L, TimeUnit.MILLISECONDS)
                return
            }
            isRegistering = false
            cancelConnectTimeout()
            pendingConnectAddress = null
            listener?.onConnectionStateChanged(
                isConnected = false,
                isConnecting = false,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                statusText = "REGISTER FAILED"
            )
            listener?.onLog(
                "BT-HID",
                "registerApp() returned false twice. Close any other Bluetooth keyboard/remote app and retry.",
                isError = true
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    private fun initiateHidConnect(hid: BluetoothHidDevice, address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !hasConnectPermission()) return
        val target = bluetoothAdapter?.bondedDevices?.firstOrNull { it.address == address }
        if (target == null) {
            cancelConnectTimeout()
            pendingConnectAddress = null
            listener?.onConnectionStateChanged(
                isConnected = false,
                isConnecting = false,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                statusText = "NOT PAIRED"
            )
            listener?.onLog("BT-HID", "Device $address not found in bondedDevices.", isError = true)
            return
        }
        val stateNow = runCatching { hid.getConnectionState(target) }.getOrDefault(-1)
        val ok = runCatching { hid.connect(target) }.getOrDefault(false)
        listener?.onLog("BT-HID", "hid.connect(${target.name}, prevState=$stateNow) -> $ok")
        if (!ok) {
            cancelConnectTimeout()
            pendingConnectAddress = null
            listener?.onConnectionStateChanged(
                isConnected = false,
                isConnecting = false,
                connectedDeviceName = null,
                connectedDeviceAddress = null,
                statusText = "CONNECT FAILED"
            )
            listener?.onLog(
                "BT-HID",
                "hid.connect() returned false for ${target.name ?: address}. Ensure Bluetooth is ON on Lumia 930.",
                isError = true
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    @SuppressLint("MissingPermission")
    private fun createHidCallback() = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isRegistering = false
            isAppRegistered = registered
            listener?.onLog("BT-HID", "onAppStatusChanged(registered=$registered, plugged=${pluggedDevice?.address})")
            if (registered) {
                val targetAddr = pendingConnectAddress
                val proxy = hidDevice
                if (targetAddr != null && proxy != null) {
                    initiateHidConnect(proxy, targetAddr)
                }
            } else {
                connectedDevice = null
                listener?.onConnectionStateChanged(
                    isConnected = false,
                    isConnecting = false,
                    connectedDeviceName = null,
                    connectedDeviceAddress = null,
                    statusText = "DISCONNECTED"
                )
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            val stateName = when (state) {
                BluetoothProfile.STATE_CONNECTED -> "CONNECTED(2)"
                BluetoothProfile.STATE_CONNECTING -> "CONNECTING(1)"
                BluetoothProfile.STATE_DISCONNECTED -> "DISCONNECTED(0)"
                BluetoothProfile.STATE_DISCONNECTING -> "DISCONNECTING(3)"
                else -> "STATE($state)"
            }
            val deviceName = if (hasConnectPermission()) {
                device?.name?.takeIf { it.isNotBlank() } ?: device?.address ?: "Lumia"
            } else {
                "Lumia"
            }
            val deviceAddress = device?.address
            listener?.onLog("BT-HID", "onConnectionStateChanged($deviceName, $stateName)")

            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    cancelConnectTimeout()
                    connectedDevice = device
                    pendingConnectAddress = null
                    listener?.onConnectionStateChanged(
                        isConnected = true,
                        isConnecting = false,
                        connectedDeviceName = deviceName,
                        connectedDeviceAddress = deviceAddress,
                        statusText = "CONNECTED • $deviceName"
                    )
                }

                BluetoothProfile.STATE_CONNECTING -> {
                    listener?.onConnectionStateChanged(
                        isConnected = false,
                        isConnecting = true,
                        connectedDeviceName = deviceName,
                        connectedDeviceAddress = deviceAddress,
                        statusText = "CONNECTING • $deviceName…"
                    )
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (connectedDevice?.address == deviceAddress || pendingConnectAddress == deviceAddress) {
                        cancelConnectTimeout()
                        connectedDevice = null
                        pendingConnectAddress = null
                        listener?.onConnectionStateChanged(
                            isConnected = false,
                            isConnecting = false,
                            connectedDeviceName = null,
                            connectedDeviceAddress = null,
                            statusText = "DISCONNECTED"
                        )
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            listener?.onLog("BT-HID", "onGetReport(type=$type, id=$id, size=$bufferSize)")
            val proxy = hidDevice ?: return
            val host = device ?: return
            val emptyReport = when (id.toInt()) {
                REPORT_ID_KEYBOARD -> ByteArray(8)
                REPORT_ID_CONSUMER -> ByteArray(1)
                else -> ByteArray(1)
            }
            runCatching { proxy.replyReport(host, type, id, emptyReport) }
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            listener?.onLog("BT-HID", "onSetReport(type=$type, id=$id, len=${data?.size ?: 0})")
            val proxy = hidDevice ?: return
            val host = device ?: return
            runCatching { proxy.reportError(host, BluetoothHidDevice.ERROR_RSP_SUCCESS) }
        }

        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {
            listener?.onLog("BT-HID", "onSetProtocol(protocol=$protocol)")
            val proxy = hidDevice ?: return
            val host = device ?: return
            runCatching { proxy.reportError(host, BluetoothHidDevice.ERROR_RSP_SUCCESS) }
        }
    }

    companion object {
        private const val REPORT_ID_KEYBOARD = 1
        private const val REPORT_ID_CONSUMER = 2

        private const val MASK_VOLUME_UP: Byte = 0x01
        private const val MASK_VOLUME_DOWN: Byte = 0x02
        private const val MASK_MUTE: Byte = 0x04
        private const val MASK_PLAY_PAUSE: Byte = 0x08

        /**
         * Composite USB HID Report Descriptor required by Windows 10 Mobile's Bluetooth HID Host:
         * - Report ID 1: Standard Boot Keyboard (8 bytes) so Windows 10 Mobile accepts the HID connection
         * - Report ID 2: Consumer Control (1 byte) for Volume Up, Volume Down, Mute, Play/Pause
         */
        private val HID_REPORT_DESCRIPTOR = byteArrayOf(
            // === Report ID 1: Standard Keyboard ===
            0x05.toByte(), 0x01.toByte(), // Usage Page (Generic Desktop)
            0x09.toByte(), 0x06.toByte(), // Usage (Keyboard)
            0xA1.toByte(), 0x01.toByte(), // Collection (Application)
            0x85.toByte(), 0x01.toByte(), //   Report ID (1)
            0x05.toByte(), 0x07.toByte(), //   Usage Page (Key Codes)
            0x19.toByte(), 0xE0.toByte(), //   Usage Minimum (224)
            0x29.toByte(), 0xE7.toByte(), //   Usage Maximum (231)
            0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
            0x25.toByte(), 0x01.toByte(), //   Logical Maximum (1)
            0x75.toByte(), 0x01.toByte(), //   Report Size (1)
            0x95.toByte(), 0x08.toByte(), //   Report Count (8)
            0x81.toByte(), 0x02.toByte(), //   Input (Data, Var, Abs) - Modifiers
            0x95.toByte(), 0x01.toByte(), //   Report Count (1)
            0x75.toByte(), 0x08.toByte(), //   Report Size (8)
            0x81.toByte(), 0x01.toByte(), //   Input (Const) - Reserved
            0x95.toByte(), 0x06.toByte(), //   Report Count (6)
            0x75.toByte(), 0x08.toByte(), //   Report Size (8)
            0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
            0x25.toByte(), 0x65.toByte(), //   Logical Maximum (101)
            0x05.toByte(), 0x07.toByte(), //   Usage Page (Key Codes)
            0x19.toByte(), 0x00.toByte(), //   Usage Minimum (0)
            0x29.toByte(), 0x65.toByte(), //   Usage Maximum (101)
            0x81.toByte(), 0x00.toByte(), //   Input (Data, Array) - Keycodes
            0xC0.toByte(),                // End Collection

            // === Report ID 2: Consumer Control (Volume / Media) ===
            0x05.toByte(), 0x0C.toByte(), // Usage Page (Consumer)
            0x09.toByte(), 0x01.toByte(), // Usage (Consumer Control)
            0xA1.toByte(), 0x01.toByte(), // Collection (Application)
            0x85.toByte(), 0x02.toByte(), //   Report ID (2)
            0x15.toByte(), 0x00.toByte(), //   Logical Minimum (0)
            0x25.toByte(), 0x01.toByte(), //   Logical Maximum (1)
            0x75.toByte(), 0x01.toByte(), //   Report Size (1)
            0x95.toByte(), 0x06.toByte(), //   Report Count (6)
            0x09.toByte(), 0xE9.toByte(), //   Usage (Volume Increment)    bit 0 (0x01)
            0x09.toByte(), 0xEA.toByte(), //   Usage (Volume Decrement)    bit 1 (0x02)
            0x09.toByte(), 0xE2.toByte(), //   Usage (Mute)                bit 2 (0x04)
            0x09.toByte(), 0xCD.toByte(), //   Usage (Play/Pause)          bit 3 (0x08)
            0x09.toByte(), 0xB5.toByte(), //   Usage (Scan Next Track)     bit 4 (0x10)
            0x09.toByte(), 0xB6.toByte(), //   Usage (Scan Previous Track) bit 5 (0x20)
            0x81.toByte(), 0x02.toByte(), //   Input (Data, Var, Abs)
            0x75.toByte(), 0x02.toByte(), //   Report Size (2)
            0x95.toByte(), 0x01.toByte(), //   Report Count (1)
            0x81.toByte(), 0x03.toByte(), //   Input (Const, Var, Abs)     2-bit padding
            0xC0.toByte()                 // End Collection
        )
    }
}

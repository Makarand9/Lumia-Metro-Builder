package com.example.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the Bluetooth HID volume connection alive when Lumia Metro Builder is in the background
 * or the screen is locked, and exposes Vol - / Vol + / Disconnect buttons in the notification shade.
 */
class LumiaHidForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        val bridge = activeBridge

        when (action) {
            ACTION_START, ACTION_UPDATE -> {
                val deviceName = intent?.getStringExtra(EXTRA_DEVICE_NAME)
                    ?: bridge?.currentDeviceName()
                    ?: "Lumia 930"
                val volumeLevel = intent?.getIntExtra(EXTRA_VOLUME_LEVEL, bridge?.currentVolume() ?: 15)
                    ?: (bridge?.currentVolume() ?: 15)
                val isMuted = intent?.getBooleanExtra(EXTRA_IS_MUTED, bridge?.isMuted() ?: false)
                    ?: (bridge?.isMuted() ?: false)
                val statusText = intent?.getStringExtra(EXTRA_STATUS_TEXT)
                    ?: bridge?.currentStatusText()
                    ?: "CONNECTED"

                val notif = buildNotification(deviceName, volumeLevel, isMuted, statusText)
                val started = runCatching {
                    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else {
                        0
                    }
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, notif, fgsType)
                }
                if (started.isFailure) {
                    bridge?.onServiceLog(
                        "BT-FGS",
                        "startForeground failed: ${started.exceptionOrNull()?.message}",
                        isError = true
                    )
                } else if (action == ACTION_START) {
                    bridge?.onServiceLog("BT-FGS", "Background HID service active (connectedDevice).")
                }
            }

            ACTION_VOL_DOWN -> {
                bridge?.onServiceLog("BT-FGS", "Notification action: Vol -1")
                serviceScope.launch { bridge?.onStepVolume(-1) }
            }

            ACTION_VOL_UP -> {
                bridge?.onServiceLog("BT-FGS", "Notification action: Vol +1")
                serviceScope.launch { bridge?.onStepVolume(1) }
            }

            ACTION_DISCONNECT -> {
                bridge?.onServiceLog("BT-FGS", "Notification action: Disconnect")
                bridge?.onDisconnectRequested()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_STOP -> {
                bridge?.onServiceLog("BT-FGS", "Background HID service stopped.")
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    private fun stopForegroundCompat() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lumia Remote Volume",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps Bluetooth HID volume control connected to your Lumia 930."
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        deviceName: String,
        volumeLevel: Int,
        isMuted: Boolean,
        statusText: String
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            100,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val volDownPending = actionPendingIntent(ACTION_VOL_DOWN, 101)
        val volUpPending = actionPendingIntent(ACTION_VOL_UP, 102)
        val disconnectPending = actionPendingIntent(ACTION_DISCONNECT, 103)

        val volLabel = if (isMuted) "Muted (0/30)" else "Volume $volumeLevel/30"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("$deviceName • $volLabel")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_media_previous, "Vol -", volDownPending)
            .addAction(android.R.drawable.ic_media_next, "Vol +", volUpPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", disconnectPending)
            .build()
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, LumiaHidForegroundService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    interface ServiceBridge {
        fun currentDeviceName(): String?
        fun currentVolume(): Int
        fun isMuted(): Boolean
        fun currentStatusText(): String
        fun onStepVolume(delta: Int)
        fun onDisconnectRequested()
        fun onServiceLog(tag: String, message: String, isError: Boolean = false)
    }

    companion object {
        private const val CHANNEL_ID = "lumia_hid_remote_channel"
        private const val NOTIFICATION_ID = 40930

        const val ACTION_START = "com.example.action.LUMIA_HID_START"
        const val ACTION_UPDATE = "com.example.action.LUMIA_HID_UPDATE"
        const val ACTION_STOP = "com.example.action.LUMIA_HID_STOP"
        const val ACTION_VOL_DOWN = "com.example.action.LUMIA_HID_VOL_DOWN"
        const val ACTION_VOL_UP = "com.example.action.LUMIA_HID_VOL_UP"
        const val ACTION_DISCONNECT = "com.example.action.LUMIA_HID_DISCONNECT"

        const val EXTRA_DEVICE_NAME = "device_name"
        const val EXTRA_VOLUME_LEVEL = "volume_level"
        const val EXTRA_IS_MUTED = "is_muted"
        const val EXTRA_STATUS_TEXT = "status_text"

        @Volatile
        var activeBridge: ServiceBridge? = null

        @Volatile
        private var sharedHidService: BluetoothHidVolumeService? = null

        fun getSharedHidService(context: Context): BluetoothHidVolumeService {
            return sharedHidService ?: synchronized(this) {
                sharedHidService ?: BluetoothHidVolumeService(context.applicationContext).also {
                    sharedHidService = it
                }
            }
        }

        fun startOrUpdate(
            context: Context,
            isStart: Boolean,
            deviceName: String,
            volumeLevel: Int,
            isMuted: Boolean,
            statusText: String
        ) {
            val intent = Intent(context.applicationContext, LumiaHidForegroundService::class.java).apply {
                action = if (isStart) ACTION_START else ACTION_UPDATE
                putExtra(EXTRA_DEVICE_NAME, deviceName)
                putExtra(EXTRA_VOLUME_LEVEL, volumeLevel)
                putExtra(EXTRA_IS_MUTED, isMuted)
                putExtra(EXTRA_STATUS_TEXT, statusText)
            }
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure { err ->
                activeBridge?.onServiceLog(
                    "BT-FGS",
                    "startForegroundService error: ${err.message}",
                    isError = true
                )
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, LumiaHidForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.applicationContext.startService(intent)
            }
        }
    }
}

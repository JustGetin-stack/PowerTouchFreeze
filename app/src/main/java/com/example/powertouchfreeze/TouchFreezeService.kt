package com.example.powertouchfreeze

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service that listens for ACTION_SCREEN_OFF broadcasts (power button presses),
 * wakes the screen back up, applies a full-screen touch-blocking overlay, and triggers
 * UnlockActivity for biometric/device-credential unlock on the subsequent power button press.
 */
class TouchFreezeService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isReceiverRegistered = false

    private val screenEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_SCREEN_OFF) return

            val now = System.currentTimeMillis()
            if (now - FreezeStateManager.lastPowerEventTimeMs < DEBOUNCE_MS) {
                return
            }
            FreezeStateManager.lastPowerEventTimeMs = now

            when (FreezeStateManager.status.value) {
                FreezeStateManager.Status.ARMED -> {
                    engageFreeze(showPrompt = false)
                }
                FreezeStateManager.Status.FROZEN,
                FreezeStateManager.Status.UNLOCKING -> {
                    engageFreeze(showPrompt = true)
                }
                FreezeStateManager.Status.DISARMED -> {
                    // Do nothing when disarmed
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        registerScreenReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_ARM -> {
                FreezeStateManager.setArmed()
                startAsForeground(getString(R.string.notif_status_armed))
            }
            ACTION_FREEZE_NOW -> {
                startAsForeground(getString(R.string.notif_status_frozen))
                engageFreeze(showPrompt = false)
            }
            ACTION_PROMPT_UNLOCK -> {
                if (FreezeStateManager.isFrozen) {
                    launchUnlockActivity(triggerBiometric = true)
                }
            }
            ACTION_UNLOCK_SUCCESS -> {
                removeOverlay()
                releaseWakeLock()
                FreezeStateManager.setArmed()
                updateNotification(getString(R.string.notif_status_armed))
            }
            ACTION_STOP_DISARM -> {
                removeOverlay()
                releaseWakeLock()
                FreezeStateManager.setDisarmed()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                if (!FreezeStateManager.isArmed) {
                    FreezeStateManager.setArmed()
                }
                startAsForeground(getString(R.string.notif_status_armed))
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterScreenReceiver()
        removeOverlay()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun engageFreeze(showPrompt: Boolean) {
        if (showPrompt) {
            FreezeStateManager.setUnlocking()
        } else {
            FreezeStateManager.setFrozen()
        }

        acquireScreenWakeLock()
        if (!showPrompt) {
            showTouchBlockingOverlay()
        } else {
            // Temporarily hide touch blocker so the system BiometricPrompt can receive input
            removeOverlay()
        }

        updateNotification(
            if (showPrompt) getString(R.string.notif_status_unlocking)
            else getString(R.string.notif_status_frozen)
        )
        launchUnlockActivity(triggerBiometric = showPrompt)
    }

    private fun showTouchBlockingOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        if (overlayView != null) return

        val view = LayoutInflater.from(this).inflate(R.layout.overlay_touch_blocker, null)
        // Consume all touch events so nothing underneath reacts
        view.setOnTouchListener { _, _ -> true }
        val statusText = view.findViewById<TextView>(R.id.overlayStatusText)
        statusText.text = getString(R.string.overlay_frozen_message)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        runCatching {
            windowManager?.addView(view, params)
            overlayView = view
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        runCatching {
            windowManager?.removeView(view)
        }
        overlayView = null
    }

    private fun launchUnlockActivity(triggerBiometric: Boolean) {
        val intent = Intent(this, UnlockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            putExtra(UnlockActivity.EXTRA_TRIGGER_BIOMETRIC, triggerBiometric)
        }
        startActivity(intent)
    }

    @Suppress("DEPRECATION")
    private fun acquireScreenWakeLock() {
        releaseWakeLock()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE,
            "PowerTouchFreeze::ScreenWakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_WAKE_LOCK_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                runCatching { it.release() }
            }
        }
        wakeLock = null
    }

    private fun registerScreenReceiver() {
        if (isReceiverRegistered) return
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        ContextCompat.registerReceiver(
            this,
            screenEventReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isReceiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!isReceiverRegistered) return
        runCatching { unregisterReceiver(screenEventReceiver) }
        isReceiverRegistered = false
    }

    private fun startAsForeground(contentText: String) {
        val notification = buildNotification(contentText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(contentText: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "power_touch_freeze_channel"
        const val NOTIFICATION_ID = 1001
        private const val DEBOUNCE_MS = 1200L
        private const val MAX_WAKE_LOCK_MS = 10 * 60 * 1000L // 10 minutes safety cap

        const val ACTION_START_ARM = "com.example.powertouchfreeze.ACTION_START_ARM"
        const val ACTION_FREEZE_NOW = "com.example.powertouchfreeze.ACTION_FREEZE_NOW"
        const val ACTION_PROMPT_UNLOCK = "com.example.powertouchfreeze.ACTION_PROMPT_UNLOCK"
        const val ACTION_UNLOCK_SUCCESS = "com.example.powertouchfreeze.ACTION_UNLOCK_SUCCESS"
        const val ACTION_STOP_DISARM = "com.example.powertouchfreeze.ACTION_STOP_DISARM"
    }
}

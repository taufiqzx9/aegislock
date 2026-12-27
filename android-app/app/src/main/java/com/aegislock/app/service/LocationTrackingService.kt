package com.aegislock.app.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import com.aegislock.app.AegisApplication
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.security.SirenManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground GPS + Battery Survival Mode service.
 * Periodically reports location & battery to the AegisLock backend and executes
 * remote commands (SIREN_ON, FAKE_SHUTDOWN_ON, SURVIVAL_MODE_ON).
 */
class LocationTrackingService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var loopJob: Job? = null
    private var survivalMode: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(101, buildNotification())
        if (loopJob?.isActive != true) {
            loopJob = scope.launch {
                while (isActive) {
                    syncOnce()
                    delay(if (survivalMode) 30_000L else 5_000L)
                }
            }
        }
        return START_STICKY
    }

    private suspend fun syncOnce() {
        val state = AegisApiClient.fetchDeviceState()
        if (state != null) {
            survivalMode = state.optBoolean("survivalMode", false)
            if (state.optBoolean("sirenActive", false)) SirenManager.startSiren(this)
            else SirenManager.stopSiren(this)

            val fakeOff = state.optBoolean("fakeShutdown", false)
            val overlayIntent = Intent(this, FakeShutdownOverlayService::class.java)
            if (fakeOff) startService(overlayIntent) else stopService(overlayIntent)
        }

        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)

        runCatching {
            val fused = LocationServices.getFusedLocationProviderClient(this)
            fused.getCurrentLocation(
                if (survivalMode) Priority.PRIORITY_BALANCED_POWER_ACCURACY else Priority.PRIORITY_HIGH_ACCURACY,
                null
            ).addOnSuccessListener { loc ->
                if (loc != null) {
                    scope.launch {
                        AegisApiClient.pushTelemetry(
                            lat = loc.latitude,
                            lng = loc.longitude,
                            accuracy = loc.accuracy,
                            speed = loc.speed * 3.6f,
                            battery = battery,
                            networkType = if (survivalMode) "Survival Cell+GPS" else "5G/Wi-Fi",
                            simPresent = true
                        )
                    }
                }
            }
        }
    }

    private fun buildNotification(): Notification =
        Notification.Builder(this, AegisApplication.CHANNEL_PROTECTION)
            .setContentTitle("AegisLock Protection Active")
            .setContentText("Anti-theft telemetry & remote commands armed")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()

    override fun onDestroy() {
        loopJob?.cancel()
        super.onDestroy()
    }
}

/**
 * Draws a stealth black full-screen overlay simulating a powered-off display
 * while keeping location tracking and remote commands alive underneath.
 * Requires SYSTEM_ALERT_WINDOW permission.
 */
class FakeShutdownOverlayService : Service() {
    private var overlayView: View? = null
    private var windowManager: WindowManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.CENTER
            screenBrightness = 0.0f
        }

        val view = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnLongClickListener {
                // Hidden owner recovery gesture — in production, opens secure PIN verification Activity
                stopSelf()
                true
            }
        }
        runCatching {
            windowManager?.addView(view, params)
            overlayView = view
        }
    }

    override fun onDestroy() {
        overlayView?.let { runCatching { windowManager?.removeView(it) } }
        overlayView = null
        super.onDestroy()
    }
}

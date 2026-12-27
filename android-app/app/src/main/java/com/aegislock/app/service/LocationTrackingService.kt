package com.aegislock.app.service

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.aegislock.app.AegisApplication
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.security.PairingStore
import com.aegislock.app.security.SirenManager
import com.aegislock.app.ui.LostModeActivity
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Crash-safe Foreground GPS + Battery Survival Mode service.
 * Properly checks runtime location permission BEFORE entering location FGS mode
 * (required on Android 14/15 API 34/35 to prevent SecurityException crashes).
 */
class LocationTrackingService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var loopJob: Job? = null
    private var survivalMode: Boolean = false
    private var lastLostMessage: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        AegisApiClient.configure(PairingStore.getApiBase(this), PairingStore.getDeviceId(this))

        val notification = buildNotification()
        val hasLoc = hasLocationPermission()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val fgType = if (hasLoc) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    // Do NOT claim location FGS type without runtime location permission
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
                if (fgType != 0) startForeground(101, notification, fgType)
                else startForeground(101, notification)
            } else {
                startForeground(101, notification)
            }
        } catch (_: Throwable) {
            // Never crash the app if OEM restricts background FGS start
            runCatching { startForeground(101, notification) }
        }

        if (loopJob?.isActive != true) {
            loopJob = scope.launch {
                while (isActive) {
                    runCatching { syncOnce() }
                    delay(if (survivalMode) 6_000L else 2_500L)
                }
            }
        }
        return START_STICKY
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    private suspend fun syncOnce() {
        val state = AegisApiClient.fetchDeviceState()
        if (state != null) {
            survivalMode = state.optBoolean("survivalMode", false)
            if (state.optBoolean("sirenActive", false)) SirenManager.startSiren(this)
            else SirenManager.stopSiren(this)

            val fakeOff = state.optBoolean("fakeShutdown", false)
            val overlayIntent = Intent(this, FakeShutdownOverlayService::class.java)
            if (fakeOff && Settings.canDrawOverlays(this)) {
                runCatching { startService(overlayIntent) }
            } else if (!fakeOff) {
                runCatching { stopService(overlayIntent) }
            }

            // Launch real Lost-Mode full-screen recovery banner when owner pushes a message
            val lostMsg = state.optString("lostModeMessage", "").trim()
            val lostContact = state.optString("lostModeContact", "").trim()
            if (lostMsg.isNotEmpty() && lostMsg != lastLostMessage) {
                lastLostMessage = lostMsg
                runCatching {
                    val lostIntent = Intent(this, LostModeActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        putExtra(LostModeActivity.EXTRA_MESSAGE, lostMsg)
                        putExtra(LostModeActivity.EXTRA_CONTACT, lostContact)
                    }
                    startActivity(lostIntent)
                }
            } else if (lostMsg.isEmpty()) {
                lastLostMessage = ""
            }
        }

        if (!hasLocationPermission()) return

        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val battery = runCatching {
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }.getOrDefault(50)

        val realName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} (Live)"
        val realModel = "Android ${Build.VERSION.RELEASE} · ${Build.MODEL}"

        runCatching {
            val fused = LocationServices.getFusedLocationProviderClient(this)
            val priority = if (survivalMode) Priority.PRIORITY_BALANCED_POWER_ACCURACY else Priority.PRIORITY_HIGH_ACCURACY
            fused.getCurrentLocation(priority, null).addOnSuccessListener { loc ->
                if (loc != null) {
                    scope.launch {
                        AegisApiClient.pushTelemetry(
                            lat = loc.latitude,
                            lng = loc.longitude,
                            accuracy = loc.accuracy,
                            speed = loc.speed * 3.6f,
                            battery = battery,
                            networkType = if (survivalMode) "Survival Cell+GPS" else "Live Mobile",
                            simPresent = true,
                            deviceName = realName,
                            deviceModel = realModel,
                        )
                    }
                }
            }
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, AegisApplication.CHANNEL_PROTECTION)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("AegisLock Protection Active")
            .setContentText("Connected to AegisLock Command Center")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
    }

    override fun onDestroy() {
        loopJob?.cancel()
        SirenManager.stopSiren(this)
        super.onDestroy()
    }
}

/**
 * Draws a stealth black full-screen overlay simulating a powered-off display.
 * Checks Settings.canDrawOverlays() safely so it never crashes if permission is missing.
 */
class FakeShutdownOverlayService : Service() {
    private var overlayView: View? = null
    private var windowManager: WindowManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            flags,
            PixelFormat.OPAQUE
        ).apply {
            gravity = Gravity.CENTER
            screenBrightness = 0.0f
        }

        val view = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            setOnClickListener {
                // Tap screen to exit fake shutdown during testing
                stopSelf()
            }
        }
        runCatching {
            windowManager?.addView(view, params)
            overlayView = view
        }.onFailure { stopSelf() }
    }

    override fun onDestroy() {
        overlayView?.let { runCatching { windowManager?.removeView(it) } }
        overlayView = null
        super.onDestroy()
    }
}

package com.aegislock.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.security.PairingStore

class AegisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            AegisApiClient.configure(
                PairingStore.getApiBase(this),
                PairingStore.getDeviceId(this)
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val channel = NotificationChannel(
                    CHANNEL_PROTECTION,
                    "AegisLock Active Shield",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Background anti-theft telemetry and protection state"
                    setShowBadge(false)
                }
                val nm = getSystemService(NotificationManager::class.java)
                nm?.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        const val CHANNEL_PROTECTION = "aegislock_protection"
    }
}

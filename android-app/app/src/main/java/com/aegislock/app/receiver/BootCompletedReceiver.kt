package com.aegislock.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.service.LocationTrackingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Automatically restarts anti-theft tracking & remote command sync immediately after
 * a device reboot or app update so protection never silently drops off.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val svc = Intent(context, LocationTrackingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(svc)
            else context.startService(svc)

            CoroutineScope(Dispatchers.IO).launch {
                AegisApiClient.sendEvent(
                    type = "BOOT_RESTORED",
                    severity = "warning",
                    title = "Device Rebooted — Shield Auto-Restarted",
                    detail = "BootCompletedReceiver restored foreground GPS & command monitoring."
                )
            }
        }
    }
}

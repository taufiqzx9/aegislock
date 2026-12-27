package com.aegislock.app.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.aegislock.app.network.AegisApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Intercepts SystemUI Power Menu & Quick Settings shade attempts while the phone is locked.
 *
 * Play Store Policy Note:
 * Google Play restricts AccessibilityService usage strictly to accessibility features unless
 * exempted. For consumer Play Store releases, use DevicePolicy / Theft Detection Lock APIs;
 * for B2B Device-Owner (MDM) or OEM pre-installed builds, this guard provides full lock-screen
 * interception against unauthorized shutdown/airplane mode toggles.
 */
class PowerMenuAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(Dispatchers.IO)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isKeyguardLocked) return

        val textJoined = event.text.joinToString(" ").lowercase()
        val isPowerDialog = textJoined.contains("power off") || textJoined.contains("restart")
        val isQuickSettings = event.className?.toString()?.contains("QuickSettings", ignoreCase = true) == true ||
            textJoined.contains("airplane mode")

        if (isPowerDialog) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            startService(Intent(this, FakeShutdownOverlayService::class.java))
            scope.launch { AegisApiClient.sendCommand("POWER_MENU_INTERCEPT") }
        } else if (isQuickSettings) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            scope.launch {
                AegisApiClient.sendEvent(
                    type = "QUICK_SETTINGS_BLOCKED",
                    severity = "warning",
                    title = "Lock-Screen Quick Settings Blocked",
                    detail = "Blocked unauthorized toggle shade attempt while locked."
                )
            }
        }
    }

    override fun onInterrupt() = Unit
}

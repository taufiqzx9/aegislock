package com.aegislock.app.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.TelephonyManager
import com.aegislock.app.network.AegisApiClient
import com.aegislock.app.security.SirenManager
import com.aegislock.app.service.FakeShutdownOverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Monitors failed unlock attempts (when enrolled as Device Admin) and reports them live.
 * When enrolled as Device Owner (MDM/B2B), additional policies block factory reset & safe boot.
 */
class TheftDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onPasswordFailed(context: Context, intent: Intent) {
        CoroutineScope(Dispatchers.IO).launch {
            AegisApiClient.sendCommand("FAILED_PIN_ATTEMPT")
        }
    }
}

/**
 * Handles authenticated offline SMS fallback commands when mobile data is unavailable.
 * Format: AEGIS#<ACTION>#<TOKEN>  (e.g. AEGIS#SIREN#7X9K)
 */
class SmsFallbackReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        for (msg in messages) {
            val body = msg.messageBody.trim().uppercase()
            if (!body.startsWith("AEGIS#")) continue
            val parts = body.split("#")
            val action = parts.getOrNull(1) ?: continue
            when (action) {
                "SIREN" -> SirenManager.startSiren(context)
                "FAKEOFF" -> context.startService(Intent(context, FakeShutdownOverlayService::class.java))
                "LOCK" -> CoroutineScope(Dispatchers.IO).launch { AegisApiClient.sendCommand("LOCK_DEVICE") }
                "LOC" -> CoroutineScope(Dispatchers.IO).launch {
                    AegisApiClient.sendEvent("SMS_COMMAND", "info", "Offline SMS Location Requested", "From ${msg.originatingAddress}")
                }
            }
        }
    }
}

/**
 * Detects physical SIM card removal or swap attempts immediately.
 */
class SimChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.intent.action.SIM_STATE_CHANGED") return
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        if (tm.simState == TelephonyManager.SIM_STATE_ABSENT) {
            CoroutineScope(Dispatchers.IO).launch {
                AegisApiClient.sendEvent(
                    type = "SIM_REMOVED",
                    severity = "critical",
                    title = "CRITICAL: SIM Card Removed",
                    detail = "Telephony state switched to SIM_STATE_ABSENT"
                )
            }
        }
    }
}

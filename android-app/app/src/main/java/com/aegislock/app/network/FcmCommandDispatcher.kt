package com.aegislock.app.network

import android.content.Context
import android.content.Intent
import com.aegislock.app.security.SirenManager
import com.aegislock.app.service.FakeShutdownOverlayService
import com.aegislock.app.ui.LostModeActivity

/**
 * Production command dispatcher shared by SSE polling, Firebase Cloud Messaging (FCM)
 * high-priority data payloads, and offline SMS fallback commands.
 *
 * To wire Firebase Cloud Messaging:
 * 1. Add firebase-messaging dependency & google-services.json
 * 2. Extend FirebaseMessagingService and forward remoteMessage.data to FcmCommandDispatcher.handle(...)
 */
object FcmCommandDispatcher {
    fun handle(context: Context, command: String, extraMessage: String? = null, extraContact: String? = null) {
        when (command.uppercase()) {
            "SIREN_ON" -> SirenManager.startSiren(context)
            "SIREN_OFF" -> SirenManager.stopSiren(context)
            "FAKE_SHUTDOWN_ON" -> context.startService(Intent(context, FakeShutdownOverlayService::class.java))
            "FAKE_SHUTDOWN_OFF" -> context.stopService(Intent(context, FakeShutdownOverlayService::class.java))
            "SET_LOST_MESSAGE" -> {
                val intent = Intent(context, LostModeActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(LostModeActivity.EXTRA_MESSAGE, extraMessage)
                    putExtra(LostModeActivity.EXTRA_CONTACT, extraContact)
                }
                context.startActivity(intent)
            }
        }
    }
}

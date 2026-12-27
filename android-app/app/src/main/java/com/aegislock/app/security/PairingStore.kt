package com.aegislock.app.security

import android.content.Context
import com.aegislock.app.BuildConfig

/**
 * Stores runtime pairing configuration (server URL, paired device ID, and consent status)
 * so testers can connect to any free Render / Cloudflare Tunnel URL without rebuilding the APK.
 */
object PairingStore {
    private const val PREFS = "aegislock_pairing"
    private const val KEY_API_BASE = "api_base"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_PAIR_CODE = "pair_code"
    private const val KEY_ONBOARDED = "onboarded"

    fun isOnboarded(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ONBOARDED, false)

    fun getApiBase(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_API_BASE, BuildConfig.AEGIS_API_BASE)
            ?: BuildConfig.AEGIS_API_BASE

    fun getDeviceId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DEVICE_ID, BuildConfig.AEGIS_DEVICE_ID)
            ?: BuildConfig.AEGIS_DEVICE_ID

    fun savePairing(context: Context, apiBase: String, pairCode: String, pin: String) {
        val cleaned = apiBase.trim().trimEnd('/')
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_API_BASE, if (cleaned.endsWith("/api")) cleaned else "$cleaned/api")
            .putString(KEY_PAIR_CODE, pairCode.trim().uppercase())
            .putBoolean(KEY_ONBOARDED, true)
            .apply()
        if (pin.length >= 4) {
            PinVault.setPin(context, pin)
        }
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

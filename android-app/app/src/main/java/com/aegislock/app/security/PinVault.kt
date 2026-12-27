package com.aegislock.app.security

import android.content.Context
import java.security.MessageDigest

/**
 * Stores a salted SHA-256 hash of the Owner PIN.
 * For production release, swap standard SharedPreferences with EncryptedSharedPreferences
 * backed by the Android Keystore hardware-backed master key.
 */
object PinVault {
    private const val PREFS = "aegislock_vault"
    private const val KEY_HASH = "pin_hash"
    private const val DEFAULT_SALT = "aegislock_v1_salt_"

    fun setPin(context: Context, pin: String) {
        val digest = hash(pin)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HASH, digest)
            .apply()
    }

    fun verifyPin(context: Context, candidate: String): Boolean {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_HASH, hash("1234"))
        return stored == hash(candidate)
    }

    private fun hash(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest((DEFAULT_SALT + pin).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}

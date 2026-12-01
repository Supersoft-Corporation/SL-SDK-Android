package com.supersoftcorporation.softlink

import android.content.Context
import android.content.SharedPreferences

internal object SoftLinkStorage {

    private const val PREFS_NAME = "softlink_prefs"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_LAST_URI = "last_handled_uri" // stores the token, not the full URI — matches Flutter
    private const val KEY_LINK_TOKEN = "link_token"
    private const val KEY_LINK_TOKEN_SAVED_AT = "link_token_saved_at"
    private const val KEY_LINK_TOKEN_HOURS = "link_token_hours"

    private fun prefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Device ID
    fun getDeviceId(context: Context): String? = prefs(context).getString(KEY_DEVICE_ID, null)

    fun setDeviceId(context: Context, deviceId: String) {
        prefs(context).edit().putString(KEY_DEVICE_ID, deviceId).apply()
    }

    // Last handled token
    fun getLastUri(context: Context): String? = prefs(context).getString(KEY_LAST_URI, null)

    fun setLastUri(context: Context, token: String) {
        prefs(context).edit().putString(KEY_LAST_URI, token).apply()
    }

    fun clearLastUri(context: Context) {
        prefs(context).edit().remove(KEY_LAST_URI).apply()
    }

    // Link token kept for the per-app duration
    fun getLinkToken(context: Context): String? = prefs(context).getString(KEY_LINK_TOKEN, null)

    fun getLinkTokenSavedAt(context: Context): Long? {
        val p = prefs(context)
        return if (p.contains(KEY_LINK_TOKEN_SAVED_AT)) p.getLong(KEY_LINK_TOKEN_SAVED_AT, 0L) else null
    }

    fun setLinkToken(context: Context, token: String, savedAtMs: Long) {
        prefs(context).edit()
            .putString(KEY_LINK_TOKEN, token)
            .putLong(KEY_LINK_TOKEN_SAVED_AT, savedAtMs)
            .apply()
    }

    fun clearLinkToken(context: Context) {
        prefs(context).edit().remove(KEY_LINK_TOKEN).remove(KEY_LINK_TOKEN_SAVED_AT).apply()
    }

    /** Per-app duration in hours. null = never fetched, 0 = not set in the portal. */
    fun getLinkTokenHours(context: Context): Int? {
        val p = prefs(context)
        return if (p.contains(KEY_LINK_TOKEN_HOURS)) p.getInt(KEY_LINK_TOKEN_HOURS, 0) else null
    }

    fun setLinkTokenHours(context: Context, hours: Int) {
        prefs(context).edit().putInt(KEY_LINK_TOKEN_HOURS, hours).apply()
    }
}
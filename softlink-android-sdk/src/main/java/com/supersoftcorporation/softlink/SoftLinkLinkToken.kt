package com.supersoftcorporation.softlink

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** Values sent as `trigger_type` with every event. */
internal object SoftLinkTriggerType {
    const val APP_TOKEN = "inorganic"              // the app passed the token
    const val STORED_TOKEN = "indirect-inorganic"  // the SDK added the stored token
    const val NO_TOKEN = "organic"                 // no token from the app or the SDK
}

/** Keeps the last link token for the duration set for this app in the SoftLink portal. */
internal object SoftLinkLinkToken {

    private var pendingConfig: Deferred<Unit>? = null

    /** Starts fetching the per-app duration. Never throws. */
    fun refreshConfig(context: Context, client: SoftLinkClient, scope: CoroutineScope) {
        pendingConfig = scope.async(Dispatchers.IO) { fetch(context, client) }
    }

    private suspend fun fetch(context: Context, client: SoftLinkClient) {
        try {
            val config = client.fetchConfig() ?: return // request failed: keep what is cached
            val hours = config.optInt("link_token_retention_hours", 0)
            SoftLinkStorage.setLinkTokenHours(context, hours)
            if (hours <= 0) SoftLinkStorage.clearLinkToken(context)
        } catch (e: Exception) { }
    }

    /** Waits for the setting only when it has never been fetched on this device. */
    private suspend fun hours(context: Context): Int {
        var hours = SoftLinkStorage.getLinkTokenHours(context)
        val pending = pendingConfig
        if (hours == null && pending != null) {
            try {
                withTimeoutOrNull(3000) { pending.await() }
            } catch (e: Exception) { }
            hours = SoftLinkStorage.getLinkTokenHours(context)
        }
        return hours ?: 0
    }

    /** Saves [token] and restarts the timer. Does nothing when no duration is set. */
    suspend fun save(context: Context, token: String?) {
        try {
            val value = token?.trim()
            if (value.isNullOrEmpty()) return
            if (hours(context) <= 0) return
            SoftLinkStorage.setLinkToken(context, value, System.currentTimeMillis())
        } catch (e: Exception) { }
    }

    /** The saved token while it is inside the duration, otherwise null (and cleared). */
    suspend fun active(context: Context): String? {
        return try {
            val hours = hours(context)
            val token = SoftLinkStorage.getLinkToken(context)
            if (token.isNullOrEmpty()) return null
            val savedAt = SoftLinkStorage.getLinkTokenSavedAt(context)
            val ageMs = if (savedAt == null) null else System.currentTimeMillis() - savedAt
            val valid = hours > 0 && ageMs != null && ageMs >= 0 && ageMs < hours * 3_600_000L
            if (!valid) {
                SoftLinkStorage.clearLinkToken(context)
                null
            } else {
                token
            }
        } catch (e: Exception) {
            null
        }
    }
}
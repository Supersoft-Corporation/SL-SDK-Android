package com.supersoftcorporation.softlink

import android.content.Context
import android.util.Log
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal class SoftLinkClient(
    val context: Context,
    private val baseUrl: String,
    private val apiKey: String
) {

    private val TAG = "SoftLinkClient"
    private val SDK_VERSION = "0.1.0"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val DETAIL_KEYS = listOf(
        "platform", "os_version", "device_model", "device_brand",
        "screen_width", "screen_height", "locale", "user_agent"
    )

    // Keys the SDK hashes (SHA-256, trimmed + lowercased) before sending.
    // Matching ignores case and underscores: first_name, firstName and FIRSTNAME all work.
    private val HASHED_USER_DATA_KEYS = mapOf(
        "firstname" to "firstName",
        "lastname" to "lastName",
        "city" to "city",
        "state" to "state",
        "zip" to "zip",
        "country" to "country",
        "gender" to "gender",
        "dob" to "dob"
    )

    private data class Reply(val code: Int, val body: String?)

    private fun execute(request: Request, client: OkHttpClient = httpClient): Reply =
        client.newCall(request).execute().use { Reply(it.code, it.body?.string()) }

    // <baseUrl>/<segments> with properly encoded query parameters
    private fun buildUrl(vararg segments: String, query: Map<String, String> = emptyMap()): HttpUrl {
        val builder = baseUrl.toHttpUrl().newBuilder()
        segments.forEach { builder.addPathSegment(it) }
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    /** Resolve a deep link by token (app opened via a link). Matches Flutter's resolveToken(). */
     fun resolveByToken(token: String, utmSource: String = ""): SoftLinkDeepLink? {
        return try {
            val query = SoftLinkDeviceInfo.getDeviceFingerprint(context).toMutableMap()
            if (utmSource.isNotEmpty()) query["utm_source"] = utmSource
            val request = Request.Builder()
                .url(buildUrl("api", "links", "token", token, query = query))
                .header("X-API-Key", apiKey)
                .get()
                .build()
            val reply = execute(request)
            if (reply.code != 200) return null
            val json = JSONObject(reply.body ?: return null)
            if (json.optBoolean("found", false)) SoftLinkDeepLink.fromJson(json) else null
        } catch (e: Exception) {
            Log.e(TAG, "resolveByToken error: ${e.message}")
            null
        }
    }

    /** Resolve a deferred deep link (first launch after install). Matches Flutter's resolveDeferred(). */
     fun resolveDeferred(deviceId: String, referrer: String?): SoftLinkDeepLink? {
        return try {
            val query = SoftLinkDeviceInfo.getDeviceFingerprint(context).toMutableMap()
            if (!referrer.isNullOrEmpty()) query["referrer"] = referrer
            if (deviceId.isNotEmpty()) query["device_id"] = deviceId

            val request = Request.Builder()
                .url(buildUrl("api", "links", "resolve", query = query))
                .header("User-Agent", "SoftLink-Android-SDK/$SDK_VERSION")
                .get()
                .build()
            val reply = execute(request)
            if (reply.code != 200) return null
            val json = JSONObject(reply.body ?: return null)
            if (json.optBoolean("found", false)) SoftLinkDeepLink.fromJson(json) else null
        } catch (e: Exception) {
            Log.e(TAG, "resolveDeferred error: ${e.message}")
            null
        }
    }

    /** Update the fingerprint with device ID, MAID and device details. Matches Flutter's updateFingerprintDeviceId(). */
    fun updateFingerprintDeviceId(
        deviceId: String,
        referrer: String?,
        maid: String? = null,
        details: Map<String, String> = emptyMap()
    ) {
        try {
            val body = JSONObject().apply {
                put("device_id", deviceId)
                if (!referrer.isNullOrEmpty()) put("referrer", referrer)
                if (!maid.isNullOrEmpty()) put("maid", maid)
                DETAIL_KEYS.forEach { key ->
                    val value = details[key] ?: return@forEach
                    if (key == "screen_width" || key == "screen_height") {
                        value.toIntOrNull()?.let { put(key, it) }
                    } else {
                        put(key, value)
                    }
                }
            }
            val request = Request.Builder()
                .url(buildUrl("api", "links", "fingerprint", "update"))
                .header("User-Agent", "SoftLink-Android-SDK/$SDK_VERSION")
                .post(body.toString().toRequestBody(JSON))
                .build()
            execute(request)
        } catch (e: Exception) {
            // Silent fail — non-critical, matches Flutter
        }
    }

    /** Per-app SDK settings from the portal. Returns null if the request fails. */
     fun fetchConfig(): JSONObject? {
        return try {
            val shortClient = httpClient.newBuilder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url(buildUrl("api", "sdk", "config"))
                .header("X-API-Key", apiKey)
                .get()
                .build()
            val reply = execute(request, shortClient)
            if (reply.code != 200) return null
            JSONObject(reply.body ?: return null)
        } catch (e: Exception) {
            Log.e(TAG, "fetchConfig error: ${e.message}")
            null
        }
    }

    /** Generate a referral/runtime link. Matches Flutter's generateReferralLink(). */
     fun generateReferralLink(
        screenKey: String,
        values: Map<String, String>,
        token: String?,
        referrerId: String?
    ): String? {
        return try {
            val valuesJson = JSONObject()
            values.forEach { (k, v) -> valuesJson.put(k, v) }
            if (referrerId != null) valuesJson.put("ref", referrerId)

            val body = JSONObject().apply {
                put("screen", screenKey)
                put("values", valuesJson)
            }
            val query = if (token != null) mapOf("token" to token) else emptyMap()
            val request = Request.Builder()
                .url(buildUrl("api", "runtime", "link", query = query))
                .header("X-API-Key", apiKey)
                .post(body.toString().toRequestBody(JSON))
                .build()
            val reply = execute(request)
            if (reply.code != 200 && reply.code != 201) return null
            JSONObject(reply.body ?: return null).optString("url").takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            Log.e(TAG, "generateReferralLink error: ${e.message}")
            null
        }
    }

    /** Set user data for ad platform signal quality. Matches Flutter's setUserData(). */
     fun setUserData(
        deviceId: String,
        email: String? = null,
        phone: String? = null,
        maid: String? = null,
        userData: Map<String, Any?>? = null
    ): Boolean {
        return try {
            val hashedEmail = email?.takeIf { it.isNotEmpty() }?.let { sha256(it.lowercase().trim()) }
            val hashedPhone = phone?.takeIf { it.isNotEmpty() }?.let { raw ->
                // Ad platforms expect digits only, with country code (no '+', spaces or dashes)
                var digits = raw.replace(Regex("\\D"), "")
                if (digits.startsWith("00")) digits = digits.substring(2)
                if (digits.isNotEmpty()) sha256(digits) else null
            }
            val cleanedMaid = SoftLinkDeviceInfo.cleanMaid(maid)
            val extra = buildUserData(userData)

            val body = JSONObject().apply {
                put("device_id", deviceId)
                if (hashedEmail != null) put("hashed_email", hashedEmail)
                if (hashedPhone != null) put("hashed_phone", hashedPhone)
                if (cleanedMaid != null) put("maid", cleanedMaid)
                if (extra.length() > 0) put("user_data", extra)
            }
            val request = Request.Builder()
                .url(buildUrl("api", "links", "user-data"))
                .post(body.toString().toRequestBody(JSON))
                .build()
            val reply = execute(request)
            reply.code == 200 || reply.code == 201
        } catch (e: Exception) {
            Log.e(TAG, "setUserData error: ${e.message}")
            false
        }
    }

    private fun buildUserData(input: Map<String, Any?>?): JSONObject {
        val out = JSONObject()
        if (input == null) return out
        input.forEach { (key, value) ->
            if (value == null) return@forEach
            val canonical = HASHED_USER_DATA_KEYS[key.lowercase().replace("_", "")]
            if (canonical != null) {
                val text = value.toString().trim().lowercase()
                if (text.isNotEmpty()) out.put(canonical, sha256(text))
            } else {
                if (value is String && value.trim().isEmpty()) return@forEach
                out.put(key, JSONObject.wrap(value))
            }
        }
        return out
    }

    /** Report an app open for ad platform tracking. Matches Flutter's reportAppOpen(). */
    fun reportAppOpen(
        deviceId: String,
        platform: String,
        osVersion: String? = null,
        deviceModel: String? = null,
        deviceBrand: String? = null,
        userAgent: String? = null,
        screenWidth: Int? = null,
        screenHeight: Int? = null,
        locale: String? = null
    ): Boolean {
        return try {
            val body = JSONObject().apply {
                put("device_id", deviceId)
                put("platform", platform)
                if (osVersion != null) put("os_version", osVersion)
                if (deviceModel != null) put("device_model", deviceModel)
                if (deviceBrand != null) put("device_brand", deviceBrand)
                if (userAgent != null) put("user_agent", userAgent)
                if (screenWidth != null) put("screen_width", screenWidth)
                if (screenHeight != null) put("screen_height", screenHeight)
                if (locale != null) put("locale", locale)
            }
            val request = Request.Builder()
                .url(buildUrl("api", "links", "app-open"))
                .header("X-API-Key", apiKey)
                .post(body.toString().toRequestBody(JSON))
                .build()
            val reply = execute(request)
            reply.code == 200 || reply.code == 201
        } catch (e: Exception) {
            Log.e(TAG, "reportAppOpen error: ${e.message}")
            false
        }
    }

    /** Track a conversion for a link. Matches Flutter's trackConversion(). */
    fun trackConversion(
        token: String,
        eventName: String,
        metadata: SoftLinkConversionMetadata? = null
    ): Boolean {
        return try {
            val body = JSONObject().apply {
                put("event_name", eventName)
                if (metadata != null) put("metadata", metadata.toJson())
            }
            val request = Request.Builder()
                .url(buildUrl("api", "links", token, "conversion"))
                .header("X-API-Key", apiKey)
                .post(body.toString().toRequestBody(JSON))
                .build()
            val reply = execute(request)
            reply.code == 200 || reply.code == 201
        } catch (e: Exception) {
            Log.e(TAG, "trackConversion error: ${e.message}")
            false
        }
    }

    /** Trigger a custom event defined in the SoftLink portal. Matches Flutter's triggerEvent(). */
    fun triggerEvent(
        eventKey: String,
        triggerType: String,
        linkToken: String? = null,
        sequence: Int? = null,
        lastEventKey: String? = null,
        metadata: Map<String, Any>? = null,
        mode: SoftLinkEventsMode? = null
    ): Boolean {
        return try {
            val resolvedMode = mode ?: SoftLinkEventsMode.LIVE
            val body = JSONObject().apply {
                put("event_key", eventKey)
                put("trigger_type", triggerType)
                if (!linkToken.isNullOrEmpty()) put("link_token", linkToken)
                if (sequence != null) put("sequence", sequence)
                if (!lastEventKey.isNullOrEmpty()) put("last_event_key", lastEventKey)
                if (metadata != null) {
                    val metaJson = JSONObject()
                    metadata.forEach { (k, v) -> metaJson.put(k, JSONObject.wrap(v)) }
                    put("metadata", metaJson)
                }
                put("mode", if (resolvedMode == SoftLinkEventsMode.TEST) "test" else "live")
                put("platform", "android")
            }
            val request = Request.Builder()
                .url(buildUrl("api", "events", "trigger"))
                .header("X-API-Key", apiKey)
                .post(body.toString().toRequestBody(JSON))
                .build()
            val reply = execute(request)
            reply.code == 200 || reply.code == 201
        } catch (e: Exception) {
            Log.e(TAG, "triggerEvent error: ${e.message}")
            false
        }
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
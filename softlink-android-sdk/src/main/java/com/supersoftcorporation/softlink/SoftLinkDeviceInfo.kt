package com.supersoftcorporation.softlink

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.android.gms.ads.identifier.AdvertisingIdClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

internal object SoftLinkDeviceInfo {

    private val UUID_PATTERN =
        Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private var memoryId: String? = null

    /** Device fingerprint map for API calls. Matches Flutter's getDeviceFingerprint(). */
    fun getDeviceFingerprint(context: Context): Map<String, String> {
        return mapOf(
            "platform" to "android",
            "device_id" to getDeviceId(context),
            "model" to Build.MODEL,
            "brand" to Build.BRAND,
            "os_version" to Build.VERSION.RELEASE
        )
    }

    /**
     * A random UUID generated once and stored locally. Matches Flutter's Android device ID.
     * Anything stored earlier that is not a UUID (Android ID, AppSet ID, Build ID) is replaced once.
     * A reinstall or clearing app data creates a new ID.
     */
    fun getDeviceId(context: Context): String = synchronized(this) {
        memoryId?.let { return it }
        val cached = SoftLinkStorage.getDeviceId(context)
        if (cached != null && UUID_PATTERN.matches(cached)) {
            memoryId = cached
            return cached
        }
        val id = UUID.randomUUID().toString()
        memoryId = id
        SoftLinkStorage.setDeviceId(context, id)
        return id
    }

    /** Returns [id], or null when it is empty or all zeros (ad ID unavailable or opted out). */
    fun cleanMaid(id: String?): String? {
        val trimmed = id?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        if (Regex("^[0\\-]+$").matches(trimmed)) return null
        return trimmed
    }

    /** Google Advertising ID, or null if the user opted out, it is all zeros, or it is unavailable. */
    suspend fun getGAID(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val adInfo = AdvertisingIdClient.getAdvertisingIdInfo(context)
            if (adInfo.isLimitAdTrackingEnabled) null else cleanMaid(adInfo.id)
        } catch (e: Exception) {
            null
        }
    }

    /** Device details for app-open and fingerprint calls. Matches Flutter's getDeviceDetails(). */
    fun getDeviceDetails(context: Context): Map<String, String> {
        val details = mutableMapOf<String, String>()
        try {
            details["platform"] = "android"
            details["os_version"] = Build.VERSION.RELEASE
            details["device_model"] = Build.MODEL
            details["device_brand"] = Build.BRAND
            details["locale"] = Locale.getDefault().toString()
            details["user_agent"] =
                "Dalvik/2.1.0 (Linux; U; Android ${Build.VERSION.RELEASE}; ${Build.MODEL} Build/${Build.ID})"

            // Screen size
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val displayMetrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getMetrics(displayMetrics)
            details["screen_width"] = displayMetrics.widthPixels.toString()
            details["screen_height"] = displayMetrics.heightPixels.toString()
        } catch (e: Exception) { }
        return details
    }
}
package com.supersoftcorporation.softlink

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * SoftLink Android SDK
 *
 * Main entry point for the SoftLink deep link management SDK.
 *
 * ```kotlin
 * SoftLink.init(
 *     context = this,
 *     baseUrl = "https://api.supersoftlink.com",
 *     apiKey = "sl_your_api_key",
 *     onDeepLink = { deepLink -> /* handle navigation */ }
 * )
 * ```
 */
object SoftLink {

    private const val TAG = "SoftLink"

    private var client: SoftLinkClient? = null
    private var onDeepLink: OnSoftLinkDeepLink? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Deduplication state — matches Flutter's _lastHandledToken + _lastHandledTime
    private var lastHandledToken: String? = null
    private var lastHandledTime: Long = 0

    // Processing guard — matches Flutter's _processingToken
    private var processingToken: String? = null

    // Initial link state — matches Flutter's initialUri + _initialUriHandled
    private var initialUri: String? = null
    private var initialUriHandled = false

    private suspend fun reportAppOpenInternal(context: Context) {
        val c = client ?: return
        try {
            val deviceId = SoftLinkDeviceInfo.getDeviceId(context)
            val info = SoftLinkDeviceInfo.getDeviceDetails(context)
            c.reportAppOpen(
                deviceId = deviceId,
                platform = "android",
                osVersion = info["os_version"],
                deviceModel = info["device_model"],
                deviceBrand = info["device_brand"],
                userAgent = info["user_agent"],
                screenWidth = info["screen_width"]?.toIntOrNull(),
                screenHeight = info["screen_height"]?.toIntOrNull(),
                locale = info["locale"]
            )
        } catch (e: Exception) {
            Log.e(TAG, "reportAppOpen error: ${e.message}")
        }
    }

    /**
     * Initialize the SoftLink SDK.
     * Call this in your Activity.onCreate() BEFORE handleInitialIntent().
     *
     * @param context Application or Activity context
     * @param baseUrl Your SoftLink backend URL (default: https://api.supersoftlink.com)
     * @param apiKey Your app's SoftLink API key (starts with sl_)
     * @param onDeepLink Callback fired when a deep link is resolved
     */
    @JvmStatic
    @JvmOverloads
    fun init(
        context: Context,
        baseUrl: String = "https://api.supersoftlink.com",
        apiKey: String,
        onDeepLink: OnSoftLinkDeepLink? = null
    ) {
        val appContext = context.applicationContext
        val newClient = SoftLinkClient(
            context = appContext,
            baseUrl = baseUrl.trimEnd('/'),
            apiKey = apiKey
        )
        this.onDeepLink = onDeepLink
        this.client = newClient

        // Fresh handler state, as Flutter creates a new handler on every init
        lastHandledToken = null
        lastHandledTime = 0
        processingToken = null
        initialUri = null
        initialUriHandled = false

        // Per-app link token duration, fetched without blocking init
        SoftLinkLinkToken.refreshConfig(appContext, newClient, scope)
        Log.d(TAG, "SoftLink SDK initialized")

        // GAID for ad platform signal quality (every launch, as in Flutter)
        scope.launch(Dispatchers.IO) {
            try {
                val gaid = SoftLinkDeviceInfo.getGAID(appContext)
                if (gaid != null) {
                    newClient.setUserData(deviceId = SoftLinkDeviceInfo.getDeviceId(appContext), maid = gaid)
                }
            } catch (e: Exception) { }
        }
        // Report app open for ad platform tracking
        scope.launch(Dispatchers.IO) {
            reportAppOpenInternal(appContext)
        }
    }

    /**
     * Call this in your Activity.onCreate() AFTER SoftLink.init()
     * to handle the link that launched the app.
     * Matches Flutter's init() flow for the initial link.
     */
    @JvmStatic
    fun handleInitialIntent(intent: Intent?) {
        val c = client ?: return
        val ctx = c.context
        val uri = intent?.data
        initialUri = uri?.toString()

        if (uri != null) {
            val token = extractToken(uri) ?: ""
            SoftLinkStorage.setLastUri(ctx, token)
            initialUriHandled = true
            handleUri(uri)
            return
        }

        // No link: check for a deferred deep link
        checkDeferred(ctx)
    }

    /**
     * Call this in your Activity.onNewIntent() to handle links while the app is already running.
     * Matches Flutter's link stream listener.
     */
    @JvmStatic
    fun handleIntent(intent: Intent?) {
        val c = client ?: return
        val uri = intent?.data ?: return
        Log.d(TAG, "handleIntent: $uri")

        if (!initialUriHandled && initialUri != null && uri.toString() == initialUri) {
            Log.d(TAG, "handleIntent: ignored (same as initial)")
            return
        }
        val token = extractToken(uri) ?: return
        SoftLinkStorage.setLastUri(c.context, token)
        handleUri(uri)
    }

    /**
     * Resolve a deep link by token directly. Useful for testing or manual resolution.
     */
    @JvmStatic
    @JvmOverloads
    fun resolveToken(
        token: String,
        utmSource: String = "",
        callback: SoftLinkCallback<SoftLinkDeepLink?>
    ) {
        val c = client ?: run { callback.onResult(null); return }
        scope.launch(Dispatchers.IO) {
            val deepLink = c.resolveByToken(token, utmSource = utmSource)
            scope.launch(Dispatchers.Main) {
                callback.onResult(deepLink)
            }
        }
    }

    /**
     * Generate a shareable referral/runtime link at runtime.
     *
     * @param screenKey The screen key (e.g. "DOCTOR_PROFILE")
     * @param values Map of parameter values (e.g. mapOf("doctorId" to "123"))
     * @param token Optional parent dynamic link token
     * @param referrerId Optional referrer user ID for referral tracking
     * @param callback Callback with the generated URL or null on failure
     */
    @JvmStatic
    @JvmOverloads
    fun generateReferralLink(
        screenKey: String,
        values: Map<String, String>,
        token: String? = null,
        referrerId: String? = null,
        callback: SoftLinkCallback<String?>
    ) {
        val c = client ?: run { callback.onResult(null); return }
        scope.launch(Dispatchers.IO) {
            val url = c.generateReferralLink(screenKey, values, token, referrerId)
            scope.launch(Dispatchers.Main) {
                callback.onResult(url)
            }
        }
    }

    /**
     * Track a conversion for a deep link.
     *
     * @param token The deep link token received in the onDeepLink callback
     * @param eventName Name of the conversion event, e.g. [SoftLinkEventName.PURCHASE]
     * @param metadata Optional structured metadata
     */
    @JvmStatic
    @JvmOverloads
    fun trackConversion(
        token: String,
        eventName: String,
        metadata: SoftLinkConversionMetadata? = null,
        callback: SoftLinkCallback<Boolean>? = null
    ) {
        val c = client ?: run { callback?.onResult(false); return }
        scope.launch(Dispatchers.IO) {
            val result = c.trackConversion(token, eventName, metadata)
            scope.launch(Dispatchers.Main) {
                callback?.onResult(result)
            }
        }
    }

    /**
     * Trigger a custom event defined in the SoftLink portal.
     *
     * If you pass [linkToken], the SDK also stores it, replacing any token saved before.
     * If you don't, the SDK adds the last saved token while it is inside the duration set for
     * this app in the SoftLink portal. With neither, no token is sent.
     *
     * Every event carries a `trigger_type`: `inorganic` when you passed a token,
     * `indirect-inorganic` when the SDK added the stored token, and `organic` when there is no token.
     *
     * Pass [mode] as [SoftLinkEventsMode.TEST] to record this trigger as a QA/test action —
     * excluded from live analytics and quota, capped at the last 100 most recent per event, and
     * auto-deleted after 3 days. Omit it (or pass [SoftLinkEventsMode.LIVE]) and the trigger is
     * recorded as live, exactly as before this existed.
     */
    @JvmStatic
    @JvmOverloads
    fun triggerEvent(
        eventKey: String,
        linkToken: String? = null,
        sequence: Int? = null,
        lastEventKey: String? = null,
        metadata: Map<String, Any>? = null,
        mode: SoftLinkEventsMode? = null,
        callback: SoftLinkCallback<Boolean>? = null
    ) {
        val c = client ?: run { callback?.onResult(false); return }
        val ctx = c.context
        scope.launch(Dispatchers.IO) {
            val passed = linkToken?.trim()
            val token: String?
            val triggerType: String
            if (!passed.isNullOrEmpty()) {
                token = passed
                triggerType = SoftLinkTriggerType.APP_TOKEN
                SoftLinkLinkToken.save(ctx, passed)
            } else {
                token = SoftLinkLinkToken.active(ctx)
                triggerType = if (token != null) SoftLinkTriggerType.STORED_TOKEN else SoftLinkTriggerType.NO_TOKEN
            }
            val result = c.triggerEvent(eventKey, triggerType, token, sequence, lastEventKey, metadata, mode)
            scope.launch(Dispatchers.Main) {
                callback?.onResult(result)
            }
        }
    }

    /**
     * Set user data for improved ad platform signal quality.
     * Email and phone are SHA256 hashed before sending, never in plain text.
     * The advertising ID is read by the SDK itself.
     */
    @JvmStatic
    @JvmOverloads
    fun setUserData(
        context: Context,
        email: String? = null,
        phone: String? = null,
        callback: SoftLinkCallback<Boolean>? = null
    ) {
        setUserData(context, email, phone, null, callback)
    }

    /**
     * Same as above, plus [userData]. The keys firstName, lastName, city, state, zip, country,
     * gender and dob are SHA256 hashed before sending. Other keys are sent as-is, so don't put
     * sensitive data there.
     */
    @JvmStatic
    @JvmOverloads
    fun setUserData(
        context: Context,
        email: String?,
        phone: String?,
        userData: Map<String, Any?>?,
        callback: SoftLinkCallback<Boolean>? = null
    ) {
        val c = client ?: run { callback?.onResult(false); return }
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            val deviceId = SoftLinkDeviceInfo.getDeviceId(appContext)
            val maid = SoftLinkDeviceInfo.getGAID(appContext)
            val result = c.setUserData(
                deviceId = deviceId,
                email = email,
                phone = phone,
                maid = maid,
                userData = userData
            )
            scope.launch(Dispatchers.Main) {
                callback?.onResult(result)
            }
        }
    }

    // Matches Flutter's _handleUri()
    private fun handleUri(uri: Uri) {
        Log.d(TAG, "handleUri: $uri")
        val token = extractToken(uri) ?: return
        val c = client ?: return
        val ctx = c.context

        // Deduplicate — ignore the same token within 2 seconds
        val now = System.currentTimeMillis()
        if (lastHandledToken == token && now - lastHandledTime < 2000) {
            Log.d(TAG, "handleUri: duplicate ignored: $token")
            return
        }
        lastHandledToken = token
        lastHandledTime = now

        if (processingToken == token) return
        processingToken = token

        val utmSource = uri.getQueryParameter("utm_source") ?: ""

        scope.launch(Dispatchers.IO) {
            try {
                val deepLink = c.resolveByToken(token, utmSource = utmSource)
                if (deepLink != null) {
                    SoftLinkLinkToken.save(ctx, deepLink.token)
                    withContext(Dispatchers.Main) {
                        Log.d(TAG, "handleUri: resolved screen=${deepLink.screen}")
                        onDeepLink?.invoke(deepLink)
                    }
                } else {
                    Log.d(TAG, "handleUri: no deep link found for token=$token")
                }
            } finally {
                processingToken = null
            }
        }
    }


    private fun checkDeferred(context: Context) {
        val c = client ?: return
        scope.launch(Dispatchers.IO) {
            Log.d(TAG, "checkDeferred: starting...")
            val referrer = SoftLinkInstallReferrer.getReferrer(context)
            val deviceId = SoftLinkDeviceInfo.getDeviceId(context)

            // GAID goes with the fingerprint BEFORE resolveDeferred, so the install event carries it
            val maid = SoftLinkDeviceInfo.getGAID(context)

            if (deviceId.isNotEmpty()) {
                c.updateFingerprintDeviceId(
                    deviceId,
                    referrer,
                    maid,
                    SoftLinkDeviceInfo.getDeviceDetails(context)
                )
            }

            val deepLink = c.resolveDeferred(deviceId = deviceId, referrer = referrer)
            if (deepLink != null) {
                SoftLinkLinkToken.save(context, deepLink.token)
                withContext(Dispatchers.Main) {
                    Log.d(TAG, "checkDeferred: resolved screen=${deepLink.screen}")
                    onDeepLink?.invoke(deepLink)
                }
            } else {
                Log.d(TAG, "checkDeferred: no deferred deep link found")
                withContext(Dispatchers.Main) {
                    onDeepLink?.invoke(null)
                }
            }
        }
    }

    // Handles: https://domain.com/l/TOKEN or scheme://l/TOKEN
    private fun extractToken(uri: Uri): String? {
        val segments = uri.pathSegments
        val lIndex = segments.indexOf("l")
        return if (lIndex != -1 && lIndex + 1 < segments.size) {
            segments[lIndex + 1]
        } else {
            segments.lastOrNull()?.takeIf { it.isNotEmpty() }
        }
    }
}
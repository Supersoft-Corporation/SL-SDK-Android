package com.supersoftcorporation.softlink

import org.json.JSONObject

/**
 * Standard conversion event names for SoftLink tracking.
 * Matches Flutter's SoftLinkEventName.
 */
object SoftLinkEventName {
    const val PURCHASE = "Purchase"
    const val BOOKING = "Booking"
    const val REGISTRATION = "Registration"
    const val SUBSCRIPTION = "Subscription"
    const val LEAD = "Lead"
    const val ADD_TO_CART = "AddToCart"
    const val CHECKOUT = "Checkout"
    const val DOWNLOAD = "Download"
    const val SIGN_UP = "SignUp"
    const val LOGIN = "Login"
    const val SEARCH = "Search"
    const val VIEW_CONTENT = "ViewContent"
    const val CUSTOM = "Custom"
}

/**
 * Structured metadata for [SoftLink.trackConversion].
 * Matches Flutter's SoftLinkConversionMetadata.
 */
data class SoftLinkConversionMetadata @JvmOverloads constructor(
    val value: String? = null,        // monetary value e.g. "150"
    val currency: String? = null,     // ISO 4217 e.g. "SAR", "USD"
    val contentId: String? = null,    // product/item ID
    val contentName: String? = null,  // product/item name
    val contentType: String? = null,  // type e.g. "CarWash", "DoctorSlot"
    val quantity: String? = null,     // number of items
    val orderId: String? = null,      // order/booking ID
    val extra: Map<String, String>? = null // any custom fields
) {
    internal fun toJson(): JSONObject = JSONObject().apply {
        value?.let { put("value", it) }
        currency?.let { put("currency", it) }
        contentId?.let { put("content_id", it) }
        contentName?.let { put("content_name", it) }
        contentType?.let { put("content_type", it) }
        quantity?.let { put("quantity", it) }
        orderId?.let { put("order_id", it) }
        extra?.forEach { (k, v) -> put(k, v) }
    }
}

/**
 * Marks an event trigger as a real user action (`live`, the default) or a
 * QA/test action (`test`). Test-mode triggers are excluded from the portal's
 * live analytics, don't count against the company's trigger quota, and are
 * auto-deleted after 3 days (capped at the last 100 per event). Omit this
 * parameter entirely and the trigger is recorded as `live`, exactly as before
 * this existed.
 */
enum class SoftLinkEventsMode { TEST, LIVE }
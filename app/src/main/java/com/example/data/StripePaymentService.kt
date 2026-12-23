package com.example.data

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Handles Rider-side Stripe Payment Link / QR requests, real-time webhook status listeners,
 * and role-safe accounting synchronization across Rider App, Customer App, and Admin/Restaurant dashboards.
 *
 * STRICT ROLE SECURITY:
 * - Never embeds or requests Stripe secret keys, restricted keys, or dashboard tokens.
 * - Never exposes payout settings, bank account/IBAN details, transfer actions, or refund controls.
 */
object StripePaymentService {
    private const val TAG = "StripePaymentService"
    private const val COLLECTION_ORDERS = "orders"
    private const val COLLECTION_STRIPE_REQUESTS = "stripe_payment_requests"
    private const val COLLECTION_TERMINAL_REQUESTS = "stripe_terminal_requests"
    private const val COLLECTION_ORDER_PAYMENTS = "order_payments"
    private const val COLLECTION_ACCOUNTING_TRANSACTIONS = "accounting_transactions"
    const val DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT =
        "https://europe-west8-need-fd213.cloudfunctions.net/createTerminalConnectionToken"
    const val DEFAULT_TERMINAL_PAYMENT_INTENT_ENDPOINT =
        "https://europe-west8-need-fd213.cloudfunctions.net/createTerminalPaymentIntent"
    const val DEFAULT_TERMINAL_LOCATION_ID = "tml_G6s7hQANpPd8lp"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private var orderStatusListener: ListenerRegistration? = null
    private var requestDocListener: ListenerRegistration? = null
    private var terminalDocListener: ListenerRegistration? = null
    private val syncedPaidOrderIds = mutableSetOf<String>()

    private val PAID_STATUSES = setOf(
        "paid", "succeeded", "complete", "completed", "captured", "settled"
    )

    fun stopListeners() {
        orderStatusListener?.remove()
        orderStatusListener = null
        requestDocListener?.remove()
        requestDocListener = null
        terminalDocListener?.remove()
        terminalDocListener = null
    }

    data class PaymentLinkResponse(
        val paymentUrl: String,
        val sessionId: String = "",
        val paymentIntentId: String = "",
        val paymentLinkId: String = "",
        val fromHttpEndpoint: Boolean = false,
        val errorMessage: String? = null
    )

    private data class EndpointCallOutcome(
        val response: PaymentLinkResponse? = null,
        val errorMessage: String? = null
    )

    private fun resolveCheckoutSessionEndpoint(configuredUrl: String): String {
        val clean = configuredUrl.trim()
        return if (clean.isBlank() ||
            clean.contains("cloudfunctions.net", ignoreCase = true) ||
            !clean.startsWith("https://", ignoreCase = true)
        ) {
            StripePublicConfig.DEFAULT_CHECKOUT_SESSION_ENDPOINT
        } else {
            clean
        }
    }

    /**
     * Requests a dynamic Stripe Checkout Session URL for an order by calling the v2
     * createCheckoutSession HTTP endpoint (instead of Firestore-only pending requests or legacy
     * cloudfunctions.net URLs), then syncs the returned URL & IDs to Firestore for real-time
     * Customer App / Admin / webhook tracking.
     */
    suspend fun requestDynamicPaymentLink(
        order: DeliveryOrder,
        amountEuro: Double,
        riderProfile: RiderProfile,
        config: StripePublicConfig
    ): PaymentLinkResponse = withContext(Dispatchers.IO) {
        val cleanAmount = ((amountEuro * 100.0).roundToInt() / 100.0).coerceAtLeast(0.50)
        val amountCents = (cleanAmount * 100.0).roundToInt()
        val requestId = "qr_${order.id}_${System.currentTimeMillis()}"
        val riderId = riderProfile.riderId.ifBlank { riderProfile.authUid }
        val authUid = FirebaseAuth.getInstance().currentUser?.uid ?: riderProfile.authUid

        // Step 1: Reuse already-issued URL if present on the order
        val existingUrl = order.stripePaymentUrl.trim()
        if (existingUrl.startsWith("https://", ignoreCase = true)) {
            publishRequestMetadataToFirestore(
                requestId = requestId,
                order = order,
                amountEuro = cleanAmount,
                amountCents = amountCents,
                riderId = riderId,
                authUid = authUid,
                paymentUrl = existingUrl,
                sessionId = order.stripeCheckoutSessionId,
                paymentIntentId = order.stripePaymentIntentId,
                paymentLinkId = order.stripePaymentLinkId
            )
            return@withContext PaymentLinkResponse(
                paymentUrl = existingUrl,
                sessionId = order.stripeCheckoutSessionId,
                paymentIntentId = order.stripePaymentIntentId,
                paymentLinkId = order.stripePaymentLinkId,
                fromHttpEndpoint = false
            )
        }

        // Step 2: Call v2 createCheckoutSession HTTPS endpoint directly
        val endpointUrl = resolveCheckoutSessionEndpoint(config.paymentLinkEndpoint)
        val outcome = callPaymentLinkEndpoint(
            endpointUrl = endpointUrl,
            order = order,
            amountEuro = cleanAmount,
            amountCents = amountCents,
            currency = config.currency.ifBlank { "eur" },
            riderId = riderId,
            authUid = authUid
        )
        val endpointResult = outcome.response
        if (endpointResult != null && endpointResult.paymentUrl.startsWith("https://", ignoreCase = true)) {
            publishRequestMetadataToFirestore(
                requestId = requestId,
                order = order,
                amountEuro = cleanAmount,
                amountCents = amountCents,
                riderId = riderId,
                authUid = authUid,
                paymentUrl = endpointResult.paymentUrl,
                sessionId = endpointResult.sessionId,
                paymentIntentId = endpointResult.paymentIntentId,
                paymentLinkId = endpointResult.paymentLinkId
            )
            return@withContext endpointResult
        }

        // Fallback: if Admin configured a pay portal URL, return an order-bound pay link so QR renders immediately
        val portalUrl = buildCustomerPortalFallbackUrl(
            baseUrl = config.payPortalBaseUrl,
            orderId = order.id,
            amountEuro = cleanAmount
        )
        if (portalUrl.startsWith("https://", ignoreCase = true)) {
            publishRequestMetadataToFirestore(
                requestId = requestId,
                order = order,
                amountEuro = cleanAmount,
                amountCents = amountCents,
                riderId = riderId,
                authUid = authUid,
                paymentUrl = portalUrl,
                sessionId = "",
                paymentIntentId = "",
                paymentLinkId = ""
            )
            return@withContext PaymentLinkResponse(
                paymentUrl = portalUrl,
                sessionId = "",
                paymentIntentId = "",
                paymentLinkId = "",
                fromHttpEndpoint = false,
                errorMessage = outcome.errorMessage
            )
        }

        // Write Firestore request for real-time webhook/backend fulfillment when no fallback URL exists
        publishRequestMetadataToFirestore(
            requestId = requestId,
            order = order,
            amountEuro = cleanAmount,
            amountCents = amountCents,
            riderId = riderId,
            authUid = authUid,
            paymentUrl = "",
            sessionId = "",
            paymentIntentId = "",
            paymentLinkId = ""
        )

        PaymentLinkResponse(
            paymentUrl = "",
            sessionId = "",
            paymentIntentId = "",
            paymentLinkId = "",
            fromHttpEndpoint = false,
            errorMessage = outcome.errorMessage ?: "createCheckoutSession did not return a valid HTTPS checkout URL."
        )
    }

    private suspend fun callPaymentLinkEndpoint(
        endpointUrl: String,
        order: DeliveryOrder,
        amountEuro: Double,
        amountCents: Int,
        currency: String,
        riderId: String,
        authUid: String
    ): EndpointCallOutcome {
        return runCatching {
            val idToken = runCatching {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()
            val cleanEuro = kotlin.math.round(amountEuro * 100.0) / 100.0
            val centsInt = kotlin.math.round(cleanEuro * 100.0).toInt().coerceAtLeast(amountCents.coerceAtLeast(50))
            val dataPayload = JSONObject().apply {
                put("orderId", order.id)
                put("orderNumber", order.orderNumber)
                put("restaurantId", order.restaurantId)
                put("restaurantName", order.restaurantName)
                put("customerName", order.customerName)
                put("riderId", riderId)
                put("riderAuthUid", authUid)
                put("amount", centsInt)
                put("amountCents", centsInt)
                put("amountEuro", cleanEuro)
                put("currency", currency.lowercase(Locale.US))
                put("collectionChannel", StripeCollectionMethod.PAYMENT_LINK_QR.wireValue)
                put("paymentMethodTypes", JSONArray(listOf("card", "apple_pay", "google_pay")))
                put("walletsEnabled", true)
            }
            // Firebase v2 onCall requires request body wrapped in { "data": { ... } }
            val payload = JSONObject().apply {
                put("data", dataPayload)
            }
            val payloadJson = payload.toString()
            val body = payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType())
            val reqBuilder = Request.Builder()
                .url(endpointUrl)
                .addHeader("Content-Type", "application/json")
                .post(body)
            if (!idToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $idToken")
            }
            try {
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val serverError = runCatching {
                            val errJson = JSONObject(raw)
                            val errObj = errJson.optJSONObject("error")
                            errObj?.optString("message")
                                ?.ifBlank { errObj.optString("status") }
                                ?.takeIf { it.isNotBlank() }
                                ?: errJson.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
                                ?: errJson.optString("message")
                        }.getOrDefault("").trim()
                        Log.w(TAG, "createCheckoutSession HTTP ${resp.code}: $serverError | sentPayload=$payloadJson")
                        return@runCatching EndpointCallOutcome(
                            errorMessage = if (serverError.isNotBlank()) {
                                "Checkout HTTP ${resp.code}: $serverError"
                            } else {
                                "Checkout HTTP ${resp.code}"
                            }
                        )
                    }
                    val root = JSONObject(raw)
                    // Handle Firebase v2 onCall response envelope: json.result || json.data || json
                    val primary = root.optJSONObject("result")
                        ?: root.optJSONObject("data")
                        ?: root
                    val containers = listOfNotNull(
                        primary,
                        primary.optJSONObject("session"),
                        root.optJSONObject("result"),
                        root.optJSONObject("data"),
                        root.optJSONObject("session"),
                        root
                    ).distinct()
                    val url = containers.firstNotNullOfOrNull { json ->
                        listOf("url", "checkoutUrl", "paymentUrl", "paymentLinkUrl", "stripePaymentUrl", "payment_url")
                            .firstNotNullOfOrNull { key ->
                                json.optString(key).trim().takeIf { it.startsWith("https://", ignoreCase = true) }
                            }
                    }.orEmpty()
                    if (url.isBlank()) {
                        Log.w(TAG, "createCheckoutSession missing URL | sentPayload=$payloadJson | response=$raw")
                        return@runCatching EndpointCallOutcome(
                            errorMessage = "Invalid checkout response: missing HTTPS checkout URL."
                        )
                    }
                    val sessionId = containers.firstNotNullOfOrNull { json ->
                        listOf("sessionId", "checkoutSessionId", "id")
                            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotBlank() } }
                    }.orEmpty()
                    val paymentIntentId = containers.firstNotNullOfOrNull { json ->
                        listOf("paymentIntentId", "payment_intent")
                            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotBlank() } }
                    }.orEmpty()
                    val paymentLinkId = containers.firstNotNullOfOrNull { json ->
                        listOf("paymentLinkId", "payment_link")
                            .firstNotNullOfOrNull { key -> json.optString(key).trim().takeIf { it.isNotBlank() } }
                    }.orEmpty()
                    EndpointCallOutcome(
                        response = PaymentLinkResponse(
                            paymentUrl = url,
                            sessionId = sessionId,
                            paymentIntentId = paymentIntentId,
                            paymentLinkId = paymentLinkId,
                            fromHttpEndpoint = true
                        )
                    )
                }
            } catch (reqErr: Exception) {
                Log.w(TAG, "createCheckoutSession request failed: ${reqErr.message} | sentPayload=$payloadJson")
                throw reqErr
            }
        }.getOrElse { err ->
            Log.w(TAG, "createCheckoutSession call failed: ${err.message}")
            EndpointCallOutcome(
                errorMessage = err.localizedMessage ?: err.message ?: "Checkout endpoint request failed."
            )
        }
    }

    private fun buildCustomerPortalFallbackUrl(
        baseUrl: String,
        orderId: String,
        amountEuro: Double
    ): String {
        val clean = baseUrl.trim()
        if (!clean.startsWith("https://", ignoreCase = true)) return ""
        return runCatching {
            Uri.parse(clean).buildUpon()
                .appendQueryParameter("orderId", orderId)
                .appendQueryParameter("amount", String.format(Locale.US, "%.2f", amountEuro))
                .appendQueryParameter("currency", "eur")
                .appendQueryParameter("channel", "rider_qr")
                .build()
                .toString()
        }.getOrDefault("")
    }

    private fun publishRequestMetadataToFirestore(
        requestId: String,
        order: DeliveryOrder,
        amountEuro: Double,
        amountCents: Int,
        riderId: String,
        authUid: String,
        paymentUrl: String,
        sessionId: String,
        paymentIntentId: String,
        paymentLinkId: String
    ) {
        val db = FirebaseFirestore.getInstance()
        val requestDoc = hashMapOf<String, Any>(
            "requestId" to requestId,
            "orderId" to order.id,
            "orderNumber" to order.orderNumber,
            "restaurantId" to order.restaurantId,
            "restaurantName" to order.restaurantName,
            "customerName" to order.customerName,
            "riderId" to riderId,
            "riderAuthUid" to authUid,
            "amountEuro" to amountEuro,
            "amountCents" to amountCents,
            "currency" to "EUR",
            "collectionChannel" to StripeCollectionMethod.PAYMENT_LINK_QR.wireValue,
            "allowedMethods" to listOf("card", "apple_pay", "google_pay"),
            "status" to "pending",
            "paymentStatus" to "PENDING",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (paymentUrl.isNotBlank()) {
            requestDoc["paymentUrl"] = paymentUrl
            requestDoc["paymentLinkUrl"] = paymentUrl
            requestDoc["checkoutUrl"] = paymentUrl
        }
        if (sessionId.isNotBlank()) requestDoc["stripeCheckoutSessionId"] = sessionId
        if (paymentIntentId.isNotBlank()) requestDoc["stripePaymentIntentId"] = paymentIntentId
        if (paymentLinkId.isNotBlank()) requestDoc["stripePaymentLinkId"] = paymentLinkId

        db.collection(COLLECTION_STRIPE_REQUESTS)
            .document(requestId)
            .set(requestDoc, SetOptions.merge())
            .addOnFailureListener { e ->
                Log.w(TAG, "Optional stripe_payment_requests write skipped: ${e.message}")
            }

        val orderPatch = hashMapOf<String, Any>(
            "stripePaymentRequested" to true,
            "stripeActiveRequestId" to requestId,
            "stripeRequestedAmountEuro" to amountEuro,
            "stripeCollectionChannel" to StripeCollectionMethod.PAYMENT_LINK_QR.wireValue,
            "stripeRequestedByRiderId" to authUid.ifBlank { riderId },
            "stripeRequestedAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (paymentUrl.isNotBlank()) {
            orderPatch["stripePaymentUrl"] = paymentUrl
            orderPatch["paymentLinkUrl"] = paymentUrl
        }
        if (sessionId.isNotBlank()) orderPatch["stripeCheckoutSessionId"] = sessionId
        if (paymentIntentId.isNotBlank()) orderPatch["stripePaymentIntentId"] = paymentIntentId
        if (paymentLinkId.isNotBlank()) orderPatch["stripePaymentLinkId"] = paymentLinkId

        db.collection(COLLECTION_ORDERS)
            .document(order.id)
            .set(orderPatch, SetOptions.merge())
            .addOnFailureListener { e ->
                Log.w(TAG, "Order stripe metadata patch failed for ${order.id}: ${e.message}")
            }
    }

    /**
     * Submits a Terminal / Tap-to-Pay intent request in Firestore so backend webhook/Cloud Function
     * or connected reader can coordinate real-time payment completion with Admin & Customer apps.
     */
    fun publishTerminalCollectionRequest(
        order: DeliveryOrder,
        amountEuro: Double,
        riderProfile: RiderProfile,
        method: StripeCollectionMethod,
        paymentIntentId: String = ""
    ): String {
        val db = FirebaseFirestore.getInstance()
        val requestId = "term_${order.id}_${System.currentTimeMillis()}"
        val riderId = riderProfile.riderId.ifBlank { riderProfile.authUid }
        val authUid = FirebaseAuth.getInstance().currentUser?.uid ?: riderProfile.authUid
        val cleanAmount = ((amountEuro * 100.0).roundToInt() / 100.0).coerceAtLeast(0.50)

        val terminalDoc = hashMapOf<String, Any>(
            "requestId" to requestId,
            "orderId" to order.id,
            "orderNumber" to order.orderNumber,
            "restaurantId" to order.restaurantId,
            "riderId" to riderId,
            "riderAuthUid" to authUid,
            "amountEuro" to cleanAmount,
            "amountCents" to (cleanAmount * 100.0).roundToInt(),
            "currency" to "EUR",
            "collectionChannel" to method.wireValue,
            "status" to "awaiting_tap",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (paymentIntentId.isNotBlank()) {
            terminalDoc["stripePaymentIntentId"] = paymentIntentId
        }
        db.collection(COLLECTION_TERMINAL_REQUESTS)
            .document(requestId)
            .set(terminalDoc, SetOptions.merge())
            .addOnFailureListener { e ->
                Log.w(TAG, "Optional stripe_terminal_requests write skipped: ${e.message}")
            }
        return requestId
    }

    data class LiveWebhookUpdate(
        val paymentUrl: String = "",
        val sessionId: String = "",
        val paymentIntentId: String = "",
        val paymentLinkId: String = "",
        val isPaid: Boolean = false,
        val paidChannel: String = "",
        val paidAmountEuro: Double = 0.0,
        val paidAtMillis: Long = 0L
    )

    /**
     * Real-time Firestore listener on `orders/{orderId}` + `stripe_payment_requests` for live webhook sync.
     * Fires whenever backend updates payment URL OR Stripe webhook marks the order Paid.
     */
    fun listenToOrderStripeWebhook(
        order: DeliveryOrder,
        riderProfile: RiderProfile,
        onUpdate: (LiveWebhookUpdate) -> Unit
    ) {
        stopListeners()
        val db = FirebaseFirestore.getInstance()

        fun processSnapshot(doc: DocumentSnapshot?, defaultChannel: String) {
            if (doc == null || !doc.exists()) return
            val data = doc.data ?: return
            val url = listOf(
                "stripePaymentUrl", "paymentLinkUrl", "checkoutUrl", "stripeCheckoutUrl", "paymentUrl", "url"
            ).firstNotNullOfOrNull { k ->
                (data[k] as? String)?.trim()?.takeIf { it.startsWith("https://", ignoreCase = true) }
            }.orEmpty()
            val sessionId = listOf("stripeCheckoutSessionId", "checkoutSessionId", "sessionId")
                .firstNotNullOfOrNull { k -> (data[k] as? String)?.trim()?.takeIf { it.isNotBlank() } }
                .orEmpty()
            val piId = listOf("stripePaymentIntentId", "paymentIntentId")
                .firstNotNullOfOrNull { k -> (data[k] as? String)?.trim()?.takeIf { it.isNotBlank() } }
                .orEmpty()
            val plId = listOf("stripePaymentLinkId", "paymentLinkId")
                .firstNotNullOfOrNull { k -> (data[k] as? String)?.trim()?.takeIf { it.isNotBlank() } }
                .orEmpty()

            val rawPayStatus = listOf("paymentStatus", "payment_status", "stripePaymentStatus", "checkoutStatus", "status")
                .firstNotNullOfOrNull { k ->
                    val s = (data[k] as? String)?.trim()?.lowercase(Locale.US)
                    if (k == "status" && doc.reference.parent.id == COLLECTION_ORDERS) null else s
                }.orEmpty()
            val isStripePaidFlag = (data["isStripePaid"] as? Boolean) == true
            val isPaidFlag = (data["isPaid"] as? Boolean) == true
            val payMethod = ((data["paymentMethod"] as? String) ?: (data["paymentChannel"] as? String)).orEmpty()
            val paidByStatus = rawPayStatus in PAID_STATUSES
            val paidByMethod = isPaidFlag && (payMethod.contains("stripe", ignoreCase = true) ||
                piId.isNotBlank() || sessionId.isNotBlank() || plId.isNotBlank())
            val isPaidNow = isStripePaidFlag || paidByStatus || paidByMethod

            val amount = ((data["stripePaidAmountEuro"] as? Number)?.toDouble()
                ?: (data["paidAmountEuro"] as? Number)?.toDouble()
                ?: (data["amountEuro"] as? Number)?.toDouble()
                ?: order.orderAmountEuro.takeIf { it > 0.0 }
                ?: order.totalBillEuro)
            val channel = ((data["paymentChannel"] as? String)
                ?: (data["collectionChannel"] as? String)
                ?: defaultChannel).ifBlank { StripeCollectionMethod.PAYMENT_LINK_QR.wireValue }

            if (isPaidNow) {
                syncStripePaymentPaidAcrossAppsAndAccounting(
                    order = order,
                    riderProfile = riderProfile,
                    channel = channel,
                    amountEuro = amount,
                    paymentIntentId = piId,
                    sessionId = sessionId,
                    paymentLinkId = plId
                )
            }

            mainHandler.post {
                onUpdate(
                    LiveWebhookUpdate(
                        paymentUrl = url,
                        sessionId = sessionId,
                        paymentIntentId = piId,
                        paymentLinkId = plId,
                        isPaid = isPaidNow,
                        paidChannel = channel,
                        paidAmountEuro = amount,
                        paidAtMillis = if (isPaidNow) System.currentTimeMillis() else 0L
                    )
                )
            }
        }

        orderStatusListener = db.collection(COLLECTION_ORDERS)
            .document(order.id)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w(TAG, "Order webhook listener error: ${err.message}")
                    return@addSnapshotListener
                }
                processSnapshot(snap, StripeCollectionMethod.PAYMENT_LINK_QR.wireValue)
            }

        requestDocListener = db.collection(COLLECTION_STRIPE_REQUESTS)
            .whereEqualTo("orderId", order.id)
            .addSnapshotListener { snap, err ->
                if (err != null) return@addSnapshotListener
                val docs = snap?.documents ?: return@addSnapshotListener
                val best = docs.firstOrNull { d ->
                    val st = (d.getString("status") ?: d.getString("paymentStatus")).orEmpty().lowercase(Locale.US)
                    st in PAID_STATUSES || d.getBoolean("isStripePaid") == true
                } ?: docs.lastOrNull()
                processSnapshot(best, StripeCollectionMethod.PAYMENT_LINK_QR.wireValue)
            }

        terminalDocListener = db.collection(COLLECTION_TERMINAL_REQUESTS)
            .whereEqualTo("orderId", order.id)
            .addSnapshotListener { snap, err ->
                if (err != null) return@addSnapshotListener
                val docs = snap?.documents ?: return@addSnapshotListener
                val best = docs.firstOrNull { d ->
                    val st = (d.getString("status") ?: d.getString("paymentStatus")).orEmpty().lowercase(Locale.US)
                    st in PAID_STATUSES || d.getBoolean("isStripePaid") == true
                } ?: docs.lastOrNull()
                processSnapshot(best, StripeCollectionMethod.TAP_TO_PAY.wireValue)
            }
    }

    /**
     * Ensures that once Stripe webhook / Terminal confirms payment, the order document (`orders/{orderId}`),
     * Customer/Restaurant payment visibility fields, and Admin accounting ledger (`accounting_transactions` +
     * `order_payments`) are cleanly synced in real time without exposing any Admin payout/bank/refund controls.
     */
    fun syncStripePaymentPaidAcrossAppsAndAccounting(
        order: DeliveryOrder,
        riderProfile: RiderProfile,
        channel: String,
        amountEuro: Double,
        paymentIntentId: String = "",
        sessionId: String = "",
        paymentLinkId: String = ""
    ) {
        if (order.id.isBlank()) return
        synchronized(syncedPaidOrderIds) {
            if (!syncedPaidOrderIds.add(order.id)) return
        }
        val db = FirebaseFirestore.getInstance()
        val cleanAmount = ((amountEuro * 100.0).roundToInt() / 100.0)
            .coerceAtLeast(order.orderAmountEuro.coerceAtLeast(order.totalBillEuro))
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: riderProfile.authUid
        val riderId = riderProfile.riderId.ifBlank { uid }
        val wasCod = order.paymentType == "CASH_ON_DELIVERY"

        val orderUpdate = hashMapOf<String, Any>(
            "paymentStatus" to "PAID",
            "stripePaymentStatus" to "succeeded",
            "isPaid" to true,
            "isStripePaid" to true,
            "isBankPaid" to true,
            "paymentMethod" to "STRIPE",
            "paymentType" to "STRIPE_PAID",
            "paymentChannel" to channel,
            "convertedFromCod" to wasCod,
            "codCollectedEuro" to 0.0,
            "paidAmountEuro" to cleanAmount,
            "stripePaidAmountEuro" to cleanAmount,
            "paidViaRiderId" to uid.ifBlank { riderId },
            "stripePaidAtMillis" to System.currentTimeMillis(),
            "paidAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (paymentIntentId.isNotBlank()) orderUpdate["stripePaymentIntentId"] = paymentIntentId
        if (sessionId.isNotBlank()) orderUpdate["stripeCheckoutSessionId"] = sessionId
        if (paymentLinkId.isNotBlank()) orderUpdate["stripePaymentLinkId"] = paymentLinkId

        db.collection(COLLECTION_ORDERS).document(order.id)
            .set(orderUpdate, SetOptions.merge())
            .addOnFailureListener { e ->
                Log.w(TAG, "Order Stripe Paid sync failed: ${e.message}")
            }

        if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
            db.collection(order.sourceDispatchCollection)
                .document(order.sourceDispatchDocId)
                .set(orderUpdate, SetOptions.merge())
        }

        // Clean Accounting & Multi-Dashboard Ledger Record (strictly non-payout, non-bank, non-refund)
        val accountingDoc = hashMapOf<String, Any>(
            "transactionId" to "stripe_${order.id}",
            "orderId" to order.id,
            "orderNumber" to order.orderNumber,
            "restaurantId" to order.restaurantId,
            "restaurantName" to order.restaurantName,
            "customerName" to order.customerName,
            "riderId" to riderId,
            "riderAuthUid" to uid,
            "riderName" to riderProfile.effectiveUsernameOrName,
            "amountEuro" to cleanAmount,
            "currency" to "EUR",
            "provider" to "STRIPE",
            "paymentMethod" to "STRIPE",
            "paymentChannel" to channel,
            "paymentStatus" to "PAID",
            "settlementStatus" to "CAPTURED",
            "convertedFromCod" to wasCod,
            "riderCashInHandDelta" to 0.0,
            "recordedSource" to "rider_stripe_webhook_sync",
            "createdAtMillis" to System.currentTimeMillis(),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (paymentIntentId.isNotBlank()) accountingDoc["stripePaymentIntentId"] = paymentIntentId
        if (sessionId.isNotBlank()) accountingDoc["stripeCheckoutSessionId"] = sessionId
        if (paymentLinkId.isNotBlank()) accountingDoc["stripePaymentLinkId"] = paymentLinkId

        db.collection(COLLECTION_ACCOUNTING_TRANSACTIONS)
            .document("stripe_${order.id}")
            .set(accountingDoc, SetOptions.merge())
            .addOnFailureListener { e ->
                Log.w(TAG, "Accounting ledger sync skipped: ${e.message}")
            }

        db.collection(COLLECTION_ORDER_PAYMENTS)
            .document(order.id)
            .set(accountingDoc, SetOptions.merge())
            .addOnFailureListener { e ->
                Log.w(TAG, "order_payments sync skipped: ${e.message}")
            }
    }

    /**
     * Fetches an ephemeral Stripe Terminal connection_token from the configured HTTPS endpoint
     * (defaulting to DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT) and parses the secret from
     * `secret`, `data.secret`, or `result.secret`.
     */
    suspend fun fetchTerminalConnectionToken(
        riderId: String,
        endpointUrl: String = DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT,
        locationId: String = DEFAULT_TERMINAL_LOCATION_ID
    ): Result<String> = withContext(Dispatchers.IO) {
        val targetUrl = endpointUrl.trim().takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT
        val resolvedLocationId = locationId.trim().ifBlank { DEFAULT_TERMINAL_LOCATION_ID }
        runCatching {
            val idToken = runCatching {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()
            val payload = JSONObject().apply {
                put("riderId", riderId)
                put("role", "rider")
                put("terminalLocationId", resolvedLocationId)
                put("locationId", resolvedLocationId)
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .addHeader("Content-Type", "application/json")
                .post(body)
            if (!idToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $idToken")
            }
            Log.i(TAG, "fetchTerminalConnectionToken POST $targetUrl locationId=$resolvedLocationId")
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val serverError = runCatching {
                        val errJson = JSONObject(raw)
                        val errObj = errJson.optJSONObject("error")
                        errObj?.optString("message")
                            ?.ifBlank { errObj.optString("status") }
                            ?.takeIf { it.isNotBlank() }
                            ?: errJson.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
                            ?: errJson.optString("message")
                    }.getOrDefault("").trim().ifBlank { raw.trim().take(240) }
                    val msg = if (serverError.isNotBlank()) {
                        "Terminal connection_token HTTP ${resp.code}: $serverError"
                    } else {
                        "Terminal connection_token HTTP ${resp.code}"
                    }
                    Log.w(TAG, msg)
                    throw IllegalStateException(msg)
                }
                val root = JSONObject(raw)
                val dataObj = root.optJSONObject("data")
                val resultObj = root.optJSONObject("result")
                val secret = listOfNotNull(
                    root.optString("secret").trim().takeIf { it.isNotBlank() },
                    dataObj?.optString("secret")?.trim()?.takeIf { it.isNotBlank() },
                    resultObj?.optString("secret")?.trim()?.takeIf { it.isNotBlank() },
                    root.optString("connectionToken").trim().takeIf { it.isNotBlank() },
                    dataObj?.optString("connectionToken")?.trim()?.takeIf { it.isNotBlank() },
                    resultObj?.optString("connectionToken")?.trim()?.takeIf { it.isNotBlank() }
                ).firstOrNull().orEmpty()
                if (secret.isBlank()) {
                    throw IllegalStateException("Empty Terminal connection_token secret returned by server.")
                }
                secret
            }
        }
    }
}

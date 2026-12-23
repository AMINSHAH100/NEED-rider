package com.example.data

/**
 * Strictly non-secret public Stripe collection configuration synced from Admin Firestore settings.
 * Never holds secret keys, restricted keys, bank details, payout schedules, or refund credentials.
 */
data class StripePublicConfig(
    val isEnabled: Boolean = true,
    val publishableKey: String = "",
    val paymentLinkEndpoint: String = DEFAULT_CHECKOUT_SESSION_ENDPOINT,
    val terminalConnectionTokenEndpoint: String = StripePaymentService.DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT,
    val terminalPaymentIntentEndpoint: String = StripePaymentService.DEFAULT_TERMINAL_PAYMENT_INTENT_ENDPOINT,
    val payPortalBaseUrl: String = "",
    val terminalLocationId: String = StripePaymentService.DEFAULT_TERMINAL_LOCATION_ID,
    val merchantDisplayName: String = "Food Rider",
    val currency: String = "eur",
    val tapToPayEnabled: Boolean = true,
    val bluetoothReaderEnabled: Boolean = true
) {
    companion object {
        const val DEFAULT_CHECKOUT_SESSION_ENDPOINT =
            "https://createcheckoutsession-zpbnvu2r7q-uc.a.run.app"
    }

    val hasValidPublishableKey: Boolean
        get() = publishableKey.startsWith("pk_")

    val hasPaymentLinkEndpoint: Boolean
        get() = paymentLinkEndpoint.startsWith("https://", ignoreCase = true)

    val hasTerminalEndpoints: Boolean
        get() = terminalConnectionTokenEndpoint.startsWith("https://", ignoreCase = true) ||
            terminalPaymentIntentEndpoint.startsWith("https://", ignoreCase = true)
}

enum class StripeCollectionMethod(val wireValue: String) {
    PAYMENT_LINK_QR("STRIPE_PAYMENT_LINK_QR"),
    TAP_TO_PAY("STRIPE_TAP_TO_PAY"),
    BLUETOOTH_READER("STRIPE_TERMINAL_READER")
}

enum class StripeCollectionPhase {
    IDLE,
    GENERATING_LINK,
    AWAITING_CUSTOMER_PAYMENT,
    CHECKING_HARDWARE,
    DISCOVERING_READER,
    WAITING_FOR_TAP,
    PROCESSING_TERMINAL,
    PAID_CONFIRMED,
    ERROR
}

data class StripeTerminalCapabilities(
    val hasNfcHardware: Boolean = false,
    val isNfcEnabled: Boolean = false,
    val supportsHce: Boolean = false,
    val supportsAndroidVersionTapToPay: Boolean = false,
    val hasBluetoothLe: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val hasBluetoothPermissions: Boolean = false,
    val isTerminalSdkLinked: Boolean = false
) {
    val isTapToPayHardwareReady: Boolean
        get() = hasNfcHardware && isNfcEnabled && supportsAndroidVersionTapToPay

    val isBluetoothReaderHardwareReady: Boolean
        get() = hasBluetoothLe && isBluetoothEnabled
}

data class StripeDiscoveredReader(
    val id: String,
    val label: String,
    val readerType: String,
    val batteryPercent: Int? = null
)

data class StripePaymentSessionState(
    val orderId: String = "",
    val orderNumber: String = "",
    val amountEuro: Double = 0.0,
    val activeMethod: StripeCollectionMethod = StripeCollectionMethod.PAYMENT_LINK_QR,
    val phase: StripeCollectionPhase = StripeCollectionPhase.IDLE,
    val requestId: String = "",
    val paymentUrl: String = "",
    val sessionId: String = "",
    val paymentIntentId: String = "",
    val statusMessage: String = "",
    val errorMessage: String? = null,
    val isPaid: Boolean = false,
    val paidChannel: String = "",
    val paidAtMillis: Long = 0L,
    val terminalCapabilities: StripeTerminalCapabilities = StripeTerminalCapabilities(),
    val discoveredReaders: List<StripeDiscoveredReader> = emptyList(),
    val connectedReaderLabel: String? = null,
    val usedEndpointOrBackend: Boolean = false
)

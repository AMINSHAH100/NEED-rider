package com.example.data

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.stripe.stripeterminal.Terminal
import com.stripe.stripeterminal.external.callable.Callback
import com.stripe.stripeterminal.external.callable.Cancelable
import com.stripe.stripeterminal.external.callable.ConnectionTokenCallback
import com.stripe.stripeterminal.external.callable.ConnectionTokenProvider
import com.stripe.stripeterminal.external.callable.DiscoveryListener
import com.stripe.stripeterminal.external.callable.PaymentIntentCallback
import com.stripe.stripeterminal.external.callable.ReaderCallback
import com.stripe.stripeterminal.external.callable.TapToPayReaderListener
import com.stripe.stripeterminal.external.callable.TerminalListener
import com.stripe.stripeterminal.external.models.CaptureMethod
import com.stripe.stripeterminal.external.models.ConnectionConfiguration
import com.stripe.stripeterminal.external.models.ConnectionStatus
import com.stripe.stripeterminal.external.models.ConnectionTokenException
import com.stripe.stripeterminal.external.models.DisconnectReason
import com.stripe.stripeterminal.external.models.DiscoveryConfiguration
import com.stripe.stripeterminal.external.models.PaymentIntent
import com.stripe.stripeterminal.external.models.PaymentIntentParameters
import com.stripe.stripeterminal.external.models.PaymentStatus
import com.stripe.stripeterminal.external.models.Reader
import com.stripe.stripeterminal.external.models.TerminalException
import com.stripe.stripeterminal.log.LogLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.roundToLong

/**
 * Real native bridge for Stripe Terminal (Tap to Pay on Android NFC & Bluetooth Smart Readers).
 * Handles initTerminal -> discoverReaders (TapToPay) -> connectReader -> create/retrievePaymentIntent
 * -> collectPaymentMethod -> confirmPaymentIntent while never embedding Stripe secret keys on device.
 */
object StripeTerminalBridge {
    private const val TAG = "StripeTerminalBridge"
    const val DEFAULT_TERMINAL_LOCATION_ID = StripePaymentService.DEFAULT_TERMINAL_LOCATION_ID

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    @Volatile
    private var activeTokenEndpoint: String = StripePaymentService.DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT

    @Volatile
    private var activeRiderId: String = ""

    @Volatile
    private var activeLocationId: String = DEFAULT_TERMINAL_LOCATION_ID

    @Volatile
    private var activeDiscoveryCancelable: Cancelable? = null

    @Volatile
    private var activeCollectCancelable: Cancelable? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val terminalListener = object : TerminalListener {
        override fun onConnectionStatusChange(status: ConnectionStatus) {
            Log.d(TAG, "Stripe Terminal connection status: $status")
        }

        override fun onPaymentStatusChange(status: PaymentStatus) {
            Log.d(TAG, "Stripe Terminal payment status: $status")
        }
    }

    private val tapToPayReaderListener = object : TapToPayReaderListener {
        override fun onDisconnect(reason: DisconnectReason) {
            Log.w(TAG, "Tap to Pay reader disconnected: $reason")
        }
    }

    private val tokenProvider = object : ConnectionTokenProvider {
        override fun fetchConnectionToken(callback: ConnectionTokenCallback) {
            val endpoint = activeTokenEndpoint.trim()
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: StripePaymentService.DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT
            val riderId = activeRiderId
            val locationId = activeLocationId
            Thread {
                val result = runBlocking {
                    StripePaymentService.fetchTerminalConnectionToken(
                        riderId = riderId,
                        endpointUrl = endpoint,
                        locationId = locationId
                    )
                }
                result.onSuccess { secret ->
                    callback.onSuccess(secret)
                }.onFailure { err ->
                    val message = err.message ?: "Failed to fetch Stripe Terminal connection token."
                    Log.w(TAG, "fetchConnectionToken failed: $message")
                    callback.onFailure(ConnectionTokenException(message, err))
                }
            }.start()
        }
    }

    fun inspectCapabilities(context: Context): StripeTerminalCapabilities {
        val pm = context.packageManager
        val nfcAdapter = runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull()
        val hasNfcHardware = nfcAdapter != null || pm.hasSystemFeature(PackageManager.FEATURE_NFC)
        val isNfcEnabled = runCatching { nfcAdapter?.isEnabled == true }.getOrDefault(false)
        val supportsHce = pm.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
        val supportsOsVersion = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        val hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val btAdapter = runCatching {
            val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            mgr?.adapter
        }.getOrNull()
        val isBtEnabled = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)
        val hasBtPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val isTerminalSdkLinked = runCatching {
            Class.forName("com.stripe.stripeterminal.Terminal")
            true
        }.getOrDefault(false)

        return StripeTerminalCapabilities(
            hasNfcHardware = hasNfcHardware,
            isNfcEnabled = isNfcEnabled,
            supportsHce = supportsHce,
            supportsAndroidVersionTapToPay = supportsOsVersion,
            hasBluetoothLe = hasBle,
            isBluetoothEnabled = isBtEnabled,
            hasBluetoothPermissions = hasBtPerms,
            isTerminalSdkLinked = isTerminalSdkLinked
        )
    }

    fun openNfcSettings(context: Context): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_NFC_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun cancelActiveOperation() {
        runCatching {
            activeDiscoveryCancelable?.cancel(object : Callback {
                override fun onSuccess() {}
                override fun onFailure(e: TerminalException) {}
            })
        }
        activeDiscoveryCancelable = null
        runCatching {
            activeCollectCancelable?.cancel(object : Callback {
                override fun onSuccess() {}
                override fun onFailure(e: TerminalException) {}
            })
        }
        activeCollectCancelable = null
    }

    private fun reportStep(step: String, onStatusUpdate: (String) -> Unit) {
        Log.i(TAG, step)
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            onStatusUpdate(step)
        } else {
            mainHandler.post { onStatusUpdate(step) }
        }
    }

    private fun formatTerminalError(step: String, e: TerminalException): String {
        val code = e.errorCode.name
        val msg = e.errorMessage.ifBlank { e.message.orEmpty() }
        val formatted = "$step failed [$code]: $msg"
        Log.e(TAG, formatted, e)
        return formatted
    }

    private fun formatException(step: String, e: Throwable): String {
        val formatted = "$step failed [${e::class.java.simpleName}]: ${e.message ?: e.toString()}"
        Log.e(TAG, formatted, e)
        return formatted
    }

    private fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun ensureInitialized(
        context: Context,
        tokenEndpoint: String,
        riderId: String,
        locationId: String = DEFAULT_TERMINAL_LOCATION_ID
    ): Result<Unit> {
        activeTokenEndpoint = tokenEndpoint.trim()
            .takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: StripePaymentService.DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT
        activeRiderId = riderId
        activeLocationId = locationId.trim().ifBlank { DEFAULT_TERMINAL_LOCATION_ID }

        return runCatching {
            if (!Terminal.isInitialized()) {
                Terminal.initTerminal(
                    context.applicationContext,
                    LogLevel.VERBOSE,
                    tokenProvider,
                    terminalListener
                )
            }
        }
    }

    data class TapToPayResult(
        val paymentIntentId: String,
        val status: String,
        val amountEuro: Double,
        val currency: String
    )

    suspend fun collectAndProcessTapToPayPayment(
        context: Context,
        order: DeliveryOrder,
        amountEuro: Double,
        riderId: String,
        tokenEndpoint: String,
        paymentIntentEndpoint: String,
        locationId: String,
        isSimulated: Boolean = false,
        onStatusUpdate: (String) -> Unit
    ): Result<TapToPayResult> = withContext(Dispatchers.Main) {
        try {
            if (!hasLocationPermission(context)) {
                val msg = "Stripe Terminal Tap to Pay requires location permission (ACCESS_FINE_LOCATION)."
                Log.e(TAG, msg)
                return@withContext Result.failure(IllegalStateException(msg))
            }

            val resolvedLocationId = locationId.trim().ifBlank { DEFAULT_TERMINAL_LOCATION_ID }
            val amountCents = (amountEuro * 100.0).roundToLong().coerceAtLeast(50L)
            val cleanEuro = amountCents / 100.0

            // 1. Initialize Terminal SDK with live connection_token provider
            reportStep("1. Initializing Terminal...", onStatusUpdate)
            val initRes = ensureInitialized(context, tokenEndpoint, riderId, resolvedLocationId)
            if (initRes.isFailure) {
                val err = initRes.exceptionOrNull()
                    ?: IllegalStateException("Unknown Terminal.initTerminal error")
                return@withContext Result.failure(
                    IllegalStateException(formatException("1. Initializing Terminal", err), err)
                )
            }

            val terminal = try {
                Terminal.getInstance()
            } catch (e: Exception) {
                return@withContext Result.failure(
                    IllegalStateException(formatException("1. Terminal.getInstance()", e), e)
                )
            }

            // 2. Discover & 3. Connect Tap to Pay (localMobile) reader if not already connected
            val connectedReader = terminal.connectedReader
            if (connectedReader == null) {
                reportStep("2. Discovering reader...", onStatusUpdate)
                Log.i(TAG, "Calling discoverReaders with TapToPayDiscoveryConfiguration(isSimulated=$isSimulated)")
                val readerRes = discoverTapToPayReader(terminal, isSimulated = isSimulated)
                if (readerRes.isFailure) {
                    return@withContext Result.failure(
                        readerRes.exceptionOrNull()
                            ?: IllegalStateException("2. Discovering reader failed with unknown error")
                    )
                }
                val reader = readerRes.getOrThrow()

                reportStep("3. Connecting reader...", onStatusUpdate)
                Log.i(
                    TAG,
                    "Calling connectReader(${reader.serialNumber ?: reader.deviceType}, TapToPayConnectionConfiguration(locationId=$resolvedLocationId))"
                )
                val connectRes = connectTapToPayReader(terminal, reader, resolvedLocationId)
                if (connectRes.isFailure) {
                    return@withContext Result.failure(
                        connectRes.exceptionOrNull()
                            ?: IllegalStateException("3. Connecting reader failed with unknown error")
                    )
                }
                val connected = connectRes.getOrThrow()
                reportStep(
                    "3. Connecting reader... OK (${connected.serialNumber ?: connected.deviceType})",
                    onStatusUpdate
                )
            } else {
                reportStep(
                    "3. Connecting reader... Already connected (${connectedReader.serialNumber ?: connectedReader.deviceType})",
                    onStatusUpdate
                )
            }

            // 4. Create PaymentIntent (or retrieve from server if endpoint configured)
            reportStep("4. Creating PaymentIntent...", onStatusUpdate)
            val intentRes = obtainPaymentIntent(
                terminal = terminal,
                order = order,
                amountEuro = cleanEuro,
                amountCents = amountCents,
                riderId = riderId,
                paymentIntentEndpoint = paymentIntentEndpoint,
                locationId = resolvedLocationId,
                onStatusUpdate = onStatusUpdate
            )
            if (intentRes.isFailure) {
                return@withContext Result.failure(
                    intentRes.exceptionOrNull()
                        ?: IllegalStateException("4. Creating PaymentIntent failed with unknown error")
                )
            }
            val paymentIntent = intentRes.getOrThrow()

            // 5. Open native Stripe Terminal Tap to Pay NFC collection screen
            reportStep("5. Collecting payment method...", onStatusUpdate)
            val collectRes = collectPaymentMethodSuspend(terminal, paymentIntent)
            if (collectRes.isFailure) {
                return@withContext Result.failure(
                    collectRes.exceptionOrNull()
                        ?: IllegalStateException("5. Collecting payment method failed with unknown error")
                )
            }
            val collectedIntent = collectRes.getOrThrow()

            // 6. Confirm / process the payment
            reportStep("6. Processing payment...", onStatusUpdate)
            val confirmRes = confirmPaymentIntentSuspend(terminal, collectedIntent)
            if (confirmRes.isFailure) {
                return@withContext Result.failure(
                    confirmRes.exceptionOrNull()
                        ?: IllegalStateException("6. Processing payment failed with unknown error")
                )
            }
            val confirmedIntent = confirmRes.getOrThrow()

            Result.success(
                TapToPayResult(
                    paymentIntentId = confirmedIntent.id ?: paymentIntent.id.orEmpty(),
                    status = confirmedIntent.status?.name ?: "SUCCEEDED",
                    amountEuro = cleanEuro,
                    currency = "eur"
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException(formatException("TapToPay", e), e))
        }
    }

    private suspend fun discoverTapToPayReader(
        terminal: Terminal,
        isSimulated: Boolean
    ): Result<Reader> = suspendCancellableCoroutine { cont ->
        val completed = AtomicBoolean(false)
        val foundReaderRef = java.util.concurrent.atomic.AtomicReference<Reader?>(null)
        val cancelableRef = java.util.concurrent.atomic.AtomicReference<Cancelable?>(null)
        val config = DiscoveryConfiguration.TapToPayDiscoveryConfiguration(isSimulated = isSimulated)

        fun finishWithReader(reader: Reader) {
            if (completed.compareAndSet(false, true)) {
                activeDiscoveryCancelable = null
                Log.i(TAG, "discoverReaders found reader: ${reader.deviceType} serial=${reader.serialNumber}")
                cont.resume(Result.success(reader))
            }
        }

        val discoveryListener = object : DiscoveryListener {
            override fun onUpdateDiscoveredReaders(readers: List<Reader>) {
                Log.i(TAG, "discoverReaders onUpdateDiscoveredReaders count=${readers.size}")
                val first = readers.firstOrNull() ?: return
                if (foundReaderRef.compareAndSet(null, first)) {
                    val active = cancelableRef.get()
                    if (active != null) {
                        runCatching {
                            active.cancel(object : Callback {
                                override fun onSuccess() = finishWithReader(first)
                                override fun onFailure(e: TerminalException) {
                                    Log.w(TAG, "discoverReaders cancel after find failed: ${e.errorCode.name} ${e.errorMessage}")
                                    finishWithReader(first)
                                }
                            })
                        }.onFailure { err ->
                            Log.w(TAG, "discoverReaders cancel threw: ${err.message}")
                            finishWithReader(first)
                        }
                    } else {
                        finishWithReader(first)
                    }
                }
            }
        }
        val callback = object : Callback {
            override fun onSuccess() {
                val found = foundReaderRef.get()
                if (found != null) {
                    finishWithReader(found)
                } else if (completed.compareAndSet(false, true)) {
                    activeDiscoveryCancelable = null
                    val msg = "2. Discovering reader failed: No Tap to Pay NFC reader found (isSimulated=$isSimulated). Check Android 13+, NFC, and Google Play Services."
                    Log.e(TAG, msg)
                    cont.resume(Result.failure(IllegalStateException(msg)))
                }
            }

            override fun onFailure(e: TerminalException) {
                val found = foundReaderRef.get()
                if (found != null) {
                    finishWithReader(found)
                } else if (completed.compareAndSet(false, true)) {
                    activeDiscoveryCancelable = null
                    cont.resume(Result.failure(IllegalStateException(formatTerminalError("2. discoverReaders", e))))
                }
            }
        }

        try {
            val cancelable = terminal.discoverReaders(config, discoveryListener, callback)
            cancelableRef.set(cancelable)
            activeDiscoveryCancelable = cancelable
            // Handle synchronous reader delivery before cancelableRef was populated
            val syncFound = foundReaderRef.get()
            if (syncFound != null && !completed.get()) {
                runCatching {
                    cancelable.cancel(object : Callback {
                        override fun onSuccess() = finishWithReader(syncFound)
                        override fun onFailure(e: TerminalException) {
                            Log.w(TAG, "discoverReaders sync cancel failed: ${e.errorCode.name} ${e.errorMessage}")
                            finishWithReader(syncFound)
                        }
                    })
                }.onFailure { err ->
                    Log.w(TAG, "discoverReaders sync cancel threw: ${err.message}")
                    finishWithReader(syncFound)
                }
            }
            cont.invokeOnCancellation {
                if (completed.compareAndSet(false, true)) {
                    runCatching {
                        cancelable.cancel(object : Callback {
                            override fun onSuccess() {}
                            override fun onFailure(e: TerminalException) {
                                Log.w(TAG, "discoverReaders cancel on coroutine cancellation failed: ${e.errorCode.name}")
                            }
                        })
                    }
                    activeDiscoveryCancelable = null
                }
            }
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                activeDiscoveryCancelable = null
                cont.resume(Result.failure(IllegalStateException(formatException("2. discoverReaders", e), e)))
            }
        }
    }

    private suspend fun connectTapToPayReader(
        terminal: Terminal,
        reader: Reader,
        locationId: String
    ): Result<Reader> = suspendCancellableCoroutine { cont ->
        val completed = AtomicBoolean(false)
        val connConfig = ConnectionConfiguration.TapToPayConnectionConfiguration(
            locationId = locationId,
            autoReconnectOnUnexpectedDisconnect = true,
            tapToPayReaderListener = tapToPayReaderListener
        )
        try {
            terminal.connectReader(
                reader,
                connConfig,
                object : ReaderCallback {
                    override fun onSuccess(connected: Reader) {
                        if (completed.compareAndSet(false, true)) {
                            Log.i(
                                TAG,
                                "3. connectReader succeeded: ${connected.deviceType} serial=${connected.serialNumber} locationId=$locationId"
                            )
                            cont.resume(Result.success(connected))
                        }
                    }

                    override fun onFailure(e: TerminalException) {
                        if (completed.compareAndSet(false, true)) {
                            cont.resume(Result.failure(IllegalStateException(formatTerminalError("3. connectReader", e))))
                        }
                    }
                }
            )
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                cont.resume(Result.failure(IllegalStateException(formatException("3. connectReader", e), e)))
            }
        }
    }

    private suspend fun obtainPaymentIntent(
        terminal: Terminal,
        order: DeliveryOrder,
        amountEuro: Double,
        amountCents: Long,
        riderId: String,
        paymentIntentEndpoint: String,
        locationId: String,
        onStatusUpdate: (String) -> Unit
    ): Result<PaymentIntent> {
        if (paymentIntentEndpoint.startsWith("https://", ignoreCase = true)) {
            val serverRes = createTerminalPaymentIntent(
                endpointUrl = paymentIntentEndpoint,
                order = order,
                amountEuro = amountEuro,
                riderId = riderId,
                method = StripeCollectionMethod.TAP_TO_PAY,
                locationId = locationId
            )
            val serverPi = serverRes.getOrNull()
            if (serverPi != null && serverPi.clientSecret.isNotBlank()) {
                reportStep("4. Creating PaymentIntent... Retrieving ${serverPi.paymentIntentId}...", onStatusUpdate)
                return retrievePaymentIntentSuspend(terminal, serverPi.clientSecret)
            }
            val serverErr = serverRes.exceptionOrNull()?.message ?: "Empty PaymentIntent response"
            val warnMsg = "4. Creating PaymentIntent... (server failed: $serverErr; trying SDK)"
            Log.w(TAG, warnMsg)
            onStatusUpdate(warnMsg)
        }

        val params = PaymentIntentParameters.Builder()
            .setAmount(amountCents)
            .setCurrency("eur")
            .setCaptureMethod(CaptureMethod.Automatic)
            .setDescription("Order #${order.orderNumber.ifBlank { order.id }}")
            .setMetadata(
                mapOf(
                    "orderId" to order.id,
                    "orderNumber" to order.orderNumber,
                    "restaurantId" to order.restaurantId,
                    "riderId" to riderId,
                    "terminalLocationId" to locationId,
                    "collectionChannel" to StripeCollectionMethod.TAP_TO_PAY.wireValue
                )
            )
            .build()

        return suspendCancellableCoroutine { cont ->
            val completed = AtomicBoolean(false)
            try {
                terminal.createPaymentIntent(
                    params,
                    object : PaymentIntentCallback {
                        override fun onSuccess(paymentIntent: PaymentIntent) {
                            if (completed.compareAndSet(false, true)) {
                                Log.i(TAG, "4. createPaymentIntent succeeded: id=${paymentIntent.id} amountCents=$amountCents")
                                cont.resume(Result.success(paymentIntent))
                            }
                        }

                        override fun onFailure(e: TerminalException) {
                            if (completed.compareAndSet(false, true)) {
                                cont.resume(Result.failure(IllegalStateException(formatTerminalError("4. createPaymentIntent", e))))
                            }
                        }
                    }
                )
            } catch (e: Exception) {
                if (completed.compareAndSet(false, true)) {
                    cont.resume(Result.failure(IllegalStateException(formatException("4. createPaymentIntent", e), e)))
                }
            }
        }
    }

    private suspend fun retrievePaymentIntentSuspend(
        terminal: Terminal,
        clientSecret: String
    ): Result<PaymentIntent> = suspendCancellableCoroutine { cont ->
        val completed = AtomicBoolean(false)
        try {
            terminal.retrievePaymentIntent(
                clientSecret,
                object : PaymentIntentCallback {
                    override fun onSuccess(paymentIntent: PaymentIntent) {
                        if (completed.compareAndSet(false, true)) {
                            Log.i(TAG, "4. retrievePaymentIntent succeeded: id=${paymentIntent.id}")
                            cont.resume(Result.success(paymentIntent))
                        }
                    }

                    override fun onFailure(e: TerminalException) {
                        if (completed.compareAndSet(false, true)) {
                            cont.resume(Result.failure(IllegalStateException(formatTerminalError("4. retrievePaymentIntent", e))))
                        }
                    }
                }
            )
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                cont.resume(Result.failure(IllegalStateException(formatException("4. retrievePaymentIntent", e), e)))
            }
        }
    }

    private suspend fun collectPaymentMethodSuspend(
        terminal: Terminal,
        paymentIntent: PaymentIntent
    ): Result<PaymentIntent> = suspendCancellableCoroutine { cont ->
        val completed = AtomicBoolean(false)
        Log.i(TAG, "5. Invoking terminal.collectPaymentMethod for PI=${paymentIntent.id}")
        try {
            val cancelable = terminal.collectPaymentMethod(
                paymentIntent,
                object : PaymentIntentCallback {
                    override fun onSuccess(collected: PaymentIntent) {
                        if (completed.compareAndSet(false, true)) {
                            activeCollectCancelable = null
                            Log.i(TAG, "5. collectPaymentMethod succeeded: PI=${collected.id}")
                            cont.resume(Result.success(collected))
                        }
                    }

                    override fun onFailure(e: TerminalException) {
                        if (completed.compareAndSet(false, true)) {
                            activeCollectCancelable = null
                            cont.resume(Result.failure(IllegalStateException(formatTerminalError("5. collectPaymentMethod", e))))
                        }
                    }
                }
            )
            activeCollectCancelable = cancelable
            cont.invokeOnCancellation {
                if (completed.compareAndSet(false, true)) {
                    runCatching {
                        cancelable.cancel(object : Callback {
                            override fun onSuccess() {}
                            override fun onFailure(e: TerminalException) {
                                Log.w(TAG, "collectPaymentMethod cancel failed: ${e.errorCode.name}")
                            }
                        })
                    }
                    activeCollectCancelable = null
                }
            }
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                activeCollectCancelable = null
                cont.resume(Result.failure(IllegalStateException(formatException("5. collectPaymentMethod", e), e)))
            }
        }
    }

    private suspend fun confirmPaymentIntentSuspend(
        terminal: Terminal,
        collectedIntent: PaymentIntent
    ): Result<PaymentIntent> = suspendCancellableCoroutine { cont ->
        val completed = AtomicBoolean(false)
        Log.i(TAG, "6. Invoking terminal.confirmPaymentIntent for PI=${collectedIntent.id}")
        try {
            terminal.confirmPaymentIntent(
                collectedIntent,
                object : PaymentIntentCallback {
                    override fun onSuccess(confirmed: PaymentIntent) {
                        if (completed.compareAndSet(false, true)) {
                            Log.i(TAG, "6. confirmPaymentIntent succeeded: PI=${confirmed.id} status=${confirmed.status}")
                            cont.resume(Result.success(confirmed))
                        }
                    }

                    override fun onFailure(e: TerminalException) {
                        if (completed.compareAndSet(false, true)) {
                            cont.resume(Result.failure(IllegalStateException(formatTerminalError("6. confirmPaymentIntent", e))))
                        }
                    }
                }
            )
        } catch (e: Exception) {
            if (completed.compareAndSet(false, true)) {
                cont.resume(Result.failure(IllegalStateException(formatException("6. confirmPaymentIntent", e), e)))
            }
        }
    }

    suspend fun fetchEphemeralConnectionToken(
        endpointUrl: String,
        riderId: String,
        locationId: String = DEFAULT_TERMINAL_LOCATION_ID
    ): Result<String> = StripePaymentService.fetchTerminalConnectionToken(
        riderId = riderId,
        endpointUrl = endpointUrl,
        locationId = locationId
    )

    data class TerminalPaymentIntentResponse(
        val paymentIntentId: String,
        val clientSecret: String
    )

    suspend fun createTerminalPaymentIntent(
        endpointUrl: String,
        order: DeliveryOrder,
        amountEuro: Double,
        riderId: String,
        method: StripeCollectionMethod,
        locationId: String
    ): Result<TerminalPaymentIntentResponse> = withContext(Dispatchers.IO) {
        val targetUrl = endpointUrl.trim()
            .takeIf { it.startsWith("https://", ignoreCase = true) }
            ?: StripePaymentService.DEFAULT_TERMINAL_PAYMENT_INTENT_ENDPOINT
        val resolvedLocationId = locationId.trim().ifBlank { DEFAULT_TERMINAL_LOCATION_ID }
        runCatching {
            val idToken = runCatching {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()
            val amountCents = kotlin.math.round(amountEuro * 100.0).toLong().coerceAtLeast(50L)
            val payload = JSONObject().apply {
                put("orderId", order.id)
                put("orderNumber", order.orderNumber)
                put("restaurantId", order.restaurantId)
                put("riderId", riderId)
                put("amount", amountCents)
                put("amountCents", amountCents)
                put("amountEuro", amountEuro)
                put("currency", "eur")
                put("collectionChannel", method.wireValue)
                put("terminalLocationId", resolvedLocationId)
                put("locationId", resolvedLocationId)
                put("captureMethod", "automatic")
            }
            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .addHeader("Content-Type", "application/json")
                .post(body)
            if (!idToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $idToken")
            }
            Log.i(TAG, "createTerminalPaymentIntent POST $targetUrl orderId=${order.id} locationId=$resolvedLocationId amountCents=$amountCents")
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = runCatching {
                        val errJson = JSONObject(raw)
                        val errObj = errJson.optJSONObject("error")
                        errObj?.optString("message")
                            ?.ifBlank { errObj.optString("status") }
                            ?.takeIf { it.isNotBlank() }
                            ?: errJson.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
                            ?: errJson.optString("message")
                    }.getOrDefault("").trim().ifBlank { raw.trim().take(240) }
                    val msg = if (detail.isNotBlank()) {
                        "Terminal PaymentIntent HTTP ${resp.code}: $detail"
                    } else {
                        "Terminal PaymentIntent HTTP ${resp.code}"
                    }
                    Log.w(TAG, msg)
                    throw IllegalStateException(msg)
                }
                val root = JSONObject(raw)
                val primary = root.optJSONObject("result")
                    ?: root.optJSONObject("data")
                    ?: root
                val piId = primary.optString("paymentIntentId")
                    .ifBlank { primary.optString("id") }
                    .ifBlank { root.optString("paymentIntentId") }
                    .ifBlank { root.optString("id") }
                val clientSecret = primary.optString("clientSecret")
                    .ifBlank { primary.optString("client_secret") }
                    .ifBlank { root.optString("clientSecret") }
                    .ifBlank { root.optString("client_secret") }
                if (piId.isBlank() || clientSecret.isBlank()) {
                    throw IllegalStateException("Server did not return a valid PaymentIntent (HTTP ${resp.code}).")
                }
                TerminalPaymentIntentResponse(paymentIntentId = piId, clientSecret = clientSecret)
            }
        }
    }
}

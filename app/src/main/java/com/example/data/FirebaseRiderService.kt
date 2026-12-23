package com.example.data

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object FirebaseRiderService {
    private const val TAG = "FirebaseRiderService"
    const val MAX_ACTIVE_BATCH_ORDERS = 4
    const val COLLECTION_RIDER_REQUESTS = "rider_requests"
    const val COLLECTION_RIDERS = "riders"
    const val COLLECTION_RESTAURANTS = "restaurants"
    const val COLLECTION_SETTINGS = "settings"
    const val DOC_RIDER_ONBOARDING = "rider_onboarding"
    const val COLLECTION_CASH_COLLECTION_REQUESTS = "cash_collection_requests"
    const val COLLECTION_CASH_DEPOSITS = "cash_deposits"

    val auth: FirebaseAuth
        get() = FirebaseAuth.getInstance()

    private val firestore: FirebaseFirestore
        get() = FirebaseFirestore.getInstance()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught error in FirebaseRiderService scope: ${throwable.message}", throwable)
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + serviceExceptionHandler)
    private val evalLock = Any()

    private var requestsListener: ListenerRegistration? = null
    private var ridersListener: ListenerRegistration? = null
    private var dashboardRiderProfileListener: ListenerRegistration? = null
    private val cashDepositListeners = mutableListOf<ListenerRegistration>()
    private val cashDepositSnapshotsByBucket = linkedMapOf<String, List<DocumentSnapshot>>()
    private val ordersListeners = mutableListOf<ListenerRegistration>()
    private val ordersQueryBuckets = linkedMapOf<String, List<DocumentSnapshot>>()
    private val cachedRestaurantDocs = ConcurrentHashMap<String, DocumentSnapshot?>()
    private val pendingRestaurantFetches: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private var assignedActiveOrdersListener: ListenerRegistration? = null
    private var assignedActiveOrdersByFieldListener: ListenerRegistration? = null
    private var assignedActiveOrdersRiderSnakeListener: ListenerRegistration? = null
    private var assignedActiveOrdersAssignedSnakeListener: ListenerRegistration? = null
    private var activeOfferRestaurantListener: ListenerRegistration? = null
    private val activeOrderListeners = linkedMapOf<String, ListenerRegistration>()
    private val orderChatListeners = linkedMapOf<String, ListenerRegistration>()
    private val latestOrderChatMessages = ConcurrentHashMap<String, List<OrderChatMessage>>()
    private val markedReadChatMessageIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val supportChatLock = Any()
    private val supportDiscoveryListeners = mutableListOf<ListenerRegistration>()
    private val supportSubcollectionListeners = linkedMapOf<String, ListenerRegistration>()
    private val supportFlatMessageListeners = mutableListOf<ListenerRegistration>()
    private val supportThreadDocsByKey = linkedMapOf<String, DocumentSnapshot>()
    private val supportSubMessagesByKey = linkedMapOf<String, List<SupportChatMessage>>()
    private val supportFlatMessagesByKey = linkedMapOf<String, List<SupportChatMessage>>()
    private val markedReadSupportMessageKeys: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    @Volatile
    private var activeSupportThreadCollection: String = "support_chats"
    @Volatile
    private var activeSupportThreadDocId: String = ""
    @Volatile
    private var activeSupportThreadExists: Boolean = false
    @Volatile
    private var activeSupportThreadUsesInlineOnly: Boolean = false
    @Volatile
    private var supportChatEmitJob: Job? = null
    private val withdrawalRequestsLock = Any()
    private val withdrawalListeners = mutableListOf<ListenerRegistration>()
    private val withdrawalSnapshotsByBucket = linkedMapOf<String, List<DocumentSnapshot>>()
    private val shiftSlotsLock = Any()
    private val shiftSlotsListeners = mutableListOf<ListenerRegistration>()
    private val shiftSlotsSnapshotsByBucket = linkedMapOf<String, List<DocumentSnapshot>>()
    private val busyZoneLock = Any()
    private val busyZoneListeners = mutableListOf<ListenerRegistration>()
    private var busyZoneOrdersSnapshot: List<DocumentSnapshot> = emptyList()
    private val busyZoneZonesByKey = linkedMapOf<String, List<DocumentSnapshot>>()
    private var busyZoneRidersSnapshot: List<DocumentSnapshot> = emptyList()
    private val dispatchListeners = mutableListOf<ListenerRegistration>()
    private val dispatchCollectionSnapshots = linkedMapOf<String, List<DocumentSnapshot>>()
    @Volatile
    private var latestOrdersSnapshotDocs: List<DocumentSnapshot> = emptyList()
    @Volatile
    private var latestAssignedByRiderIdDocs: List<DocumentSnapshot> = emptyList()
    @Volatile
    private var latestAssignedByAssignedIdDocs: List<DocumentSnapshot> = emptyList()
    @Volatile
    private var latestAssignedByRiderSnakeIdDocs: List<DocumentSnapshot> = emptyList()
    @Volatile
    private var latestAssignedByAssignedSnakeIdDocs: List<DocumentSnapshot> = emptyList()
    @Volatile
    private var isOrdersListenerActive: Boolean = false
    @Volatile
    private var currentListeningProfile: RiderProfile = RiderProfile()
    @Volatile
    private var ordersSnapshotVersion: Long = 0L
    @Volatile
    private var currentActiveBatchOrders: List<DeliveryOrder> = emptyList()
    @Volatile
    private var currentRiderLat: Double = 43.5933
    @Volatile
    private var currentRiderLng: Double = 10.4735
    @Volatile
    private var reEvaluateIncomingCallback: (() -> Unit)? = null
    @Volatile
    private var reEvaluateAssignedCallback: (() -> Unit)? = null

    private var candidateEvalJob: Job? = null
    private var assignedEvalJob: Job? = null
    private var payoutEvalJob: Job? = null
    private val locallyDeclinedOrderIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    @Volatile
    private var lastDispatchedOrderSignature: String? = null
    @Volatile
    private var hadActiveIncomingOffer: Boolean = false
    @Volatile
    private var lastEmittedAssignedOrders: List<DeliveryOrder>? = null
    private val lastEmittedActiveOrderMap = ConcurrentHashMap<String, DeliveryOrder>()

    @Volatile
    private var lastSyncedPresenceKey: String = ""
    @Volatile
    private var lastSyncedPresenceAtMs: Long = 0L
    @Volatile
    private var lastLocWriteRidersAtMs: Long = 0L
    @Volatile
    private var lastLocWriteReqAtMs: Long = 0L
    @Volatile
    private var lastLocWriteOrdersAtMs: Long = 0L
    @Volatile
    private var lastLocWriteLat: Double = Double.NaN
    @Volatile
    private var lastLocWriteLng: Double = Double.NaN
    @Volatile
    private var riderRequestsDocMissing: Boolean = false

    private val payoutLock = Any()
    private val payoutSettingListeners = mutableListOf<ListenerRegistration>()
    private val payoutCollectionSnapshots = linkedMapOf<String, List<DocumentSnapshot>>()
    @Volatile
    private var currentRiderPayoutSettings: RiderPayoutSettings = RiderPayoutSettings()
    @Volatile
    private var hasEmittedInitialPayout: Boolean = false
    private var payoutOnUpdateCallback: ((RiderPayoutSettings) -> Unit)? = null
    private var hasFreshPayoutServerSnapshot = false
    private val onboardingLock = Any()
    private val onboardingSettingListeners = mutableListOf<ListenerRegistration>()
    private val onboardingSnapshots = linkedMapOf<String, DocumentSnapshot?>()
    private val onboardingPrevData = mutableMapOf<String, Map<String, Any?>?>()
    private val onboardingInitialized = mutableMapOf<String, Boolean>()
    private val onboardingChangeSeq = mutableMapOf<String, Long>()
    private val onboardingErrors = mutableMapOf<String, String?>()
    private var onboardingSeqCounter = 0L
    private var hasFreshServerSnapshot = false

    private val photoProofLock = Any()
    private val photoProofPrevByDoc = mutableMapOf<String, Boolean?>()
    private val photoProofChangeSeqByDoc = mutableMapOf<String, Long>()
    private var photoProofSeqCounter = 0L
    @Volatile
    private var currentRequirePhotoProof: Boolean = false
    @Volatile
    private var hasEmittedInitialPhotoProof: Boolean = false
    @Volatile
    private var photoProofOnUpdateCallback: ((Boolean) -> Unit)? = null

    private val riderControlsLock = Any()
    private val riderControlsPrevByDoc = mutableMapOf<String, Map<String, Any>>()
    private val riderControlsFieldSeqByDoc = mutableMapOf<String, Long>()
    private var riderControlsSeqCounter = 0L
    @Volatile
    private var currentRiderControlSettings: RiderControlSettings = RiderControlSettings()
    @Volatile
    private var hasEmittedInitialRiderControls: Boolean = false
    @Volatile
    private var riderControlsOnUpdateCallback: ((RiderControlSettings) -> Unit)? = null
    @Volatile
    private var currentStripePublicConfig: StripePublicConfig = StripePublicConfig()
    @Volatile
    private var hasEmittedInitialStripeConfig: Boolean = false
    @Volatile
    private var stripeConfigOnUpdateCallback: ((StripePublicConfig) -> Unit)? = null

    private val BUSINESS_SETTINGS_PATHS = setOf(
        "business_settings/business_setup",
        "settings/business_settings"
    )

    private val ONBOARDING_SETTINGS_PATHS = listOf(
        "app_settings/rider_controls",
        "config/rider_app",
        "settings/rider_onboarding",
        "settings/config",
        "config/rider_settings",
        "business_settings/business_setup",
        "settings/business_settings"
    )

    private val OPTIONAL_CONTROL_SETTINGS_PATHS = setOf(
        "app_settings/rider_controls",
        "config/rider_app",
        "settings/config",
        "config/rider_settings",
        "business_settings/business_setup",
        "settings/business_settings"
    )

    private val EXACT_ONBOARDING_KEYS = listOf(
        "requireLiveSelfieVerification",
        "require_live_selfie_verification",
        "requireCartaIdentita",
        "require_carta_identita",
        "requirePermessoDiSoggiorno",
        "require_permesso_di_soggiorno",
        "requirePermesso",
        "require_permesso",
        "requireContrattoSim",
        "require_contratto_sim",
        "requireSimProof",
        "require_sim_proof",
        "requirePatenteTarga",
        "require_patente_targa",
        "requirePatente",
        "require_patente"
    )

    private val NESTED_SETTINGS_CONTAINERS = listOf(
        "riderOnboarding",
        "rider_onboarding",
        "riderSettings",
        "rider_settings",
        "onboarding",
        "riderConfig",
        "registration"
    )

    private fun extractRawSetting(snapshot: DocumentSnapshot, key: String): Any? {
        val data = snapshot.data ?: return null
        if (data.containsKey(key)) return data[key]
        for (containerKey in NESTED_SETTINGS_CONTAINERS) {
            val nested = data[containerKey] as? Map<*, *>
            if (nested != null && nested.containsKey(key)) {
                return nested[key]
            }
        }
        return null
    }

    private fun parseToggleValue(raw: Any?): Boolean? {
        return when (raw) {
            is Boolean -> raw
            is String -> when {
                raw.equals("true", ignoreCase = true) -> true
                raw.equals("false", ignoreCase = true) -> false
                else -> null
            }
            is Number -> raw.toInt() != 0
            else -> null
        }
    }

    private fun DocumentSnapshot.hasAnyExactKey(): Boolean {
        return EXACT_ONBOARDING_KEYS.any { extractRawSetting(this, it) != null }
    }

    private fun parseFlexibleTimestampMillis(raw: Any?): Long? {
        if (raw == null) return null
        return runCatching {
            when (raw) {
                is com.google.firebase.Timestamp -> raw.toDate().time
                is java.util.Date -> raw.time
                is Number -> {
                    val n = raw.toLong()
                    when {
                        n <= 0L -> null
                        n in 1_000_000_000L..9_999_999_999L -> n * 1000L
                        else -> n
                    }
                }
                is Map<*, *> -> {
                    val sec = parseFlexibleDouble(raw["seconds"] ?: raw["_seconds"])?.toLong()
                    val nano = parseFlexibleDouble(raw["nanoseconds"] ?: raw["_nanoseconds"])?.toLong() ?: 0L
                    if (sec != null && sec > 0L) (sec * 1000L) + (nano / 1_000_000L) else null
                }
                is String -> {
                    val trimmed = raw.trim()
                    if (trimmed.isBlank()) return@runCatching null
                    trimmed.toLongOrNull()?.let { n ->
                        return@runCatching when {
                            n <= 0L -> null
                            n in 1_000_000_000L..9_999_999_999L -> n * 1000L
                            else -> n
                        }
                    }
                    val patterns = listOf(
                        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                        "yyyy-MM-dd'T'HH:mm:ss'Z'",
                        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                        "yyyy-MM-dd'T'HH:mm:ssXXX",
                        "yyyy-MM-dd'T'HH:mm:ss",
                        "yyyy-MM-dd HH:mm:ss",
                        "yyyy-MM-dd HH:mm"
                    )
                    for (pattern in patterns) {
                        val parsed = runCatching {
                            val sdf = java.text.SimpleDateFormat(pattern, Locale.US)
                            if (pattern.endsWith("'Z'")) {
                                sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                            }
                            sdf.parse(trimmed)?.time
                        }.getOrNull()
                        if (parsed != null && parsed > 0L) return@runCatching parsed
                    }
                    null
                }
                else -> null
            }
        }.getOrNull()
    }

    private fun DocumentSnapshot.extractUpdatedAtMillis(): Long {
        val raw = extractRawSetting(this, "updatedAt")
            ?: extractRawSetting(this, "lastUpdated")
            ?: extractRawSetting(this, "updated_at")
        return parseFlexibleTimestampMillis(raw) ?: 0L
    }

    private fun pathPriority(path: String): Int = when (path) {
        "app_settings/rider_controls" -> 6
        "config/rider_app" -> 5
        "settings/rider_onboarding" -> 4
        "settings/config" -> 3
        "config/rider_settings" -> 2
        else -> 1
    }

    private fun resolveMergedOnboardingSettings(): RiderOnboardingSettings {
        val existingSnapshots = onboardingSnapshots.entries
            .mapNotNull { (path, snap) ->
                if (path !in BUSINESS_SETTINGS_PATHS && snap != null && snap.exists()) path to snap else null
            }
            .sortedWith(
                compareByDescending<Pair<String, DocumentSnapshot>> { (path, _) ->
                    onboardingChangeSeq[path] ?: 0L
                }.thenByDescending { (_, snap) ->
                    if (snap.hasAnyExactKey()) 1 else 0
                }.thenByDescending { (_, snap) ->
                    snap.extractUpdatedAtMillis()
                }.thenByDescending { (path, _) ->
                    pathPriority(path)
                }
            )

        if (existingSnapshots.isEmpty()) {
            return RiderOnboardingSettings()
        }

        fun resolveBoolean(primaryKeys: List<String>, legacyKey: String, defaultFallback: Boolean): Boolean {
            for ((_, snap) in existingSnapshots) {
                for (k in primaryKeys) {
                    parseToggleValue(extractRawSetting(snap, k))?.let { return it }
                }
            }
            for ((_, snap) in existingSnapshots) {
                parseToggleValue(extractRawSetting(snap, legacyKey))?.let { return it }
            }
            return defaultFallback
        }

        return RiderOnboardingSettings(
            requireLiveSelfieVerification = resolveBoolean(
                primaryKeys = listOf("requireLiveSelfieVerification", "require_live_selfie_verification"),
                legacyKey = "requireFaceVerification",
                defaultFallback = true
            ),
            requireCartaIdentita = resolveBoolean(
                primaryKeys = listOf("requireCartaIdentita", "require_carta_identita"),
                legacyKey = "requireDocumentUploads",
                defaultFallback = true
            ),
            requirePermesso = resolveBoolean(
                primaryKeys = listOf(
                    "requirePermessoDiSoggiorno",
                    "require_permesso_di_soggiorno",
                    "requirePermesso",
                    "require_permesso"
                ),
                legacyKey = "requireDocumentUploads",
                defaultFallback = true
            ),
            requireSimProof = resolveBoolean(
                primaryKeys = listOf(
                    "requireContrattoSim",
                    "require_contratto_sim",
                    "requireSimProof",
                    "require_sim_proof"
                ),
                legacyKey = "requireDocumentUploads",
                defaultFallback = true
            ),
            requirePatente = resolveBoolean(
                primaryKeys = listOf(
                    "requirePatenteTarga",
                    "require_patente_targa",
                    "requirePatente",
                    "require_patente"
                ),
                legacyKey = "requireDocumentUploads",
                defaultFallback = true
            )
        )
    }

    private fun computeVisibleOnboardingError(): String? {
        val hasValidServerDoc = onboardingSnapshots.values.any { snap ->
            snap != null && snap.exists() && !snap.metadata.isFromCache
        }
        val primaryError = onboardingErrors["settings/rider_onboarding"]
        if (primaryError != null && !hasValidServerDoc) {
            return primaryError
        }
        if (hasValidServerDoc) {
            return null
        }
        return onboardingErrors.entries
            .firstOrNull { (path, err) -> path !in OPTIONAL_CONTROL_SETTINGS_PATHS && !err.isNullOrBlank() }
            ?.value
    }

    /**
     * Listen in real-time to Admin Panel onboarding settings starting with immediate
     * Source.SERVER fetch (even when FirebaseAuth.currentUser == null), disabling
     * stale offline cache fallback when server snapshots are available, and reporting
     * Firestore permission/read errors visibly.
     */
    fun listenToOnboardingSettings(
        onUpdate: (RiderOnboardingSettings) -> Unit,
        onError: (String?) -> Unit = {},
        onServerReady: () -> Unit = {}
    ) {
        stopOnboardingSettingsListener()
        val authUid = auth.currentUser?.uid
        Log.i(TAG, "[Firestore] Immediately reading $ONBOARDING_SETTINGS_PATHS from server (currentUser=${authUid ?: "null"})")

        synchronized(onboardingLock) {
            ONBOARDING_SETTINGS_PATHS.forEach { path ->
                onboardingSnapshots[path] = null
                onboardingPrevData[path] = null
                onboardingInitialized[path] = false
                onboardingChangeSeq[path] = 0L
                onboardingErrors[path] = null

                val parts = path.split("/")
                val collectionName = parts[0]
                val docId = parts[1]
                val docRef = firestore.collection(collectionName).document(docId)

                // 1. Force an immediate fresh server read (bypasses stale offline cache)
                docRef.get(com.google.firebase.firestore.Source.SERVER)
                    .addOnSuccessListener { serverSnap ->
                        val (merged, visibleErr) = synchronized(onboardingLock) {
                            onboardingErrors[path] = null
                            hasFreshServerSnapshot = true
                            val prev = onboardingPrevData[path]
                            val currentData = if (serverSnap.exists()) serverSnap.data else null
                            onboardingSnapshots[path] = serverSnap
                            onboardingInitialized[path] = true
                            if (currentData != null && prev != null && prev != currentData) {
                                onboardingChangeSeq[path] = ++onboardingSeqCounter
                            } else if (currentData != null && (onboardingChangeSeq[path] ?: 0L) == 0L) {
                                onboardingChangeSeq[path] = 1L
                            }
                            onboardingPrevData[path] = currentData
                            resolveMergedOnboardingSettings() to computeVisibleOnboardingError()
                        }
                        Log.i(
                            TAG,
                            "[Firestore SERVER:$path] exists=${serverSnap.exists()}, selfie=${merged.requireLiveSelfieVerification}, carta=${merged.requireCartaIdentita}, permesso=${merged.requirePermesso}, sim=${merged.requireSimProof}, patente=${merged.requirePatente}"
                        )
                        recomputePhotoProofSetting()
                        onError(visibleErr)
                        onUpdate(merged)
                        if (path == "settings/rider_onboarding" || serverSnap.exists()) {
                            onServerReady()
                        }
                    }
                    .addOnFailureListener { exc ->
                        val fsExc = exc as? com.google.firebase.firestore.FirebaseFirestoreException
                        val code = fsExc?.code
                        val errMsg = "Firestore read failed ($path): ${code?.name ?: "ERROR"} - ${exc.localizedMessage ?: exc.message}"
                        Log.e(TAG, "[Firestore SERVER ERROR] $errMsg", exc)

                        if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) {
                            // Only allow cache fallback when genuinely offline and no server snapshot is available
                            val canFallback = synchronized(onboardingLock) { !hasFreshServerSnapshot }
                            if (canFallback) {
                                docRef.get(com.google.firebase.firestore.Source.CACHE)
                                    .addOnSuccessListener { cacheSnap ->
                                        val shouldEmit = synchronized(onboardingLock) {
                                            if (!hasFreshServerSnapshot && cacheSnap.exists()) {
                                                onboardingSnapshots[path] = cacheSnap
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        if (shouldEmit) {
                                            recomputePhotoProofSetting()
                                            if (path !in BUSINESS_SETTINGS_PATHS) {
                                                onUpdate(resolveMergedOnboardingSettings())
                                            }
                                        }
                                        if (path == "settings/rider_onboarding") onServerReady()
                                    }
                                    .addOnFailureListener {
                                        if (path == "settings/rider_onboarding") onServerReady()
                                    }
                            } else if (path == "settings/rider_onboarding") {
                                onServerReady()
                            }
                        } else {
                            val visibleErr = synchronized(onboardingLock) {
                                onboardingErrors[path] = errMsg
                                computeVisibleOnboardingError()
                            }
                            onError(visibleErr)
                            if (path == "settings/rider_onboarding") {
                                onServerReady()
                            }
                        }
                    }

                // 2. Real-time snapshot listener with MetadataChanges.INCLUDE; ignores stale cache when server data is active
                val registration = docRef.addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
                    if (error != null) {
                        val errMsg = "Firestore listener error ($path): ${error.code.name} - ${error.localizedMessage ?: error.message}"
                        Log.e(TAG, "[Firestore LISTENER ERROR] $errMsg", error)
                        val visibleErr = synchronized(onboardingLock) {
                            onboardingErrors[path] = errMsg
                            computeVisibleOnboardingError()
                        }
                        onError(visibleErr)
                        if (path == "settings/rider_onboarding") {
                            onServerReady()
                        }
                        return@addSnapshotListener
                    }

                    if (snapshot == null) return@addSnapshotListener

                    val isFromCache = snapshot.metadata.isFromCache
                    if (isFromCache) {
                        // Disable offline cache fallback to stale true values if server snapshot is available or pending
                        Log.d(TAG, "[Firestore Snapshot:$path] Ignoring cached snapshot (isFromCache=true) to avoid stale values")
                        return@addSnapshotListener
                    }

                    val (merged, visibleErr) = synchronized(onboardingLock) {
                        onboardingErrors[path] = null
                        hasFreshServerSnapshot = true
                        val wasInit = onboardingInitialized[path] == true
                        val prev = onboardingPrevData[path]
                        val currentData = if (snapshot.exists()) snapshot.data else null
                        onboardingSnapshots[path] = snapshot
                        onboardingInitialized[path] = true
                        if (currentData != null && wasInit && prev != currentData) {
                            onboardingChangeSeq[path] = ++onboardingSeqCounter
                        } else if (currentData != null && (onboardingChangeSeq[path] ?: 0L) == 0L) {
                            onboardingChangeSeq[path] = 1L
                        }
                        onboardingPrevData[path] = currentData
                        resolveMergedOnboardingSettings() to computeVisibleOnboardingError()
                    }
                    Log.i(
                        TAG,
                        "[Firestore LIVE SERVER:$path] exists=${snapshot.exists()}, selfie=${merged.requireLiveSelfieVerification}, carta=${merged.requireCartaIdentita}, permesso=${merged.requirePermesso}, sim=${merged.requireSimProof}, patente=${merged.requirePatente}"
                    )
                    recomputePhotoProofSetting()
                    onError(visibleErr)
                    onUpdate(merged)
                    if (path == "settings/rider_onboarding" || snapshot.exists()) {
                        onServerReady()
                    }
                }
                onboardingSettingListeners.add(registration)
            }
        }
    }

    fun ensureOnboardingSettingsListening(
        onUpdate: (RiderOnboardingSettings) -> Unit,
        onError: (String?) -> Unit = {},
        onServerReady: () -> Unit = {}
    ) {
        val empty = synchronized(onboardingLock) { onboardingSettingListeners.isEmpty() }
        if (empty) {
            listenToOnboardingSettings(onUpdate, onError, onServerReady)
        }
    }

    fun stopOnboardingSettingsListener() {
        synchronized(onboardingLock) {
            onboardingSettingListeners.forEach { it.remove() }
            onboardingSettingListeners.clear()
            onboardingSnapshots.clear()
            onboardingPrevData.clear()
            onboardingInitialized.clear()
            onboardingChangeSeq.clear()
            onboardingErrors.clear()
            hasFreshServerSnapshot = false
        }
    }

    private val PAYOUT_SETTINGS_COLLECTIONS = listOf(
        "settings",
        "business_settings",
        "admin_settings",
        "platform_settings",
        "app_settings",
        "rider_app_settings",
        "delivery_settings",
        "payout_settings",
        "rider_payout_settings",
        "rider_settings",
        "platform_config",
        "config",
        "zones",
        "delivery_zones",
        "rider_payout_zones",
        "payout_overrides",
        "rider_controls",
        "dispatch_settings",
        "payment_settings",
        "stripe_settings",
        "vehicle_categories",
        "vehicles"
    )

    private val VEHICLE_CATEGORY_CONTAINER_KEYS = listOf(
        "vehicleCategories",
        "vehicle_categories",
        "vehicles",
        "vehicleTypes",
        "vehicle_types",
        "vehicleSetup",
        "vehicle_setup",
        "vehicleRates",
        "vehicle_rates",
        "vehicleFees",
        "vehicle_fees",
        "vehicleCategorySetup",
        "vehicle_category_setup"
    )

    private val VEHICLE_EXTRA_FEE_PER_KM_KEYS = listOf(
        "extraFeePerKm",
        "extra_fee_per_km",
        "extraPerKmFee",
        "extra_per_km_fee",
        "extraKmFee",
        "extra_km_fee",
        "extraFeePerKmEuro",
        "extra_fee_per_km_euro",
        "extraPerKm",
        "extra_per_km",
        "extraKmRate",
        "extra_km_rate",
        "additionalFeePerKm",
        "additional_fee_per_km",
        "extraFee",
        "extra_fee",
        "perKmExtra",
        "per_km_extra",
        "feePerKm",
        "fee_per_km",
        "perKmFee",
        "per_km_fee",
        "ratePerKm",
        "rate_per_km"
    )

    private val PAYOUT_NESTED_CONTAINERS = listOf(
        "riderPayout",
        "rider_payout",
        "riderPayoutSettings",
        "rider_payout_settings",
        "payoutSettings",
        "payout_settings",
        "riderPay",
        "rider_pay",
        "riderPayouts",
        "rider_payouts",
        "riderEarnings",
        "deliverySettings",
        "delivery_settings",
        "businessSettings",
        "business_settings",
        "adminSettings",
        "admin_settings",
        "pricing",
        "riderConfig",
        "rider_config",
        "config",
        "settings",
        "general",
        "business",
        "data"
    )

    private val PAYOUT_SPECIFIC_CONTAINER_NAMES = setOf(
        "riderpayout",
        "rider_payout",
        "riderpayoutsettings",
        "rider_payout_settings",
        "payoutsettings",
        "payout_settings",
        "riderpay",
        "rider_pay",
        "riderpayouts",
        "rider_payouts",
        "riderconfig",
        "rider_config"
    )

    private val DEFAULT_PAYOUT_KEYS = listOf(
        "defaultPayoutPerOrder",
        "default_payout_per_order",
        "defaultRiderPayout",
        "default_rider_payout",
        "defaultRiderPayoutEuro",
        "default_rider_payout_euro",
        "defaultPayoutEuro",
        "default_payout_euro",
        "defaultPayout",
        "default_payout",
        "globalPayoutPerOrder",
        "global_payout_per_order",
        "globalRiderPayout",
        "global_rider_payout",
        "globalDefaultPayout",
        "global_default_payout",
        "riderDefaultPayout",
        "rider_default_payout",
        "riderPayoutPerOrder",
        "rider_payout_per_order",
        "payoutPerOrder",
        "payout_per_order",
        "baseRiderPayout",
        "base_rider_payout",
        "riderBasePay",
        "rider_base_pay",
        "riderBasePayout",
        "rider_base_payout",
        "basePayoutPerOrder",
        "base_payout_per_order",
        "basePayoutEuro",
        "base_payout_euro",
        "basePayout",
        "base_payout",
        "orderBasePayout",
        "order_base_payout",
        "baseOrderPayout",
        "base_order_payout",
        "defaultOrderPayout",
        "default_order_payout",
        "perOrderPayout",
        "per_order_payout",
        "riderFeePerOrder",
        "rider_fee_per_order",
        "riderPayoutEuro",
        "rider_payout_euro",
        "riderBaseAmount"
    )

    private val RIDER_PER_KM_RATE_KEYS = listOf(
        "riderPerKmRate",
        "rider_per_km_rate",
        "riderPerKm",
        "rider_per_km",
        "riderPerKmEuro",
        "rider_per_km_euro",
        "payoutPerKm",
        "payout_per_km",
        "payoutPerKmEuro",
        "payout_per_km_euro",
        "payoutPerKmRate",
        "payout_per_km_rate",
        "distancePayoutPerKm",
        "distance_payout_per_km",
        "perKmPayout",
        "per_km_payout",
        "riderDistanceRate",
        "rider_distance_rate",
        "extraKmPayout",
        "extra_km_payout"
    )

    private val GENERIC_PER_KM_RATE_KEYS = listOf(
        "perKmRate",
        "per_km_rate",
        "perKmRateEuro",
        "per_km_rate_euro",
        "perKmRateEur",
        "ratePerKm",
        "rate_per_km",
        "perKm",
        "per_km",
        "extraKmRate",
        "extra_km_rate",
        "extraPerKm",
        "extra_per_km",
        "extraPerKmRate",
        "extra_per_km_rate",
        "extraPerKmEuro",
        "extra_per_km_euro",
        "additionalKmRate",
        "additional_km_rate",
        "perAdditionalKm",
        "per_additional_km",
        "kmRate",
        "km_rate",
        "kmRateEuro",
        "km_rate_euro",
        "euroPerKm",
        "euro_per_km",
        "distanceRate",
        "distance_rate",
        "distanceRatePerKm",
        "pricePerKm",
        "perKmFee",
        "per_km_fee"
    )

    private val RIDER_INCLUDED_KM_KEYS = listOf(
        "riderIncludedKm",
        "rider_included_km",
        "riderIncludedDistanceKm",
        "rider_included_distance_km",
        "riderFreeKm",
        "rider_free_km",
        "riderFreeDistanceKm",
        "rider_free_distance_km",
        "payoutIncludedKm",
        "payout_included_km",
        "payoutFreeKm",
        "payout_free_km",
        "riderBaseKm",
        "rider_base_km",
        "riderBaseDistanceKm",
        "rider_base_distance_km"
    )

    private val GENERIC_INCLUDED_KM_KEYS = listOf(
        "includedDistanceKm",
        "included_distance_km",
        "includedKm",
        "included_km",
        "includedDistance",
        "included_distance",
        "freeDistanceKm",
        "free_distance_km",
        "freeDistance",
        "free_distance",
        "freeKm",
        "free_km",
        "baseDistanceKm",
        "base_distance_km",
        "baseDistance",
        "base_distance",
        "baseKm",
        "base_km",
        "includedBaseKm",
        "included_base_km",
        "freeThresholdKm",
        "free_threshold_km",
        "minDistanceKm",
        "minimumDistanceKm",
        "thresholdKm"
    )

    private val ZONE_OVERRIDE_ARRAY_OR_MAP_KEYS = listOf(
        "zoneOverrides",
        "zone_overrides",
        "zoneRiderPayoutOverrides",
        "zone_rider_payout_overrides",
        "riderZonePayoutOverrides",
        "rider_zone_payout_overrides",
        "zonePayoutOverrides",
        "zone_payout_overrides",
        "riderPayoutOverrides",
        "rider_payout_overrides",
        "riderZonePayouts",
        "rider_zone_payouts",
        "zonePayouts",
        "zone_payouts",
        "cityOverrides",
        "city_overrides",
        "cityPayoutOverrides",
        "city_payout_overrides",
        "areaOverrides",
        "area_overrides",
        "payoutOverrides",
        "payout_overrides",
        "overrides",
        "riderZones",
        "rider_zones",
        "zoneRates",
        "zone_rates",
        "zones"
    )

    private val GEO_STOP_WORDS = setOf(
        "province", "provincia", "zone", "zona", "area", "comune", "municipality",
        "region", "regione", "district", "hub", "of", "di", "del", "della", "dello",
        "degli", "delle", "da", "in", "citta", "city", "town", "suburb", "sector",
        "tuscany", "toscana", "italy", "italia"
    )

    private val ITALIAN_PROVINCE_CODE_TO_CITY = mapOf(
        "li" to "livorno",
        "pi" to "pisa",
        "fi" to "firenze",
        "lu" to "lucca",
        "pt" to "pistoia",
        "po" to "prato",
        "si" to "siena",
        "ar" to "arezzo",
        "gr" to "grosseto",
        "ms" to "massa"
    )

    private val STREET_PREFIX_REGEX = Regex(
        "\\b(?:via|viale|viuzzo|vicolo|corso|piazza|piazzale|piazzetta|largo|strada|lungarno|borgo|rotatoria|contrada)\\s+(?:di\\s+|del\\s+|della\\s+|dei\\s+|degli\\s+|delle\\s+)?[a-z0-9]+\\b"
    )

    internal fun normalizeGeoToken(raw: String): String {
        val decomposed = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFD)
        val ascii = decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return ascii.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    internal data class LocalityVariants(
        val primaryTokens: List<String>,
        val secondaryTokens: List<String>,
        val rawNorm: String,
        val cleanedFull: String
    ) {
        val hasAnyToken: Boolean
            get() = rawNorm.isNotBlank() && (primaryTokens.isNotEmpty() || secondaryTokens.isNotEmpty())
    }

    private fun cleanLocalitySegment(segmentRaw: String, mapProvinceCodes: Boolean = false): String {
        val norm = normalizeGeoToken(segmentRaw)
        if (norm.isBlank()) return ""
        val words = norm.split(" ").filter { it.isNotBlank() }
        if (mapProvinceCodes && words.size == 1) {
            ITALIAN_PROVINCE_CODE_TO_CITY[words[0]]?.let { return it }
        }
        val filtered = words.filter { w ->
            w !in GEO_STOP_WORDS && !w.all { ch -> ch.isDigit() }
        }
        return filtered.joinToString(" ").trim()
    }

    internal fun extractLocalityVariants(raw: String): LocalityVariants {
        val rawNorm = normalizeGeoToken(raw)
        if (rawNorm.isBlank()) {
            return LocalityVariants(emptyList(), emptyList(), "", "")
        }

        val parenRegex = Regex("\\(([^)]*)\\)")
        val insideRawSegments = parenRegex.findAll(raw).map { it.groupValues[1] }.toList()
        val outsideRaw = raw.replace(parenRegex, " ")

        val separatorsRegex = Regex("[/|,;&\\-]+")
        val primary = buildList {
            outsideRaw.split(separatorsRegex).forEach { part ->
                val cleaned = cleanLocalitySegment(part, mapProvinceCodes = false)
                if (cleaned.isNotBlank()) add(cleaned)
                val normPart = normalizeGeoToken(part)
                if (normPart.isNotBlank() && normPart != cleaned) add(normPart)
            }
            val wholeOutside = cleanLocalitySegment(outsideRaw, mapProvinceCodes = false)
            if (wholeOutside.isNotBlank()) add(wholeOutside)
        }.distinct()

        val secondary = buildList {
            insideRawSegments.forEach { inside ->
                inside.split(separatorsRegex).forEach { part ->
                    val cleaned = cleanLocalitySegment(part, mapProvinceCodes = true)
                    if (cleaned.isNotBlank()) add(cleaned)
                    val normPart = normalizeGeoToken(part)
                    if (normPart.isNotBlank() && normPart != cleaned) add(normPart)
                }
            }
        }.distinct()

        val cleanedFull = cleanLocalitySegment(raw, mapProvinceCodes = false)
        return LocalityVariants(
            primaryTokens = primary,
            secondaryTokens = secondary,
            rawNorm = rawNorm,
            cleanedFull = cleanedFull
        )
    }

    private fun stripStreetPrefixes(addressRaw: String): String {
        val norm = normalizeGeoToken(addressRaw)
        if (norm.isBlank()) return ""
        return norm.replace(STREET_PREFIX_REGEX, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun countryAliases(countryNorm: String): Set<String> {
        return when (countryNorm) {
            "it", "ita", "italy", "italia", "repubblica italiana" -> setOf("it", "ita", "italy", "italia")
            "bd", "bgd", "bangladesh" -> setOf("bd", "bgd", "bangladesh")
            "es", "esp", "spain", "espana" -> setOf("es", "esp", "spain", "espana")
            "fr", "fra", "france", "francia" -> setOf("fr", "fra", "france", "francia")
            "de", "deu", "germany", "germania", "deutschland" -> setOf("de", "deu", "germany", "germania", "deutschland")
            else -> setOf(countryNorm)
        }
    }

    private fun isCountryCompatible(overrideCountryRaw: String, orderCountryRaw: String): Boolean {
        val overrideNorm = normalizeGeoToken(overrideCountryRaw)
        val orderNorm = normalizeGeoToken(orderCountryRaw)
        if (overrideNorm.isBlank() || orderNorm.isBlank()) return true
        val oAliases = countryAliases(overrideNorm)
        val ordAliases = countryAliases(orderNorm)
        return oAliases.any { it in ordAliases }
    }

    private fun geoContainsToken(haystackNorm: String, needleNorm: String): Boolean {
        if (haystackNorm.isBlank() || needleNorm.isBlank()) return false
        if (haystackNorm == needleNorm) return true
        return " $haystackNorm ".contains(" $needleNorm ")
    }

    private fun extractTimestampFromMap(map: Map<String, Any?>): Long {
        val keys = listOf("updatedAt", "lastUpdated", "updated_at", "modifiedAt", "createdAt", "timestamp")
        for (k in keys) {
            val ms = parseFlexibleTimestampMillis(map[k])
            if (ms != null && ms > 0L) return ms
        }
        return 0L
    }

    internal fun parsePayoutSettingsFromMaps(
        docs: List<Triple<String, String, Map<String, Any?>>>
    ): RiderPayoutSettings {
        if (docs.isEmpty()) return RiderPayoutSettings()

        fun docPriorityScore(colPath: String, docId: String): Int {
            val colNorm = colPath.lowercase(Locale.US)
            val idNorm = docId.lowercase(Locale.US)
            return when {
                colNorm == "app_settings" && idNorm == "rider_controls" -> 70
                colNorm == "config" && idNorm == "rider_app" -> 65
                idNorm.contains("payout") -> 50
                idNorm.contains("rider_setting") || idNorm.contains("rider_config") -> 40
                idNorm.contains("business") || idNorm.contains("general") || idNorm.contains("delivery") -> 35
                idNorm.contains("admin") || idNorm.contains("platform") || idNorm.contains("config") -> 30
                colNorm.contains("payout") || colNorm.contains("rider_setting") -> 45
                colNorm.contains("business") || colNorm.contains("admin") || colNorm.contains("platform") -> 25
                colNorm == "settings" -> 20
                else -> 10
            }
        }

        val sortedDocs = docs.sortedWith(
            compareByDescending<Triple<String, String, Map<String, Any?>>> { (col, id, _) ->
                docPriorityScore(col, id)
            }.thenByDescending { (_, _, data) ->
                extractTimestampFromMap(data)
            }
        )

        fun collectNestedContainers(
            map: Map<*, *>,
            containerName: String = "",
            depth: Int = 0,
            out: MutableList<Pair<String, Map<*, *>>>
        ) {
            out.add(containerName to map)
            if (depth >= 3) return
            for (key in PAYOUT_NESTED_CONTAINERS) {
                val child = map[key] as? Map<*, *> ?: continue
                collectNestedContainers(child, key, depth + 1, out)
            }
        }

        var resolvedDefault: Double? = null
        var resolvedPerKmRate: Double? = null
        var resolvedIncludedKm: Double? = null

        for ((colPath, docId, data) in sortedDocs) {
            val colLower = colPath.lowercase(Locale.US)
            if (colLower == "vehicle_categories" || colLower == "vehicles") continue

            val containers = mutableListOf<Pair<String, Map<*, *>>>()
            collectNestedContainers(data, "", 0, containers)

            val idLower = docId.lowercase(Locale.US)
            val docIsRiderPayoutSpecific = colLower.contains("payout") ||
                colLower.contains("rider") ||
                idLower.contains("payout") ||
                idLower.contains("rider")

            val docHasPayoutKeys = docIsRiderPayoutSpecific || containers.any { (cName, cMap) ->
                cName.lowercase(Locale.US) in PAYOUT_SPECIFIC_CONTAINER_NAMES ||
                    DEFAULT_PAYOUT_KEYS.any { cMap.containsKey(it) } ||
                    RIDER_PER_KM_RATE_KEYS.any { cMap.containsKey(it) } ||
                    RIDER_INCLUDED_KM_KEYS.any { cMap.containsKey(it) } ||
                    ZONE_OVERRIDE_ARRAY_OR_MAP_KEYS.any { it != "zones" && cMap.containsKey(it) }
            }

            if (resolvedDefault == null || resolvedDefault == 0.0) {
                for ((_, containerMap) in containers) {
                    for (key in DEFAULT_PAYOUT_KEYS) {
                        val v = parseFlexibleDouble(containerMap[key])
                        if (v != null && v >= 0.0) {
                            if (v > 0.0 || resolvedDefault == null) {
                                resolvedDefault = v
                            }
                            if (v > 0.0) break
                        }
                    }
                    if ((resolvedDefault ?: 0.0) > 0.0) break
                }

                if ((resolvedDefault ?: 0.0) <= 0.0) {
                    for ((cName, containerMap) in containers) {
                        if (cName.lowercase(Locale.US) in PAYOUT_SPECIFIC_CONTAINER_NAMES || docIsRiderPayoutSpecific) {
                            for (key in listOf("default", "defaultEuro", "defaultAmount", "basePayout", "base", "amount", "value")) {
                                val v = parseFlexibleDouble(containerMap[key])
                                if (v != null && v > 0.0) {
                                    resolvedDefault = v
                                    break
                                }
                            }
                            if ((resolvedDefault ?: 0.0) > 0.0) break
                        }
                    }
                }
            }

            if (resolvedPerKmRate == null || resolvedPerKmRate == 0.0) {
                for ((cName, containerMap) in containers) {
                    val containerIsSpecific = cName.lowercase(Locale.US) in PAYOUT_SPECIFIC_CONTAINER_NAMES
                    val allowGenericPerKm = containerIsSpecific ||
                        (docHasPayoutKeys && !colLower.contains("zone"))
                    val keysToSearch = if (allowGenericPerKm) {
                        RIDER_PER_KM_RATE_KEYS + GENERIC_PER_KM_RATE_KEYS
                    } else {
                        RIDER_PER_KM_RATE_KEYS
                    }
                    for (key in keysToSearch) {
                        val v = parseFlexibleDouble(containerMap[key])
                        if (v != null && v >= 0.0) {
                            if (v > 0.0 || resolvedPerKmRate == null) {
                                resolvedPerKmRate = v
                            }
                            if (v > 0.0) break
                        }
                    }
                    if ((resolvedPerKmRate ?: 0.0) > 0.0) break
                }
            }

            if (resolvedIncludedKm == null || resolvedIncludedKm == 0.0) {
                for ((cName, containerMap) in containers) {
                    val containerIsSpecific = cName.lowercase(Locale.US) in PAYOUT_SPECIFIC_CONTAINER_NAMES
                    val allowGenericIncluded = containerIsSpecific ||
                        (docHasPayoutKeys && !colLower.contains("zone"))
                    val keysToSearch = if (allowGenericIncluded) {
                        RIDER_INCLUDED_KM_KEYS + GENERIC_INCLUDED_KM_KEYS
                    } else {
                        RIDER_INCLUDED_KM_KEYS
                    }
                    for (key in keysToSearch) {
                        val v = parseFlexibleDouble(containerMap[key])
                        if (v != null && v >= 0.0) {
                            if (v > 0.0 || resolvedIncludedKm == null) {
                                resolvedIncludedKm = v
                            }
                            if (v > 0.0) break
                        }
                    }
                    if ((resolvedIncludedKm ?: 0.0) > 0.0) break
                }
            }
        }

        val parsedOverrides = mutableListOf<ZonePayoutOverride>()

        fun parseOverrideEntry(
            rawEntry: Any?,
            fallbackKeyName: String = "",
            allowGenericKeys: Boolean = true
        ): List<ZonePayoutOverride> {
            when (rawEntry) {
                is Number, is String -> {
                    if (!allowGenericKeys) return emptyList()
                    val amt = parseFlexibleDouble(rawEntry) ?: return emptyList()
                    if (fallbackKeyName.isBlank()) return emptyList()
                    return listOf(
                        ZonePayoutOverride(
                            zone = fallbackKeyName.trim(),
                            country = "",
                            payoutEuro = ((amt.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0),
                            hasBasePayoutOverride = true,
                            perKmRateEuro = null,
                            includedDistanceKm = null,
                            isActive = true
                        )
                    )
                }
                is Map<*, *> -> {
                    val deletedFlag = parseToggleValue(rawEntry["isDeleted"] ?: rawEntry["deleted"]) == true
                    if (deletedFlag) return emptyList()

                    val statusStr = (rawEntry["status"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
                    val statusInactive = statusStr in setOf("inactive", "disabled", "paused", "archived", "off")
                    val activeRaw = rawEntry["isActive"] ?: rawEntry["active"] ?: rawEntry["enabled"] ?: rawEntry["isEnabled"]
                    val isActive = if (statusInactive) {
                        false
                    } else {
                        parseToggleValue(activeRaw) ?: true
                    }

                    val riderSpecificPayoutKeys = listOf(
                        "riderPayout", "rider_payout", "riderPayoutEuro", "rider_payout_euro",
                        "riderBasePayout", "rider_base_payout", "riderBasePay", "rider_base_pay",
                        "riderPayoutPerOrder", "rider_payout_per_order", "payoutPerOrder", "payout_per_order",
                        "basePayoutPerOrder", "base_payout_per_order", "basePayoutEuro", "base_payout_euro",
                        "basePayout", "base_payout", "payout", "payoutEuro", "payout_euro",
                        "riderFee", "rider_fee", "riderEarning", "rider_earning",
                        "overridePayout", "override_payout", "defaultPayout", "default_payout"
                    )
                    val allOverridePayoutKeys = if (allowGenericKeys) {
                        riderSpecificPayoutKeys + listOf("base", "default", "amount", "fee", "value", "price", "rate")
                    } else {
                        riderSpecificPayoutKeys
                    }

                    val perKmKeysToSearch = if (allowGenericKeys) {
                        RIDER_PER_KM_RATE_KEYS + GENERIC_PER_KM_RATE_KEYS
                    } else {
                        RIDER_PER_KM_RATE_KEYS
                    }
                    val includedKmKeysToSearch = if (allowGenericKeys) {
                        RIDER_INCLUDED_KM_KEYS + GENERIC_INCLUDED_KM_KEYS
                    } else {
                        RIDER_INCLUDED_KM_KEYS
                    }

                    val perKmVal = perKmKeysToSearch.firstNotNullOfOrNull { k -> parseFlexibleDouble(rawEntry[k]) }
                    val includedKmVal = includedKmKeysToSearch.firstNotNullOfOrNull { k -> parseFlexibleDouble(rawEntry[k]) }
                    val payoutVal = allOverridePayoutKeys.firstNotNullOfOrNull { k ->
                        // Guard against picking "rate" as base payout when only per-km rate was set
                        if (k == "rate" && perKmVal != null && rawEntry["payout"] == null && rawEntry["basePayout"] == null) {
                            null
                        } else {
                            parseFlexibleDouble(rawEntry[k])
                        }
                    }

                    if (payoutVal == null && perKmVal == null && includedKmVal == null) {
                        return emptyList()
                    }

                    val country = listOf("country", "countryName", "country_name", "countryCode", "country_code", "nation")
                        .firstNotNullOfOrNull { k -> rawToCleanString(rawEntry[k]).takeIf { it.isNotBlank() } }
                        .orEmpty()

                    val singleZones = listOf(
                        "zone", "zoneName", "zone_name", "zoneLabel", "displayName",
                        "name", "label", "title", "area", "areaName", "area_name",
                        "city", "cityName", "city_name", "town", "locality", "municipality", "region", "location"
                    ).mapNotNull { k -> rawToCleanString(rawEntry[k]).takeIf { it.isNotBlank() } }
                        .distinct()

                    val multiZones = listOf(
                        "zones", "cities", "areas", "locations", "subZones", "sub_zones",
                        "municipalities", "coveredCities", "covered_cities", "coveredZones", "covered_zones"
                    ).flatMap { k ->
                        val list = rawEntry[k] as? List<*> ?: emptyList<Any?>()
                        list.mapNotNull { item -> rawToCleanString(item).takeIf { it.isNotBlank() } }
                    }

                    val targetLabels = (singleZones + multiZones + listOfNotNull(fallbackKeyName.takeIf { it.isNotBlank() })).distinct()
                    if (targetLabels.isEmpty() && country.isBlank()) return emptyList()

                    val cleanPayout = payoutVal?.let { ((it.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0) } ?: 0.0
                    val cleanPerKm = perKmVal?.let { ((it.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0) }
                    val cleanIncludedKm = includedKmVal?.let { ((it.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0) }
                    val hasBase = payoutVal != null

                    return if (targetLabels.isEmpty()) {
                        listOf(
                            ZonePayoutOverride(
                                zone = country,
                                country = country,
                                payoutEuro = cleanPayout,
                                hasBasePayoutOverride = hasBase,
                                perKmRateEuro = cleanPerKm,
                                includedDistanceKm = cleanIncludedKm,
                                isActive = isActive
                            )
                        )
                    } else {
                        targetLabels.map { lbl ->
                            ZonePayoutOverride(
                                zone = lbl,
                                country = country,
                                payoutEuro = cleanPayout,
                                hasBasePayoutOverride = hasBase,
                                perKmRateEuro = cleanPerKm,
                                includedDistanceKm = cleanIncludedKm,
                                isActive = isActive
                            )
                        }
                    }
                }
                else -> return emptyList()
            }
        }

        for ((colPath, docId, data) in sortedDocs) {
            val colLower = colPath.lowercase(Locale.US)
            if (colLower == "vehicle_categories" || colLower == "vehicles") continue
            val isExplicitPayoutZoneCol = colLower.contains("payout") || colLower.contains("override")
            val isGenericZoneCol = colLower.contains("zone")
            if (isExplicitPayoutZoneCol || isGenericZoneCol) {
                parsedOverrides.addAll(
                    parseOverrideEntry(
                        rawEntry = data,
                        fallbackKeyName = docId.takeIf { it.isNotBlank() && !it.startsWith("doc_") } ?: "",
                        allowGenericKeys = isExplicitPayoutZoneCol
                    )
                )
            }

            val containers = mutableListOf<Pair<String, Map<*, *>>>()
            collectNestedContainers(data, "", 0, containers)
            for ((cName, containerMap) in containers) {
                val containerIsSpecific = cName.lowercase(Locale.US) in PAYOUT_SPECIFIC_CONTAINER_NAMES ||
                    colLower.contains("payout") || docId.lowercase(Locale.US).contains("payout")
                for (overrideKey in ZONE_OVERRIDE_ARRAY_OR_MAP_KEYS) {
                    val rawVal = containerMap[overrideKey] ?: continue
                    val allowGenericInsideOverride = overrideKey != "zones" || containerIsSpecific
                    when (rawVal) {
                        is List<*> -> {
                            rawVal.forEach { item ->
                                parsedOverrides.addAll(
                                    parseOverrideEntry(
                                        rawEntry = item,
                                        allowGenericKeys = allowGenericInsideOverride
                                    )
                                )
                            }
                        }
                        is Map<*, *> -> {
                            rawVal.forEach { (k, v) ->
                                val keyStr = k?.toString()?.trim().orEmpty()
                                parsedOverrides.addAll(
                                    parseOverrideEntry(
                                        rawEntry = v,
                                        fallbackKeyName = keyStr,
                                        allowGenericKeys = allowGenericInsideOverride
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val dedupedOverrides = linkedMapOf<String, ZonePayoutOverride>()
        for (entry in parsedOverrides) {
            val key = "${normalizeGeoToken(entry.zone)}|${normalizeGeoToken(entry.country)}"
            if (!dedupedOverrides.containsKey(key)) {
                dedupedOverrides[key] = entry
            }
        }

        val parsedVehicles = linkedMapOf<String, VehicleCategoryConfig>()

        fun parseVehicleEntry(
            rawEntry: Any?,
            fallbackKeyName: String = ""
        ) {
            when (rawEntry) {
                is Number, is String -> {
                    val fee = parseFlexibleDouble(rawEntry) ?: return
                    val normKey = normalizeVehicleCategoryKey(fallbackKeyName)
                    if (normKey.isBlank()) return
                    if (!parsedVehicles.containsKey(normKey)) {
                        parsedVehicles[normKey] = VehicleCategoryConfig(
                            categoryKey = normKey,
                            displayName = formatVehicleCategoryDisplayName(fallbackKeyName, normKey),
                            extraFeePerKm = ((fee.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0),
                            isActive = true
                        )
                    }
                }
                is Map<*, *> -> {
                    val deletedFlag = parseToggleValue(rawEntry["isDeleted"] ?: rawEntry["deleted"]) == true
                    if (deletedFlag) return

                    val statusStr = (rawEntry["status"] as? String)?.trim()?.lowercase(Locale.US).orEmpty()
                    val statusInactive = statusStr in setOf("inactive", "disabled", "paused", "archived", "off")
                    val activeRaw = rawEntry["isActive"] ?: rawEntry["active"] ?: rawEntry["enabled"] ?: rawEntry["isEnabled"]
                    val isActive = if (statusInactive) false else (parseToggleValue(activeRaw) ?: true)

                    val feeVal = VEHICLE_EXTRA_FEE_PER_KM_KEYS.firstNotNullOfOrNull { k ->
                        parseFlexibleDouble(rawEntry[k])
                    } ?: return

                    val rawIdentifierCandidates = listOf(
                        "category", "vehicleCategory", "vehicle_category",
                        "vehicleType", "vehicle_type", "type", "slug", "key", "code",
                        "name", "label", "title", "id"
                    ).mapNotNull { k -> rawToCleanString(rawEntry[k]).takeIf { it.isNotBlank() } } +
                        listOfNotNull(fallbackKeyName.takeIf { it.isNotBlank() })

                    val displayRaw = listOf("label", "title", "name", "displayName", "category", "vehicleCategory", "vehicleType", "type")
                        .firstNotNullOfOrNull { k -> rawToCleanString(rawEntry[k]).takeIf { it.isNotBlank() } }
                        ?: fallbackKeyName

                    val cleanFee = ((feeVal.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0)
                    rawIdentifierCandidates.forEach { rawId ->
                        val normKey = normalizeVehicleCategoryKey(rawId)
                        if (normKey.isNotBlank() && !parsedVehicles.containsKey(normKey)) {
                            parsedVehicles[normKey] = VehicleCategoryConfig(
                                categoryKey = normKey,
                                displayName = formatVehicleCategoryDisplayName(displayRaw, normKey),
                                extraFeePerKm = cleanFee,
                                isActive = isActive
                            )
                        }
                    }
                }
            }
        }

        val vehicleSortedDocs = docs.sortedWith(
            compareByDescending<Triple<String, String, Map<String, Any?>>> { (col, id, _) ->
                val c = col.lowercase(Locale.US)
                val i = id.lowercase(Locale.US)
                when {
                    c == "vehicle_categories" -> 60
                    c == "vehicles" -> 50
                    i.contains("vehicle") -> 40
                    else -> docPriorityScore(col, id)
                }
            }.thenByDescending { (_, _, data) ->
                extractTimestampFromMap(data)
            }
        )

        for ((colPath, docId, data) in vehicleSortedDocs) {
            val colLower = colPath.lowercase(Locale.US)
            if (colLower == "vehicle_categories" || colLower == "vehicles") {
                val fallback = docId.takeIf { it.isNotBlank() && !it.startsWith("doc_") }.orEmpty()
                parseVehicleEntry(data, fallbackKeyName = fallback)
            }
            val containers = mutableListOf<Pair<String, Map<*, *>>>()
            collectNestedContainers(data, "", 0, containers)
            for ((_, containerMap) in containers) {
                for (vKey in VEHICLE_CATEGORY_CONTAINER_KEYS) {
                    val rawVal = containerMap[vKey] ?: continue
                    when (rawVal) {
                        is List<*> -> rawVal.forEach { item -> parseVehicleEntry(item) }
                        is Map<*, *> -> rawVal.forEach { (k, v) ->
                            parseVehicleEntry(v, fallbackKeyName = k?.toString()?.trim().orEmpty())
                        }
                    }
                }
            }
        }

        val finalDefault = ((resolvedDefault ?: 0.0).coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0
        val finalPerKm = ((resolvedPerKmRate ?: 0.0).coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0
        val finalIncludedKm = ((resolvedIncludedKm ?: 0.0).coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0
        return RiderPayoutSettings(
            defaultPayoutEuro = finalDefault,
            perKmRateEuro = finalPerKm,
            includedDistanceKm = finalIncludedKm,
            zoneOverrides = dedupedOverrides.values.toList(),
            vehicleCategories = parsedVehicles.values.toList()
        )
    }

    internal fun normalizeVehicleCategoryKey(raw: String): String {
        val cleaned = normalizeGeoToken(raw).replace(" ", "")
        if (cleaned.isBlank()) return ""
        return when (cleaned) {
            "motorcycle", "motorbike", "moto", "motocicletta" -> "motorcycle"
            "bicycle", "bike", "ebike", "cycle", "bicicletta", "bici" -> "bicycle"
            "scooter", "moped", "motorino", "scooterino" -> "scooter"
            "car", "auto", "automobile", "macchina" -> "car"
            "van", "furgone", "minivan", "truck" -> "van"
            else -> cleaned
        }
    }

    private fun formatVehicleCategoryDisplayName(raw: String, normalizedKey: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isNotBlank()) {
            trimmed.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        } else {
            normalizedKey.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        }
    }

    internal fun resolveVehicleExtraFeePerKm(
        settings: RiderPayoutSettings,
        vehicleCategory: String
    ): Pair<Double, String> {
        val normTarget = normalizeVehicleCategoryKey(vehicleCategory)
        if (normTarget.isBlank() || settings.vehicleCategories.isEmpty()) {
            return 0.0 to vehicleCategory.trim()
        }
        val matched = settings.vehicleCategories.firstOrNull { cfg ->
            cfg.categoryKey == normTarget ||
                normalizeVehicleCategoryKey(cfg.displayName) == normTarget
        } ?: return 0.0 to vehicleCategory.trim()
        val label = matched.displayName.ifBlank { formatVehicleCategoryDisplayName(vehicleCategory, matched.categoryKey) }
        val fee = if (matched.isActive) {
            ((matched.extraFeePerKm.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0)
        } else {
            0.0
        }
        return fee to label
    }

    internal data class ConfiguredPayoutResolution(
        val totalEuro: Double,
        val matchedZoneLabel: String,
        val basePayoutEuro: Double,
        val perKmRateEuro: Double,
        val basePerKmRateEuro: Double,
        val vehicleExtraPerKmEuro: Double,
        val vehicleCategoryLabel: String,
        val includedDistanceKm: Double,
        val billableDistanceKm: Double
    )

    internal fun resolveConfiguredRiderPayoutDetail(
        settings: RiderPayoutSettings,
        zoneName: String = "",
        city: String = "",
        country: String = "",
        restaurantAddress: String = "",
        customerAddress: String = "",
        distanceKm: Double = 0.0,
        restaurantZoneOrCity: String = "",
        vehicleCategory: String = currentListeningProfile.effectiveVehicleCategory
    ): ConfiguredPayoutResolution {
        fun round2(value: Double): Double = ((value.coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0)

        val (vehicleExtraPerKmRaw, vehicleLabel) = resolveVehicleExtraFeePerKm(settings, vehicleCategory)
        val vehicleExtraPerKm = round2(vehicleExtraPerKmRaw)

        fun computeWithOverride(matchedOverride: ZonePayoutOverride?): ConfiguredPayoutResolution {
            val effectiveBase = if (matchedOverride != null && matchedOverride.hasBasePayoutOverride) {
                matchedOverride.payoutEuro
            } else {
                settings.defaultPayoutEuro
            }.coerceAtLeast(0.0)
            val basePerKm = (matchedOverride?.perKmRateEuro ?: settings.perKmRateEuro).coerceAtLeast(0.0)
            val effectivePerKm = round2(basePerKm + vehicleExtraPerKm)
            val effectiveIncludedKm = (matchedOverride?.includedDistanceKm ?: settings.includedDistanceKm).coerceAtLeast(0.0)
            val cleanDist = distanceKm.coerceAtLeast(0.0)
            val billableKm = if (cleanDist > 0.0) {
                (cleanDist - effectiveIncludedKm).coerceAtLeast(0.0)
            } else {
                0.0
            }
            val total = round2(effectiveBase + (billableKm * effectivePerKm))
            val label = matchedOverride?.let { it.zone.ifBlank { it.country } } ?: ""
            return ConfiguredPayoutResolution(
                totalEuro = total,
                matchedZoneLabel = label,
                basePayoutEuro = round2(effectiveBase),
                perKmRateEuro = effectivePerKm,
                basePerKmRateEuro = round2(basePerKm),
                vehicleExtraPerKmEuro = vehicleExtraPerKm,
                vehicleCategoryLabel = vehicleLabel,
                includedDistanceKm = round2(effectiveIncludedKm),
                billableDistanceKm = round2(billableKm)
            )
        }

        val activeOverrides = settings.zoneOverrides.filter { ov ->
            ov.isActive &&
                (ov.zone.isNotBlank() || ov.country.isNotBlank()) &&
                ((ov.hasBasePayoutOverride && ov.payoutEuro > 0.0) ||
                    (ov.perKmRateEuro != null && ov.perKmRateEuro > 0.0))
        }
        if (activeOverrides.isEmpty()) {
            return computeWithOverride(null)
        }

        val compatibleOverrides = activeOverrides.filter { isCountryCompatible(it.country, country) }
        val nonCountryOverrides = compatibleOverrides.mapNotNull { ov ->
            val ovZoneNorm = normalizeGeoToken(ov.zone)
            val ovCountryNorm = normalizeGeoToken(ov.country)
            val isCountryOnlyEntry = ovZoneNorm.isBlank() ||
                (ovCountryNorm.isNotBlank() && ovZoneNorm in countryAliases(ovCountryNorm)) ||
                countryAliases(ovZoneNorm).size > 1
            if (isCountryOnlyEntry) null else (ov to extractLocalityVariants(ov.zone))
        }

        fun matchVariantsAgainstOverrides(variants: LocalityVariants): ZonePayoutOverride? {
            if (!variants.hasAnyToken || nonCountryOverrides.isEmpty()) return null

            // a) Exact full normalized string match
            nonCountryOverrides.firstOrNull { (_, ovVar) ->
                ovVar.rawNorm == variants.rawNorm && variants.rawNorm.isNotBlank()
            }?.let { return it.first }

            // b) Exact primary locality match (e.g. "Collesalvetti" in "Collesalvetti (Province of Livorno Zone)")
            nonCountryOverrides.firstOrNull { (_, ovVar) ->
                variants.primaryTokens.any { pt -> pt in ovVar.primaryTokens }
            }?.let { return it.first }

            // c) Secondary/province locality match against override primary/cleaned locality
            //    (e.g. "Livorno" inside "Collesalvetti (Province of Livorno Zone)" matching "Livorno" or "Province of Livorno")
            nonCountryOverrides.firstOrNull { (_, ovVar) ->
                variants.secondaryTokens.any { st ->
                    st in ovVar.primaryTokens || (st.length >= 3 && st in ovVar.secondaryTokens)
                } || ovVar.secondaryTokens.any { ovSt ->
                    ovSt in variants.primaryTokens
                }
            }?.let { return it.first }

            // d) Word-boundary match inside the field itself (longest primary token wins)
            nonCountryOverrides.mapNotNull { (ov, ovVar) ->
                val bestLen = ovVar.primaryTokens
                    .filter { tok ->
                        tok.length >= 3 &&
                            (geoContainsToken(variants.rawNorm, tok) || geoContainsToken(variants.cleanedFull, tok))
                    }
                    .maxOfOrNull { it.length }
                bestLen?.let { ov to it }
            }.maxByOrNull { it.second }?.first?.let { return it }

            return null
        }

        fun matchAddressAgainstOverrides(addressRaw: String): ZonePayoutOverride? {
            if (addressRaw.isBlank() || nonCountryOverrides.isEmpty()) return null

            // Prefer trailing comma-separated locality segments (right-to-left) with street prefixes stripped
            val commaSegments = addressRaw.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .asReversed()
            for (seg in commaSegments) {
                val strippedSeg = stripStreetPrefixes(seg)
                val segVariants = extractLocalityVariants(
                    if (strippedSeg.isNotBlank()) strippedSeg else seg
                )
                matchVariantsAgainstOverrides(segVariants)?.let { return it }
            }

            // Word-boundary match on street-stripped full address first, then raw normalized address
            val strippedAddr = stripStreetPrefixes(addressRaw)
            if (strippedAddr.isNotBlank()) {
                nonCountryOverrides.mapNotNull { (ov, ovVar) ->
                    val bestLen = ovVar.primaryTokens
                        .filter { tok -> tok.length >= 3 && geoContainsToken(strippedAddr, tok) }
                        .maxOfOrNull { it.length }
                    bestLen?.let { ov to it }
                }.maxByOrNull { it.second }?.first?.let { return it }
            }

            val rawNorm = normalizeGeoToken(addressRaw)
            if (rawNorm.isNotBlank()) {
                nonCountryOverrides.mapNotNull { (ov, ovVar) ->
                    val bestLen = ovVar.primaryTokens
                        .filter { tok -> tok.length >= 3 && geoContainsToken(rawNorm, tok) }
                        .maxOfOrNull { it.length }
                    bestLen?.let { ov to it }
                }.maxByOrNull { it.second }?.first?.let { return it }
            }

            return null
        }

        val zoneVariants = extractLocalityVariants(zoneName)
        val cityVariants = extractLocalityVariants(city)

        // 1. Order's explicit delivery zone
        matchVariantsAgainstOverrides(zoneVariants)?.let { return computeWithOverride(it) }

        // 2. Order's / customer's explicit city
        matchVariantsAgainstOverrides(cityVariants)?.let { return computeWithOverride(it) }

        // 3. Customer delivery address locality (ignoring street names like "Via Pisa")
        matchAddressAgainstOverrides(customerAddress)?.let { return computeWithOverride(it) }

        // 4. Restaurant locality fallback ONLY if the order did NOT already specify an explicit zone/city locality
        val hasExplicitOrderLocality = zoneVariants.primaryTokens.any { it.length >= 3 } ||
            cityVariants.primaryTokens.any { it.length >= 3 }
        if (!hasExplicitOrderLocality) {
            if (restaurantZoneOrCity.isNotBlank()) {
                matchVariantsAgainstOverrides(extractLocalityVariants(restaurantZoneOrCity))?.let {
                    return computeWithOverride(it)
                }
            }
            matchAddressAgainstOverrides(restaurantAddress)?.let { return computeWithOverride(it) }
        }

        // 5. Country-level override fallback
        val countryNorm = normalizeGeoToken(country)
        val restAddrNorm = normalizeGeoToken(restaurantAddress)
        val custAddrNorm = normalizeGeoToken(customerAddress)
        val countryHaystacks = listOf(countryNorm, zoneVariants.rawNorm, cityVariants.rawNorm, custAddrNorm, restAddrNorm)
            .filter { it.isNotBlank() }
        if (countryHaystacks.isNotEmpty()) {
            val countryMatch = activeOverrides.firstOrNull { ov ->
                val ovZone = normalizeGeoToken(ov.zone)
                val ovCountry = normalizeGeoToken(ov.country)
                val targets = buildSet {
                    if (ovCountry.isNotBlank()) addAll(countryAliases(ovCountry))
                    if (ovZone.isNotBlank() && (ovCountry.isBlank() || ovZone == ovCountry)) {
                        addAll(countryAliases(ovZone))
                    }
                }
                targets.any { tok -> countryHaystacks.any { hay -> geoContainsToken(hay, tok) } }
            }
            if (countryMatch != null) {
                return computeWithOverride(countryMatch)
            }
        }

        // 6. Global default (base + distance beyond included km * perKmRate)
        return computeWithOverride(null)
    }

    internal fun resolveConfiguredRiderPayout(
        settings: RiderPayoutSettings,
        zoneName: String = "",
        city: String = "",
        country: String = "",
        restaurantAddress: String = "",
        customerAddress: String = "",
        distanceKm: Double = 0.0,
        restaurantZoneOrCity: String = "",
        vehicleCategory: String = currentListeningProfile.effectiveVehicleCategory
    ): Pair<Double, String> {
        val detail = resolveConfiguredRiderPayoutDetail(
            settings = settings,
            zoneName = zoneName,
            city = city,
            country = country,
            restaurantAddress = restaurantAddress,
            customerAddress = customerAddress,
            distanceKm = distanceKm,
            restaurantZoneOrCity = restaurantZoneOrCity,
            vehicleCategory = vehicleCategory
        )
        return detail.totalEuro to detail.matchedZoneLabel
    }

    fun getCurrentPayoutSettings(): RiderPayoutSettings = currentRiderPayoutSettings

    fun updateCurrentProfileForPayout(profile: RiderProfile) {
        val prevCategory = normalizeVehicleCategoryKey(currentListeningProfile.effectiveVehicleCategory)
        val nextCategory = normalizeVehicleCategoryKey(profile.effectiveVehicleCategory)
        currentListeningProfile = profile
        if (prevCategory != nextCategory) {
            reEvaluateIncomingCallback?.invoke()
            reEvaluateAssignedCallback?.invoke()
        }
    }

    private fun schedulePayoutRecompute(immediate: Boolean = false) {
        payoutEvalJob?.cancel()
        payoutEvalJob = serviceScope.launch {
            if (!immediate) delay(80L)
            try {
                val docsList = synchronized(payoutLock) {
                    payoutCollectionSnapshots.entries.flatMap { (colPath, docs) ->
                        docs.mapNotNull { doc ->
                            val data = doc.data ?: return@mapNotNull null
                            Triple(colPath, doc.id, data)
                        }
                    }
                }
                val parsed = parsePayoutSettingsFromMaps(docsList)
                val changed = parsed != currentRiderPayoutSettings
                val firstEmission = !hasEmittedInitialPayout
                if (changed || firstEmission) {
                    currentRiderPayoutSettings = parsed
                    hasEmittedInitialPayout = true
                    if (changed) {
                        Log.i(
                            TAG,
                            "[PayoutSettings] default=€${parsed.defaultPayoutEuro}, perKm=€${parsed.perKmRateEuro}/km, includedKm=${parsed.includedDistanceKm}, overrides=${parsed.zoneOverrides.size}, vehicles=${parsed.vehicleCategories.size}"
                        )
                    }
                    mainHandler.post {
                        payoutOnUpdateCallback?.invoke(parsed)
                        if (changed) {
                            reEvaluateIncomingCallback?.invoke()
                            reEvaluateAssignedCallback?.invoke()
                        }
                    }
                }
                recomputePhotoProofSetting()
            } catch (t: Throwable) {
                Log.e(TAG, "Payout recompute error: ${t.message}", t)
            }
        }
    }

    private val PHOTO_PROOF_SETTING_KEYS = listOf(
        "photoProofOfDelivery",
        "photo_proof_of_delivery",
        "requirePhotoProof",
        "require_photo_proof",
        "requirePhotoProofOfDelivery",
        "require_photo_proof_of_delivery",
        "photoProofRequired",
        "photo_proof_required",
        "enablePhotoProofOfDelivery",
        "enable_photo_proof_of_delivery",
        "enablePhotoProof",
        "enable_photo_proof",
        "deliveryPhotoProofRequired",
        "delivery_photo_proof_required",
        "requireDeliveryPhoto",
        "require_delivery_photo",
        "photoProof",
        "photo_proof",
        "podRequired",
        "pod_required",
        "enablePod",
        "enable_pod"
    )

    private val PHOTO_PROOF_NESTED_CONTAINERS = (
        PAYOUT_NESTED_CONTAINERS +
            NESTED_SETTINGS_CONTAINERS +
            listOf(
                "appSettings", "app_settings", "features", "proofOfDelivery",
                "proof_of_delivery", "pod", "deliveryProof",
                "riderControls", "rider_controls", "controls",
                "dispatchSettings", "dispatch_settings",
                "riderOperations", "rider_operations",
                "earningsAndIncentives", "earnings_and_incentives", "incentives", "wallet",
                "onboardingKyc", "onboarding_kyc", "shifts", "communication",
                "navigation", "tracking", "safety", "security", "maintenance", "appControls",
                "businessSetup", "business_setup", "tipSettings", "tip_settings", "tips",
                "pinSettings", "pin_settings", "verification", "verificationSettings",
                "stripe", "stripeSettings", "stripe_settings", "stripeConfig", "stripe_config",
                "paymentSettings", "payment_settings", "payments", "terminal", "stripeTerminal"
            )
        ).distinct()

    private val MAX_ACTIVE_ORDERS_KEYS = listOf(
        "maxActiveOrders", "max_active_orders",
        "maxConcurrentOrders", "max_concurrent_orders",
        "maxOrdersPerRider", "max_orders_per_rider",
        "maxBatchOrders", "max_batch_orders",
        "maxActiveDeliveries", "max_active_deliveries",
        "batchLimit", "batch_limit",
        "maxOrders", "max_orders"
    )

    private val ACCEPT_TIMEOUT_SECONDS_KEYS = listOf(
        "acceptTimeoutSeconds", "accept_timeout_seconds",
        "acceptTimeoutSec", "accept_timeout_sec",
        "acceptTimeout", "accept_timeout",
        "offerTimeoutSeconds", "offer_timeout_seconds",
        "orderAcceptTimeout", "order_accept_timeout",
        "orderAcceptTimeoutSeconds", "order_accept_timeout_seconds",
        "dispatchTimeoutSeconds", "dispatch_timeout_seconds",
        "responseTimeoutSeconds", "response_timeout_seconds"
    )

    private val SELF_ACCEPT_REJECT_KEYS = listOf(
        "selfOrderAcceptReject", "self_order_accept_reject",
        "selfAcceptReject", "self_accept_reject",
        "allowSelfAcceptReject", "allow_self_accept_reject",
        "allowRiderReject", "allow_rider_reject",
        "canRiderReject", "can_rider_reject",
        "riderCanReject", "rider_can_reject",
        "manualOrderAccept", "manual_order_accept",
        "allowOrderDecline", "allow_order_decline"
    )

    private val AUTO_ASSIGN_NEAREST_KEYS = listOf(
        "autoAssignNearestRider", "auto_assign_nearest_rider",
        "autoAssign", "auto_assign",
        "autoDispatchNearestRider", "auto_dispatch_nearest_rider",
        "autoAssignRider", "auto_assign_rider",
        "enableAutoAssign", "enable_auto_assign"
    )

    private val MULTI_ORDER_STACKING_KEYS = listOf(
        "multiOrderStacking", "multi_order_stacking",
        "orderStacking", "order_stacking",
        "multiOrderBatching", "multi_order_batching",
        "enableBatching", "enable_batching",
        "allowBatching", "allow_batching",
        "batchingEnabled", "batching_enabled",
        "allowMultiOrder", "allow_multi_order"
    )

    private val IN_APP_NAVIGATION_KEYS = listOf(
        "inAppTurnByTurnNavigation", "in_app_turn_by_turn_navigation",
        "inAppNavigation", "in_app_navigation",
        "turnByTurnNavigation", "turn_by_turn_navigation",
        "enableInAppNavigation", "enable_in_app_navigation",
        "enableTurnByTurnNavigation", "enable_turn_by_turn_navigation",
        "enableNavigation", "enable_navigation",
        "showRouteMap", "show_route_map"
    )

    private val BACKGROUND_LIVE_GPS_KEYS = listOf(
        "backgroundLiveGpsTracking", "background_live_gps_tracking",
        "liveGpsTracking", "live_gps_tracking",
        "backgroundGpsTracking", "background_gps_tracking",
        "enableLiveGpsTracking", "enable_live_gps_tracking",
        "enableBackgroundGpsTracking", "enable_background_gps_tracking",
        "gpsTrackingEnabled", "gps_tracking_enabled",
        "streamRiderLocation", "stream_rider_location"
    )

    private val SHOW_CUSTOMER_PHONE_KEYS = listOf(
        "showCustomerPhoneNumber", "show_customer_phone_number",
        "showCustomerPhone", "show_customer_phone",
        "allowCustomerCall", "allow_customer_call",
        "allowCallCustomer", "allow_call_customer",
        "customerPhoneVisible", "customer_phone_visible",
        "revealCustomerPhone", "reveal_customer_phone"
    )

    private val REQUIRE_PICKUP_PIN_KEYS = listOf(
        "requirePickupPin", "require_pickup_pin",
        "require4DigitPickupPin", "require_4_digit_pickup_pin",
        "pickupPinRequired", "pickup_pin_required",
        "enablePickupPin", "enable_pickup_pin",
        "verifyPickupPin", "verify_pickup_pin"
    )

    private val REQUIRE_DELIVERY_PIN_KEYS = listOf(
        "requireDeliveryPin", "require_delivery_pin",
        "require4DigitDeliveryPin", "require_4_digit_delivery_pin",
        "deliveryPinRequired", "delivery_pin_required",
        "enableDeliveryPin", "enable_delivery_pin",
        "verifyDeliveryPin", "verify_delivery_pin",
        "requireCustomerPin", "require_customer_pin"
    )

    private val INSTANT_WALLET_WITHDRAWALS_KEYS = listOf(
        "instantWalletWithdrawals", "instant_wallet_withdrawals",
        "enableInstantWithdrawals", "enable_instant_withdrawals",
        "allowInstantWithdrawal", "allow_instant_withdrawal",
        "walletWithdrawals", "wallet_withdrawals",
        "instantPayout", "instant_payout"
    )

    private val CASH_ON_DELIVERY_HANDLING_KEYS = listOf(
        "cashOnDeliveryHandling", "cash_on_delivery_handling",
        "enableCod", "enable_cod",
        "allowCod", "allow_cod",
        "codHandling", "cod_handling",
        "allowCashOnDelivery", "allow_cash_on_delivery"
    )

    private val RIDER_REFERRAL_REWARDS_KEYS = listOf(
        "riderReferralRewards", "rider_referral_rewards",
        "referralRewards", "referral_rewards",
        "enableReferralRewards", "enable_referral_rewards",
        "allowReferrals", "allow_referrals"
    )

    private val DETAILED_PAYOUT_BREAKDOWN_KEYS = listOf(
        "detailedPerOrderPayoutBreakdown", "detailed_per_order_payout_breakdown",
        "detailedPayoutBreakdown", "detailed_payout_breakdown",
        "showPayoutBreakdown", "show_payout_breakdown",
        "payoutBreakdown", "payout_breakdown"
    )

    private val PEAK_HOUR_SURGE_BONUS_KEYS = listOf(
        "peakHourSurgeBonus", "peak_hour_surge_bonus",
        "peakHourBonus", "peak_hour_bonus",
        "enableSurgeBonus", "enable_surge_bonus",
        "surgeBonusEnabled", "surge_bonus_enabled"
    )

    private val PEAK_HOUR_SURGE_EURO_KEYS = listOf(
        "peakHourSurgeBonusEuro", "peak_hour_surge_bonus_euro",
        "peakHourBonusEuro", "peak_hour_bonus_euro",
        "peakHourBonusAmount", "peak_hour_bonus_amount",
        "surgeBonusEuro", "surge_bonus_euro",
        "surgeBonusAmount", "surge_bonus_amount"
    )

    private val PEAK_HOUR_MULTIPLIER_KEYS = listOf(
        "peakHourMultiplier", "peak_hour_multiplier",
        "surgeMultiplier", "surge_multiplier"
    )

    private val BAD_WEATHER_BONUS_KEYS = listOf(
        "badWeatherDeliveryBonus", "bad_weather_delivery_bonus",
        "badWeatherBonus", "bad_weather_bonus",
        "weatherBonus", "weather_bonus",
        "enableWeatherBonus", "enable_weather_bonus"
    )

    private val BAD_WEATHER_BONUS_EURO_KEYS = listOf(
        "badWeatherDeliveryBonusEuro", "bad_weather_delivery_bonus_euro",
        "badWeatherBonusEuro", "bad_weather_bonus_euro",
        "badWeatherBonusAmount", "bad_weather_bonus_amount",
        "weatherBonusEuro", "weather_bonus_euro",
        "weatherBonusAmount", "weather_bonus_amount"
    )

    private val REFERRAL_REWARD_EURO_KEYS = listOf(
        "referralRewardEuro", "referral_reward_euro",
        "referralBonusEuro", "referral_bonus_euro",
        "referralRewardAmount", "referral_reward_amount"
    )

    private val RIDER_SELF_REGISTRATION_KEYS = listOf(
        "riderAppSelfRegistration", "rider_app_self_registration",
        "selfRegistration", "self_registration",
        "allowRiderRegistration", "allow_rider_registration",
        "enableSelfRegistration", "enable_self_registration",
        "allowSelfRegistration", "allow_self_registration"
    )

    private val IN_APP_SHIFT_BOOKING_KEYS = listOf(
        "inAppShiftSlotBooking", "in_app_shift_slot_booking",
        "shiftSlotBooking", "shift_slot_booking",
        "enableShiftBooking", "enable_shift_booking",
        "allowShiftBooking", "allow_shift_booking",
        "shiftBookingEnabled", "shift_booking_enabled"
    )

    private val IN_APP_CHAT_CUSTOMER_KEYS = listOf(
        "inAppChatWithCustomer", "in_app_chat_with_customer",
        "chatWithCustomer", "chat_with_customer",
        "allowCustomerChat", "allow_customer_chat",
        "enableCustomerChat", "enable_customer_chat"
    )

    private val IN_APP_CHAT_RESTAURANT_KEYS = listOf(
        "inAppChatWithRestaurant", "in_app_chat_with_restaurant",
        "chatWithRestaurant", "chat_with_restaurant",
        "allowRestaurantChat", "allow_restaurant_chat",
        "enableRestaurantChat", "enable_restaurant_chat"
    )

    private val RIDER_SUPPORT_CHAT_247_KEYS = listOf(
        "riderSupportChat247", "rider_support_chat_247",
        "supportChat247", "support_chat_247",
        "riderSupportChat", "rider_support_chat",
        "enableSupportChat", "enable_support_chat",
        "allowSupportChat", "allow_support_chat"
    )

    private val SOS_PANIC_BUTTON_KEYS = listOf(
        "sosEmergencyPanicButton", "sos_emergency_panic_button",
        "sosPanicButton", "sos_panic_button",
        "enableSosButton", "enable_sos_button",
        "allowSos", "allow_sos",
        "sosEnabled", "sos_enabled"
    )

    private val BUSY_ZONE_HEATMAP_KEYS = listOf(
        "busyZoneDemandHeatmap", "busy_zone_demand_heatmap",
        "busyZoneHeatmap", "busy_zone_heatmap",
        "demandHeatmap", "demand_heatmap",
        "enableDemandHeatmap", "enable_demand_heatmap"
    )

    private val ONLINE_OFFLINE_DUTY_TOGGLE_KEYS = listOf(
        "onlineOfflineDutyToggle", "online_offline_duty_toggle",
        "allowDutyToggle", "allow_duty_toggle",
        "enableOnlineOfflineToggle", "enable_online_offline_toggle",
        "canToggleDuty", "can_toggle_duty"
    )

    private val RIDER_MAINTENANCE_MODE_KEYS = listOf(
        "riderAppMaintenanceMode", "rider_app_maintenance_mode",
        "maintenanceMode", "maintenance_mode",
        "isMaintenanceMode", "is_maintenance_mode",
        "enableMaintenanceMode", "enable_maintenance_mode"
    )

    private val MAINTENANCE_MESSAGE_KEYS = listOf(
        "maintenanceMessage", "maintenance_message",
        "maintenanceNotice", "maintenance_notice",
        "maintenanceReason", "maintenance_reason"
    )

    private val DELIVERY_MAN_TIPS_VISIBLE_TO_RIDER_KEYS = listOf(
        "deliveryManTipsVisibleToRider", "delivery_man_tips_visible_to_rider",
        "deliveryManTipVisibleToRider", "delivery_man_tip_visible_to_rider",
        "tipsVisibleToRider", "tips_visible_to_rider",
        "showDeliveryManTipsToRider", "show_delivery_man_tips_to_rider",
        "showTipsToRider", "show_tips_to_rider",
        "showRiderTips", "show_rider_tips"
    )

    private val PIN_VERIFICATION_ENABLED_KEYS = listOf(
        "pinVerificationEnabled", "pin_verification_enabled",
        "enablePinVerification", "enable_pin_verification",
        "requirePinVerification", "require_pin_verification",
        "pinVerification", "pin_verification"
    )

    private val STRIPE_COLLECTION_ENABLED_KEYS = listOf(
        "stripePaymentCollectionEnabled", "stripe_payment_collection_enabled",
        "riderStripeCollectionEnabled", "rider_stripe_collection_enabled",
        "stripeEnabled", "stripe_enabled", "enableStripe", "enable_stripe",
        "stripeRiderEnabled", "cardOnDeliveryEnabled", "card_on_delivery_enabled"
    )

    private val STRIPE_TAP_TO_PAY_ENABLED_KEYS = listOf(
        "stripeTapToPayEnabled", "stripe_tap_to_pay_enabled",
        "tapToPayEnabled", "tap_to_pay_enabled", "enableTapToPay", "stripeTerminalEnabled"
    )

    private val STRIPE_BLUETOOTH_READER_ENABLED_KEYS = listOf(
        "stripeBluetoothReaderEnabled", "stripe_bluetooth_reader_enabled",
        "bluetoothReaderEnabled", "bluetooth_reader_enabled", "smartReaderEnabled"
    )

    private val STRIPE_PUBLISHABLE_KEY_KEYS = listOf(
        "stripePublishableKey", "stripe_publishable_key",
        "publishableKey", "publishable_key", "pkKey"
    )

    private val STRIPE_PAYMENT_LINK_ENDPOINT_KEYS = listOf(
        "stripePaymentLinkEndpoint", "stripe_payment_link_endpoint",
        "stripeCreatePaymentLinkUrl", "stripeCheckoutEndpoint",
        "paymentLinkEndpoint", "createPaymentLinkUrl", "checkoutSessionEndpoint"
    )

    private val STRIPE_TERMINAL_TOKEN_ENDPOINT_KEYS = listOf(
        "stripeTerminalTokenEndpoint", "stripe_terminal_token_endpoint",
        "stripeConnectionTokenUrl", "terminalConnectionTokenEndpoint", "connectionTokenEndpoint"
    )

    private val STRIPE_TERMINAL_INTENT_ENDPOINT_KEYS = listOf(
        "stripeTerminalIntentEndpoint", "stripe_terminal_intent_endpoint",
        "stripeTerminalCaptureEndpoint", "terminalPaymentIntentEndpoint"
    )

    private val STRIPE_PAY_PORTAL_BASE_URL_KEYS = listOf(
        "stripePayPortalBaseUrl", "stripe_pay_portal_base_url",
        "customerPayPortalUrl", "payPortalBaseUrl", "paymentPortalUrl"
    )

    private val STRIPE_TERMINAL_LOCATION_ID_KEYS = listOf(
        "stripeTerminalLocationId", "stripe_terminal_location_id",
        "terminalLocationId", "locationId"
    )

    private val STRIPE_MERCHANT_NAME_KEYS = listOf(
        "stripeMerchantDisplayName", "merchantDisplayName", "businessName", "companyName"
    )

    private val STRIPE_CURRENCY_KEYS = listOf(
        "stripeCurrency", "currency", "currencyCode"
    )

    private fun parseIntSettingValue(raw: Any?): Int? {
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
    }

    private fun collectControlContainers(data: Map<String, Any?>): List<Map<*, *>> {
        val containers = mutableListOf<Map<*, *>>()
        fun collect(map: Map<*, *>, depth: Int) {
            containers.add(map)
            if (depth >= 3) return
            for (key in PHOTO_PROOF_NESTED_CONTAINERS) {
                val child = map[key] as? Map<*, *> ?: continue
                collect(child, depth + 1)
            }
        }
        collect(data, 0)
        return containers
    }

    private fun extractBooleanSettingFromContainers(
        containers: List<Map<*, *>>,
        keys: List<String>
    ): Boolean? {
        for (cMap in containers) {
            for (key in keys) {
                if (!cMap.containsKey(key)) continue
                val raw = cMap[key]
                parseToggleValue(raw)?.let { return it }
                if (raw is Map<*, *>) {
                    val nestedVal = raw["enabled"]
                        ?: raw["isEnabled"]
                        ?: raw["required"]
                        ?: raw["isRequired"]
                        ?: raw["active"]
                        ?: raw["isActive"]
                        ?: raw["value"]
                    parseToggleValue(nestedVal)?.let { return it }
                }
            }
        }
        return null
    }

    private fun extractIntSettingFromContainers(
        containers: List<Map<*, *>>,
        keys: List<String>
    ): Int? {
        for (cMap in containers) {
            for (key in keys) {
                if (!cMap.containsKey(key)) continue
                val raw = cMap[key]
                parseIntSettingValue(raw)?.let { return it }
                if (raw is Map<*, *>) {
                    val nestedVal = raw["value"]
                        ?: raw["seconds"]
                        ?: raw["count"]
                        ?: raw["limit"]
                    parseIntSettingValue(nestedVal)?.let { return it }
                }
            }
        }
        return null
    }

    private fun extractDoubleSettingFromContainers(
        containers: List<Map<*, *>>,
        keys: List<String>
    ): Double? {
        for (cMap in containers) {
            for (key in keys) {
                if (!cMap.containsKey(key)) continue
                val raw = cMap[key]
                parseFlexibleDouble(raw)?.let { return it }
                if (raw is Map<*, *>) {
                    val nestedVal = raw["amount"]
                        ?: raw["bonusEuro"]
                        ?: raw["bonus"]
                        ?: raw["value"]
                        ?: raw["multiplier"]
                        ?: raw["rewardEuro"]
                    parseFlexibleDouble(nestedVal)?.let { return it }
                }
            }
        }
        return null
    }

    private fun extractStringSettingFromContainers(
        containers: List<Map<*, *>>,
        keys: List<String>
    ): String? {
        for (cMap in containers) {
            for (key in keys) {
                if (!cMap.containsKey(key)) continue
                val s = rawToCleanString(cMap[key])
                if (s.isNotBlank()) return s
            }
        }
        return null
    }

    private fun extractPhotoProofToggleFromDoc(data: Map<String, Any?>): Boolean? {
        return extractBooleanSettingFromContainers(collectControlContainers(data), PHOTO_PROOF_SETTING_KEYS)
    }

    private fun photoProofDocPriority(colPath: String, docId: String): Int {
        val colNorm = colPath.lowercase(Locale.US)
        val idNorm = docId.lowercase(Locale.US)
        return when {
            colNorm == "app_settings" && idNorm == "rider_controls" -> 80
            colNorm == "config" && idNorm == "rider_app" -> 75
            colNorm == "rider_controls" || idNorm == "rider_controls" -> 65
            colNorm == "rider_settings" || idNorm == "rider_settings" || idNorm == "rider_app_settings" -> 60
            colNorm == "dispatch_settings" || idNorm == "dispatch_settings" -> 58
            colNorm == "app_settings" || idNorm == "app_settings" -> 55
            idNorm == "rider_onboarding" || idNorm == "rider_config" || idNorm == "rider_app" -> 50
            colNorm == "settings" && idNorm == "config" -> 45
            colNorm == "settings" && (idNorm.contains("rider") || idNorm.contains("delivery") || idNorm.contains("general")) -> 42
            colNorm == "business_settings" && idNorm == "business_setup" -> 40
            colNorm == "settings" && idNorm == "business_settings" -> 38
            colNorm == "business_settings" || idNorm.contains("business") -> 35
            colNorm == "admin_settings" || colNorm == "platform_settings" -> 30
            colNorm == "settings" || colNorm == "config" -> 25
            else -> 10
        }
    }

    fun getCurrentRiderControlSettings(): RiderControlSettings = currentRiderControlSettings

    fun getEffectiveMaxActiveOrders(): Int = currentRiderControlSettings.effectiveMaxActiveOrders

    private fun recomputePhotoProofSetting() {
        val mergedDocs = linkedMapOf<String, Triple<String, String, Map<String, Any?>>>()
        val excludedControlCollections = setOf(
            "zones", "delivery_zones", "rider_payout_zones", "payout_overrides",
            "vehicle_categories", "vehicles"
        )
        synchronized(payoutLock) {
            payoutCollectionSnapshots.forEach { (colPath, docs) ->
                if (colPath.lowercase(Locale.US) in excludedControlCollections) return@forEach
                docs.forEach { doc ->
                    val data = doc.data ?: return@forEach
                    if (doc.exists()) {
                        mergedDocs["$colPath/${doc.id}"] = Triple(colPath, doc.id, data)
                    }
                }
            }
        }
        synchronized(onboardingLock) {
            onboardingSnapshots.forEach { (path, doc) ->
                if (doc != null && doc.exists() && !doc.metadata.isFromCache) {
                    val data = doc.data ?: return@forEach
                    val parts = path.split("/")
                    if (parts.size == 2) {
                        mergedDocs[path] = Triple(parts[0], parts[1], data)
                    }
                }
            }
        }

        data class ExtractedDocControls(
            val path: String,
            val colPath: String,
            val docId: String,
            val updatedAtMs: Long,
            val fields: Map<String, Any>,
            val seqByField: Map<String, Long>
        )

        val extractedDocs = synchronized(riderControlsLock) {
            val list = mutableListOf<ExtractedDocControls>()
            mergedDocs.forEach { (docKey, entry) ->
                val (colPath, docId, data) = entry
                val containers = collectControlContainers(data)
                val fields = mutableMapOf<String, Any>()
                extractIntSettingFromContainers(containers, MAX_ACTIVE_ORDERS_KEYS)
                    ?.takeIf { it > 0 }?.let { fields["maxActiveOrders"] = it.coerceIn(1, 10) }
                extractIntSettingFromContainers(containers, ACCEPT_TIMEOUT_SECONDS_KEYS)
                    ?.takeIf { it > 0 }?.let { fields["acceptTimeoutSeconds"] = it.coerceIn(5, 300) }
                extractBooleanSettingFromContainers(containers, SELF_ACCEPT_REJECT_KEYS)
                    ?.let { fields["selfOrderAcceptReject"] = it }
                extractBooleanSettingFromContainers(containers, AUTO_ASSIGN_NEAREST_KEYS)
                    ?.let { fields["autoAssignNearestRider"] = it }
                extractBooleanSettingFromContainers(containers, MULTI_ORDER_STACKING_KEYS)
                    ?.let { fields["multiOrderStacking"] = it }
                extractBooleanSettingFromContainers(containers, IN_APP_NAVIGATION_KEYS)
                    ?.let { fields["inAppTurnByTurnNavigation"] = it }
                extractBooleanSettingFromContainers(containers, BACKGROUND_LIVE_GPS_KEYS)
                    ?.let { fields["backgroundLiveGpsTracking"] = it }
                extractBooleanSettingFromContainers(containers, SHOW_CUSTOMER_PHONE_KEYS)
                    ?.let { fields["showCustomerPhoneNumber"] = it }
                extractBooleanSettingFromContainers(containers, REQUIRE_PICKUP_PIN_KEYS)
                    ?.let { fields["requirePickupPin"] = it }
                extractBooleanSettingFromContainers(containers, REQUIRE_DELIVERY_PIN_KEYS)
                    ?.let { fields["requireDeliveryPin"] = it }
                extractBooleanSettingFromContainers(containers, PHOTO_PROOF_SETTING_KEYS)
                    ?.let { fields["photoProofOfDelivery"] = it }
                // Section 2: Earnings & Incentives
                extractBooleanSettingFromContainers(containers, INSTANT_WALLET_WITHDRAWALS_KEYS)
                    ?.let { fields["instantWalletWithdrawals"] = it }
                extractBooleanSettingFromContainers(containers, CASH_ON_DELIVERY_HANDLING_KEYS)
                    ?.let { fields["cashOnDeliveryHandling"] = it }
                extractBooleanSettingFromContainers(containers, RIDER_REFERRAL_REWARDS_KEYS)
                    ?.let { fields["riderReferralRewards"] = it }
                extractBooleanSettingFromContainers(containers, DETAILED_PAYOUT_BREAKDOWN_KEYS)
                    ?.let { fields["detailedPerOrderPayoutBreakdown"] = it }
                extractBooleanSettingFromContainers(containers, PEAK_HOUR_SURGE_BONUS_KEYS)
                    ?.let { fields["peakHourSurgeBonus"] = it }
                extractDoubleSettingFromContainers(containers, PEAK_HOUR_SURGE_EURO_KEYS)
                    ?.takeIf { it >= 0.0 }?.let { fields["peakHourSurgeBonusEuro"] = it }
                extractDoubleSettingFromContainers(containers, PEAK_HOUR_MULTIPLIER_KEYS)
                    ?.takeIf { it >= 1.0 }?.let { fields["peakHourMultiplier"] = it }
                extractBooleanSettingFromContainers(containers, BAD_WEATHER_BONUS_KEYS)
                    ?.let { fields["badWeatherDeliveryBonus"] = it }
                extractDoubleSettingFromContainers(containers, BAD_WEATHER_BONUS_EURO_KEYS)
                    ?.takeIf { it >= 0.0 }?.let { fields["badWeatherDeliveryBonusEuro"] = it }
                extractDoubleSettingFromContainers(containers, REFERRAL_REWARD_EURO_KEYS)
                    ?.takeIf { it >= 0.0 }?.let { fields["referralRewardEuro"] = it }
                // Section 3: Onboarding, KYC & Shifts
                extractBooleanSettingFromContainers(containers, RIDER_SELF_REGISTRATION_KEYS)
                    ?.let { fields["riderAppSelfRegistration"] = it }
                extractBooleanSettingFromContainers(containers, IN_APP_SHIFT_BOOKING_KEYS)
                    ?.let { fields["inAppShiftSlotBooking"] = it }
                // Section 4: Communication, Safety & App Controls
                extractBooleanSettingFromContainers(containers, IN_APP_CHAT_CUSTOMER_KEYS)
                    ?.let { fields["inAppChatWithCustomer"] = it }
                extractBooleanSettingFromContainers(containers, IN_APP_CHAT_RESTAURANT_KEYS)
                    ?.let { fields["inAppChatWithRestaurant"] = it }
                extractBooleanSettingFromContainers(containers, RIDER_SUPPORT_CHAT_247_KEYS)
                    ?.let { fields["riderSupportChat247"] = it }
                extractBooleanSettingFromContainers(containers, SOS_PANIC_BUTTON_KEYS)
                    ?.let { fields["sosEmergencyPanicButton"] = it }
                extractBooleanSettingFromContainers(containers, BUSY_ZONE_HEATMAP_KEYS)
                    ?.let { fields["busyZoneDemandHeatmap"] = it }
                extractBooleanSettingFromContainers(containers, ONLINE_OFFLINE_DUTY_TOGGLE_KEYS)
                    ?.let { fields["onlineOfflineDutyToggle"] = it }
                extractBooleanSettingFromContainers(containers, RIDER_MAINTENANCE_MODE_KEYS)
                    ?.let { fields["riderAppMaintenanceMode"] = it }
                extractStringSettingFromContainers(containers, MAINTENANCE_MESSAGE_KEYS)
                    ?.let { fields["maintenanceMessage"] = it }
                extractBooleanSettingFromContainers(containers, DELIVERY_MAN_TIPS_VISIBLE_TO_RIDER_KEYS)
                    ?.let { fields["deliveryManTipsVisibleToRider"] = it }
                extractBooleanSettingFromContainers(containers, PIN_VERIFICATION_ENABLED_KEYS)
                    ?.let { fields["pinVerificationEnabled"] = it }
                extractBooleanSettingFromContainers(containers, STRIPE_COLLECTION_ENABLED_KEYS)
                    ?.let { fields["stripePaymentCollectionEnabled"] = it }
                extractBooleanSettingFromContainers(containers, STRIPE_TAP_TO_PAY_ENABLED_KEYS)
                    ?.let { fields["stripeTapToPayEnabled"] = it }
                extractBooleanSettingFromContainers(containers, STRIPE_BLUETOOTH_READER_ENABLED_KEYS)
                    ?.let { fields["stripeBluetoothReaderEnabled"] = it }
                // Non-secret public Stripe config (strictly rejects secret/restricted keys)
                extractStringSettingFromContainers(containers, STRIPE_PUBLISHABLE_KEY_KEYS)
                    ?.takeIf { it.startsWith("pk_") }
                    ?.let { fields["stripePublishableKey"] = it }
                extractStringSettingFromContainers(containers, STRIPE_PAYMENT_LINK_ENDPOINT_KEYS)
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                    ?.let { fields["stripePaymentLinkEndpoint"] = it }
                extractStringSettingFromContainers(containers, STRIPE_TERMINAL_TOKEN_ENDPOINT_KEYS)
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                    ?.let { fields["stripeTerminalTokenEndpoint"] = it }
                extractStringSettingFromContainers(containers, STRIPE_TERMINAL_INTENT_ENDPOINT_KEYS)
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                    ?.let { fields["stripeTerminalIntentEndpoint"] = it }
                extractStringSettingFromContainers(containers, STRIPE_PAY_PORTAL_BASE_URL_KEYS)
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }
                    ?.let { fields["stripePayPortalBaseUrl"] = it }
                extractStringSettingFromContainers(containers, STRIPE_TERMINAL_LOCATION_ID_KEYS)
                    ?.takeIf { it.startsWith("tml_") }
                    ?.let { fields["stripeTerminalLocationId"] = it }
                extractStringSettingFromContainers(containers, STRIPE_MERCHANT_NAME_KEYS)
                    ?.let { fields["stripeMerchantDisplayName"] = it }
                extractStringSettingFromContainers(containers, STRIPE_CURRENCY_KEYS)
                    ?.let { fields["stripeCurrency"] = it.lowercase(Locale.US) }

                if (fields.isNotEmpty()) {
                    val prevFields = riderControlsPrevByDoc[docKey]
                    val seqMap = mutableMapOf<String, Long>()
                    fields.forEach { (fieldKey, newVal) ->
                        val compositeKey = "$docKey::$fieldKey"
                        val hadPrev = prevFields != null && prevFields.containsKey(fieldKey)
                        val prevVal = prevFields?.get(fieldKey)
                        if (hadPrev && prevVal != newVal) {
                            riderControlsFieldSeqByDoc[compositeKey] = ++riderControlsSeqCounter
                        } else if (!riderControlsFieldSeqByDoc.containsKey(compositeKey)) {
                            riderControlsFieldSeqByDoc[compositeKey] = 0L
                        }
                        seqMap[fieldKey] = riderControlsFieldSeqByDoc[compositeKey] ?: 0L
                    }
                    riderControlsPrevByDoc[docKey] = fields
                    list.add(
                        ExtractedDocControls(
                            path = docKey,
                            colPath = colPath,
                            docId = docId,
                            updatedAtMs = extractTimestampFromMap(data),
                            fields = fields,
                            seqByField = seqMap
                        )
                    )
                }
            }
            list
        }

        fun <T> resolveField(fieldKey: String, defaultVal: T): T {
            val best = extractedDocs
                .filter { it.fields.containsKey(fieldKey) }
                .sortedWith(
                    compareByDescending<ExtractedDocControls> { it.seqByField[fieldKey] ?: 0L }
                        .thenByDescending { it.updatedAtMs }
                        .thenByDescending { photoProofDocPriority(it.colPath, it.docId) }
                )
                .firstOrNull()
            @Suppress("UNCHECKED_CAST")
            return (best?.fields?.get(fieldKey) as? T) ?: defaultVal
        }

        val resolvedControls = RiderControlSettings(
            maxActiveOrders = resolveField("maxActiveOrders", 4),
            acceptTimeoutSeconds = resolveField("acceptTimeoutSeconds", 45),
            selfOrderAcceptReject = resolveField("selfOrderAcceptReject", true),
            autoAssignNearestRider = resolveField("autoAssignNearestRider", false),
            multiOrderStacking = resolveField("multiOrderStacking", true),
            inAppTurnByTurnNavigation = resolveField("inAppTurnByTurnNavigation", true),
            backgroundLiveGpsTracking = resolveField("backgroundLiveGpsTracking", true),
            showCustomerPhoneNumber = resolveField("showCustomerPhoneNumber", true),
            requirePickupPin = resolveField("requirePickupPin", false),
            requireDeliveryPin = resolveField("requireDeliveryPin", false),
            photoProofOfDelivery = resolveField("photoProofOfDelivery", false),
            instantWalletWithdrawals = resolveField("instantWalletWithdrawals", true),
            cashOnDeliveryHandling = resolveField("cashOnDeliveryHandling", true),
            riderReferralRewards = resolveField("riderReferralRewards", true),
            detailedPerOrderPayoutBreakdown = resolveField("detailedPerOrderPayoutBreakdown", true),
            peakHourSurgeBonus = resolveField("peakHourSurgeBonus", false),
            peakHourSurgeBonusEuro = resolveField("peakHourSurgeBonusEuro", 0.0),
            peakHourMultiplier = resolveField("peakHourMultiplier", 1.0),
            badWeatherDeliveryBonus = resolveField("badWeatherDeliveryBonus", false),
            badWeatherDeliveryBonusEuro = resolveField("badWeatherDeliveryBonusEuro", 0.0),
            referralRewardEuro = resolveField("referralRewardEuro", 25.0),
            riderAppSelfRegistration = resolveField("riderAppSelfRegistration", true),
            inAppShiftSlotBooking = resolveField("inAppShiftSlotBooking", true),
            inAppChatWithCustomer = true,
            inAppChatWithRestaurant = true,
            riderSupportChat247 = resolveField("riderSupportChat247", true),
            sosEmergencyPanicButton = resolveField("sosEmergencyPanicButton", true),
            busyZoneDemandHeatmap = resolveField("busyZoneDemandHeatmap", true),
            onlineOfflineDutyToggle = resolveField("onlineOfflineDutyToggle", true),
            riderAppMaintenanceMode = resolveField("riderAppMaintenanceMode", false),
            maintenanceMessage = resolveField("maintenanceMessage", ""),
            deliveryManTipsVisibleToRider = resolveField("deliveryManTipsVisibleToRider", true),
            pinVerificationEnabled = resolveField("pinVerificationEnabled", true),
            stripePaymentCollectionEnabled = resolveField("stripePaymentCollectionEnabled", true),
            stripeTapToPayEnabled = resolveField("stripeTapToPayEnabled", true),
            stripeBluetoothReaderEnabled = resolveField("stripeBluetoothReaderEnabled", true)
        )

        val resolvedStripeConfig = StripePublicConfig(
            isEnabled = resolvedControls.stripePaymentCollectionEnabled,
            publishableKey = resolveField("stripePublishableKey", ""),
            paymentLinkEndpoint = resolveField("stripePaymentLinkEndpoint", "").trim().let { raw ->
                if (raw.isBlank() ||
                    raw.contains("cloudfunctions.net", ignoreCase = true) ||
                    !raw.startsWith("https://", ignoreCase = true)
                ) {
                    StripePublicConfig.DEFAULT_CHECKOUT_SESSION_ENDPOINT
                } else {
                    raw
                }
            },
            terminalConnectionTokenEndpoint = resolveField("stripeTerminalTokenEndpoint", "").trim().let { raw ->
                if (raw.startsWith("https://", ignoreCase = true)) {
                    raw
                } else {
                    StripePaymentService.DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT
                }
            },
            terminalPaymentIntentEndpoint = resolveField("stripeTerminalIntentEndpoint", "").trim().let { raw ->
                if (raw.startsWith("https://", ignoreCase = true)) {
                    raw
                } else {
                    StripePaymentService.DEFAULT_TERMINAL_PAYMENT_INTENT_ENDPOINT
                }
            },
            payPortalBaseUrl = resolveField("stripePayPortalBaseUrl", ""),
            terminalLocationId = resolveField("stripeTerminalLocationId", "").trim().let { raw ->
                if (raw.startsWith("tml_")) {
                    raw
                } else {
                    StripePaymentService.DEFAULT_TERMINAL_LOCATION_ID
                }
            },
            merchantDisplayName = resolveField("stripeMerchantDisplayName", "Food Rider"),
            currency = resolveField("stripeCurrency", "eur"),
            tapToPayEnabled = resolvedControls.stripeTapToPayEnabled,
            bluetoothReaderEnabled = resolvedControls.stripeBluetoothReaderEnabled
        )
        val stripeConfigChanged = resolvedStripeConfig != currentStripePublicConfig
        val firstStripeEmission = !hasEmittedInitialStripeConfig
        if (stripeConfigChanged || firstStripeEmission) {
            currentStripePublicConfig = resolvedStripeConfig
            hasEmittedInitialStripeConfig = true
            mainHandler.post {
                stripeConfigOnUpdateCallback?.invoke(resolvedStripeConfig)
            }
        }

        val controlsChanged = resolvedControls != currentRiderControlSettings
        val firstControlsEmission = !hasEmittedInitialRiderControls
        val capacityOrDispatchChanged =
            resolvedControls.effectiveMaxActiveOrders != currentRiderControlSettings.effectiveMaxActiveOrders ||
                resolvedControls.autoAssignNearestRider != currentRiderControlSettings.autoAssignNearestRider ||
                resolvedControls.multiOrderStacking != currentRiderControlSettings.multiOrderStacking ||
                resolvedControls.cashOnDeliveryHandling != currentRiderControlSettings.cashOnDeliveryHandling ||
                resolvedControls.peakHourSurgeBonus != currentRiderControlSettings.peakHourSurgeBonus ||
                resolvedControls.peakHourSurgeBonusEuro != currentRiderControlSettings.peakHourSurgeBonusEuro ||
                resolvedControls.peakHourMultiplier != currentRiderControlSettings.peakHourMultiplier ||
                resolvedControls.badWeatherDeliveryBonus != currentRiderControlSettings.badWeatherDeliveryBonus ||
                resolvedControls.badWeatherDeliveryBonusEuro != currentRiderControlSettings.badWeatherDeliveryBonusEuro
        if (controlsChanged || firstControlsEmission) {
            currentRiderControlSettings = resolvedControls
            hasEmittedInitialRiderControls = true
            Log.i(
                TAG,
                "[RiderControls] maxActive=${resolvedControls.maxActiveOrders}, cod=${resolvedControls.cashOnDeliveryHandling}, " +
                    "surge=${resolvedControls.peakHourSurgeBonus}, weather=${resolvedControls.badWeatherDeliveryBonus}, " +
                    "selfReg=${resolvedControls.riderAppSelfRegistration}, shifts=${resolvedControls.inAppShiftSlotBooking}, " +
                    "chatC=${resolvedControls.inAppChatWithCustomer}, chatR=${resolvedControls.inAppChatWithRestaurant}, " +
                    "support=${resolvedControls.riderSupportChat247}, sos=${resolvedControls.sosEmergencyPanicButton}, " +
                    "heatmap=${resolvedControls.busyZoneDemandHeatmap}, dutyToggle=${resolvedControls.onlineOfflineDutyToggle}, " +
                    "maint=${resolvedControls.riderAppMaintenanceMode}, tipsVisible=${resolvedControls.deliveryManTipsVisibleToRider}, " +
                    "pinVer=${resolvedControls.pinVerificationEnabled}, stripe=${resolvedControls.stripePaymentCollectionEnabled}"
            )
            mainHandler.post {
                riderControlsOnUpdateCallback?.invoke(resolvedControls)
                if (capacityOrDispatchChanged) {
                    reEvaluateIncomingCallback?.invoke()
                    reEvaluateAssignedCallback?.invoke()
                }
            }
        }

        val resolvedPhotoProof = resolvedControls.photoProofOfDelivery
        val changed = resolvedPhotoProof != currentRequirePhotoProof
        val firstEmission = !hasEmittedInitialPhotoProof
        if (changed || firstEmission) {
            currentRequirePhotoProof = resolvedPhotoProof
            hasEmittedInitialPhotoProof = true
            Log.i(TAG, "[PhotoProofSetting] requirePhotoProofOfDelivery=$resolvedPhotoProof (docs=${extractedDocs.size})")
            mainHandler.post {
                photoProofOnUpdateCallback?.invoke(resolvedPhotoProof)
            }
        }
    }

    fun getCurrentStripePublicConfig(): StripePublicConfig = currentStripePublicConfig

    fun setStripePublicConfigListener(onUpdate: (StripePublicConfig) -> Unit) {
        stripeConfigOnUpdateCallback = onUpdate
        if (hasEmittedInitialStripeConfig) {
            mainHandler.post { onUpdate(currentStripePublicConfig) }
        }
    }

    fun clearStripePublicConfigListener() {
        stripeConfigOnUpdateCallback = null
    }

    fun setRiderControlSettingsListener(onUpdate: (RiderControlSettings) -> Unit) {
        riderControlsOnUpdateCallback = onUpdate
        if (hasEmittedInitialRiderControls) {
            mainHandler.post { onUpdate(currentRiderControlSettings) }
        }
    }

    fun clearRiderControlSettingsListener() {
        riderControlsOnUpdateCallback = null
    }

    fun setPhotoProofSettingListener(onUpdate: (Boolean) -> Unit) {
        photoProofOnUpdateCallback = onUpdate
        if (hasEmittedInitialPhotoProof) {
            mainHandler.post { onUpdate(currentRequirePhotoProof) }
        }
    }

    fun clearPhotoProofSettingListener() {
        photoProofOnUpdateCallback = null
    }

    fun listenToPayoutSettings(onUpdate: (RiderPayoutSettings) -> Unit = {}) {
        stopPayoutSettingsListener()
        synchronized(payoutLock) {
            payoutOnUpdateCallback = onUpdate
            PAYOUT_SETTINGS_COLLECTIONS.forEach { colPath ->
                val colRef = firestore.collection(colPath)

                // Immediate server read to avoid stale cache on startup
                colRef.get(com.google.firebase.firestore.Source.SERVER)
                    .addOnSuccessListener { snap ->
                        synchronized(payoutLock) {
                            hasFreshPayoutServerSnapshot = true
                            payoutCollectionSnapshots[colPath] = snap?.documents ?: emptyList()
                        }
                        schedulePayoutRecompute(immediate = false)
                    }
                    .addOnFailureListener { exc ->
                        val code = (exc as? com.google.firebase.firestore.FirebaseFirestoreException)?.code
                        if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE) {
                            colRef.get(com.google.firebase.firestore.Source.CACHE)
                                .addOnSuccessListener { cacheSnap ->
                                    val shouldUseCache = synchronized(payoutLock) {
                                        if (!hasFreshPayoutServerSnapshot && cacheSnap != null && !cacheSnap.isEmpty) {
                                            payoutCollectionSnapshots[colPath] = cacheSnap.documents
                                            true
                                        } else false
                                    }
                                    if (shouldUseCache) schedulePayoutRecompute(immediate = false)
                                }
                        } else {
                            Log.d(TAG, "Optional payout collection [$colPath] server read skipped: ${exc.message}")
                        }
                    }

                // Real-time snapshot listener (without MetadataChanges.INCLUDE to avoid metadata-only storms)
                val reg = colRef.addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.d(TAG, "Optional payout listener [$colPath] error: ${error.message}")
                        return@addSnapshotListener
                    }
                    if (snapshot == null) return@addSnapshotListener
                    if (snapshot.metadata.isFromCache && hasFreshPayoutServerSnapshot) {
                        return@addSnapshotListener
                    }
                    synchronized(payoutLock) {
                        if (!snapshot.metadata.isFromCache) {
                            hasFreshPayoutServerSnapshot = true
                        }
                        payoutCollectionSnapshots[colPath] = snapshot.documents
                    }
                    schedulePayoutRecompute(immediate = false)
                }
                payoutSettingListeners.add(reg)
            }
        }
    }

    fun ensurePayoutSettingsListening(onUpdate: (RiderPayoutSettings) -> Unit = {}) {
        val isEmpty = synchronized(payoutLock) {
            if (payoutSettingListeners.isNotEmpty()) {
                payoutOnUpdateCallback = onUpdate
                false
            } else {
                true
            }
        }
        if (isEmpty) {
            listenToPayoutSettings(onUpdate)
        }
    }

    fun stopPayoutSettingsListener() {
        payoutEvalJob?.cancel()
        payoutEvalJob = null
        synchronized(payoutLock) {
            payoutSettingListeners.forEach { it.remove() }
            payoutSettingListeners.clear()
            payoutCollectionSnapshots.clear()
            payoutOnUpdateCallback = null
            hasFreshPayoutServerSnapshot = false
            hasEmittedInitialPayout = false
        }
    }

    /**
     * Fetch registered restaurants from Firestore so "Restaurant Private Rider"
     * can select from a dropdown or match by restaurant code / ID.
     */
    fun fetchRestaurants(onResult: (List<RestaurantOption>) -> Unit) {
        firestore.collection(COLLECTION_RESTAURANTS)
            .get()
            .addOnSuccessListener { snapshot ->
                val list = snapshot.documents.mapNotNull { doc ->
                    val name = doc.getString("name")
                        ?: doc.getString("restaurantName")
                        ?: doc.getString("title")
                        ?: return@mapNotNull null
                    val code = doc.getString("code")
                        ?: doc.getString("restaurantCode")
                        ?: doc.getString("inviteCode")
                        ?: ""
                    val city = doc.getString("city")
                        ?: doc.getString("address")
                        ?: ""
                    RestaurantOption(
                        id = doc.id,
                        name = name,
                        code = code,
                        city = city
                    )
                }.sortedBy { it.name.lowercase() }
                onResult(list)
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Failed to load restaurants for selector: ${e.message}")
                onResult(emptyList())
            }
    }

    /**
     * Step 1a: Create Firebase Auth user (or reuse matching signed-in user on retry)
     * so subsequent Firebase Storage uploads and Firestore writes run under authenticated UID.
     */
    fun ensureAuthUserForRegistration(
        emailInput: String,
        passwordInput: String,
        onReady: (FirebaseUser) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val email = emailInput.trim()
        val password = passwordInput.trim()
        val existing = auth.currentUser
        if (existing != null && !existing.isAnonymous && existing.email.equals(email, ignoreCase = true)) {
            Log.i(TAG, "[FirebaseAuth] Reusing authenticated user UID=${existing.uid} for retry/upload")
            onReady(existing)
            return
        }

        Log.i(TAG, "[FirebaseAuth] Creating Auth user for email: $email")
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener { authResult ->
                val user = authResult.user
                if (user == null) {
                    onFailure(IllegalStateException("রেজিস্ট্রেশন হয়েছে কিন্তু ব্যবহারকারী আইডি পাওয়া যায়নি"))
                    return@addOnSuccessListener
                }
                Log.i(TAG, "[FirebaseAuth SUCCESS] User created with UID: ${user.uid}")
                onReady(user)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[FirebaseAuth ERROR] createUserWithEmailAndPassword failed: ${e.message}", e)
                onFailure(e)
            }
    }

    /**
     * Step 1b: Write ALL registration form fields + Dual-Category (isPlatformRider & restaurantId)
     * + Storage URLs + isEuCitizen into rider_requests/{uid} AND riders/{uid} using merge (NEVER stores password),
     * then send verification email.
     */
    fun saveRegistrationAndSendVerificationEmail(
        user: FirebaseUser,
        rider: RiderRegistrationData,
        uploadedDocs: UploadedRiderDocuments,
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = user.uid
        val email = user.email?.ifBlank { rider.email.trim() } ?: rider.email.trim()
        val isBicycle = rider.vehicleType.equals("Bicycle", ignoreCase = true)
        val plateToSave = if (isBicycle) "" else rider.vehicleNumber.trim()
        val licenseToSave = if (isBicycle) "" else rider.licenseNumber.trim()
        val restaurantIdToSave: String? = if (rider.isPlatformRider) {
            null
        } else {
            rider.restaurantId?.trim()?.takeIf { it.isNotBlank() }
        }

        Log.i(
            TAG,
            "[Firestore] Writing registration fields (isPlatformRider=${rider.isPlatformRider}, restaurantId=$restaurantIdToSave) to $COLLECTION_RIDER_REQUESTS/$uid & $COLLECTION_RIDERS/$uid..."
        )

        val requestData = hashMapOf<String, Any?>(
            "uid" to uid,
            "id" to uid,
            "riderId" to uid,
            "authUid" to uid,
            "fullName" to rider.fullName.trim(),
            "name" to rider.fullName.trim(),
            "riderName" to rider.fullName.trim(),
            "email" to email,
            "phone" to rider.phoneNumber.trim(),
            "mobile" to rider.phoneNumber.trim(),
            "phoneNumber" to rider.phoneNumber.trim(),
            "vehicleType" to rider.vehicleType.trim(),
            "plateNumber" to plateToSave,
            "vehicleNumber" to plateToSave,
            "licenseNumber" to licenseToSave,
            "nationalId" to rider.nidNumber.trim(),
            "nidNumber" to rider.nidNumber.trim(),
            "city" to rider.city.trim(),
            "zone" to rider.city.trim(),
            "location" to rider.city.trim(),
            "emergencyContact" to rider.emergencyContact.trim(),
            // Dual-Category Selection Fields
            "isPlatformRider" to rider.isPlatformRider,
            "restaurantId" to restaurantIdToSave,
            "riderCategory" to if (rider.isPlatformRider) "platform" else "private",
            // Italian Legal Documents & Live Selfie Verification URLs
            "isEuCitizen" to uploadedDocs.isEuCitizen,
            "selfieUrl" to uploadedDocs.selfieUrl,
            "cartaIdentitaFrontUrl" to uploadedDocs.cartaIdentitaFrontUrl,
            "cartaIdentitaBackUrl" to uploadedDocs.cartaIdentitaBackUrl,
            "permessoFrontUrl" to if (uploadedDocs.isEuCitizen) "" else uploadedDocs.permessoFrontUrl,
            "permessoBackUrl" to if (uploadedDocs.isEuCitizen) "" else uploadedDocs.permessoBackUrl,
            "simOwnershipUrl" to uploadedDocs.simOwnershipUrl,
            "patenteFrontUrl" to if (isBicycle) "" else uploadedDocs.patenteFrontUrl,
            "patenteBackUrl" to if (isBicycle) "" else uploadedDocs.patenteBackUrl,
            "workContractUrl" to if (rider.isPlatformRider) "" else uploadedDocs.workContractUrl,
            "insuranceUrl" to if (rider.isPlatformRider) "" else uploadedDocs.insuranceUrl,
            "status" to "pending",
            "approvalStatus" to "pending",
            "isApproved" to false,
            "approved" to false,
            "emailVerified" to user.isEmailVerified,
            "isOnline" to false,
            "active" to false,
            "role" to "rider",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "submittedAt" to System.currentTimeMillis()
        )

        val reqWrite = firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid)
            .set(requestData, SetOptions.merge())
        val riderWrite = firestore.collection(COLLECTION_RIDERS).document(uid)
            .set(requestData, SetOptions.merge())

        Tasks.whenAllComplete(reqWrite, riderWrite)
            .addOnSuccessListener {
                val reqExc = reqWrite.exception
                val riderExc = riderWrite.exception
                if (reqExc != null && riderExc != null) {
                    Log.e(TAG, "[Firestore ERROR] Failed both rider_requests and riders writes: ${reqExc.message}", reqExc)
                    onFailure(reqExc)
                    return@addOnSuccessListener
                }
                if (reqExc != null) {
                    Log.w(TAG, "[Firestore WARN] rider_requests write issue: ${reqExc.message}")
                }
                if (riderExc != null) {
                    Log.w(TAG, "[Firestore WARN] riders write issue: ${riderExc.message}")
                }
                Log.i(TAG, "[Firestore SUCCESS] Saved rider profile to $COLLECTION_RIDER_REQUESTS/$uid & $COLLECTION_RIDERS/$uid")
                user.sendEmailVerification()
                    .addOnSuccessListener {
                        Log.i(TAG, "[FirebaseAuth] Verification email sent to: $email")
                        onSuccess(uid)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "[FirebaseAuth] sendEmailVerification warning: ${e.message}")
                        onSuccess(uid)
                    }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[Firestore ERROR] Failed to save registration for $uid: ${e.message}", e)
                onFailure(e)
            }
    }

    /**
     * Backward-compatible wrapper.
     */
    fun createAuthUserAndSendEmail(
        rider: RiderRegistrationData,
        uploadedDocs: UploadedRiderDocuments = UploadedRiderDocuments(isEuCitizen = rider.isEuCitizen),
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        ensureAuthUserForRegistration(
            emailInput = rider.email,
            passwordInput = rider.password,
            onReady = { user ->
                saveRegistrationAndSendVerificationEmail(user, rider, uploadedDocs, onSuccess, onFailure)
            },
            onFailure = onFailure
        )
    }

    /**
     * Resend verification email to current user.
     */
    fun resendEmailVerification(
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        val user = auth.currentUser
        if (user == null) {
            onFailure("লগইন সেশন পাওয়া যায়নি। অনুগ্রহ করে আবার লগইন করুন।")
            return
        }

        user.sendEmailVerification()
            .addOnSuccessListener {
                Log.i(TAG, "[FirebaseAuth] Verification email resent to: ${user.email}")
                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[FirebaseAuth] resendEmailVerification failed: ${e.message}", e)
                val friendly = when {
                    e is FirebaseTooManyRequestsException || e.message?.contains("too-many-requests", true) == true ->
                        "অনেক বেশি অনুরোধ পাঠানো হয়েছে। অনুগ্রহ করে কিছুক্ষণ পর আবার চেষ্টা করুন।"
                    else -> e.localizedMessage ?: "ইমেইল পাঠানো সম্ভব হয়নি"
                }
                onFailure(friendly)
            }
    }

    /**
     * Check if email has been verified by reloading current user.
     */
    fun checkEmailVerified(
        onResult: (Boolean) -> Unit
    ) {
        val user = auth.currentUser
        if (user == null) {
            onResult(false)
            return
        }

        user.reload()
            .addOnSuccessListener {
                val isVerified = auth.currentUser?.isEmailVerified == true
                Log.i(TAG, "[FirebaseAuth] Reloaded user. isEmailVerified=$isVerified")
                onResult(isVerified)
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "reload user error: ${e.message}")
                onResult(auth.currentUser?.isEmailVerified == true)
            }
    }

    /**
     * 3. Update emailVerified: true in rider_requests document after email is verified:
     * NEVER stores the password.
     */
    fun saveRiderRequestAfterEmailVerified(
        rider: RiderRegistrationData,
        uploadedDocs: UploadedRiderDocuments? = null,
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val user = auth.currentUser
        val uid = user?.uid ?: rider.phoneNumber.takeLast(6)
        val email = user?.email?.ifBlank { rider.email.trim() } ?: rider.email.trim()
        val isBicycle = rider.vehicleType.equals("Bicycle", ignoreCase = true)

        Log.i(TAG, "[Firestore] Updating emailVerified: true in $COLLECTION_RIDER_REQUESTS/$uid (no password)")

        val restaurantIdToSave: String? = if (rider.isPlatformRider) {
            null
        } else {
            rider.restaurantId?.trim()?.takeIf { it.isNotBlank() }
        }

        val updateData = hashMapOf<String, Any?>(
            "uid" to uid,
            "id" to uid,
            "riderId" to uid,
            "authUid" to uid,
            "isPlatformRider" to rider.isPlatformRider,
            "restaurantId" to restaurantIdToSave,
            "riderCategory" to if (rider.isPlatformRider) "platform" else "private",
            "status" to "pending",
            "approvalStatus" to "pending",
            "isApproved" to false,
            "approved" to false,
            "emailVerified" to true,
            "isEuCitizen" to (uploadedDocs?.isEuCitizen ?: rider.isEuCitizen),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        if (rider.fullName.isNotBlank()) {
            updateData["fullName"] = rider.fullName.trim()
            updateData["name"] = rider.fullName.trim()
            updateData["riderName"] = rider.fullName.trim()
        }
        if (rider.phoneNumber.isNotBlank()) {
            updateData["phone"] = rider.phoneNumber.trim()
            updateData["mobile"] = rider.phoneNumber.trim()
            updateData["phoneNumber"] = rider.phoneNumber.trim()
        }
        if (email.isNotBlank()) {
            updateData["email"] = email
        }
        if (rider.vehicleType.isNotBlank()) {
            updateData["vehicleType"] = rider.vehicleType.trim()
        }
        if (!isBicycle && rider.vehicleNumber.isNotBlank()) {
            updateData["plateNumber"] = rider.vehicleNumber.trim()
            updateData["vehicleNumber"] = rider.vehicleNumber.trim()
        }
        if (!isBicycle && rider.licenseNumber.isNotBlank()) {
            updateData["licenseNumber"] = rider.licenseNumber.trim()
        }
        if (rider.nidNumber.isNotBlank()) {
            updateData["nationalId"] = rider.nidNumber.trim()
            updateData["nidNumber"] = rider.nidNumber.trim()
        }
        if (rider.city.isNotBlank()) {
            updateData["city"] = rider.city.trim()
            updateData["zone"] = rider.city.trim()
            updateData["location"] = rider.city.trim()
        }
        if (rider.emergencyContact.isNotBlank()) {
            updateData["emergencyContact"] = rider.emergencyContact.trim()
        }
        if (uploadedDocs != null) {
            if (uploadedDocs.selfieUrl.isNotBlank()) updateData["selfieUrl"] = uploadedDocs.selfieUrl
            if (uploadedDocs.cartaIdentitaFrontUrl.isNotBlank()) updateData["cartaIdentitaFrontUrl"] = uploadedDocs.cartaIdentitaFrontUrl
            if (uploadedDocs.cartaIdentitaBackUrl.isNotBlank()) updateData["cartaIdentitaBackUrl"] = uploadedDocs.cartaIdentitaBackUrl
            updateData["permessoFrontUrl"] = if (uploadedDocs.isEuCitizen) "" else uploadedDocs.permessoFrontUrl
            updateData["permessoBackUrl"] = if (uploadedDocs.isEuCitizen) "" else uploadedDocs.permessoBackUrl
            if (uploadedDocs.simOwnershipUrl.isNotBlank()) updateData["simOwnershipUrl"] = uploadedDocs.simOwnershipUrl
            updateData["patenteFrontUrl"] = if (isBicycle) "" else uploadedDocs.patenteFrontUrl
            updateData["patenteBackUrl"] = if (isBicycle) "" else uploadedDocs.patenteBackUrl
            updateData["workContractUrl"] = if (rider.isPlatformRider) "" else uploadedDocs.workContractUrl
            updateData["insuranceUrl"] = if (rider.isPlatformRider) "" else uploadedDocs.insuranceUrl
        }

        val reqWrite = firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid)
            .set(updateData, SetOptions.merge())
        val riderWrite = firestore.collection(COLLECTION_RIDERS).document(uid)
            .set(updateData, SetOptions.merge())

        Tasks.whenAllComplete(reqWrite, riderWrite)
            .addOnSuccessListener {
                val reqExc = reqWrite.exception
                val riderExc = riderWrite.exception
                if (reqExc != null && riderExc != null) {
                    Log.e(TAG, "[Firestore ERROR] Failed to update verified rider request: ${reqExc.message}", reqExc)
                    onFailure(reqExc)
                } else {
                    Log.i(TAG, "[Firestore SUCCESS] Updated $COLLECTION_RIDER_REQUESTS/$uid & $COLLECTION_RIDERS/$uid with emailVerified: true")
                    onSuccess(uid)
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[Firestore ERROR] Failed to update verified rider request: ${e.message}", e)
                onFailure(e)
            }
    }

    /**
     * 2. Login: signInWithEmailAndPassword.
     * After login, read riders/{auth uid}.
     * Only if isApproved is true, open the app. Otherwise show the pending approval screen.
     * The rider must never be able to set isApproved or approvalStatus from the app.
     */
    fun loginRiderWithAuth(
        emailInput: String,
        passwordInput: String,
        onSuccess: (profile: RiderProfile, isApproved: Boolean) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val email = emailInput.trim()
        val password = passwordInput.trim()

        if (email.isBlank()) {
            onFailure("দয়া করে আপনার ইমেইল লিখুন")
            return
        }
        if (password.isBlank()) {
            onFailure("দয়া করে আপনার পাসওয়ার্ড দিন")
            return
        }

        Log.i(TAG, "[FirebaseAuth] Attempting signInWithEmailAndPassword for: $email")

        auth.signInWithEmailAndPassword(email, password)
            .addOnSuccessListener { authResult ->
                val user = authResult.user
                if (user == null) {
                    onFailure("লগইন ত্রুটি: ব্যবহারকারী পাওয়া যায়নি")
                    return@addOnSuccessListener
                }
                val uid = user.uid
                Log.i(TAG, "[FirebaseAuth SUCCESS] Logged in successfully! UID: $uid. Reading $COLLECTION_RIDERS/$uid...")

                    // 4. Check if email is verified and if approved
                    user.reload().addOnCompleteListener {
                        val isEmailVerified = user.isEmailVerified
                        if (!isEmailVerified) {
                            Log.w(TAG, "Login blocked for user $uid: Email not verified")
                            auth.signOut()
                            onFailure("Waiting for admin approval (Email not verified. Please check your inbox and verify your email)")
                            return@addOnCompleteListener
                        }

                        // Check riders/{auth uid}
                        firestore.collection(COLLECTION_RIDERS).document(uid).get()
                            .addOnSuccessListener { riderDoc ->
                                val statusVal = riderDoc?.extractString("status")
                                val isApprovedInRiders = (riderDoc != null && riderDoc.exists()) && (
                                    riderDoc.extractSafeBoolean("isApproved", "approved") == true ||
                                    isStatusApprovedOrOnDuty(statusVal) ||
                                    riderDoc.extractString("approvalStatus").equals("approved", ignoreCase = true)
                                )

                                if (isApprovedInRiders && riderDoc != null) {
                                    val profile = mapDocumentToProfile(riderDoc, uid, email)
                                    Log.i(TAG, "User $uid is approved in $COLLECTION_RIDERS. Login allowed.")
                                    onSuccess(profile.copy(isApproved = true), true)
                                } else {
                                    // Check rider_requests/{auth uid}
                                    firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid).get()
                                        .addOnSuccessListener { reqDoc ->
                                            val reqStatus = reqDoc?.extractString("status")
                                            val isApprovedInRequests = (reqDoc != null && reqDoc.exists()) && (
                                                reqDoc.extractSafeBoolean("isApproved", "approved") == true ||
                                                isStatusApprovedOrOnDuty(reqStatus) ||
                                                reqDoc.extractString("approvalStatus").equals("approved", ignoreCase = true)
                                            )

                                            if (isApprovedInRequests && reqDoc != null) {
                                                val profile = mapDocumentToProfile(reqDoc, uid, email)
                                                Log.i(TAG, "User $uid is approved in $COLLECTION_RIDER_REQUESTS. Login allowed.")
                                                onSuccess(profile.copy(isApproved = true), true)
                                            } else {
                                                // Block login with clear message: "Waiting for admin approval"
                                                Log.w(TAG, "Login blocked for user $uid: Waiting for admin approval")
                                                auth.signOut()
                                                onFailure("Waiting for admin approval")
                                            }
                                        }
                                        .addOnFailureListener {
                                            auth.signOut()
                                            onFailure("Waiting for admin approval")
                                        }
                                }
                            }
                            .addOnFailureListener { e ->
                                Log.e(TAG, "Error fetching rider profile: ${e.message}", e)
                                auth.signOut()
                                onFailure("Waiting for admin approval")
                            }
                    }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[FirebaseAuth ERROR] signInWithEmailAndPassword failed: ${e.message}", e)
                val friendlyMessage = when {
                    e.message?.contains("no user record", ignoreCase = true) == true ||
                    e.message?.contains("user-not-found", ignoreCase = true) == true ->
                        "এই ইমেইলে কোনো রাইডার অ্যাকাউন্ট পাওয়া যায়নি। দয়া করে নতুন রেজিস্ট্রেশন করুন।"
                    e.message?.contains("wrong-password", ignoreCase = true) == true ||
                    e.message?.contains("invalid-credential", ignoreCase = true) == true ->
                        "ভুল ইমেইল অথবা পাসওয়ার্ড! দয়া করে সঠিক তথ্য দিন।"
                    e.message?.contains("invalid-email", ignoreCase = true) == true ->
                        "সঠিক ফরম্যাটের ইমেইল ঠিকানা দিন।"
                    e.message?.contains("network", ignoreCase = true) == true ->
                        "ইন্টারনেট সংযোগ চেক করুন।"
                    else -> e.localizedMessage ?: "লগইন করা যায়নি"
                }
                onFailure(friendlyMessage)
            }
    }

    /**
     * 3. Forgot password: Send password reset email using FirebaseAuth.
     */
    fun sendPasswordReset(
        email: String,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank()) {
            onFailure("পাসওয়ার্ড রিসেটের জন্য আপনার ইমেইল ঠিকানা লিখুন")
            return
        }

        Log.i(TAG, "[FirebaseAuth] Sending password reset email to: $cleanEmail")

        auth.sendPasswordResetEmail(cleanEmail)
            .addOnSuccessListener {
                Log.i(TAG, "[FirebaseAuth SUCCESS] Password reset email sent to $cleanEmail")
                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[FirebaseAuth ERROR] sendPasswordResetEmail failed: ${e.message}", e)
                val friendlyMessage = when {
                    e.message?.contains("user-not-found", ignoreCase = true) == true ->
                        "এই ইমেইলে কোনো অ্যাকাউন্ট পাওয়া যায়নি।"
                    e.message?.contains("invalid-email", ignoreCase = true) == true ->
                        "দয়া করে সঠিক ইমেইল ঠিকানা লিখুন।"
                    else -> e.localizedMessage ?: "পাসওয়ার্ড রিসেট ইমেইল পাঠানো সম্ভব হয়নি"
                }
                onFailure(friendlyMessage)
            }
    }

    private fun isStatusApprovedOrOnDuty(status: String?): Boolean {
        val norm = status?.trim()?.lowercase() ?: return false
        return norm == "approved" || norm == "online" || norm == "offline" || norm == "busy" || norm == "available"
    }

    /**
     * Map Firestore Document to RiderProfile WITHOUT reading or storing any password.
     */
    private fun mapDocumentToProfile(
        doc: DocumentSnapshot,
        uid: String,
        authEmail: String
    ): RiderProfile {
        val status = doc.extractString("status", "approvalStatus").ifBlank { "pending" }
        val isApproved = doc.extractSafeBoolean("isApproved", "approved") == true ||
                isStatusApprovedOrOnDuty(status) ||
                doc.extractString("approvalStatus").equals("approved", ignoreCase = true)
        val isOnline = doc.extractSafeBoolean("isOnline", "online")
            ?: status.equals("online", ignoreCase = true)

        val settledDeposits = (doc.get("settledDepositIds") as? List<*>)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { id -> id.isNotBlank() } }
            ?: emptyList()
        val usernameVal = doc.extractString("username", "userName", "riderUsername", "handle")

        val extraIds = listOfNotNull(
            doc.id,
            doc.extractString("riderId").takeIf { it.isNotBlank() },
            doc.extractString("id").takeIf { it.isNotBlank() },
            doc.extractString("uid").takeIf { it.isNotBlank() },
            doc.extractString("code").takeIf { it.isNotBlank() },
            doc.extractString("email").takeIf { it.isNotBlank() },
            usernameVal.takeIf { it.isNotBlank() },
            authEmail.takeIf { it.isNotBlank() }
        ).map { it.trim() }.filter { it.isNotBlank() }.distinct()

        val vehicleMap = doc.get("vehicle") as? Map<*, *>
        val resolvedVehicleCategory = doc.extractString(
            "vehicleCategory",
            "vehicle_category",
            "vehicleType",
            "vehicle_type",
            "category"
        ).ifBlank {
            listOf("category", "vehicleCategory", "type", "vehicleType", "name")
                .firstNotNullOfOrNull { k -> rawToCleanString(vehicleMap?.get(k)).takeIf { it.isNotBlank() } }
                .orEmpty()
        }.ifBlank { "Motorcycle" }
        val resolvedVehicleType = doc.extractString("vehicleType", "vehicle_type")
            .ifBlank { resolvedVehicleCategory }

        return RiderProfile(
            riderId = uid,
            authUid = uid,
            fullName = doc.extractString("fullName", "name").ifBlank { usernameVal.ifBlank { "Rider" } },
            username = usernameVal,
            phoneNumber = doc.extractString("phone", "phoneNumber"),
            email = doc.extractString("email").ifBlank { authEmail },
            vehicleType = resolvedVehicleType,
            vehicleCategory = resolvedVehicleCategory,
            vehicleNumber = doc.extractString("vehicleNumber", "plateNumber"),
            licenseNumber = doc.extractString("licenseNumber"),
            nidNumber = doc.extractString("nidNumber"),
            emergencyContact = doc.extractString("emergencyContact"),
            city = doc.extractString("location", "city").ifBlank { "Collesalvetti / Livorno (Italy)" },
            isPlatformRider = doc.extractSafeBoolean("isPlatformRider") ?: true,
            restaurantId = doc.extractString("restaurantId").takeIf { it.isNotBlank() },
            status = status,
            isApproved = isApproved,
            isOnline = isOnline,
            latitude = doc.extractDouble("latitude", "lat") ?: 43.5933,
            longitude = doc.extractDouble("longitude", "lng") ?: 10.4735,
            todayEarnings = doc.extractDouble("todayEarnings") ?: 0.0,
            todayDeliveries = (doc.extractDouble("todayDeliveries")?.toInt() ?: 0),
            cashInHand = doc.extractDouble("cashInHand") ?: 0.0,
            hasServerCashInHandField = doc.contains("cashInHand"),
            settledDepositIds = settledDeposits,
            emailVerified = doc.extractSafeBoolean("emailVerified") ?: true,
            isEuCitizen = doc.extractSafeBoolean("isEuCitizen") ?: false,
            selfieUrl = doc.extractString("selfieUrl"),
            cartaIdentitaFrontUrl = doc.extractString("cartaIdentitaFrontUrl"),
            cartaIdentitaBackUrl = doc.extractString("cartaIdentitaBackUrl"),
            permessoFrontUrl = doc.extractString("permessoFrontUrl"),
            permessoBackUrl = doc.extractString("permessoBackUrl"),
            simOwnershipUrl = doc.extractString("simOwnershipUrl"),
            patenteFrontUrl = doc.extractString("patenteFrontUrl"),
            patenteBackUrl = doc.extractString("patenteBackUrl"),
            workContractUrl = doc.extractString("workContractUrl"),
            insuranceUrl = doc.extractString("insuranceUrl"),
            extraRiderIds = extraIds
        )
    }

    /**
     * Real-time listener on riders/{uid} while dashboard is active so Admin updates to
     * cashInHand, todayEarnings, or profile status immediately sync to the Rider app.
     */
    fun listenToDashboardRiderProfile(
        riderId: String,
        onProfileUpdated: (RiderProfile) -> Unit
    ) {
        stopDashboardRiderProfileListener()
        val uid = riderId.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (uid.isBlank()) return
        val authEmail = auth.currentUser?.email.orEmpty()
        dashboardRiderProfileListener = firestore.collection(COLLECTION_RIDERS).document(uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.w(TAG, "Dashboard rider profile listener error: ${error.message}")
                    return@addSnapshotListener
                }
                if (snapshot != null && snapshot.exists()) {
                    runCatching {
                        val mapped = mapDocumentToProfile(snapshot, uid, authEmail)
                        mainHandler.post { onProfileUpdated(mapped) }
                    }.onFailure { t ->
                        Log.e(TAG, "Failed mapping live rider profile: ${t.message}", t)
                    }
                }
            }
    }

    fun stopDashboardRiderProfileListener() {
        dashboardRiderProfileListener?.remove()
        dashboardRiderProfileListener = null
    }

    /**
     * Real-time listener for Rider approval status.
     * Listens to riders/{auth uid} and rider_requests/{auth uid}.
     */
    fun listenToApprovalStatus(
        riderId: String,
        onStatusChange: (isApproved: Boolean, status: String) -> Unit
    ) {
        stopListening()

        val idToListen = riderId.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (idToListen.isBlank()) {
            Log.w(TAG, "Cannot listen to approval status: riderId is blank")
            return
        }

        Log.i(TAG, "[Firestore] Starting real-time approval listeners for rider '$idToListen'...")

        val checkSnapshot: (DocumentSnapshot?, String) -> Unit = { snapshot, collectionName ->
            if (snapshot != null && snapshot.exists()) {
                runCatching {
                    val status = snapshot.extractString("status", "approvalStatus").ifBlank { "pending" }
                    val isApproved = snapshot.extractSafeBoolean("isApproved", "approved") == true ||
                            isStatusApprovedOrOnDuty(status) ||
                            snapshot.extractString("approvalStatus").equals("approved", ignoreCase = true)

                    Log.i(TAG, "[Firestore $collectionName] Live Rider Status: status=$status, isApproved=$isApproved")
                    onStatusChange(isApproved, status)
                }.onFailure { t ->
                    Log.e(TAG, "Error parsing approval snapshot [$collectionName]: ${t.message}", t)
                }
            }
        }

        // 1. Listen to riders collection
        ridersListener = firestore.collection(COLLECTION_RIDERS).document(idToListen)
            .addSnapshotListener { snapshot, error ->
                if (error == null) {
                    checkSnapshot(snapshot, COLLECTION_RIDERS)
                }
            }

        // 2. Listen to rider_requests collection
        requestsListener = firestore.collection(COLLECTION_RIDER_REQUESTS).document(idToListen)
            .addSnapshotListener { snapshot, error ->
                if (error == null) {
                    checkSnapshot(snapshot, COLLECTION_RIDER_REQUESTS)
                }
            }
    }

    /**
     * Manual check for approval status across both collections with full RiderProfile.
     */
    fun checkApprovalStatus(
        riderId: String,
        onResult: (isApproved: Boolean, status: String, profile: RiderProfile?) -> Unit
    ) {
        val uid = riderId.ifBlank { auth.currentUser?.uid.orEmpty() }
        val authEmail = auth.currentUser?.email.orEmpty()
        if (uid.isBlank()) {
            onResult(false, "not_registered", null)
            return
        }

        // Check riders/{auth uid} first
        firestore.collection(COLLECTION_RIDERS).document(uid).get()
            .addOnSuccessListener { doc ->
                runCatching {
                    if (doc != null && doc.exists()) {
                        val status = doc.extractString("status", "approvalStatus").ifBlank { "pending" }
                        val isApproved = doc.extractSafeBoolean("isApproved", "approved") == true ||
                                isStatusApprovedOrOnDuty(status) ||
                                doc.extractString("approvalStatus").equals("approved", ignoreCase = true)
                        val profile = mapDocumentToProfile(doc, uid, authEmail)
                        onResult(isApproved, status, profile)
                    } else {
                        // Check rider_requests/{auth uid}
                        firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid).get()
                            .addOnSuccessListener { reqDoc ->
                                runCatching {
                                    if (reqDoc != null && reqDoc.exists()) {
                                        val status = reqDoc.extractString("status", "approvalStatus").ifBlank { "pending" }
                                        val isApproved = reqDoc.extractSafeBoolean("isApproved", "approved") == true ||
                                                isStatusApprovedOrOnDuty(status) ||
                                                reqDoc.extractString("approvalStatus").equals("approved", ignoreCase = true)
                                        val profile = mapDocumentToProfile(reqDoc, uid, authEmail)
                                        onResult(isApproved, status, profile)
                                    } else {
                                        onResult(false, "pending", null)
                                    }
                                }.onFailure { t ->
                                    Log.e(TAG, "Error parsing rider_requests approval: ${t.message}", t)
                                    onResult(false, "pending", null)
                                }
                            }
                            .addOnFailureListener {
                                onResult(false, "pending", null)
                            }
                    }
                }.onFailure { t ->
                    Log.e(TAG, "Error parsing riders approval: ${t.message}", t)
                    onResult(false, "pending", null)
                }
            }
            .addOnFailureListener {
                onResult(false, "pending", null)
            }
    }

    /**
     * Backward-compatible overload.
     */
    fun checkApprovalStatus(
        riderId: String,
        onResult: (Boolean, String) -> Unit
    ) {
        checkApprovalStatus(riderId) { isApproved, status, _ ->
            onResult(isApproved, status)
        }
    }

    /**
     * Sync rider's Online/Offline status, availability, live GPS coordinates (lat, lng),
     * and rider profile info (name, phone, uid) to Firestore `riders/{uid}` so the Restaurant App
     * immediately detects and dispatches orders to this rider.
     */
    fun syncRiderOnlineStatus(
        profile: RiderProfile,
        isOnline: Boolean,
        isAvailable: Boolean,
        lat: Double,
        lng: Double,
        forceSync: Boolean = false,
        onComplete: ((Boolean, String?) -> Unit)? = null
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            onComplete?.invoke(false, "রাইডার আইডি পাওয়া যায়নি")
            return
        }

        val riderName = profile.fullName.trim().ifBlank { "Rider" }
        val riderPhone = profile.phoneNumber.trim()
        val effectiveAvailable = isOnline && isAvailable
        val nowMs = System.currentTimeMillis()
        val presenceKey = "$uid|$isOnline|$effectiveAvailable"
        if (!forceSync && onComplete == null &&
            lastSyncedPresenceKey == presenceKey &&
            (nowMs - lastSyncedPresenceAtMs) < 15_000L
        ) {
            return
        }
        lastSyncedPresenceKey = presenceKey
        lastSyncedPresenceAtMs = nowMs

        val dutyStatus = if (isOnline) "online" else "offline"
        val availabilityLabel = when {
            !isOnline -> "offline"
            effectiveAvailable -> "online"
            else -> "busy"
        }

        val presenceData = hashMapOf<String, Any?>(
            "uid" to uid,
            "id" to uid,
            "riderId" to uid,
            "authUid" to uid,
            "name" to riderName,
            "fullName" to riderName,
            "riderName" to riderName,
            "phone" to riderPhone,
            "phoneNumber" to riderPhone,
            "mobile" to riderPhone,
            "vehicleType" to profile.vehicleType,
            "isPlatformRider" to profile.isPlatformRider,
            "restaurantId" to profile.restaurantId,
            "isOnline" to isOnline,
            "online" to isOnline,
            "active" to isOnline,
            "isAvailable" to effectiveAvailable,
            "status" to dutyStatus,
            "availabilityStatus" to availabilityLabel,
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastActive" to nowMs
        )
        if (currentRiderControlSettings.backgroundLiveGpsTracking) {
            presenceData["lat"] = lat
            presenceData["lng"] = lng
            presenceData["latitude"] = lat
            presenceData["longitude"] = lng
            presenceData["lastLocationUpdate"] = FieldValue.serverTimestamp()
        }

        Log.i(TAG, "[Firestore] Syncing rider presence ($COLLECTION_RIDERS/$uid): isOnline=$isOnline, isAvailable=$effectiveAvailable")

        firestore.collection(COLLECTION_RIDERS).document(uid)
            .set(presenceData, SetOptions.merge())
            .addOnSuccessListener {
                onComplete?.invoke(true, null)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[Firestore ERROR] Failed to sync online status on $COLLECTION_RIDERS/$uid: ${e.message}", e)
                onComplete?.invoke(false, e.localizedMessage ?: e.message)
            }

        // Mirror online flags to rider_requests/{uid} only if not known missing
        if (!riderRequestsDocMissing) {
            firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid).get()
                .addOnSuccessListener { reqDoc ->
                    if (reqDoc != null && reqDoc.exists()) {
                        val reqMirror = hashMapOf<String, Any?>(
                            "isOnline" to isOnline,
                            "online" to isOnline,
                            "isAvailable" to effectiveAvailable,
                            "availabilityStatus" to availabilityLabel,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                        if (currentRiderControlSettings.backgroundLiveGpsTracking) {
                            reqMirror["lat"] = lat
                            reqMirror["lng"] = lng
                            reqMirror["latitude"] = lat
                            reqMirror["longitude"] = lng
                            reqMirror["lastLocationUpdate"] = FieldValue.serverTimestamp()
                        }
                        firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid)
                            .set(reqMirror, SetOptions.merge())
                    } else {
                        riderRequestsDocMissing = true
                    }
                }
        }
    }

    /**
     * Update rider's live GPS coordinates in Firestore (throttled to avoid snapshot storms/ANRs).
     * Respects Admin Panel Background Live GPS Tracking toggle in real time.
     */
    fun updateLiveLocation(lat: Double, lng: Double, activeOrderIds: List<String>) {
        currentRiderLat = lat
        currentRiderLng = lng
        if (!currentRiderControlSettings.backgroundLiveGpsTracking) return
        val uid = auth.currentUser?.uid ?: return

        val nowMs = System.currentTimeMillis()
        val movedMeters = if (!lastLocWriteLat.isNaN() && !lastLocWriteLng.isNaN()) {
            distanceMetersBetween(lastLocWriteLat, lastLocWriteLng, lat, lng)
        } else {
            Double.MAX_VALUE
        }

        val shouldWriteRider = (nowMs - lastLocWriteRidersAtMs) >= 10_000L || movedMeters >= 25.0
        if (shouldWriteRider) {
            lastLocWriteRidersAtMs = nowMs
            lastLocWriteLat = lat
            lastLocWriteLng = lng
            val locData = hashMapOf<String, Any>(
                "lat" to lat,
                "lng" to lng,
                "latitude" to lat,
                "longitude" to lng,
                "lastLocationUpdate" to FieldValue.serverTimestamp(),
                "lastActive" to nowMs
            )
            firestore.collection(COLLECTION_RIDERS).document(uid)
                .set(locData, SetOptions.merge())

            if (!riderRequestsDocMissing && (nowMs - lastLocWriteReqAtMs) >= 30_000L) {
                lastLocWriteReqAtMs = nowMs
                firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid).get()
                    .addOnSuccessListener { doc ->
                        if (doc != null && doc.exists() && (doc.contains("fullName") || doc.contains("name"))) {
                            firestore.collection(COLLECTION_RIDER_REQUESTS).document(uid)
                                .set(locData, SetOptions.merge())
                        } else if (doc != null && !doc.exists()) {
                            riderRequestsDocMissing = true
                        }
                    }
            }
        }

        // Throttle active order coordinate mirroring so we don't trigger self-snapshot floods
        val cleanIds = activeOrderIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isNotEmpty() && ((nowMs - lastLocWriteOrdersAtMs) >= 12_000L || movedMeters >= 30.0)) {
            lastLocWriteOrdersAtMs = nowMs
            val riderLocMap = hashMapOf<String, Any>(
                "lat" to lat,
                "lng" to lng,
                "latitude" to lat,
                "longitude" to lng,
                "timestamp" to nowMs
            )
            val orderLocUpdate = hashMapOf<String, Any>(
                "riderLat" to lat,
                "riderLng" to lng,
                "riderLatitude" to lat,
                "riderLongitude" to lng,
                "riderLocation" to riderLocMap
            )
            cleanIds.forEach { orderId ->
                firestore.collection("orders").document(orderId)
                    .set(orderLocUpdate, SetOptions.merge())
            }
        }
    }

    fun updateLiveLocation(lat: Double, lng: Double, activeOrderId: String? = null) {
        updateLiveLocation(
            lat = lat,
            lng = lng,
            activeOrderIds = if (activeOrderId.isNullOrBlank()) emptyList() else listOf(activeOrderId)
        )
    }

    fun markOrderLocallyDeclined(orderId: String) {
        val clean = orderId.trim()
        if (clean.isNotBlank()) {
            locallyDeclinedOrderIds.add(clean)
        }
    }

    fun updateBatchContext(
        activeOrders: List<DeliveryOrder>,
        riderLat: Double,
        riderLng: Double
    ) {
        val prevIds = currentActiveBatchOrders.map { it.id }
        val nextIds = activeOrders.map { it.id }
        currentActiveBatchOrders = activeOrders
        currentRiderLat = riderLat
        currentRiderLng = riderLng
        if (isOrdersListenerActive && prevIds != nextIds) {
            reEvaluateIncomingCallback?.invoke()
        }
    }

    internal fun isValidCoordinatePair(lat: Double?, lng: Double?): Boolean {
        if (lat == null || lng == null) return false
        if (lat.isNaN() || lng.isNaN() || lat.isInfinite() || lng.isInfinite()) return false
        if (lat == 0.0 && lng == 0.0) return false
        return lat in -90.0..90.0 && lng in -180.0..180.0
    }

    private fun haversineRawKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadiusKm = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusKm * c
    }

    fun distanceMetersBetween(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        return haversineRawKm(lat1, lng1, lat2, lng2) * 1000.0
    }

    private fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val raw = haversineRawKm(lat1, lng1, lat2, lng2)
        val rounded = (raw * 10.0).roundToInt() / 10.0
        return if (raw > 0.01) rounded.coerceAtLeast(0.1) else 0.0
    }

    internal fun parseFlexibleDouble(raw: Any?): Double? {
        return when (raw) {
            is Number -> raw.toDouble().takeIf { !it.isNaN() && !it.isInfinite() }
            is String -> {
                var cleaned = raw.trim()
                    .replace("€", "")
                    .replace("$", "")
                    .replace("£", "")
                    .replace("EUR", "", ignoreCase = true)
                    .replace("km", "", ignoreCase = true)
                    .replace("mins", "", ignoreCase = true)
                    .replace("min", "", ignoreCase = true)
                    .replace(" ", "")
                    .trim()
                if (cleaned.isEmpty()) return null
                if (cleaned.contains(',') && cleaned.contains('.')) {
                    cleaned = if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
                        cleaned.replace(".", "").replace(',', '.')
                    } else {
                        cleaned.replace(",", "")
                    }
                } else if (cleaned.contains(',')) {
                    cleaned = cleaned.replace(',', '.')
                }
                cleaned.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
            }
            else -> null
        }
    }

    internal fun computeDistanceAndEta(
        explicitDistanceKm: Double?,
        explicitDistanceMeters: Double?,
        explicitEtaMinutes: Int?,
        restCoords: Pair<Double, Double>?,
        custCoords: Pair<Double, Double>?
    ): Pair<Double, Int> {
        val rawDistanceKm = when {
            explicitDistanceKm != null && explicitDistanceKm > 0.0 -> explicitDistanceKm
            explicitDistanceMeters != null && explicitDistanceMeters > 0.0 -> explicitDistanceMeters / 1000.0
            restCoords != null && custCoords != null ->
                haversineKm(restCoords.first, restCoords.second, custCoords.first, custCoords.second)
            else -> 0.0
        }
        val roundedDist = if (rawDistanceKm > 0.0) {
            ((rawDistanceKm * 10.0).roundToInt() / 10.0).coerceAtLeast(0.1)
        } else {
            0.0
        }
        val estimatedMins = when {
            explicitEtaMinutes != null && explicitEtaMinutes > 0 -> explicitEtaMinutes
            roundedDist > 0.0 -> ((roundedDist / 24.0) * 60.0).roundToInt().coerceIn(2, 85) + 5
            else -> 15
        }
        return roundedDist to estimatedMins
    }

    internal fun resolveDeliveryFees(
        explicitDeliveryFee: Double?,
        explicitRiderEarning: Double?,
        restaurantDefaultFee: Double?,
        surgeBonus: Double,
        tip: Double,
        distanceKm: Double,
        totalBill: Double,
        subtotal: Double,
        tax: Double = 0.0,
        serviceFee: Double = 0.0,
        discount: Double = 0.0
    ): Triple<Double, Double, Double> {
        fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

        val cleanSurge = surgeBonus.coerceAtLeast(0.0)
        val cleanTip = round2(tip.coerceAtLeast(0.0))
        val orderDeliveryFee = explicitDeliveryFee?.takeIf { it > 0.0 }
        val orderRiderEarning = explicitRiderEarning?.takeIf { it > 0.0 }
        val restFee = restaurantDefaultFee?.takeIf { it > 0.0 }
        val subtotalDiffFee = if (totalBill > 0.0 && subtotal > 0.0) {
            val diff = totalBill - subtotal - tax.coerceAtLeast(0.0) - serviceFee.coerceAtLeast(0.0) + discount.coerceAtLeast(0.0)
            if (diff in 0.5..15.0) round2(diff) else null
        } else {
            null
        }
        val distanceFallbackFee = if (distanceKm > 0.0) {
            round2(2.50 + (distanceKm * 0.50))
        } else {
            null
        }

        // 100% of deliveryFee and deliveryManTips belong strictly to Platform Owner Revenue.
        val platformDeliveryFee = round2(
            orderDeliveryFee
                ?: restFee
                ?: subtotalDiffFee
                ?: distanceFallbackFee
                ?: 0.0
        )

        // Riders NEVER receive deliveryFee or deliveryManTips; strip any legacy pre-summed fee/tip payout.
        val separateRiderBasePay = if (orderRiderEarning != null) {
            val matchesPlatformFee = kotlin.math.abs(orderRiderEarning - platformDeliveryFee) < 0.05
            val matchesPlatformFeePlusTip = kotlin.math.abs(orderRiderEarning - (platformDeliveryFee + cleanTip)) < 0.05
            val matchesTipOnly = cleanTip > 0.0 && kotlin.math.abs(orderRiderEarning - cleanTip) < 0.05
            val matchesOrderFee = orderDeliveryFee != null && kotlin.math.abs(orderRiderEarning - orderDeliveryFee) < 0.05
            val matchesOrderFeePlusTip = orderDeliveryFee != null && cleanTip > 0.0 &&
                kotlin.math.abs(orderRiderEarning - (orderDeliveryFee + cleanTip)) < 0.05
            if (matchesPlatformFee || matchesPlatformFeePlusTip || matchesTipOnly || matchesOrderFee || matchesOrderFeePlusTip) {
                0.0
            } else {
                orderRiderEarning
            }
        } else {
            0.0
        }

        val resolvedRiderEarnings = round2(separateRiderBasePay + cleanSurge)

        return Triple(platformDeliveryFee, resolvedRiderEarnings, cleanTip)
    }

    /**
     * Determines whether an order is eligible for platform rider broadcast.
     * - If the order explicitly sets isPlatformRiderEnabled = false -> rejected (false).
     * - If the restaurant document is available -> strictly requires restaurant.isPlatformRiderEnabled == true.
     * - Otherwise (no restaurant document found) -> strictly requires order.isPlatformRiderEnabled == true.
     */
    internal fun isOrderPlatformRiderAllowed(
        orderFlag: Boolean?,
        restaurantEnabled: Boolean?
    ): Boolean {
        if (orderFlag == false) return false
        return if (restaurantEnabled != null) {
            restaurantEnabled == true
        } else {
            orderFlag == true
        }
    }

    internal fun isOrderEligibleForRider(
        riderIsPlatform: Boolean,
        riderRestaurantId: String?,
        orderRestaurantId: String,
        orderFlag: Boolean?,
        restaurantEnabled: Boolean?
    ): Boolean {
        return if (riderIsPlatform) {
            isOrderPlatformRiderAllowed(orderFlag, restaurantEnabled)
        } else {
            val assignedRest = riderRestaurantId?.trim().orEmpty()
            assignedRest.isNotBlank() && orderRestaurantId.equals(assignedRest, ignoreCase = true)
        }
    }

    internal fun normalizeStatusKey(rawStatus: String?): String {
        return rawStatus?.trim()?.lowercase()
            ?.replace("-", "_")
            ?.replace(" ", "_")
            ?: ""
    }

    internal fun isEligibleIncomingOrderStatus(rawStatus: String?): Boolean {
        val norm = normalizeStatusKey(rawStatus)
        return norm in setOf(
            "start_cooking",
            "cooking",
            "preparing",
            "processing",
            "in_kitchen",
            "searching_rider",
            "searching",
            "dispatched",
            "food_ready",
            "order_ready",
            "kitchen_ready",
            "ready_for_pickup",
            "ready_for_handover",
            "handover",
            "handover_ready",
            "awaiting_handover",
            "waiting_for_handover",
            "ready_handover",
            "for_handover",
            "pickup_ready",
            "waiting_for_pickup",
            "waiting_pickup",
            "awaiting_pickup",
            "ready_to_pickup",
            "ready_for_delivery",
            "ready_to_deliver",
            "ready",
            "pending_rider",
            "waiting_rider",
            "rider_requested",
            "offered",
            "on_the_way"
        )
    }

    internal fun isReadyForHandoverStatus(rawStatus: String?): Boolean {
        val norm = normalizeStatusKey(rawStatus)
        return norm in setOf(
            "ready_for_handover",
            "handover",
            "handover_ready",
            "awaiting_handover",
            "waiting_for_handover",
            "ready_handover",
            "for_handover",
            "ready_for_pickup",
            "pickup_ready",
            "waiting_for_pickup",
            "waiting_pickup",
            "awaiting_pickup",
            "ready_to_pickup",
            "ready_for_delivery",
            "ready_to_deliver",
            "food_ready",
            "order_ready",
            "kitchen_ready",
            "ready"
        )
    }

    internal fun isActiveAssignedOrderStatus(rawStatus: String?): Boolean {
        val norm = normalizeStatusKey(rawStatus)
        return norm in setOf(
            "pending",
            "confirmed",
            "placed",
            "new",
            "order_placed",
            "order_confirmed",
            "restaurant_accepted",
            "order_accepted",
            "pending_rider",
            "waiting_rider",
            "rider_requested",
            "offered",
            "start_cooking",
            "cooking",
            "preparing",
            "processing",
            "in_kitchen",
            "searching_rider",
            "searching",
            "dispatched",
            "food_ready",
            "order_ready",
            "kitchen_ready",
            "ready",
            "ready_for_handover",
            "handover",
            "handover_ready",
            "awaiting_handover",
            "waiting_for_handover",
            "ready_handover",
            "for_handover",
            "ready_for_pickup",
            "pickup_ready",
            "waiting_for_pickup",
            "waiting_pickup",
            "awaiting_pickup",
            "ready_to_pickup",
            "ready_for_delivery",
            "ready_to_deliver",
            "rider_assigned",
            "assigned",
            "driver_assigned",
            "accepted",
            "at_restaurant",
            "arrived_at_restaurant",
            "picked_up",
            "out_for_delivery",
            "on_the_way",
            "in_transit",
            "arriving",
            "arriving_soon"
        )
    }

    internal fun isPickedUpOrderStatus(rawStatus: String?): Boolean {
        val norm = normalizeStatusKey(rawStatus)
        return norm in setOf(
            "picked_up",
            "out_for_delivery",
            "on_the_way",
            "in_transit"
        )
    }

    private fun rawToCleanString(raw: Any?): String {
        return when (raw) {
            null -> ""
            is String -> raw.trim()
            is Number -> raw.toLong().toString()
            is Map<*, *> -> listOf("formattedAddress", "fullAddress", "address", "street", "line1", "name", "title")
                .firstNotNullOfOrNull { k ->
                    (raw[k] as? String)?.trim()?.takeIf { it.isNotBlank() && it != "null" }
                } ?: ""
            else -> raw.toString().trim()
        }.let { if (it == "null") "" else it }
    }

    private fun DocumentSnapshot.extractString(vararg keys: String): String {
        val map = data ?: return ""
        for (key in keys) {
            val raw = map[key] ?: continue
            val value = rawToCleanString(raw)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun DocumentSnapshot.extractNestedString(parentKey: String, vararg keys: String): String {
        val map = data ?: return ""
        val nested = map[parentKey] as? Map<*, *> ?: return ""
        for (key in keys) {
            val raw = nested[key] ?: continue
            val value = rawToCleanString(raw)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private val ORDER_NESTED_CONTAINERS = listOf(
        "data", "order", "orderDetails", "details", "fulfillment",
        "delivery", "pricing", "fees", "fare", "payment",
        "summary", "totals", "billing", "breakdown", "route",
        "metrics", "metadata", "payload", "dining"
    )

    private fun DocumentSnapshot.extractStringAcrossContainers(vararg keys: String): String {
        val map = data ?: return ""
        for (key in keys) {
            val raw = map[key] ?: continue
            val value = rawToCleanString(raw)
            if (value.isNotBlank()) return value
        }
        for (container in ORDER_NESTED_CONTAINERS) {
            val nested = map[container] as? Map<*, *> ?: continue
            for (key in keys) {
                val raw = nested[key] ?: continue
                val value = rawToCleanString(raw)
                if (value.isNotBlank()) return value
            }
        }
        return ""
    }

    private fun DocumentSnapshot.extractBooleanAcrossContainers(vararg keys: String): Boolean? {
        val map = data ?: return null
        for (key in keys) {
            val raw = map[key] ?: continue
            parseToggleValue(raw)?.let { return it }
        }
        for (container in ORDER_NESTED_CONTAINERS) {
            val nested = map[container] as? Map<*, *> ?: continue
            for (key in keys) {
                val raw = nested[key] ?: continue
                parseToggleValue(raw)?.let { return it }
            }
        }
        return null
    }

    private fun DocumentSnapshot.extractSafeBoolean(vararg keys: String): Boolean? {
        val map = data ?: return null
        for (key in keys) {
            if (!map.containsKey(key)) continue
            parseToggleValue(map[key])?.let { return it }
        }
        return null
    }

    private fun DocumentSnapshot.extractDouble(vararg keys: String): Double? {
        val map = data ?: return null
        for (key in keys) {
            val raw = map[key] ?: continue
            parseFlexibleDouble(raw)?.let { return it }
        }
        return null
    }

    private fun DocumentSnapshot.extractNestedDouble(parentKey: String, vararg keys: String): Double? {
        val map = data ?: return null
        val nested = map[parentKey] as? Map<*, *> ?: return null
        for (key in keys) {
            val raw = nested[key] ?: continue
            parseFlexibleDouble(raw)?.let { return it }
        }
        return null
    }

    private fun DocumentSnapshot.extractDoubleAcrossContainers(vararg keys: String): Double? {
        val map = data ?: return null
        for (key in keys) {
            val raw = map[key] ?: continue
            parseFlexibleDouble(raw)?.let { return it }
        }
        for (container in ORDER_NESTED_CONTAINERS) {
            val nested = map[container] as? Map<*, *> ?: continue
            for (key in keys) {
                val raw = nested[key] ?: continue
                parseFlexibleDouble(raw)?.let { return it }
            }
        }
        return null
    }

    private val TERMINAL_ORDER_STATUSES = setOf(
        "delivered", "completed", "cancelled", "canceled",
        "rejected", "declined", "expired", "dismissed", "archived",
        "failed", "refunded", "void"
    )

    internal fun isTerminalOrderStatus(rawStatus: String?): Boolean {
        val norm = normalizeStatusKey(rawStatus)
        return norm in TERMINAL_ORDER_STATUSES
    }

    internal fun isChatEligibleOrderStatus(rawStatus: String?): Boolean {
        return !isTerminalOrderStatus(rawStatus)
    }

    private val CLAIMED_ORDER_STATUSES = setOf(
        "rider_assigned", "assigned", "driver_assigned", "accepted",
        "at_restaurant", "arrived_at_restaurant",
        "picked_up", "out_for_delivery", "on_the_way", "in_transit"
    )

    private fun isFastTerminalOrderDoc(doc: DocumentSnapshot, rejectClaimed: Boolean): Boolean {
        val map = doc.data ?: return true
        if (rejectClaimed && (map["riderAccepted"] == true || doc.id in locallyDeclinedOrderIds)) {
            return true
        }
        val rawStatus = extractEffectiveOrderStatus(doc).ifBlank {
            (map["orderStatus"] ?: map["status"] ?: map["order_status"] ?: map["deliveryStatus"])?.toString().orEmpty()
        }
        if (rawStatus.isNotBlank()) {
            val norm = normalizeStatusKey(rawStatus)
            if (norm in TERMINAL_ORDER_STATUSES) return true
            if (rejectClaimed && norm in CLAIMED_ORDER_STATUSES) return true
        }
        return false
    }

    private fun isOrderAssignedToRider(doc: DocumentSnapshot, riderIds: Set<String>): Boolean {
        if (riderIds.isEmpty()) return false
        val candidates = listOf(
            doc.extractString(
                "riderId", "rider_id", "assignedRiderId", "assigned_rider_id",
                "acceptedRiderId", "driverId", "riderEmail", "assignedRiderEmail"
            ),
            doc.extractNestedString("data", "riderId", "rider_id", "assignedRiderId", "assigned_rider_id"),
            doc.extractNestedString("rider", "id", "uid", "riderId", "email")
        ).map { it.trim().lowercase() }
        return candidates.any { !isBlankOrUnassigned(it) && it in riderIds }
    }

    private fun isAssignedDocActive(doc: DocumentSnapshot): Boolean {
        if (isFastTerminalOrderDoc(doc, rejectClaimed = false)) return false
        if (!isValidRealOrderDoc(doc, fromOrdersCollection = true)) return false
        val rawStatus = extractEffectiveOrderStatus(doc)
        val norm = normalizeStatusKey(rawStatus)
        if (norm in TERMINAL_ORDER_STATUSES) return false
        val riderStatusNorm = normalizeStatusKey(doc.extractString("riderStatus", "rider_status"))
        if (riderStatusNorm in TERMINAL_ORDER_STATUSES) return false
        return doc.getBoolean("riderAccepted") == true ||
            isActiveAssignedOrderStatus(rawStatus) ||
            riderStatusNorm in setOf(
                "assigned", "accepted", "at_restaurant", "arrived_at_restaurant",
                "arriving_soon", "picked_up", "out_for_delivery", "on_the_way", "in_transit"
            ) ||
            !isTerminalOrderStatus(rawStatus)
    }

    private fun extractLatLngFromRaw(raw: Any?, depth: Int = 0): Pair<Double, Double>? {
        if (raw == null || depth > 3) return null
        return when (raw) {
            is com.google.firebase.firestore.GeoPoint ->
                if (isValidCoordinatePair(raw.latitude, raw.longitude)) raw.latitude to raw.longitude else null
            is Map<*, *> -> {
                val lat = parseFlexibleDouble(raw["lat"] ?: raw["latitude"] ?: raw["Lat"] ?: raw["_latitude"])
                val lng = parseFlexibleDouble(raw["lng"] ?: raw["lon"] ?: raw["long"] ?: raw["longitude"] ?: raw["Lng"] ?: raw["_longitude"])
                if (isValidCoordinatePair(lat, lng)) {
                    lat!! to lng!!
                } else {
                    val nestedKeys = listOf("location", "coordinates", "coords", "geo", "geoPoint", "geopoint", "position", "point")
                    nestedKeys.firstNotNullOfOrNull { k -> extractLatLngFromRaw(raw[k], depth + 1) }
                }
            }
            else -> null
        }
    }

    private fun DocumentSnapshot.extractCoordPairFromFlatKeys(
        keyPairs: List<Pair<String, String>>
    ): Pair<Double, Double>? {
        for ((latKey, lngKey) in keyPairs) {
            val lat = parseFlexibleDouble(get(latKey))
            val lng = parseFlexibleDouble(get(lngKey))
            if (isValidCoordinatePair(lat, lng)) return lat!! to lng!!
        }
        for (container in listOf("data", "order", "orderDetails", "details", "pickup", "delivery", "dropoff", "destination", "restaurant", "customer", "route")) {
            val nested = get(container) as? Map<*, *> ?: continue
            for ((latKey, lngKey) in keyPairs) {
                val lat = parseFlexibleDouble(nested[latKey])
                val lng = parseFlexibleDouble(nested[lngKey])
                if (isValidCoordinatePair(lat, lng)) return lat!! to lng!!
            }
        }
        return null
    }

    private fun DocumentSnapshot.extractCoordPairFromContainers(
        containerKeys: List<String>
    ): Pair<Double, Double>? {
        for (key in containerKeys) {
            extractLatLngFromRaw(get(key))?.let { return it }
        }
        for (parent in listOf("data", "order", "orderDetails", "details", "route")) {
            val nested = get(parent) as? Map<*, *> ?: continue
            for (key in containerKeys) {
                extractLatLngFromRaw(nested[key])?.let { return it }
            }
        }
        return null
    }

    private fun extractRestaurantCoordinates(
        doc: DocumentSnapshot,
        restaurantDoc: DocumentSnapshot? = null,
        dispatchFallbackDoc: DocumentSnapshot? = null
    ): Pair<Double, Double>? {
        val flatPairs = listOf(
            "restaurantLat" to "restaurantLng",
            "restaurantLatitude" to "restaurantLongitude",
            "restaurant_lat" to "restaurant_lng",
            "pickupLat" to "pickupLng",
            "pickupLatitude" to "pickupLongitude",
            "pickup_lat" to "pickup_lng",
            "vendorLat" to "vendorLng",
            "storeLat" to "storeLng",
            "originLat" to "originLng"
        )
        val nestedContainers = listOf(
            "restaurantLocation", "restaurant_location", "restaurantCoordinates", "restaurantCoords",
            "pickupLocation", "pickup_location", "pickupCoordinates", "pickupCoords",
            "originLocation", "origin", "pickup", "restaurant"
        )
        doc.extractCoordPairFromFlatKeys(flatPairs)?.let { return it }
        doc.extractCoordPairFromContainers(nestedContainers)?.let { return it }

        if (restaurantDoc != null && restaurantDoc.exists()) {
            val restFlatPairs = flatPairs + listOf(
                "lat" to "lng",
                "latitude" to "longitude",
                "lat" to "lon",
                "latitude" to "lon"
            )
            val restContainers = listOf(
                "location", "coordinates", "coords", "geoPoint", "geopoint",
                "addressLocation", "pickupLocation", "position", "address"
            )
            restaurantDoc.extractCoordPairFromFlatKeys(restFlatPairs)?.let { return it }
            restaurantDoc.extractCoordPairFromContainers(restContainers)?.let { return it }
        }

        if (dispatchFallbackDoc != null && dispatchFallbackDoc.exists()) {
            dispatchFallbackDoc.extractCoordPairFromFlatKeys(flatPairs)?.let { return it }
            dispatchFallbackDoc.extractCoordPairFromContainers(nestedContainers)?.let { return it }
        }
        return null
    }

    private fun extractCustomerCoordinates(
        doc: DocumentSnapshot,
        dispatchFallbackDoc: DocumentSnapshot? = null,
        knownRestCoords: Pair<Double, Double>? = null
    ): Pair<Double, Double>? {
        val flatPairs = listOf(
            "customerLat" to "customerLng",
            "customerLatitude" to "customerLongitude",
            "customer_lat" to "customer_lng",
            "deliveryLat" to "deliveryLng",
            "deliveryLatitude" to "deliveryLongitude",
            "delivery_lat" to "delivery_lng",
            "dropoffLat" to "dropoffLng",
            "dropoffLatitude" to "dropoffLongitude",
            "dropoff_lat" to "dropoff_lng",
            "dropLat" to "dropLng",
            "destinationLat" to "destinationLng",
            "destLat" to "destLng",
            "userLat" to "userLng",
            "clientLat" to "clientLng",
            "shippingLat" to "shippingLng",
            "addressLat" to "addressLng"
        )
        val nestedContainers = listOf(
            "deliveryLocation", "delivery_location", "deliveryCoordinates", "deliveryCoords",
            "dropoffLocation", "dropoff_location", "dropoffCoordinates", "dropLocation",
            "customerLocation", "customer_location", "customerCoordinates", "customerCoords",
            "destinationLocation", "destination", "dropoff", "delivery",
            "deliveryAddress", "shippingAddress", "customerAddress", "addressLocation",
            "userLocation", "customer"
        )

        fun extractFromSingleDoc(source: DocumentSnapshot): Pair<Double, Double>? {
            source.extractCoordPairFromFlatKeys(flatPairs)?.let { return it }
            source.extractCoordPairFromContainers(nestedContainers)?.let { return it }
            // Fallback to generic lat/lng on order doc only if distinct from restaurant coords
            val generic = source.extractCoordPairFromFlatKeys(
                listOf("lat" to "lng", "latitude" to "longitude", "lat" to "lon")
            ) ?: source.extractCoordPairFromContainers(listOf("location", "coordinates", "coords"))
            if (generic != null && generic != knownRestCoords) return generic
            return null
        }

        extractFromSingleDoc(doc)?.let { return it }
        if (dispatchFallbackDoc != null && dispatchFallbackDoc.exists()) {
            extractFromSingleDoc(dispatchFallbackDoc)?.let { return it }
        }
        return null
    }

    private fun collectRiderIdentifiers(profile: RiderProfile): Set<String> {
        val raw = mutableListOf<String>()
        auth.currentUser?.uid?.let { raw.add(it) }
        auth.currentUser?.email?.let { raw.add(it) }
        raw.add(profile.authUid)
        raw.add(profile.riderId)
        raw.add(profile.email)
        raw.addAll(profile.extraRiderIds)
        return raw.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
    }

    private fun collectRawRiderIdentifiersForQuery(profile: RiderProfile): List<String> {
        val raw = mutableListOf<String>()
        auth.currentUser?.uid?.let { raw.add(it) }
        auth.currentUser?.email?.let { raw.add(it) }
        raw.add(profile.authUid)
        raw.add(profile.riderId)
        raw.add(profile.email)
        raw.addAll(profile.extraRiderIds)
        return raw.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(10)
    }

    private fun DocumentSnapshot.containsAnyRiderIdInArray(key: String, riderIds: Set<String>): Boolean {
        if (riderIds.isEmpty()) return false
        val list = get(key) as? List<*> ?: return false
        return list.any { entry ->
            when (entry) {
                is String -> entry.trim().lowercase() in riderIds
                is Map<*, *> -> listOf("id", "uid", "riderId", "email", "authUid").any { k ->
                    val v = entry[k]?.toString()?.trim()?.lowercase().orEmpty()
                    v.isNotBlank() && v in riderIds
                }
                else -> entry?.toString()?.trim()?.lowercase() in riderIds
            }
        }
    }

    private fun DocumentSnapshot.extractArrayStrings(key: String): List<String> {
        val list = get(key) as? List<*> ?: return emptyList()
        return list.flatMap { entry ->
            when (entry) {
                is String -> listOf(entry.trim().lowercase()).filter { it.isNotBlank() }
                is Map<*, *> -> listOf("id", "uid", "riderId", "email", "authUid").mapNotNull { k ->
                    entry[k]?.toString()?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                }
                else -> listOfNotNull(entry?.toString()?.trim()?.lowercase()?.takeIf { it.isNotBlank() })
            }
        }
    }

    private fun DocumentSnapshot.extractNestedArrayStrings(parentKey: String, key: String): List<String> {
        val nested = get(parentKey) as? Map<*, *> ?: return emptyList()
        val list = nested[key] as? List<*> ?: return emptyList()
        return list.flatMap { entry ->
            when (entry) {
                is String -> listOf(entry.trim().lowercase()).filter { it.isNotBlank() }
                is Map<*, *> -> listOf("id", "uid", "riderId", "email", "authUid").mapNotNull { k ->
                    entry[k]?.toString()?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                }
                else -> listOfNotNull(entry?.toString()?.trim()?.lowercase()?.takeIf { it.isNotBlank() })
            }
        }
    }

    private fun DocumentSnapshot.containsRiderIdInArray(key: String, uid: String): Boolean {
        if (uid.isBlank()) return false
        return containsAnyRiderIdInArray(key, setOf(uid.trim().lowercase()))
    }

    private fun isBlankOrUnassigned(value: String): Boolean {
        val norm = value.trim().lowercase()
        return norm.isBlank() || norm in setOf("unassigned", "none", "null", "undefined", "open", "n/a")
    }

    private fun extractRestaurantId(doc: DocumentSnapshot): String {
        return doc.extractString("restaurantId", "restaurant_id", "partnerId", "vendorId", "storeId", "restaurantUid", "merchantId", "restId", "branchId")
            .ifBlank { doc.extractNestedString("restaurant", "id", "uid", "restaurantId") }
            .ifBlank { doc.extractNestedString("data", "restaurantId", "restaurant_id", "partnerId", "storeId") }
    }

    private fun extractItemsSummary(doc: DocumentSnapshot): String {
        val direct = doc.extractString("itemsSummary", "items_summary", "summary", "orderSummary")
            .ifBlank { doc.extractNestedString("data", "itemsSummary", "summary") }
        if (direct.isNotBlank()) return direct
        val items = (doc.get("items") as? List<*>)
            ?: ((doc.get("data") as? Map<*, *>)?.get("items") as? List<*>)
        if (!items.isNullOrEmpty()) {
            val formatted = items.mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull entry?.toString()?.takeIf { it.isNotBlank() }
                val name = (map["name"] ?: map["title"] ?: map["itemName"])?.toString()?.trim().orEmpty()
                val qty = (map["quantity"] ?: map["qty"] ?: 1)?.toString()?.trim().orEmpty()
                if (name.isNotBlank()) "${qty}x $name" else null
            }.joinToString(", ")
            if (formatted.isNotBlank()) return formatted
        }
        return "Order Items"
    }

    private fun extractPickupPin(doc: DocumentSnapshot): String {
        val raw = doc.extractString("pickupPin", "pickup_pin", "pickupOtp", "pickupCode", "handoverPin", "pin", "otp")
            .ifBlank { doc.extractNestedString("data", "pickupPin", "pickup_pin", "pickupOtp", "pickupCode", "pin", "otp") }
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length >= 4 -> digits.take(4)
            raw.isNotBlank() -> raw
            else -> ""
        }
    }

    private fun extractDeliveryPin(doc: DocumentSnapshot): String {
        val raw = doc.extractString(
            "deliveryPin", "delivery_pin", "deliveryOtp", "delivery_otp", "deliveryCode",
            "customerPin", "customer_pin", "customerOtp", "dropoffPin", "dropOtp",
            "completionPin", "completionOtp"
        ).ifBlank {
            doc.extractNestedString(
                "data", "deliveryPin", "delivery_pin", "deliveryOtp",
                "customerPin", "customerOtp", "dropoffPin", "completionPin"
            )
        }
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length >= 4 -> digits.take(4)
            raw.isNotBlank() -> raw
            else -> ""
        }
    }

    private fun extractZoneName(
        doc: DocumentSnapshot,
        restaurantDoc: DocumentSnapshot? = null,
        dispatchFallbackDoc: DocumentSnapshot? = null
    ): String {
        val orderZone = doc.extractStringAcrossContainers(
            "deliveryZone", "delivery_zone", "deliveryZoneName", "delivery_zone_name",
            "zoneName", "zone_name", "zone", "customerZone", "destinationZone", "dropoffZone",
            "area", "areaName", "neighborhood", "district", "suburb", "sector", "province", "provincia"
        )
            .ifBlank { doc.extractNestedString("deliveryLocation", "zone", "zoneName", "area", "district", "suburb", "province") }
            .ifBlank { doc.extractNestedString("deliveryAddress", "zone", "zoneName", "area", "district", "suburb", "province") }
            .ifBlank { doc.extractNestedString("shippingAddress", "zone", "zoneName", "area", "district", "suburb", "province") }
            .ifBlank { doc.extractNestedString("customer", "zone", "zoneName", "area", "district", "suburb", "province") }
            .ifBlank { doc.extractNestedString("customerDetails", "zone", "zoneName", "area", "province") }
            .ifBlank { doc.extractNestedString("customerInfo", "zone", "zoneName", "area", "province") }
            .ifBlank {
                dispatchFallbackDoc?.extractStringAcrossContainers(
                    "deliveryZone", "delivery_zone", "zoneName", "zone_name", "zone",
                    "area", "areaName", "district", "province", "provincia"
                ).orEmpty()
            }
        if (orderZone.isNotBlank()) return orderZone

        // Only consider restaurant zone (not generic restaurant city) when the order itself didn't declare customer locality
        val orderHasCustomerCityOrAddr = extractCityName(doc, restaurantDoc = null, dispatchFallbackDoc = dispatchFallbackDoc).isNotBlank() ||
            doc.extractString("customerAddress", "deliveryAddress", "dropoffAddress").isNotBlank()
        if (!orderHasCustomerCityOrAddr) {
            val restZone = restaurantDoc?.extractStringAcrossContainers(
                "zoneName", "zone_name", "zone", "deliveryZone", "area", "district", "province", "provincia"
            ).orEmpty()
            if (restZone.isNotBlank()) return restZone
        }
        return ""
    }

    private fun extractCityName(
        doc: DocumentSnapshot,
        restaurantDoc: DocumentSnapshot? = null,
        dispatchFallbackDoc: DocumentSnapshot? = null
    ): String {
        return doc.extractStringAcrossContainers(
            "deliveryCity", "delivery_city", "customerCity", "customer_city",
            "city", "cityName", "city_name",
            "town", "locality", "municipality", "comune"
        )
            .ifBlank { doc.extractNestedString("deliveryLocation", "city", "cityName", "town", "locality", "comune") }
            .ifBlank { doc.extractNestedString("customer", "city", "cityName", "town", "locality") }
            .ifBlank { doc.extractNestedString("shippingAddress", "city", "town", "locality") }
            .ifBlank { doc.extractNestedString("deliveryAddress", "city", "town", "locality") }
            .ifBlank { doc.extractNestedString("customerDetails", "city", "town", "locality") }
            .ifBlank {
                dispatchFallbackDoc?.extractStringAcrossContainers(
                    "deliveryCity", "customerCity", "city", "cityName", "town", "locality"
                ).orEmpty()
            }
            .ifBlank {
                if (doc.extractString("customerAddress", "deliveryAddress", "dropoffAddress").isBlank()) {
                    doc.extractStringAcrossContainers("restaurantCity", "restaurant_city")
                        .ifBlank { doc.extractNestedString("restaurant", "city", "cityName", "town") }
                        .ifBlank { restaurantDoc?.extractStringAcrossContainers("city", "cityName", "city_name", "town", "locality", "comune").orEmpty() }
                } else {
                    ""
                }
            }
    }

    private fun extractRestaurantZoneOrCity(restaurantDoc: DocumentSnapshot?): String {
        if (restaurantDoc == null || !restaurantDoc.exists()) return ""
        return restaurantDoc.extractStringAcrossContainers(
            "zoneName", "zone_name", "zone", "deliveryZone", "area", "district",
            "city", "cityName", "city_name", "town", "locality", "comune", "province"
        )
    }

    private fun extractCountryName(
        doc: DocumentSnapshot,
        restaurantDoc: DocumentSnapshot? = null,
        dispatchFallbackDoc: DocumentSnapshot? = null
    ): String {
        return doc.extractStringAcrossContainers(
            "country", "countryName", "country_name", "countryCode", "country_code",
            "customerCountry", "customer_country", "deliveryCountry", "restaurantCountry", "nation"
        )
            .ifBlank { doc.extractNestedString("deliveryLocation", "country", "countryName", "countryCode") }
            .ifBlank { doc.extractNestedString("customer", "country", "countryName", "countryCode") }
            .ifBlank { doc.extractNestedString("shippingAddress", "country", "countryCode") }
            .ifBlank { doc.extractNestedString("restaurant", "country", "countryName", "countryCode") }
            .ifBlank { restaurantDoc?.extractStringAcrossContainers("country", "countryName", "countryCode", "nation").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractStringAcrossContainers("country", "countryName", "countryCode", "customerCountry", "restaurantCountry").orEmpty() }
    }

    private fun extractEffectiveOrderStatus(doc: DocumentSnapshot): String {
        return doc.extractString("orderStatus", "order_status", "status", "dispatchStatus", "deliveryStatus", "riderDispatchStatus")
            .ifBlank { doc.extractNestedString("data", "orderStatus", "order_status", "status", "dispatchStatus") }
    }

    private fun extractDocTimestampMillis(doc: DocumentSnapshot): Long {
        val keys = listOf("dispatchedAt", "updatedAt", "createdAt", "sentAt", "timestamp", "submittedAt")
        for (key in keys) {
            val raw = doc.get(key) ?: continue
            val millis = when (raw) {
                is com.google.firebase.Timestamp -> raw.toDate().time
                is Number -> raw.toLong()
                else -> null
            }
            if (millis != null && millis > 0L) return millis
        }
        return 0L
    }

    internal fun isNonDeliveryOrderType(rawType: String?): Boolean {
        val norm = normalizeStatusKey(rawType)
        if (norm.isBlank()) return false
        val exactNonDelivery = setOf(
            "dine_in",
            "dinein",
            "dine",
            "take_away",
            "takeaway",
            "take_out",
            "takeout",
            "pickup",
            "pick_up",
            "self_pickup",
            "selfpickup",
            "self_collect",
            "collect",
            "collection",
            "table",
            "table_service",
            "eat_in",
            "eatin",
            "in_store",
            "instore",
            "counter",
            "walk_in",
            "walkin",
            "curbside",
            "drive_thru",
            "drivethru",
            "asporto",
            "ritiro",
            "ritiro_in_sede",
            "tavolo",
            "al_tavolo",
            "consumazione_al_tavolo",
            "on_premise",
            "pos",
            "kiosk"
        )
        if (norm in exactNonDelivery) return true
        val substringMarkers = listOf(
            "take_away",
            "takeaway",
            "take_out",
            "takeout",
            "dine_in",
            "dinein",
            "self_pickup",
            "selfpickup",
            "self_collect",
            "table_service",
            "eat_in",
            "in_store",
            "walk_in",
            "curbside",
            "asporto",
            "tavolo",
            "ritiro"
        )
        return substringMarkers.any { norm.contains(it) }
    }

    internal fun isExplicitDeliveryOrderType(rawType: String?): Boolean {
        val norm = normalizeStatusKey(rawType)
        if (norm.isBlank() || isNonDeliveryOrderType(norm)) return false
        if (norm.contains("non_delivery") || norm.contains("no_delivery")) return false
        return norm in setOf(
            "delivery",
            "home_delivery",
            "rider_delivery",
            "door_delivery",
            "standard_delivery",
            "express_delivery",
            "food_delivery",
            "courier_delivery",
            "platform_delivery",
            "consegna",
            "consegna_a_domicilio",
            "a_domicilio",
            "domicilio"
        ) || norm.contains("delivery") || norm.contains("consegna") || norm.contains("domicilio")
    }

    private fun isTakeAwayOrDineIn(doc: DocumentSnapshot): Boolean {
        val nonDeliveryBooleanKeys = arrayOf(
            "isPickup", "is_pickup", "pickupOnly", "pickup_only",
            "isTakeaway", "isTakeAway", "is_takeaway", "is_take_away",
            "takeAway", "takeaway", "take_away", "takeOut", "take_out",
            "isTakeOut", "is_take_out",
            "isDineIn", "is_dine_in", "dineIn", "dine_in", "dinein",
            "isTableOrder", "is_table_order", "eatIn", "eat_in",
            "inStore", "in_store", "isSelfPickup", "is_self_pickup",
            "selfPickup", "self_pickup", "isCollection", "collectionOnly"
        )
        if (doc.extractBooleanAcrossContainers(*nonDeliveryBooleanKeys) == true) {
            return true
        }

        val deliveryBooleanKeys = arrayOf(
            "isDelivery", "is_delivery", "requiresDelivery",
            "requires_delivery", "needsRider", "needs_rider", "deliveryRequired"
        )
        if (doc.extractBooleanAcrossContainers(*deliveryBooleanKeys) == false) {
            return true
        }

        val orderTypeKeys = listOf(
            "orderType", "order_type", "deliveryType", "delivery_type",
            "fulfillmentType", "fulfillment_type", "fulfillment",
            "serviceType", "service_type", "service",
            "deliveryMode", "delivery_mode", "orderMode", "order_mode",
            "diningOption", "dining_option", "diningMode", "consumptionType",
            "channel", "orderChannel", "method", "type", "mode"
        )
        for (key in orderTypeKeys) {
            val rawType = doc.extractStringAcrossContainers(key)
            if (rawType.isNotBlank() && isNonDeliveryOrderType(rawType)) {
                return true
            }
        }

        val tableMarker = doc.extractStringAcrossContainers(
            "tableNumber", "table_number", "tableId", "table_id",
            "tableName", "table_name", "tableNo", "table_no", "table"
        ).lowercase()
        if (tableMarker.isNotBlank() && tableMarker !in setOf("0", "none", "null", "n/a", "false")) {
            return true
        }

        return false
    }

    private fun isGenuineDeliveryOrder(doc: DocumentSnapshot, fallbackDoc: DocumentSnapshot? = null): Boolean {
        if (isTakeAwayOrDineIn(doc)) return false
        if (fallbackDoc != null && isTakeAwayOrDineIn(fallbackDoc)) return false

        val fulfillmentKeys = arrayOf(
            "orderType", "order_type", "deliveryType", "delivery_type",
            "fulfillmentType", "fulfillment_type", "fulfillment",
            "serviceType", "service_type", "deliveryMode", "delivery_mode",
            "orderMode", "order_mode", "diningOption", "dining_option", "diningMode"
        )
        val explicitTypes = listOfNotNull(doc, fallbackDoc).mapNotNull { d ->
            d.extractStringAcrossContainers(*fulfillmentKeys).takeIf { it.isNotBlank() }
        }
        if (explicitTypes.isNotEmpty()) {
            return explicitTypes.any { isExplicitDeliveryOrderType(it) } &&
                explicitTypes.none { isNonDeliveryOrderType(it) }
        }

        // If no explicit orderType/fulfillmentType field is present, verify positive delivery evidence
        val docs = listOfNotNull(doc, fallbackDoc)
        val hasPositiveDeliveryFlag = docs.any { d ->
            d.extractBooleanAcrossContainers("isDelivery", "is_delivery", "requiresDelivery", "needsRider") == true
        }
        val hasDeliveryAddress = docs.any { d ->
            d.extractStringAcrossContainers(
                "customerAddress", "customer_address", "deliveryAddress", "delivery_address",
                "dropoffAddress", "dropAddress", "shippingAddress", "userAddress", "clientAddress", "fullAddress"
            ).isNotBlank() ||
                d.extractNestedString("deliveryLocation", "address", "formattedAddress", "street").isNotBlank()
        }
        val hasCustomerCoords = extractCustomerCoordinates(doc, fallbackDoc) != null
        val hasExplicitDeliveryFee = docs.any { d ->
            (d.extractDoubleAcrossContainers(
                "deliveryFee", "delivery_fee", "deliveryCharge", "riderPayout",
                "deliveryPayout", "riderFee", "riderEarnings"
            ) ?: 0.0) > 0.0
        }

        return hasPositiveDeliveryFlag || hasDeliveryAddress || hasCustomerCoords || hasExplicitDeliveryFee
    }

    private fun isDemoOrTestDoc(doc: DocumentSnapshot): Boolean {
        if (doc.extractSafeBoolean("isDemo", "isTest", "test", "demo") == true) {
            return true
        }
        val idUpper = doc.id.uppercase()
        if (idUpper.startsWith("ORD-TEST-") || idUpper.startsWith("SIM-") || idUpper.startsWith("DEMO-")) {
            return true
        }
        val orderNumUpper = doc.extractString("orderNumber", "order_number", "orderCode", "code")
            .ifBlank { doc.extractNestedString("data", "orderNumber", "orderCode") }
            .uppercase()
        return orderNumUpper == "#IT-8914" || orderNumUpper == "#IT-7842"
    }

    private fun isRiderSignupApplicationDoc(doc: DocumentSnapshot): Boolean {
        val hasOrderMarkers = doc.extractString("orderId", "order_id", "relatedOrderId", "orderNumber", "order_number", "orderCode").isNotBlank() ||
            doc.extractString("customerAddress", "customer_address", "deliveryAddress", "delivery_address", "dropoffAddress", "pickupAddress").isNotBlank() ||
            doc.extractNestedString("data", "orderId", "orderNumber").isNotBlank()
        if (hasOrderMarkers) return false
        return doc.contains("approvalStatus") ||
            doc.contains("vehicleType") ||
            doc.contains("emailVerified") ||
            doc.contains("cartaIdentitaFrontUrl") ||
            doc.extractString("role").equals("rider", ignoreCase = true)
    }

    private fun hasRealRestaurantAndCustomerInfo(doc: DocumentSnapshot, fallbackDoc: DocumentSnapshot? = null): Boolean {
        val docs = listOfNotNull(doc, fallbackDoc)
        val hasRestaurantOrOrderRef = docs.any { d ->
            extractRestaurantId(d).isNotBlank() ||
                d.extractString(
                    "restaurantName", "restaurant_name", "merchantName", "storeName",
                    "vendorName", "partnerName", "branchName", "orderNumber", "order_number", "orderCode", "orderId"
                ).isNotBlank() ||
                d.extractNestedString("restaurant", "name", "title").isNotBlank() ||
                d.extractNestedString("data", "restaurantName", "restaurantId", "orderNumber", "orderId").isNotBlank()
        }
        val hasCustomerOrOrderPayload = docs.any { d ->
            d.extractString(
                "customerAddress", "customer_address", "deliveryAddress", "delivery_address", "dropoffAddress", "dropAddress",
                "address", "shippingAddress", "userAddress", "clientAddress", "fullAddress",
                "customerName", "customer_name", "clientName", "userName", "recipientName",
                "customerPhone", "customer_phone", "clientPhone", "userPhone", "customerId", "userId",
                "orderNumber", "order_number", "orderCode"
            ).isNotBlank() ||
                d.extractNestedString("deliveryLocation", "address", "formattedAddress", "street").isNotBlank() ||
                d.extractNestedString("customer", "address", "name", "phone").isNotBlank() ||
                d.extractNestedString("user", "address", "name", "phone").isNotBlank() ||
                d.extractNestedString("customerInfo", "address", "name", "phone").isNotBlank() ||
                d.extractNestedString("customerDetails", "address", "name", "phone").isNotBlank() ||
                d.extractNestedString("delivery", "address", "street").isNotBlank() ||
                d.extractNestedString("destination", "address", "street").isNotBlank() ||
                d.extractNestedString("dropoff", "address", "street").isNotBlank() ||
                d.extractNestedString("shippingAddress", "address", "street").isNotBlank() ||
                d.extractNestedString("data", "customerAddress", "deliveryAddress", "customerName").isNotBlank() ||
                d.extractDouble("customerLat", "dropoffLat", "deliveryLat", "totalBill", "totalAmount", "total", "grandTotal", "totalPrice", "subtotal", "amount", "deliveryFee") != null ||
                (d.get("items") as? List<*>)?.isNotEmpty() == true ||
                (d.get("cart") as? List<*>)?.isNotEmpty() == true
        }
        return hasRestaurantOrOrderRef && hasCustomerOrOrderPayload
    }

    private fun isValidRealOrderDoc(
        doc: DocumentSnapshot,
        fallbackDoc: DocumentSnapshot? = null,
        fromOrdersCollection: Boolean = false
    ): Boolean {
        if (!doc.exists()) return false
        if (isDemoOrTestDoc(doc)) return false
        if (fallbackDoc != null && isDemoOrTestDoc(fallbackDoc)) return false
        if (!isGenuineDeliveryOrder(doc, fallbackDoc)) return false
        if (fromOrdersCollection) return true
        return hasRealRestaurantAndCustomerInfo(doc, fallbackDoc)
    }

    private fun buildDeliveryOrder(
        doc: DocumentSnapshot,
        restaurantId: String,
        restaurantDoc: DocumentSnapshot? = null,
        dispatchFallbackDoc: DocumentSnapshot? = null,
        sourceDispatchCollection: String? = null,
        sourceDispatchDocId: String? = null,
        overrideOrderId: String? = null
    ): DeliveryOrder {
        val orderId = overrideOrderId?.takeIf { it.isNotBlank() } ?: doc.id
        val orderNumber = doc.extractString("orderNumber", "order_number", "orderCode", "code", "displayId")
            .ifBlank { doc.extractNestedString("data", "orderNumber", "orderCode", "code") }
            .ifBlank { dispatchFallbackDoc?.extractString("orderNumber", "order_number", "orderCode", "code", "displayId").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractNestedString("data", "orderNumber", "orderCode").orEmpty() }
            .ifBlank { "#${orderId.take(8).uppercase()}" }

        val restaurantName = doc.extractString("restaurantName", "restaurant_name", "merchantName", "storeName", "vendorName", "partnerName", "branchName")
            .ifBlank { doc.extractNestedString("restaurant", "name", "title") }
            .ifBlank { doc.extractNestedString("data", "restaurantName", "storeName") }
            .ifBlank { restaurantDoc?.extractString("name", "restaurantName", "businessName", "title").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractString("restaurantName", "restaurant_name", "merchantName", "storeName", "partnerName").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractNestedString("data", "restaurantName").orEmpty() }
            .ifBlank { if (restaurantId.isNotBlank()) "Restaurant ${restaurantId.take(6)}" else "Restaurant" }

        val restaurantAddress = doc.extractString("restaurantAddress", "restaurant_address", "pickupAddress", "pickup_address", "merchantAddress", "storeAddress")
            .ifBlank { doc.extractNestedString("restaurant", "address", "streetAddress") }
            .ifBlank { doc.extractNestedString("data", "restaurantAddress", "pickupAddress") }
            .ifBlank { restaurantDoc?.extractString("address", "streetAddress", "location").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractString("restaurantAddress", "pickupAddress").orEmpty() }

        val restaurantPhone = doc.extractString("restaurantPhone", "restaurant_phone", "pickupPhone", "merchantPhone", "storePhone")
            .ifBlank { doc.extractNestedString("restaurant", "phone", "phoneNumber") }
            .ifBlank { restaurantDoc?.extractString("phone", "phoneNumber", "contactPhone").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractString("restaurantPhone", "pickupPhone").orEmpty() }

        val customerName = doc.extractString("customerName", "customer_name", "clientName", "userName", "recipientName")
            .ifBlank { doc.extractNestedString("customer", "name", "fullName") }
            .ifBlank { doc.extractNestedString("user", "name", "fullName") }
            .ifBlank { doc.extractNestedString("customerInfo", "name", "fullName") }
            .ifBlank { doc.extractNestedString("customerDetails", "name", "fullName") }
            .ifBlank { doc.extractNestedString("data", "customerName", "clientName") }
            .ifBlank { dispatchFallbackDoc?.extractString("customerName", "customer_name", "clientName", "recipientName").orEmpty() }
            .ifBlank { "Customer" }

        val customerPhone = doc.extractString("customerPhone", "customer_phone", "clientPhone", "userPhone", "recipientPhone", "phone")
            .ifBlank { doc.extractNestedString("customer", "phone", "phoneNumber") }
            .ifBlank { doc.extractNestedString("user", "phone", "phoneNumber") }
            .ifBlank { doc.extractNestedString("customerInfo", "phone", "phoneNumber") }
            .ifBlank { doc.extractNestedString("data", "customerPhone", "phone") }
            .ifBlank { dispatchFallbackDoc?.extractString("customerPhone", "customer_phone", "clientPhone").orEmpty() }

        val customerAddress = doc.extractString(
            "customerAddress", "customer_address", "deliveryAddress", "delivery_address", "dropoffAddress", "dropAddress",
            "address", "shippingAddress", "userAddress", "clientAddress", "fullAddress"
        )
            .ifBlank { doc.extractNestedString("deliveryLocation", "address", "formattedAddress", "street") }
            .ifBlank { doc.extractNestedString("customer", "address", "street") }
            .ifBlank { doc.extractNestedString("user", "address", "street") }
            .ifBlank { doc.extractNestedString("customerInfo", "address") }
            .ifBlank { doc.extractNestedString("customerDetails", "address") }
            .ifBlank { doc.extractNestedString("delivery", "address", "street") }
            .ifBlank { doc.extractNestedString("destination", "address", "street") }
            .ifBlank { doc.extractNestedString("dropoff", "address", "street") }
            .ifBlank { doc.extractNestedString("shippingAddress", "address", "street") }
            .ifBlank { doc.extractNestedString("data", "customerAddress", "deliveryAddress", "address") }
            .ifBlank { dispatchFallbackDoc?.extractString("customerAddress", "customer_address", "deliveryAddress", "delivery_address", "dropoffAddress", "address").orEmpty() }
            .ifBlank { dispatchFallbackDoc?.extractNestedString("deliveryLocation", "address").orEmpty() }

        val customerNote = doc.extractString("customerNote", "deliveryNote", "notes", "instructions", "note")
            .ifBlank { dispatchFallbackDoc?.extractString("customerNote", "deliveryNote", "note").orEmpty() }

        val realRestCoords = extractRestaurantCoordinates(doc, restaurantDoc, dispatchFallbackDoc)
        val realCustCoords = extractCustomerCoordinates(doc, dispatchFallbackDoc, knownRestCoords = realRestCoords)

        val restLat = realRestCoords?.first ?: 43.5933
        val restLng = realRestCoords?.second ?: 10.4735
        val custLat = realCustCoords?.first ?: 43.5850
        val custLng = realCustCoords?.second ?: 10.4850

        val explicitDistanceKm = doc.extractDoubleAcrossContainers(
            "distanceKm", "distance_km", "distance", "estimatedDistanceKm",
            "estimated_distance_km", "estimatedDistance", "deliveryDistanceKm",
            "delivery_distance_km", "deliveryDistance", "routeDistanceKm", "routeDistance",
            "tripDistanceKm", "km"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers(
            "distanceKm", "distance_km", "distance", "estimatedDistanceKm", "deliveryDistanceKm"
        )
        val explicitDistanceMeters = doc.extractDoubleAcrossContainers(
            "distanceMeters", "distance_meters", "distanceInMeters"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers("distanceMeters", "distance_meters")
        val explicitEtaMins = (doc.extractDoubleAcrossContainers(
            "estimatedMinutes", "estimated_minutes", "etaMinutes", "eta_minutes",
            "eta", "estimatedDeliveryMinutes", "estimatedDeliveryTime", "deliveryTimeMinutes",
            "durationMinutes", "duration_minutes", "estimatedDuration", "travelMinutes", "estimatedTime"
        )?.toInt() ?: dispatchFallbackDoc?.extractDoubleAcrossContainers(
            "estimatedMinutes", "etaMinutes", "eta", "durationMinutes"
        )?.toInt())

        val (distanceKm, estimatedMins) = computeDistanceAndEta(
            explicitDistanceKm = explicitDistanceKm,
            explicitDistanceMeters = explicitDistanceMeters,
            explicitEtaMinutes = explicitEtaMins,
            restCoords = realRestCoords,
            custCoords = realCustCoords
        )

        val explicitDeliveryFee = doc.extractDoubleAcrossContainers(
            "deliveryFee", "delivery_fee", "deliveryCharge", "delivery_charge",
            "shippingFee", "shipping_fee", "serviceDeliveryFee", "transportFee",
            "riderDeliveryFee", "deliveryCost", "delivery_cost", "fee"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers(
            "deliveryFee", "delivery_fee", "deliveryCharge", "shippingFee", "fee"
        )
        val explicitRiderEarning = doc.extractDoubleAcrossContainers(
            "riderPayout", "rider_payout", "deliveryPayout", "delivery_payout",
            "riderFee", "rider_fee", "riderEarnings", "rider_earnings",
            "riderEarning", "rider_earning", "riderShare", "rider_share",
            "riderCommission", "courierFee", "courierPayout", "courierEarnings",
            "driverPayout", "driverFee", "driverEarnings", "payout", "earning", "earnings"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers(
            "riderPayout", "deliveryPayout", "riderFee", "riderEarnings", "riderEarning", "payout"
        )
        val restaurantDefaultFee = restaurantDoc?.extractDoubleAcrossContainers(
            "deliveryFee", "delivery_fee", "deliveryCharge", "baseDeliveryFee",
            "defaultDeliveryFee"
        )
        val surgeBonus = doc.extractDoubleAcrossContainers(
            "surgeBonus", "surge_bonus", "bonus", "riderBonus", "rider_bonus", "peakBonus", "incentive"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers("surgeBonus", "bonus", "riderBonus") ?: 0.0
        val rawDocTip = doc.extractDoubleAcrossContainers(
            "deliveryManTips", "delivery_man_tips", "deliveryManTip", "delivery_man_tip",
            "deliveryTips", "delivery_tips", "tip", "riderTip", "rider_tip",
            "tipAmount", "tip_amount", "driverTip", "gratuity", "tipEuro"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers(
            "deliveryManTips", "delivery_man_tips", "deliveryManTip",
            "tip", "riderTip", "tipAmount", "tipEuro"
        ) ?: 0.0

        val stripePaymentUrl = doc.extractStringAcrossContainers(
            "stripePaymentUrl", "paymentLinkUrl", "checkoutUrl", "stripeCheckoutUrl", "paymentUrl"
        ).ifBlank {
            dispatchFallbackDoc?.extractStringAcrossContainers(
                "stripePaymentUrl", "paymentLinkUrl", "checkoutUrl", "stripeCheckoutUrl"
            ).orEmpty()
        }
        val stripePaymentLinkId = doc.extractStringAcrossContainers("stripePaymentLinkId", "paymentLinkId")
        val stripeCheckoutSessionId = doc.extractStringAcrossContainers("stripeCheckoutSessionId", "checkoutSessionId", "sessionId")
        val stripePaymentIntentId = doc.extractStringAcrossContainers("stripePaymentIntentId", "paymentIntentId")
        val paymentChannelRaw = doc.extractStringAcrossContainers("paymentChannel", "collectionChannel", "paidVia")
            .ifBlank { dispatchFallbackDoc?.extractStringAcrossContainers("paymentChannel", "collectionChannel").orEmpty() }
        val paymentStatusRaw = doc.extractStringAcrossContainers("paymentStatus", "payment_status", "stripePaymentStatus", "checkoutStatus")
            .ifBlank { dispatchFallbackDoc?.extractStringAcrossContainers("paymentStatus", "stripePaymentStatus").orEmpty() }
        val isStripePaid = extractDocIsStripePaid(doc, dispatchFallbackDoc)
        val normalizedPaymentStatus = if (isStripePaid) {
            "PAID"
        } else {
            paymentStatusRaw.trim().uppercase(Locale.US).ifBlank {
                if (doc.extractSafeBoolean("isBankPaid", "isPaid") == true) "PAID" else "PENDING"
            }
        }
        val isCod = isDocCashOnDelivery(doc, dispatchFallbackDoc) && !isStripePaid
        val isBankPaid = !isCod || isStripePaid || doc.extractSafeBoolean("isBankPaid", "isPaid") == true
        val paymentType = if (isCod) "CASH_ON_DELIVERY" else "BANK_PAID"

        val totalBill = doc.extractDoubleAcrossContainers(
            "totalBill", "totalAmount", "grandTotal", "total", "amount", "orderTotal", "codAmount", "totalPrice"
        ) ?: dispatchFallbackDoc?.extractDoubleAcrossContainers("totalBill", "totalAmount", "total", "codAmount") ?: 0.0
        val stripePaidAmount = doc.extractDoubleAcrossContainers("stripePaidAmountEuro", "paidAmountEuro")
            ?: if (isStripePaid) totalBill else 0.0
        val stripePaidAtMs = extractTimestampMillis(doc, "stripePaidAtMillis", "paidAt")
        val subtotal = doc.extractDoubleAcrossContainers(
            "subtotal", "subTotal", "sub_total", "itemsTotal", "foodTotal", "orderSubtotal"
        ) ?: 0.0
        val tax = doc.extractDoubleAcrossContainers("tax", "vat", "taxAmount") ?: 0.0
        val serviceFee = doc.extractDoubleAcrossContainers("serviceFee", "service_fee", "platformFee") ?: 0.0
        val discount = doc.extractDoubleAcrossContainers("discount", "discountAmount", "promoDiscount") ?: 0.0
        val collectAmount = if (isCod) totalBill else 0.0

        val zoneName = extractZoneName(doc, restaurantDoc, dispatchFallbackDoc)
        val cityName = extractCityName(doc, restaurantDoc, dispatchFallbackDoc)
        val countryName = extractCountryName(doc, restaurantDoc, dispatchFallbackDoc)
        val restaurantZoneOrCity = extractRestaurantZoneOrCity(restaurantDoc)

        val rawStatus = extractEffectiveOrderStatus(doc)
            .ifBlank { dispatchFallbackDoc?.let { extractEffectiveOrderStatus(it) }.orEmpty() }
            .ifBlank { "dispatched" }

        val (platformDeliveryFee, fallbackRiderEarnings, platformTips) = resolveDeliveryFees(
            explicitDeliveryFee = explicitDeliveryFee,
            explicitRiderEarning = explicitRiderEarning,
            restaurantDefaultFee = restaurantDefaultFee,
            surgeBonus = surgeBonus,
            tip = rawDocTip,
            distanceKm = distanceKm,
            totalBill = totalBill,
            subtotal = subtotal,
            tax = tax,
            serviceFee = serviceFee,
            discount = discount
        )
        val platformOwnerRevenue = ((platformDeliveryFee + platformTips) * 100.0).roundToInt() / 100.0

        val payoutResolution = resolveConfiguredRiderPayoutDetail(
            settings = currentRiderPayoutSettings,
            zoneName = zoneName,
            city = cityName,
            country = countryName,
            restaurantAddress = restaurantAddress,
            customerAddress = customerAddress,
            distanceKm = distanceKm,
            restaurantZoneOrCity = restaurantZoneOrCity,
            vehicleCategory = currentListeningProfile.effectiveVehicleCategory
        )
        val configuredPayout = payoutResolution.totalEuro
        val matchedZoneLabel = payoutResolution.matchedZoneLabel
        val savedConfiguredPayout = doc.extractDoubleAcrossContainers("configuredRiderPayoutEuro")
        val statusNormForPayout = normalizeStatusKey(rawStatus)
        val isDeliveredOrCompleted = statusNormForPayout in setOf("delivered", "completed")
        val baseRiderEarnings = when {
            isDeliveredOrCompleted && savedConfiguredPayout != null && savedConfiguredPayout > 0.0 ->
                ((savedConfiguredPayout * 100.0).roundToInt() / 100.0)
            configuredPayout > 0.0 -> configuredPayout
            savedConfiguredPayout != null && savedConfiguredPayout > 0.0 ->
                ((savedConfiguredPayout * 100.0).roundToInt() / 100.0)
            else -> fallbackRiderEarnings
        }
        val (appliedSurgeBonus, appliedWeatherBonus) = if (isDeliveredOrCompleted && savedConfiguredPayout != null && savedConfiguredPayout > 0.0) {
            0.0 to 0.0
        } else {
            computeControlBonusesEuro(currentRiderControlSettings, baseRiderEarnings)
        }
        val riderEarnings = (((baseRiderEarnings + appliedSurgeBonus + appliedWeatherBonus) * 100.0).roundToInt() / 100.0)
        val effectiveMatchedZone = if (configuredPayout > 0.0) {
            matchedZoneLabel
        } else {
            matchedZoneLabel.ifBlank {
                doc.extractStringAcrossContainers("riderPayoutZoneMatched")
            }
        }
        val displayZoneName = zoneName.ifBlank { effectiveMatchedZone }.ifBlank { cityName }

        val itemsSummary = extractItemsSummary(doc).let {
            if (it == "Order Items" && dispatchFallbackDoc != null) extractItemsSummary(dispatchFallbackDoc) else it
        }

        val pin = extractPickupPin(doc).ifBlank {
            dispatchFallbackDoc?.let { extractPickupPin(it) }.orEmpty()
        }
        val deliveryPin = extractDeliveryPin(doc).ifBlank {
            dispatchFallbackDoc?.let { extractDeliveryPin(it) }.orEmpty()
        }

        val pickupDistanceKm = if (isValidCoordinatePair(currentRiderLat, currentRiderLng) &&
            realRestCoords != null
        ) {
            haversineKm(currentRiderLat, currentRiderLng, realRestCoords.first, realRestCoords.second)
        } else {
            null
        }

        val activeBatch = currentActiveBatchOrders.filter { it.id != orderId }
        val isSameRestaurantBatch = activeBatch.any {
            (restaurantId.isNotBlank() && it.restaurantId.equals(restaurantId, ignoreCase = true)) ||
                (restaurantName.isNotBlank() && it.restaurantName.equals(restaurantName, ignoreCase = true))
        }
        val isSameZoneBatch = zoneName.isNotBlank() && activeBatch.any {
            it.zoneName.isNotBlank() && it.zoneName.equals(zoneName, ignoreCase = true)
        }
        val minDistToActiveKm = activeBatch.mapNotNull { active ->
            val candidates = listOfNotNull(
                if (isValidCoordinatePair(active.restaurantLat, active.restaurantLng) && realRestCoords != null) {
                    haversineKm(active.restaurantLat, active.restaurantLng, realRestCoords.first, realRestCoords.second)
                } else null,
                if (isValidCoordinatePair(active.customerLat, active.customerLng) && realCustCoords != null) {
                    haversineKm(active.customerLat, active.customerLng, realCustCoords.first, realCustCoords.second)
                } else null,
                if (isValidCoordinatePair(active.customerLat, active.customerLng) && realRestCoords != null) {
                    haversineKm(active.customerLat, active.customerLng, realRestCoords.first, realRestCoords.second)
                } else null
            )
            candidates.minOrNull()
        }.minOrNull()

        val effectiveNearbyKm = minDistToActiveKm ?: pickupDistanceKm
        val isNearbyBatch = activeBatch.isNotEmpty() && effectiveNearbyKm != null && effectiveNearbyKm <= 3.5

        val batchMatchLabel = when {
            activeBatch.isEmpty() -> ""
            isSameRestaurantBatch -> "একই রেস্তোরাঁ • ব্যাচ ম্যাচ"
            isSameZoneBatch -> "একই জোন: $zoneName"
            isNearbyBatch -> "কাছাকাছি অর্ডার (${String.format(Locale.US, "%.1f", effectiveNearbyKm ?: 0.0)} km)"
            effectiveNearbyKm != null -> "দূরত্ব ~${String.format(Locale.US, "%.1f", effectiveNearbyKm)} km"
            else -> ""
        }

        val arrivedMillis = extractTimestampMillis(doc, "arrivedAtRestaurantMillis", "arrivedAtRestaurantAt")
            .takeIf { it > 0L }
            ?: dispatchFallbackDoc?.let { extractTimestampMillis(it, "arrivedAtRestaurantMillis", "arrivedAtRestaurantAt") }
            ?: 0L
        val waitedSec = doc.extractDoubleAcrossContainers("restaurantWaitingSeconds", "waitingSeconds")?.toLong()?.coerceAtLeast(0L) ?: 0L
        val arrivingNotified = (doc.extractSafeBoolean("arrivingSoon") == true) ||
            extractTimestampMillis(doc, "arrivingSoonAtMillis", "arrivingSoonAt") > 0L
        val arrivingAtMillis = extractTimestampMillis(doc, "arrivingSoonAtMillis", "arrivingSoonAt")
        val podUrl = doc.extractString("deliveryPhotoUrl", "proofOfDeliveryUrl", "podUrl")
            .ifBlank { dispatchFallbackDoc?.extractString("deliveryPhotoUrl", "proofOfDeliveryUrl").orEmpty() }
        val (requestedDeliveryTime, isScheduledDeliveryTime) = extractRequestedDeliveryTime(doc, dispatchFallbackDoc)

        return DeliveryOrder(
            id = orderId,
            orderNumber = orderNumber,
            restaurantId = restaurantId,
            restaurantName = restaurantName,
            restaurantAddress = restaurantAddress,
            restaurantPhone = restaurantPhone,
            restaurantLat = restLat,
            restaurantLng = restLng,
            customerName = customerName,
            customerPhone = customerPhone,
            customerAddress = customerAddress,
            customerNote = customerNote,
            customerLat = custLat,
            customerLng = custLng,
            distanceKm = distanceKm,
            estimatedMinutes = estimatedMins,
            riderEarningsEuro = riderEarnings,
            riderBasePayoutEuro = payoutResolution.basePayoutEuro,
            riderPerKmRateEuro = payoutResolution.perKmRateEuro,
            riderVehicleExtraPerKmEuro = payoutResolution.vehicleExtraPerKmEuro,
            riderVehicleCategory = payoutResolution.vehicleCategoryLabel,
            riderIncludedKm = payoutResolution.includedDistanceKm,
            surgeBonusAppliedEuro = appliedSurgeBonus,
            badWeatherBonusAppliedEuro = appliedWeatherBonus,
            platformDeliveryFeeEuro = platformDeliveryFee,
            platformTipsEuro = platformTips,
            platformOwnerRevenueEuro = platformOwnerRevenue,
            isBankPaidToRestaurant = isBankPaid,
            paymentType = paymentType,
            totalBillEuro = collectAmount,
            orderAmountEuro = totalBill,
            paymentStatus = normalizedPaymentStatus,
            paymentChannel = paymentChannelRaw.ifBlank { if (isCod) "COD" else "ONLINE" },
            isStripePaid = isStripePaid,
            stripePaymentUrl = stripePaymentUrl,
            stripePaymentLinkId = stripePaymentLinkId,
            stripeCheckoutSessionId = stripeCheckoutSessionId,
            stripePaymentIntentId = stripePaymentIntentId,
            stripePaidAmountEuro = stripePaidAmount,
            stripePaidAtMillis = stripePaidAtMs,
            itemsSummary = itemsSummary,
            status = rawStatus,
            isPlatformRiderEnabled = doc.extractSafeBoolean("isPlatformRiderEnabled")
                ?: restaurantDoc?.extractSafeBoolean("isPlatformRiderEnabled")
                ?: true,
            pickupPin = pin,
            deliveryPin = deliveryPin,
            zoneName = displayZoneName,
            cityName = cityName,
            countryName = countryName,
            matchedPayoutZoneLabel = effectiveMatchedZone,
            pickupDistanceKm = pickupDistanceKm,
            isSameRestaurantBatch = isSameRestaurantBatch,
            isSameZoneBatch = isSameZoneBatch,
            isNearbyBatch = isNearbyBatch,
            batchMatchLabel = batchMatchLabel,
            sourceDispatchCollection = sourceDispatchCollection,
            sourceDispatchDocId = sourceDispatchDocId,
            arrivedAtRestaurantMillis = arrivedMillis,
            restaurantWaitingSeconds = waitedSec,
            arrivingSoonNotified = arrivingNotified,
            arrivingSoonAtMillis = arrivingAtMillis,
            deliveryPhotoUrl = podUrl,
            requestedDeliveryTime = requestedDeliveryTime,
            isScheduledDeliveryTime = isScheduledDeliveryTime
        )
    }

    private fun formatSlotFromRaw(raw: Any?): String {
        if (raw == null) return ""
        return when (raw) {
            is com.google.firebase.Timestamp -> formatDeliveryEpochMillis(raw.toDate().time)
            is Number -> {
                val n = raw.toLong()
                if (n > 1_000_000_000_000L) {
                    formatDeliveryEpochMillis(n)
                } else if (n in 1_000_000_000L..9_999_999_999L) {
                    formatDeliveryEpochMillis(n * 1000L)
                } else {
                    ""
                }
            }
            is Map<*, *> -> {
                val explicitLabel = listOf("label", "display", "title", "text", "formatted", "value", "slotLabel", "slot")
                    .firstNotNullOfOrNull { k ->
                        rawToCleanString(raw[k]).takeIf { it.isNotBlank() }
                    }.orEmpty()
                if (explicitLabel.isNotBlank()) {
                    explicitLabel
                } else {
                    val start = listOf("startTime", "start", "from", "open", "begin")
                        .firstNotNullOfOrNull { k -> rawToCleanString(raw[k]).takeIf { it.isNotBlank() } }.orEmpty()
                    val end = listOf("endTime", "end", "to", "close", "finish")
                        .firstNotNullOfOrNull { k -> rawToCleanString(raw[k]).takeIf { it.isNotBlank() } }.orEmpty()
                    val date = listOf("date", "day", "scheduledDate", "deliveryDate")
                        .firstNotNullOfOrNull { k -> rawToCleanString(raw[k]).takeIf { it.isNotBlank() } }.orEmpty()
                    val singleTime = listOf("time", "scheduledTime", "requestedTime")
                        .firstNotNullOfOrNull { k -> rawToCleanString(raw[k]).takeIf { it.isNotBlank() } }.orEmpty()
                    val timePart = when {
                        start.isNotBlank() && end.isNotBlank() -> "$start - $end"
                        start.isNotBlank() -> start
                        singleTime.isNotBlank() -> singleTime
                        else -> ""
                    }
                    when {
                        date.isNotBlank() && timePart.isNotBlank() -> "$date, $timePart"
                        timePart.isNotBlank() -> timePart
                        else -> ""
                    }
                }
            }
            is String -> raw.trim().takeIf {
                it.isNotBlank() && it.lowercase() !in setOf("null", "undefined", "none", "n/a", "false")
            }.orEmpty()
            else -> ""
        }
    }

    private fun formatDeliveryEpochMillis(millis: Long): String {
        if (millis <= 0L) return ""
        return runCatching {
            val targetCal = java.util.Calendar.getInstance().apply { timeInMillis = millis }
            val nowCal = java.util.Calendar.getInstance()
            val sameDay = targetCal.get(java.util.Calendar.YEAR) == nowCal.get(java.util.Calendar.YEAR) &&
                targetCal.get(java.util.Calendar.DAY_OF_YEAR) == nowCal.get(java.util.Calendar.DAY_OF_YEAR)
            val pattern = if (sameDay) "HH:mm" else "dd MMM, HH:mm"
            java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(java.util.Date(millis))
        }.getOrDefault("")
    }

    private fun isDurationEstimateText(value: String): Boolean {
        val clean = value.trim().lowercase()
        if (clean.isBlank()) return false
        if (clean.toIntOrNull() != null) return true
        return Regex("^~?\\d+(\\s*-\\s*\\d+)?\\s*(min|mins|minute|minutes|মিনিট)$").matches(clean)
    }

    private fun isAsapDeliveryLabel(value: String): Boolean {
        val clean = value.trim().lowercase()
            .replace("(", " ")
            .replace(")", " ")
            .replace("/", " ")
            .replace("-", " ")
            .replace("_", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) return false
        val exactAsap = setOf(
            "asap",
            "as soon as possible",
            "asap as soon as possible",
            "immediate",
            "immediately",
            "now",
            "right now",
            "deliver now",
            "instant",
            "subito",
            "il prima possibile",
            "prima possibile",
            "al piu presto",
            "al più presto",
            "যত দ্রুত সম্ভব",
            "এখনই",
            "standard",
            "standard delivery"
        )
        return clean in exactAsap ||
            clean.startsWith("asap ") ||
            clean.contains("as soon as possible") ||
            clean.contains("যত দ্রুত সম্ভব")
    }

    private fun extractRequestedDeliveryTime(
        doc: DocumentSnapshot,
        dispatchFallbackDoc: DocumentSnapshot? = null
    ): Pair<String, Boolean> {
        val timeKeys = listOf(
            "requestedDeliveryTime", "requested_delivery_time",
            "preferredDeliveryTime", "preferred_delivery_time",
            "deliverySlot", "delivery_slot",
            "deliveryTimeSlot", "delivery_time_slot",
            "selectedDeliverySlot", "selected_delivery_slot",
            "selectedSlot", "selected_slot",
            "timeSlot", "time_slot",
            "scheduledDeliveryTime", "scheduled_delivery_time",
            "scheduledTime", "scheduled_time",
            "scheduledFor", "scheduled_for",
            "scheduledAt", "scheduled_at",
            "desiredDeliveryTime", "desired_delivery_time",
            "customerRequestedTime", "customer_requested_time",
            "homeDeliveryTime", "home_delivery_time",
            "deliveryWindow", "delivery_window",
            "preorderTime", "preorder_time",
            "slotLabel", "slot_label", "slot",
            "deliveryTime", "delivery_time"
        )
        val extraContainers = ORDER_NESTED_CONTAINERS + listOf("schedule", "timeSlot", "deliverySlot")

        fun extractSlotCandidate(source: DocumentSnapshot?): String {
            if (source == null || !source.exists()) return ""
            val map = source.data ?: return ""
            for (key in timeKeys) {
                val candidate = formatSlotFromRaw(map[key])
                if (candidate.isNotBlank() && !isDurationEstimateText(candidate)) {
                    return candidate
                }
            }
            for (container in extraContainers) {
                val nested = map[container] as? Map<*, *> ?: continue
                for (key in timeKeys) {
                    val candidate = formatSlotFromRaw(nested[key])
                    if (candidate.isNotBlank() && !isDurationEstimateText(candidate)) {
                        return candidate
                    }
                }
            }
            return ""
        }

        val rawCandidate = extractSlotCandidate(doc).ifBlank { extractSlotCandidate(dispatchFallbackDoc) }
        val isAsapBool = doc.extractBooleanAcrossContainers("isAsap", "isASAP", "asap", "isImmediate", "immediateDelivery")
            ?: dispatchFallbackDoc?.extractBooleanAcrossContainers("isAsap", "isASAP", "asap", "isImmediate", "immediateDelivery")
        val isScheduledBool = doc.extractBooleanAcrossContainers("isScheduled", "scheduled", "isScheduledDelivery", "is_scheduled", "isPreorder", "is_preorder")
            ?: dispatchFallbackDoc?.extractBooleanAcrossContainers("isScheduled", "scheduled", "isScheduledDelivery", "is_scheduled", "isPreorder", "is_preorder")
        val timingType = doc.extractStringAcrossContainers(
            "deliveryTimeType", "delivery_time_type", "scheduleType", "schedule_type",
            "slotType", "orderTiming", "timingType", "deliveryScheduleMode"
        ).ifBlank {
            dispatchFallbackDoc?.extractStringAcrossContainers(
                "deliveryTimeType", "delivery_time_type", "scheduleType", "slotType", "orderTiming"
            ).orEmpty()
        }.trim().lowercase()

        val separateDate = doc.extractStringAcrossContainers(
            "scheduledDate", "scheduled_date", "scheduledDeliveryDate", "deliveryDate", "preferredDate"
        ).ifBlank {
            dispatchFallbackDoc?.extractStringAcrossContainers("scheduledDate", "deliveryDate").orEmpty()
        }.trim()

        val candidateWithDate = if (
            rawCandidate.isNotBlank() &&
            !isAsapDeliveryLabel(rawCandidate) &&
            separateDate.isNotBlank() &&
            !separateDate.equals("today", ignoreCase = true) &&
            !rawCandidate.contains(separateDate, ignoreCase = true)
        ) {
            "$separateDate, $rawCandidate"
        } else {
            rawCandidate
        }

        if (candidateWithDate.isNotBlank() && isAsapDeliveryLabel(candidateWithDate)) {
            return "ASAP / As soon as possible" to false
        }

        val scheduledByMode = isScheduledBool == true ||
            timingType in setOf("scheduled", "slot", "custom", "later", "preorder", "specific", "time_slot")

        if (candidateWithDate.isNotBlank() && (scheduledByMode || isAsapBool != true)) {
            return candidateWithDate to true
        }

        if (scheduledByMode) {
            return "নির্ধারিত সময় (Scheduled)" to true
        }

        return "ASAP / As soon as possible" to false
    }

    private fun extractTimestampMillis(doc: DocumentSnapshot, vararg keys: String): Long {
        for (key in keys) {
            val millis = parseFlexibleTimestampMillis(doc.get(key))
            if (millis != null && millis > 0L) return millis
        }
        return 0L
    }

    private data class CandidateOffer(
        val orderId: String,
        val orderDoc: DocumentSnapshot,
        val dispatchDoc: DocumentSnapshot?,
        val sourceDispatchCollection: String?,
        val sourceDispatchDocId: String?,
        val isTargetedToRider: Boolean
    )

    private fun collectTargetedRiderIdsFromDoc(doc: DocumentSnapshot): List<String> {
        val arrayKeys = listOf(
            "targetRiderIds",
            "eligibleRiderIds",
            "notifiedRiderIds",
            "candidateRiderIds",
            "dispatchedRiders",
            "dispatchedRiderIds",
            "riderIds",
            "availableRiderIds"
        )
        val combined = mutableListOf<String>()
        for (key in arrayKeys) {
            combined.addAll(doc.extractArrayStrings(key))
            combined.addAll(doc.extractNestedArrayStrings("data", key))
        }
        return combined.distinct()
    }

    private fun isDocDeclinedByRider(doc: DocumentSnapshot, riderIds: Set<String>): Boolean {
        if (riderIds.isEmpty()) return false
        val lastDeclined = doc.extractString("lastDeclinedByRider").lowercase()
        if (lastDeclined.isNotBlank() && lastDeclined in riderIds) return true
        if (doc.containsAnyRiderIdInArray("rejectedBy", riderIds)) return true
        if (doc.containsAnyRiderIdInArray("declinedRiders", riderIds)) return true
        return false
    }

    private fun hasDocIncomingDispatchStatus(doc: DocumentSnapshot): Boolean {
        val statusCandidates = listOf(
            doc.extractString("status"),
            doc.extractString("orderStatus"),
            doc.extractString("order_status"),
            doc.extractString("dispatchStatus"),
            doc.extractString("deliveryStatus"),
            doc.extractString("riderDispatchStatus"),
            doc.extractString("kitchenStatus"),
            doc.extractNestedString("data", "orderStatus", "order_status", "status", "dispatchStatus")
        )
        val normCandidates = statusCandidates.map { normalizeStatusKey(it) }.filter { it.isNotBlank() }

        if (normCandidates.any {
                it in setOf(
                    "delivered", "completed", "cancelled", "canceled", "rejected",
                    "declined", "expired", "dismissed", "archived",
                    "rider_assigned", "picked_up", "out_for_delivery", "on_the_way", "in_transit"
                )
            }
        ) {
            return false
        }

        if (statusCandidates.any { isEligibleIncomingOrderStatus(it) }) {
            return true
        }
        return doc.extractSafeBoolean("dispatchedToOnlineRiders", "isDispatched", "dispatchSent") == true
    }

    private fun isOrderDocUnassignedAndNotDeclined(
        doc: DocumentSnapshot,
        riderIds: Set<String>,
        fallbackDoc: DocumentSnapshot? = null,
        fromOrdersCollection: Boolean = false
    ): Boolean {
        if (isFastTerminalOrderDoc(doc, rejectClaimed = true)) return false
        if (!isValidRealOrderDoc(doc, fallbackDoc, fromOrdersCollection = fromOrdersCollection)) return false
        if (!currentRiderControlSettings.cashOnDeliveryHandling && isDocCashOnDelivery(doc, fallbackDoc)) {
            return false
        }

        if (doc.extractSafeBoolean("riderAccepted") == true) return false
        if (!hasDocIncomingDispatchStatus(doc)) {
            val dispatchFallbackActive = fallbackDoc != null &&
                normalizeStatusKey(doc.extractString("orderStatus", "order_status", "status", "deliveryStatus")) !in setOf(
                    "delivered", "completed", "cancelled", "canceled", "rejected",
                    "rider_assigned", "assigned", "accepted", "picked_up", "out_for_delivery", "in_transit"
                )
            if (!dispatchFallbackActive) return false
        }

        val assignedRider = doc.extractString("assignedRiderId", "assigned_rider_id", "acceptedRiderId", "driverId", "assignedRiderEmail").lowercase()
        if (!isBlankOrUnassigned(assignedRider) && assignedRider !in riderIds) return false

        val riderId = doc.extractString("riderId", "rider_id", "riderEmail").lowercase()
        if (!isBlankOrUnassigned(riderId) && riderId !in riderIds) return false

        val riderStatusNorm = normalizeStatusKey(doc.extractString("riderStatus", "rider_status"))
        if (riderStatusNorm == "assigned" && isBlankOrUnassigned(riderId) && isBlankOrUnassigned(assignedRider)) {
            return false
        }
        if (riderStatusNorm == "assigned" && riderId !in riderIds && assignedRider !in riderIds) {
            return false
        }

        val singleTarget = doc.extractString("targetRiderId", "target_rider_id", "requestedRiderId", "dispatchedRiderId").lowercase()
        if (!isBlankOrUnassigned(singleTarget) && singleTarget !in riderIds) return false

        if (isDocDeclinedByRider(doc, riderIds)) return false
        if (fallbackDoc != null && isDocDeclinedByRider(fallbackDoc, riderIds)) return false
        return true
    }

    private fun isOrderDocTargetedToRider(doc: DocumentSnapshot, riderIds: Set<String>): Boolean {
        if (riderIds.isEmpty()) return false
        val directFields = listOf(
            doc.extractString("riderId"),
            doc.extractString("rider_id"),
            doc.extractString("assignedRiderId"),
            doc.extractString("assigned_rider_id"),
            doc.extractString("targetRiderId"),
            doc.extractString("requestedRiderId"),
            doc.extractString("dispatchedRiderId"),
            doc.extractString("riderEmail"),
            doc.extractString("assignedRiderEmail"),
            doc.extractString("userId"),
            doc.extractString("uid"),
            doc.extractString("recipientId"),
            doc.extractString("recipientUid"),
            doc.extractString("email"),
            doc.extractNestedString("data", "riderId", "targetRiderId", "riderEmail", "email")
        ).map { it.trim().lowercase() }.filter { !isBlankOrUnassigned(it) }

        if (directFields.any { it in riderIds }) return true
        val arrayTargets = collectTargetedRiderIdsFromDoc(doc)
        return arrayTargets.any { it in riderIds }
    }

    private fun isDispatchDocEligible(
        doc: DocumentSnapshot,
        collectionPath: String,
        riderIds: Set<String>
    ): Boolean {
        if (!doc.exists() || doc.id in locallyDeclinedOrderIds || isDemoOrTestDoc(doc) || isTakeAwayOrDineIn(doc)) return false
        if (!currentRiderControlSettings.cashOnDeliveryHandling && isDocCashOnDelivery(doc)) return false
        val targetRef = extractDispatchTargetOrderId(doc)
        if (targetRef.isNotBlank() && targetRef in locallyDeclinedOrderIds) return false
        if (collectionPath == COLLECTION_RIDER_REQUESTS && isRiderSignupApplicationDoc(doc)) return false

        val explicitFulfillment = doc.extractStringAcrossContainers(
            "orderType", "order_type", "deliveryType", "delivery_type",
            "fulfillmentType", "fulfillment_type", "fulfillment",
            "serviceType", "service_type", "deliveryMode", "delivery_mode",
            "orderMode", "order_mode", "diningOption", "dining_option", "diningMode"
        )
        if (explicitFulfillment.isNotBlank() && !isExplicitDeliveryOrderType(explicitFulfillment)) {
            return false
        }

        val isNotification = collectionPath.endsWith("notifications")
        if (isNotification) {
            val typeStr = normalizeStatusKey(
                doc.extractString("type", "notificationType", "category", "event")
                    .ifBlank { doc.extractNestedString("data", "type") }
            )
            val hasOrderRef = doc.extractString("orderId", "order_id", "relatedOrderId", "orderNumber", "order_number", "orderCode").isNotBlank() ||
                doc.extractNestedString("data", "orderId", "orderNumber").isNotBlank()
            val isDeliveryNotifType = typeStr.isBlank() ||
                typeStr.contains("order") ||
                typeStr.contains("dispatch") ||
                typeStr.contains("delivery") ||
                typeStr.contains("rider") ||
                typeStr.contains("pickup") ||
                typeStr.contains("cooking")
            if (!hasOrderRef || !isDeliveryNotifType) return false
        }

        val statusNorm = normalizeStatusKey(extractEffectiveOrderStatus(doc))
        if (statusNorm in setOf(
                "accepted", "rider_assigned", "assigned", "picked_up",
                "out_for_delivery", "rejected", "declined", "cancelled", "canceled",
                "expired", "completed", "delivered", "dismissed", "archived"
            )
        ) {
            return false
        }
        if (doc.extractSafeBoolean("handled", "dismissed") == true) return false

        val assignedRider = doc.extractString("assignedRiderId", "assigned_rider_id", "acceptedRiderId", "assignedRiderEmail").lowercase()
        if (!isBlankOrUnassigned(assignedRider) && assignedRider !in riderIds) return false

        val singleTarget = doc.extractString(
            "riderId", "rider_id", "targetRiderId", "requestedRiderId", "dispatchedRiderId",
            "riderEmail", "userId", "uid", "recipientId", "recipientUid", "email"
        ).ifBlank {
            doc.extractNestedString("data", "riderId", "targetRiderId", "riderEmail")
        }.lowercase()
        if (!isBlankOrUnassigned(singleTarget) && singleTarget !in riderIds) return false

        if (isDocDeclinedByRider(doc, riderIds)) return false
        return true
    }

    private fun extractDispatchTargetOrderId(doc: DocumentSnapshot): String {
        return doc.extractString("orderId", "order_id", "relatedOrderId", "entityId", "referenceId")
            .ifBlank { doc.extractNestedString("data", "orderId", "order_id", "id") }
            .ifBlank { doc.extractNestedString("payload", "orderId", "id") }
            .ifBlank { doc.extractNestedString("order", "id", "orderId") }
    }

    private fun extractDispatchOrderNumber(doc: DocumentSnapshot): String {
        return doc.extractString("orderNumber", "orderCode", "code", "displayId")
            .ifBlank { doc.extractNestedString("data", "orderNumber", "orderCode", "code") }
            .ifBlank { doc.extractNestedString("order", "orderNumber", "orderCode") }
    }

    /**
     * Listen strictly to REAL delivery orders in Firestore (`orders` collection real-time queries +
     * `rider_requests`, `delivery_requests`, `notifications`, and dispatch collections) for online riders
     * where a delivery order (excluding take_away and dine_in) has status `cooking`, `ready_for_handover`,
     * `preparing`, `food_ready`, `searching_rider`, `dispatched`, `processing`, or `start_cooking` and
     * `riderId` is null, empty, `"unassigned"`, or matches this rider.
     */
    fun listenToDispatchedOrders(
        riderProfile: RiderProfile = RiderProfile(),
        onOrderReceived: (DeliveryOrder) -> Unit,
        onNoEligibleOrders: () -> Unit = {},
        onListenerError: (String) -> Unit = {}
    ) {
        stopOrdersListener()
        ensurePayoutSettingsListening()
        isOrdersListenerActive = true
        currentListeningProfile = riderProfile

        val currentUid = auth.currentUser?.uid ?: riderProfile.authUid.ifBlank { riderProfile.riderId }
        val initialIdentifiers = collectRiderIdentifiers(riderProfile)
        Log.i(TAG, "[Firestore] Listening to real dispatched delivery orders (uid=$currentUid, ids=$initialIdentifiers, isPlatform=${riderProfile.isPlatformRider}, restId=${riderProfile.restaurantId})")

        var scheduleCandidateEvaluationRef: ((Boolean) -> Unit)? = null

        val emitNoEligibleIfNeeded: () -> Unit = {
            if (hadActiveIncomingOffer) {
                hadActiveIncomingOffer = false
                lastDispatchedOrderSignature = null
                mainHandler.post {
                    if (isOrdersListenerActive) {
                        activeOfferRestaurantListener?.remove()
                        activeOfferRestaurantListener = null
                        onNoEligibleOrders()
                    }
                }
            }
        }

        val finalizeCandidatesSync: (List<CandidateOffer>, Long, List<DeliveryOrder>) -> Unit = { allOffers, version, activeBatchSnapshot ->
            if (version == ordersSnapshotVersion && isOrdersListenerActive) {
                val activeIds = activeBatchSnapshot.map { it.id }.toSet()
                if (activeIds.size >= getEffectiveMaxActiveOrders()) {
                    emitNoEligibleIfNeeded()
                } else {
                    val riderLatSnap = currentRiderLat
                    val riderLngSnap = currentRiderLng
                    val scoreOfferForBatch: (CandidateOffer) -> Int = { offer ->
                        if (activeBatchSnapshot.isEmpty()) {
                            0
                        } else {
                            val restId = extractRestaurantId(offer.orderDoc).trim().substringAfterLast("/")
                            val restDoc = cachedRestaurantDocs[restId]
                            val zone = extractZoneName(offer.orderDoc, restDoc, offer.dispatchDoc)
                            val sameRest = restId.isNotBlank() && activeBatchSnapshot.any {
                                it.restaurantId.equals(restId, ignoreCase = true)
                            }
                            val sameZone = zone.isNotBlank() && activeBatchSnapshot.any {
                                it.zoneName.isNotBlank() && it.zoneName.equals(zone, ignoreCase = true)
                            }
                            val restCoords = extractRestaurantCoordinates(offer.orderDoc, restDoc, offer.dispatchDoc)
                            val custCoords = extractCustomerCoordinates(offer.orderDoc, offer.dispatchDoc, knownRestCoords = restCoords)
                            val isNear = activeBatchSnapshot.any { active ->
                                (isValidCoordinatePair(active.restaurantLat, active.restaurantLng) &&
                                    restCoords != null &&
                                    haversineKm(active.restaurantLat, active.restaurantLng, restCoords.first, restCoords.second) <= 3.5) ||
                                    (isValidCoordinatePair(active.customerLat, active.customerLng) &&
                                        custCoords != null &&
                                        haversineKm(active.customerLat, active.customerLng, custCoords.first, custCoords.second) <= 3.5) ||
                                    (isValidCoordinatePair(riderLatSnap, riderLngSnap) &&
                                        restCoords != null &&
                                        haversineKm(riderLatSnap, riderLngSnap, restCoords.first, restCoords.second) <= 4.0)
                            }
                            when {
                                sameRest -> 3
                                sameZone -> 2
                                isNear -> 1
                                else -> 0
                            }
                        }
                    }

                    val distanceForOffer: (CandidateOffer) -> Double = { offer ->
                        val restId = extractRestaurantId(offer.orderDoc).trim().substringAfterLast("/")
                        val restDoc = cachedRestaurantDocs[restId]
                        val restCoords = extractRestaurantCoordinates(offer.orderDoc, restDoc, offer.dispatchDoc)
                        if (isValidCoordinatePair(riderLatSnap, riderLngSnap) && restCoords != null) {
                            haversineKm(riderLatSnap, riderLngSnap, restCoords.first, restCoords.second)
                        } else {
                            999.0
                        }
                    }

                    val preFiltered = allOffers.filter { offer ->
                        offer.orderId !in activeIds &&
                            offer.orderId !in locallyDeclinedOrderIds &&
                            isValidRealOrderDoc(
                                doc = offer.orderDoc,
                                fallbackDoc = offer.dispatchDoc,
                                fromOrdersCollection = offer.sourceDispatchCollection == null
                            )
                    }.sortedWith(
                        compareByDescending<CandidateOffer> { it.isTargetedToRider }
                            .thenByDescending { scoreOfferForBatch(it) }
                            .thenBy { distanceForOffer(it) }
                            .thenByDescending { extractDocTimestampMillis(it.orderDoc) }
                            .thenByDescending { it.dispatchDoc?.let { d -> extractDocTimestampMillis(d) } ?: 0L }
                    )

                    if (preFiltered.isEmpty()) {
                        emitNoEligibleIfNeeded()
                    } else {
                        // Fetch only uncached restaurant docs for top candidates in the background
                        val missingRestIds = preFiltered
                            .take(6)
                            .map { offer ->
                                extractRestaurantId(offer.orderDoc).ifBlank {
                                    offer.dispatchDoc?.let { extractRestaurantId(it) }.orEmpty()
                                }.trim().substringAfterLast("/")
                            }
                            .filter { it.isNotBlank() && !cachedRestaurantDocs.containsKey(it) && !pendingRestaurantFetches.contains(it) }
                            .distinct()

                        if (missingRestIds.isNotEmpty()) {
                            pendingRestaurantFetches.addAll(missingRestIds)
                            missingRestIds.forEach { cleanRestId ->
                                firestore.collection(COLLECTION_RESTAURANTS).document(cleanRestId).get()
                                    .addOnSuccessListener { restSnap ->
                                        pendingRestaurantFetches.remove(cleanRestId)
                                        cachedRestaurantDocs[cleanRestId] = restSnap
                                        if (isOrdersListenerActive) {
                                            scheduleCandidateEvaluationRef?.invoke(false)
                                        }
                                    }
                                    .addOnFailureListener {
                                        pendingRestaurantFetches.remove(cleanRestId)
                                        cachedRestaurantDocs[cleanRestId] = null
                                    }
                            }
                        }

                        var dispatched: DeliveryOrder? = null
                        val listeningProfileSnap = currentListeningProfile
                        for (offer in preFiltered) {
                            val rawRestId = extractRestaurantId(offer.orderDoc).ifBlank {
                                offer.dispatchDoc?.let { extractRestaurantId(it) }.orEmpty()
                            }
                            val cleanRestId = rawRestId.trim().substringAfterLast("/")
                            val orderFlag = when {
                                offer.orderDoc.contains("isPlatformRiderEnabled") ->
                                    offer.orderDoc.extractSafeBoolean("isPlatformRiderEnabled")
                                offer.dispatchDoc?.contains("isPlatformRiderEnabled") == true ->
                                    offer.dispatchDoc.extractSafeBoolean("isPlatformRiderEnabled")
                                else -> null
                            }
                            val restDoc = if (cleanRestId.isNotBlank()) cachedRestaurantDocs[cleanRestId] else null
                            val restExplicitFlag = if (restDoc != null && restDoc.exists() && restDoc.contains("isPlatformRiderEnabled")) {
                                restDoc.extractSafeBoolean("isPlatformRiderEnabled")
                            } else {
                                null
                            }

                            val isExplicitAutoDispatch = offer.dispatchDoc != null ||
                                hasDocIncomingDispatchStatus(offer.orderDoc)

                            val eligibleForThisRider = when {
                                offer.isTargetedToRider -> true
                                listeningProfileSnap.isPlatformRider ->
                                    (orderFlag != false && restExplicitFlag != false) || isExplicitAutoDispatch
                                else -> {
                                    val assignedRest = listeningProfileSnap.restaurantId?.trim().orEmpty()
                                    (assignedRest.isNotBlank() && cleanRestId.equals(assignedRest, ignoreCase = true)) ||
                                        isExplicitAutoDispatch
                                }
                            }

                            if (eligibleForThisRider) {
                                dispatched = buildDeliveryOrder(
                                    doc = offer.orderDoc,
                                    restaurantId = cleanRestId.ifBlank { rawRestId },
                                    restaurantDoc = restDoc,
                                    dispatchFallbackDoc = offer.dispatchDoc,
                                    sourceDispatchCollection = offer.sourceDispatchCollection,
                                    sourceDispatchDocId = offer.sourceDispatchDocId,
                                    overrideOrderId = offer.orderId
                                )
                                break
                            }
                        }

                        if (dispatched != null) {
                            val selectedOrder = dispatched
                            val sig = "${selectedOrder.id}|${selectedOrder.status}|${selectedOrder.riderEarningsEuro}|${selectedOrder.matchedPayoutZoneLabel}|${selectedOrder.pickupPin}|${selectedOrder.isSameRestaurantBatch}|${selectedOrder.isSameZoneBatch}|${selectedOrder.distanceKm}|${selectedOrder.requestedDeliveryTime}|${selectedOrder.isScheduledDeliveryTime}"
                            hadActiveIncomingOffer = true
                            if (sig != lastDispatchedOrderSignature) {
                                lastDispatchedOrderSignature = sig
                                val cleanSelectedRestId = selectedOrder.restaurantId.trim().substringAfterLast("/")
                                val shouldListenRest = listeningProfileSnap.isPlatformRider && cleanSelectedRestId.isNotBlank()
                                mainHandler.post {
                                    if (!isOrdersListenerActive) return@post
                                    activeOfferRestaurantListener?.remove()
                                    activeOfferRestaurantListener = null
                                    if (shouldListenRest) {
                                        activeOfferRestaurantListener = firestore.collection(COLLECTION_RESTAURANTS)
                                            .document(cleanSelectedRestId)
                                            .addSnapshotListener { restSnap, restErr ->
                                                if (restErr == null && restSnap != null && restSnap.exists()) {
                                                    cachedRestaurantDocs[cleanSelectedRestId] = restSnap
                                                    if (restSnap.contains("isPlatformRiderEnabled") &&
                                                        restSnap.extractSafeBoolean("isPlatformRiderEnabled") == false &&
                                                        selectedOrder.sourceDispatchCollection == null &&
                                                        !isEligibleIncomingOrderStatus(selectedOrder.status)
                                                    ) {
                                                        Log.i(
                                                            TAG,
                                                            "Restaurant $cleanSelectedRestId disabled platform rider; dismissing order ${selectedOrder.id}"
                                                        )
                                                        hadActiveIncomingOffer = false
                                                        lastDispatchedOrderSignature = null
                                                        onNoEligibleOrders()
                                                    }
                                                }
                                            }
                                    }
                                    Log.i(TAG, "[Firestore DISPATCH] Showing incoming order offer: id=${selectedOrder.id}, number=${selectedOrder.orderNumber}, status=${selectedOrder.status}, batch=${selectedOrder.batchMatchLabel}")
                                    onOrderReceived(selectedOrder)
                                }
                            }
                        } else {
                            emitNoEligibleIfNeeded()
                        }
                    }
                }
            }
        }

        val runCandidateEvaluationOnBg: (Long) -> Unit = { version ->
            if (isOrdersListenerActive && version == ordersSnapshotVersion) {
                val ordersDocsSnapshot: List<DocumentSnapshot>
                val dispatchSnapshotMap: Map<String, List<DocumentSnapshot>>
                synchronized(evalLock) {
                    ordersDocsSnapshot = latestOrdersSnapshotDocs.toList()
                    dispatchSnapshotMap = dispatchCollectionSnapshots.mapValues { it.value.toList() }
                }
                val activeBatchSnapshot = currentActiveBatchOrders
                val riderIds = collectRiderIdentifiers(currentListeningProfile)

                val ordersById = ordersDocsSnapshot.associateBy { it.id }
                val ordersByNumber = LinkedHashMap<String, DocumentSnapshot>()
                for (orderDoc in ordersDocsSnapshot) {
                    if (isFastTerminalOrderDoc(orderDoc, rejectClaimed = true)) continue
                    val num = orderDoc.extractString("orderNumber", "orderCode", "code", "displayId")
                        .trim().removePrefix("#").lowercase()
                    if (num.isNotBlank()) ordersByNumber[num] = orderDoc
                }

                val candidateMap = linkedMapOf<String, CandidateOffer>()

                // 1. Evaluate real eligible delivery orders directly from `orders` first
                for (orderDoc in ordersDocsSnapshot) {
                    if (!isOrderDocUnassignedAndNotDeclined(orderDoc, riderIds, fromOrdersCollection = true)) continue
                    candidateMap[orderDoc.id] = CandidateOffer(
                        orderId = orderDoc.id,
                        orderDoc = orderDoc,
                        dispatchDoc = null,
                        sourceDispatchCollection = null,
                        sourceDispatchDocId = null,
                        isTargetedToRider = isOrderDocTargetedToRider(orderDoc, riderIds)
                    )
                }

                // 2. Evaluate dispatch & notification collections (rider_requests, delivery_requests, notifications, etc.)
                val dispatchDocsNeedingOrderFetch = mutableListOf<Triple<String, String, DocumentSnapshot>>()
                for ((collectionPath, docs) in dispatchSnapshotMap) {
                    for (dispatchDoc in docs) {
                        if (!isDispatchDocEligible(dispatchDoc, collectionPath, riderIds)) continue
                        val targetOrderId = extractDispatchTargetOrderId(dispatchDoc)
                        val dispatchOrderNumber = extractDispatchOrderNumber(dispatchDoc).trim().removePrefix("#").lowercase()
                        val targeted = isOrderDocTargetedToRider(dispatchDoc, riderIds) ||
                            collectionPath.startsWith("$COLLECTION_RIDERS/")

                        val matchingOrderDoc = ordersById[targetOrderId]
                            ?: dispatchOrderNumber.takeIf { it.isNotBlank() }?.let { ordersByNumber[it] }

                        if (matchingOrderDoc != null) {
                            if (isOrderDocUnassignedAndNotDeclined(matchingOrderDoc, riderIds, dispatchDoc, fromOrdersCollection = true)) {
                                candidateMap[matchingOrderDoc.id] = CandidateOffer(
                                    orderId = matchingOrderDoc.id,
                                    orderDoc = matchingOrderDoc,
                                    dispatchDoc = dispatchDoc,
                                    sourceDispatchCollection = collectionPath,
                                    sourceDispatchDocId = dispatchDoc.id,
                                    isTargetedToRider = targeted || isOrderDocTargetedToRider(matchingOrderDoc, riderIds)
                                )
                            }
                        } else if (targetOrderId.isNotBlank()) {
                            dispatchDocsNeedingOrderFetch.add(Triple(collectionPath, targetOrderId, dispatchDoc))
                        } else if (hasRealRestaurantAndCustomerInfo(dispatchDoc)) {
                            val ts = extractDocTimestampMillis(dispatchDoc)
                            val isRecentEnough = !collectionPath.endsWith("notifications") || ts == 0L ||
                                (System.currentTimeMillis() - ts) < 12L * 60L * 60L * 1000L
                            if (isRecentEnough) {
                                candidateMap[dispatchDoc.id] = CandidateOffer(
                                    orderId = dispatchDoc.id,
                                    orderDoc = dispatchDoc,
                                    dispatchDoc = dispatchDoc,
                                    sourceDispatchCollection = collectionPath,
                                    sourceDispatchDocId = dispatchDoc.id,
                                    isTargetedToRider = targeted
                                )
                            }
                        }
                    }
                }

                // Immediately emit direct `orders` candidates without blocking on any external dispatch doc fetch
                if (candidateMap.isNotEmpty() || dispatchDocsNeedingOrderFetch.isEmpty()) {
                    finalizeCandidatesSync(candidateMap.values.toList(), version, activeBatchSnapshot)
                }

                if (dispatchDocsNeedingOrderFetch.isNotEmpty() && isOrdersListenerActive && version == ordersSnapshotVersion) {
                    val orderFetchTasks = dispatchDocsNeedingOrderFetch.take(8).map { (_, targetOrderId, _) ->
                        firestore.collection("orders").document(targetOrderId).get()
                    }
                    Tasks.whenAllComplete(orderFetchTasks)
                        .addOnSuccessListener {
                            serviceScope.launch {
                                if (!isOrdersListenerActive || version != ordersSnapshotVersion) return@launch
                                var added = false
                                dispatchDocsNeedingOrderFetch.take(orderFetchTasks.size).forEachIndexed { index, (colPath, targetOrderId, dispatchDoc) ->
                                    val fetchedOrderDoc = if (orderFetchTasks[index].isSuccessful) orderFetchTasks[index].result else null
                                    val targeted = isOrderDocTargetedToRider(dispatchDoc, riderIds) ||
                                        colPath.startsWith("$COLLECTION_RIDERS/")
                                    if (fetchedOrderDoc != null && fetchedOrderDoc.exists()) {
                                        if (isOrderDocUnassignedAndNotDeclined(fetchedOrderDoc, riderIds, dispatchDoc, fromOrdersCollection = true)) {
                                            candidateMap[targetOrderId] = CandidateOffer(
                                                orderId = targetOrderId,
                                                orderDoc = fetchedOrderDoc,
                                                dispatchDoc = dispatchDoc,
                                                sourceDispatchCollection = colPath,
                                                sourceDispatchDocId = dispatchDoc.id,
                                                isTargetedToRider = targeted || isOrderDocTargetedToRider(fetchedOrderDoc, riderIds)
                                            )
                                            added = true
                                        }
                                    } else if (hasRealRestaurantAndCustomerInfo(dispatchDoc)) {
                                        val ts = extractDocTimestampMillis(dispatchDoc)
                                        val isRecentEnough = !colPath.endsWith("notifications") || ts == 0L ||
                                            (System.currentTimeMillis() - ts) < 12L * 60L * 60L * 1000L
                                        if (isRecentEnough) {
                                            candidateMap[targetOrderId] = CandidateOffer(
                                                orderId = targetOrderId,
                                                orderDoc = dispatchDoc,
                                                dispatchDoc = dispatchDoc,
                                                sourceDispatchCollection = colPath,
                                                sourceDispatchDocId = dispatchDoc.id,
                                                isTargetedToRider = targeted
                                            )
                                            added = true
                                        }
                                    }
                                }
                                if (added || candidateMap.isEmpty()) {
                                    finalizeCandidatesSync(candidateMap.values.toList(), version, activeBatchSnapshot)
                                }
                            }
                        }
                        .addOnFailureListener {
                            serviceScope.launch {
                                if (candidateMap.isEmpty() && isOrdersListenerActive && version == ordersSnapshotVersion) {
                                    finalizeCandidatesSync(candidateMap.values.toList(), version, activeBatchSnapshot)
                                }
                            }
                        }
                }
            }
        }

        val scheduleCandidateEvaluation: (Boolean) -> Unit = { immediate ->
            if (isOrdersListenerActive) {
                val nextVersion = synchronized(evalLock) { ++ordersSnapshotVersion }
                candidateEvalJob?.cancel()
                candidateEvalJob = serviceScope.launch {
                    if (!immediate) delay(80L)
                    runCandidateEvaluationOnBg(nextVersion)
                }
            }
        }
        scheduleCandidateEvaluationRef = scheduleCandidateEvaluation
        reEvaluateIncomingCallback = { scheduleCandidateEvaluation(false) }

        val rebuildMergedOrdersAndEvaluate: () -> Unit = {
            synchronized(evalLock) {
                val merged = linkedMapOf<String, DocumentSnapshot>()
                listOf("orders_all", "orders_status", "orders_orderStatus").forEach { key ->
                    ordersQueryBuckets[key]?.forEach { doc ->
                        merged[doc.id] = doc
                    }
                }
                latestOrdersSnapshotDocs = merged.values.toList()
            }
            scheduleCandidateEvaluation(false)
            reEvaluateAssignedCallback?.invoke()
        }

        val incomingStatusesForQuery = listOf(
            "cooking",
            "COOKING",
            "ready_for_handover",
            "READY_FOR_HANDOVER",
            "preparing",
            "PREPARING",
            "food_ready",
            "searching_rider",
            "dispatched",
            "processing"
        )

        var allOrdersQueriesFailed = 0
        val recordOrdersQueryError: (String, Exception?) -> Unit = { bucket, err ->
            Log.e(TAG, "[Firestore ORDERS ERROR][$bucket]: ${err?.message}", err)
            synchronized(evalLock) {
                ordersQueryBuckets.remove(bucket)
            }
            allOrdersQueriesFailed++
            if (allOrdersQueriesFailed >= 3 && latestOrdersSnapshotDocs.isEmpty()) {
                mainHandler.post {
                    onListenerError("অর্ডার লিসেনার ত্রুটি: ${err?.localizedMessage ?: err?.message}")
                }
            }
            rebuildMergedOrdersAndEvaluate()
        }

        // Listener A1: Real-time `orders` query matching `status`
        ordersListeners.add(
            firestore.collection("orders")
                .whereIn("status", incomingStatusesForQuery)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        recordOrdersQueryError("orders_status", error)
                        return@addSnapshotListener
                    }
                    synchronized(evalLock) {
                        ordersQueryBuckets["orders_status"] = snapshot?.documents ?: emptyList()
                    }
                    rebuildMergedOrdersAndEvaluate()
                }
        )

        // Listener A2: Real-time `orders` query matching `orderStatus`
        ordersListeners.add(
            firestore.collection("orders")
                .whereIn("orderStatus", incomingStatusesForQuery)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        recordOrdersQueryError("orders_orderStatus", error)
                        return@addSnapshotListener
                    }
                    synchronized(evalLock) {
                        ordersQueryBuckets["orders_orderStatus"] = snapshot?.documents ?: emptyList()
                    }
                    rebuildMergedOrdersAndEvaluate()
                }
        )

        // Listener A3: Full real-time `orders` collection (catches case variants / kitchenStatus / dispatch booleans)
        ordersListeners.add(
            firestore.collection("orders")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        recordOrdersQueryError("orders_all", error)
                        return@addSnapshotListener
                    }
                    synchronized(evalLock) {
                        ordersQueryBuckets["orders_all"] = snapshot?.documents ?: emptyList()
                    }
                    rebuildMergedOrdersAndEvaluate()
                }
        )

        // Listener B: Dispatch & request & notification collections
        val dispatchPaths = buildList {
            add(COLLECTION_RIDER_REQUESTS)
            add("delivery_requests")
            add("notifications")
            add("rider_dispatch_requests")
            add("dispatch_requests")
            add("rider_dispatches")
            if (currentUid.isNotBlank()) {
                add("$COLLECTION_RIDERS/$currentUid/dispatch_requests")
                add("$COLLECTION_RIDERS/$currentUid/requests")
                add("$COLLECTION_RIDERS/$currentUid/notifications")
            }
        }
        dispatchPaths.forEach { path ->
            val reg = firestore.collection(path)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.d(TAG, "Optional dispatch listener [$path] skipped/error: ${error.message}")
                        return@addSnapshotListener
                    }
                    synchronized(evalLock) {
                        dispatchCollectionSnapshots[path] = snapshot?.documents ?: emptyList()
                    }
                    scheduleCandidateEvaluation(false)
                }
            dispatchListeners.add(reg)
        }
    }

    /**
     * Force-fetches fresh orders, dispatch requests, and assigned active orders directly from
     * Firestore server (Source.SERVER) when the rider taps Refresh in the Live GPS card.
     */
    fun forceRefreshOrdersFromServer(
        riderProfile: RiderProfile,
        onIncomingFound: (DeliveryOrder) -> Unit,
        onActiveOrdersFound: (List<DeliveryOrder>) -> Unit,
        onCompleted: (foundIncoming: DeliveryOrder?, activeOrdersCount: Int, error: String?) -> Unit
    ) {
        val currentUid = auth.currentUser?.uid ?: riderProfile.authUid.ifBlank { riderProfile.riderId }
        val riderIds = collectRiderIdentifiers(riderProfile)
        val serverSource = com.google.firebase.firestore.Source.SERVER

        val incomingStatusesForQuery = listOf(
            "cooking",
            "COOKING",
            "ready_for_handover",
            "READY_FOR_HANDOVER",
            "preparing",
            "PREPARING",
            "food_ready",
            "searching_rider",
            "dispatched",
            "processing"
        )

        val ordersAllTask = firestore.collection("orders").get(serverSource)
        val ordersStatusTask = firestore.collection("orders").whereIn("status", incomingStatusesForQuery).get(serverSource)
        val ordersOrderStatusTask = firestore.collection("orders").whereIn("orderStatus", incomingStatusesForQuery).get(serverSource)

        val queryIdentifiers = collectRawRiderIdentifiersForQuery(riderProfile).ifEmpty {
            listOfNotNull(currentUid.takeIf { it.isNotBlank() })
        }
        val assignedByRiderTask = if (queryIdentifiers.isNotEmpty()) {
            val q = if (queryIdentifiers.size == 1) {
                firestore.collection("orders").whereEqualTo("riderId", queryIdentifiers.first())
            } else {
                firestore.collection("orders").whereIn("riderId", queryIdentifiers)
            }
            q.get(serverSource)
        } else null

        val assignedByAssignedIdTask = if (queryIdentifiers.isNotEmpty()) {
            val q = if (queryIdentifiers.size == 1) {
                firestore.collection("orders").whereEqualTo("assignedRiderId", queryIdentifiers.first())
            } else {
                firestore.collection("orders").whereIn("assignedRiderId", queryIdentifiers)
            }
            q.get(serverSource)
        } else null

        val dispatchPaths = buildList {
            add(COLLECTION_RIDER_REQUESTS)
            add("delivery_requests")
            add("notifications")
            add("rider_dispatch_requests")
            add("dispatch_requests")
            add("rider_dispatches")
            if (currentUid.isNotBlank()) {
                add("$COLLECTION_RIDERS/$currentUid/dispatch_requests")
                add("$COLLECTION_RIDERS/$currentUid/requests")
                add("$COLLECTION_RIDERS/$currentUid/notifications")
            }
        }
        val dispatchTasks = dispatchPaths.map { path ->
            path to firestore.collection(path).get(serverSource)
        }

        val payoutTasks = PAYOUT_SETTINGS_COLLECTIONS.map { colPath ->
            colPath to firestore.collection(colPath).get(serverSource)
        }

        val allTasks = buildList<com.google.android.gms.tasks.Task<*>> {
            add(ordersAllTask)
            add(ordersStatusTask)
            add(ordersOrderStatusTask)
            assignedByRiderTask?.let { add(it) }
            assignedByAssignedIdTask?.let { add(it) }
            dispatchTasks.forEach { add(it.second) }
            payoutTasks.forEach { add(it.second) }
        }

        Tasks.whenAllComplete(allTasks)
            .addOnSuccessListener {
                serviceScope.launch {
                    var parsedPayoutUpdate: RiderPayoutSettings? = null
                    synchronized(payoutLock) {
                        var refreshedAnyPayout = false
                        payoutTasks.forEach { (colPath, task) ->
                            if (task.isSuccessful) {
                                hasFreshPayoutServerSnapshot = true
                                payoutCollectionSnapshots[colPath] = task.result?.documents ?: emptyList()
                                refreshedAnyPayout = true
                            }
                        }
                        if (refreshedAnyPayout) {
                            val docsList = payoutCollectionSnapshots.entries.flatMap { (colPath, docs) ->
                                docs.mapNotNull { doc ->
                                    val data = doc.data ?: return@mapNotNull null
                                    Triple(colPath, doc.id, data)
                                }
                            }
                            val parsed = parsePayoutSettingsFromMaps(docsList)
                            if (parsed != currentRiderPayoutSettings || !hasEmittedInitialPayout) {
                                currentRiderPayoutSettings = parsed
                                hasEmittedInitialPayout = true
                                parsedPayoutUpdate = parsed
                            }
                        }
                    }
                    parsedPayoutUpdate?.let { updatedSettings ->
                        mainHandler.post { payoutOnUpdateCallback?.invoke(updatedSettings) }
                    }

                    val mergedOrders = linkedMapOf<String, DocumentSnapshot>()
                    listOf(ordersAllTask, ordersStatusTask, ordersOrderStatusTask).forEach { t ->
                        if (t.isSuccessful) {
                            t.result?.documents?.forEach { doc -> mergedOrders[doc.id] = doc }
                        }
                    }

                    if (mergedOrders.isEmpty() &&
                        !ordersAllTask.isSuccessful &&
                        !ordersStatusTask.isSuccessful &&
                        !ordersOrderStatusTask.isSuccessful
                    ) {
                        val err = ordersAllTask.exception ?: ordersStatusTask.exception ?: ordersOrderStatusTask.exception
                        mainHandler.post {
                            onCompleted(null, currentActiveBatchOrders.size, err?.localizedMessage ?: err?.message ?: "Server read failed")
                        }
                        return@launch
                    }

                    // Collect active assigned orders from server
                    val combinedAssigned = linkedMapOf<String, DocumentSnapshot>()
                    mergedOrders.values.forEach { doc ->
                        if (isOrderAssignedToRider(doc, riderIds)) {
                            combinedAssigned[doc.id] = doc
                        }
                    }
                    if (assignedByRiderTask?.isSuccessful == true) {
                        assignedByRiderTask.result?.documents?.forEach { combinedAssigned[it.id] = it }
                    }
                    if (assignedByAssignedIdTask?.isSuccessful == true) {
                        assignedByAssignedIdTask.result?.documents?.forEach { combinedAssigned[it.id] = it }
                    }

                    val activeDocs = combinedAssigned.values.filter { doc ->
                        isAssignedDocActive(doc)
                    }.sortedWith(
                        compareBy<DocumentSnapshot> {
                            if (isPickedUpOrderStatus(extractEffectiveOrderStatus(it))) 0 else 1
                        }.thenBy { extractDocTimestampMillis(it) }
                    ).take(getEffectiveMaxActiveOrders())

                    val activeIds = activeDocs.map { it.id }.toSet()

                    // Collect incoming unassigned/targeted delivery candidates from server
                    val candidateMap = linkedMapOf<String, CandidateOffer>()
                    for (orderDoc in mergedOrders.values) {
                        if (orderDoc.id in activeIds) continue
                        if (!isOrderDocUnassignedAndNotDeclined(orderDoc, riderIds, fromOrdersCollection = true)) continue
                        candidateMap[orderDoc.id] = CandidateOffer(
                            orderId = orderDoc.id,
                            orderDoc = orderDoc,
                            dispatchDoc = null,
                            sourceDispatchCollection = null,
                            sourceDispatchDocId = null,
                            isTargetedToRider = isOrderDocTargetedToRider(orderDoc, riderIds)
                        )
                    }

                    val ordersByNumber = LinkedHashMap<String, DocumentSnapshot>()
                    for (orderDoc in mergedOrders.values) {
                        if (isFastTerminalOrderDoc(orderDoc, rejectClaimed = true)) continue
                        val num = orderDoc.extractString("orderNumber", "orderCode", "code", "displayId")
                            .trim().removePrefix("#").lowercase()
                        if (num.isNotBlank()) ordersByNumber[num] = orderDoc
                    }

                    dispatchTasks.forEach { (colPath, task) ->
                        if (!task.isSuccessful) return@forEach
                        val docs = task.result?.documents ?: emptyList()
                        synchronized(evalLock) {
                            dispatchCollectionSnapshots[colPath] = docs
                        }
                        for (dispatchDoc in docs) {
                            if (!isDispatchDocEligible(dispatchDoc, colPath, riderIds)) continue
                            val targetOrderId = extractDispatchTargetOrderId(dispatchDoc)
                            if (targetOrderId in activeIds) continue
                            val dispatchOrderNumber = extractDispatchOrderNumber(dispatchDoc).trim().removePrefix("#").lowercase()
                            val targeted = isOrderDocTargetedToRider(dispatchDoc, riderIds) ||
                                colPath.startsWith("$COLLECTION_RIDERS/")
                            val matchingOrderDoc = mergedOrders[targetOrderId]
                                ?: dispatchOrderNumber.takeIf { it.isNotBlank() }?.let { ordersByNumber[it] }

                            if (matchingOrderDoc != null) {
                                if (matchingOrderDoc.id !in activeIds &&
                                    isOrderDocUnassignedAndNotDeclined(matchingOrderDoc, riderIds, dispatchDoc, fromOrdersCollection = true)
                                ) {
                                    candidateMap[matchingOrderDoc.id] = CandidateOffer(
                                        orderId = matchingOrderDoc.id,
                                        orderDoc = matchingOrderDoc,
                                        dispatchDoc = dispatchDoc,
                                        sourceDispatchCollection = colPath,
                                        sourceDispatchDocId = dispatchDoc.id,
                                        isTargetedToRider = targeted || isOrderDocTargetedToRider(matchingOrderDoc, riderIds)
                                    )
                                }
                            } else if (targetOrderId.isBlank() && hasRealRestaurantAndCustomerInfo(dispatchDoc)) {
                                candidateMap[dispatchDoc.id] = CandidateOffer(
                                    orderId = dispatchDoc.id,
                                    orderDoc = dispatchDoc,
                                    dispatchDoc = dispatchDoc,
                                    sourceDispatchCollection = colPath,
                                    sourceDispatchDocId = dispatchDoc.id,
                                    isTargetedToRider = targeted
                                )
                            }
                        }
                    }

                    // Fetch fresh restaurant metadata for active & top candidate docs before building final objects
                    val allRelevantDocs = activeDocs + candidateMap.values.take(6).map { it.orderDoc }
                    val restIdsToFetch = allRelevantDocs.mapNotNull { doc ->
                        extractRestaurantId(doc).trim().substringAfterLast("/").takeIf { it.isNotBlank() }
                    }.distinct()

                    val restTasks = restIdsToFetch.map { restId ->
                        restId to firestore.collection(COLLECTION_RESTAURANTS).document(restId).get(serverSource)
                    }

                    val finishRefreshEvaluation: () -> Unit = {
                        val activeOrdersList = activeDocs.map { doc ->
                            val rawRestId = extractRestaurantId(doc)
                            val cleanRestId = rawRestId.trim().substringAfterLast("/")
                            val restDoc = if (cleanRestId.isNotBlank()) cachedRestaurantDocs[cleanRestId] else null
                            buildDeliveryOrder(
                                doc = doc,
                                restaurantId = cleanRestId.ifBlank { rawRestId },
                                restaurantDoc = restDoc
                            )
                        }

                        var selectedIncoming: DeliveryOrder? = null
                        if (activeOrdersList.size < getEffectiveMaxActiveOrders()) {
                            val sortedCandidates = candidateMap.values.filter { offer ->
                                offer.orderId !in activeIds &&
                                    offer.orderId !in locallyDeclinedOrderIds &&
                                    isValidRealOrderDoc(
                                        doc = offer.orderDoc,
                                        fallbackDoc = offer.dispatchDoc,
                                        fromOrdersCollection = offer.sourceDispatchCollection == null
                                    )
                            }.sortedWith(
                                compareByDescending<CandidateOffer> { it.isTargetedToRider }
                                    .thenByDescending { extractDocTimestampMillis(it.orderDoc) }
                                    .thenByDescending { it.dispatchDoc?.let { d -> extractDocTimestampMillis(d) } ?: 0L }
                            )

                            for (offer in sortedCandidates) {
                                val rawRestId = extractRestaurantId(offer.orderDoc).ifBlank {
                                    offer.dispatchDoc?.let { extractRestaurantId(it) }.orEmpty()
                                }
                                val cleanRestId = rawRestId.trim().substringAfterLast("/")
                                val restDoc = if (cleanRestId.isNotBlank()) cachedRestaurantDocs[cleanRestId] else null
                                val orderFlag = when {
                                    offer.orderDoc.contains("isPlatformRiderEnabled") ->
                                        offer.orderDoc.extractSafeBoolean("isPlatformRiderEnabled")
                                    offer.dispatchDoc?.contains("isPlatformRiderEnabled") == true ->
                                        offer.dispatchDoc.extractSafeBoolean("isPlatformRiderEnabled")
                                    else -> null
                                }
                                val restExplicitFlag = if (restDoc != null && restDoc.exists() && restDoc.contains("isPlatformRiderEnabled")) {
                                    restDoc.extractSafeBoolean("isPlatformRiderEnabled")
                                } else {
                                    null
                                }
                                val isExplicitAutoDispatch = offer.dispatchDoc != null || hasDocIncomingDispatchStatus(offer.orderDoc)
                                val eligibleForThisRider = when {
                                    offer.isTargetedToRider -> true
                                    riderProfile.isPlatformRider -> (orderFlag != false && restExplicitFlag != false) || isExplicitAutoDispatch
                                    else -> {
                                        val assignedRest = riderProfile.restaurantId?.trim().orEmpty()
                                        (assignedRest.isNotBlank() && cleanRestId.equals(assignedRest, ignoreCase = true)) ||
                                            isExplicitAutoDispatch
                                    }
                                }
                                if (eligibleForThisRider) {
                                    selectedIncoming = buildDeliveryOrder(
                                        doc = offer.orderDoc,
                                        restaurantId = cleanRestId.ifBlank { rawRestId },
                                        restaurantDoc = restDoc,
                                        dispatchFallbackDoc = offer.dispatchDoc,
                                        sourceDispatchCollection = offer.sourceDispatchCollection,
                                        sourceDispatchDocId = offer.sourceDispatchDocId,
                                        overrideOrderId = offer.orderId
                                    )
                                    break
                                }
                            }
                        }

                        lastEmittedAssignedOrders = activeOrdersList
                        val finalIncoming = selectedIncoming
                        mainHandler.post {
                            onActiveOrdersFound(activeOrdersList)
                            if (finalIncoming != null) {
                                Log.i(TAG, "[Firestore REFRESH] Dispatched incoming order: ${finalIncoming.id} (${finalIncoming.orderNumber})")
                                onIncomingFound(finalIncoming)
                            }
                            onCompleted(finalIncoming, activeOrdersList.size, null)
                        }
                    }

                    if (restTasks.isEmpty()) {
                        finishRefreshEvaluation()
                    } else {
                        Tasks.whenAllComplete(restTasks.map { it.second })
                            .addOnSuccessListener {
                                serviceScope.launch {
                                    restTasks.forEach { (restId, task) ->
                                        if (task.isSuccessful) {
                                            cachedRestaurantDocs[restId] = task.result
                                        }
                                    }
                                    finishRefreshEvaluation()
                                }
                            }
                            .addOnFailureListener {
                                serviceScope.launch { finishRefreshEvaluation() }
                            }
                    }
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "[Firestore REFRESH ERROR]: ${e.message}", e)
                mainHandler.post {
                    onCompleted(null, currentActiveBatchOrders.size, e.localizedMessage ?: e.message)
                }
            }
    }

    /**
     * Real-time listener for ALL active delivery orders assigned to this rider (`riderId` or `assignedRiderId`
     * matching this rider's UID, riderId, or email), supporting multi-order batching up to MAX_ACTIVE_BATCH_ORDERS.
     */
    fun listenToAssignedActiveOrders(
        uid: String,
        profile: RiderProfile = currentListeningProfile,
        onActiveOrdersChanged: (List<DeliveryOrder>) -> Unit
    ) {
        stopAssignedActiveOrdersListener()
        ensurePayoutSettingsListening()
        val queryIdentifiers = collectRawRiderIdentifiersForQuery(profile).ifEmpty {
            listOfNotNull(uid.takeIf { it.isNotBlank() })
        }
        if (queryIdentifiers.isEmpty()) {
            onActiveOrdersChanged(emptyList())
            return
        }

        val riderIds = collectRiderIdentifiers(profile)
        synchronized(evalLock) {
            latestAssignedByRiderIdDocs = emptyList()
            latestAssignedByAssignedIdDocs = emptyList()
            latestAssignedByRiderSnakeIdDocs = emptyList()
            latestAssignedByAssignedSnakeIdDocs = emptyList()
        }

        var scheduleAssignedEvaluationRef: ((Boolean) -> Unit)? = null
        val runAssignedEvaluationOnBg: () -> Unit = {
            val combined = linkedMapOf<String, DocumentSnapshot>()
            synchronized(evalLock) {
                latestOrdersSnapshotDocs.forEach { doc ->
                    if (isOrderAssignedToRider(doc, riderIds)) {
                        combined[doc.id] = doc
                    }
                }
                latestAssignedByRiderIdDocs.forEach { combined[it.id] = it }
                latestAssignedByAssignedIdDocs.forEach { combined[it.id] = it }
                latestAssignedByRiderSnakeIdDocs.forEach { combined[it.id] = it }
                latestAssignedByAssignedSnakeIdDocs.forEach { combined[it.id] = it }
            }

            val activeDocs = combined.values.filter { doc ->
                isAssignedDocActive(doc)
            }.sortedWith(
                compareBy<DocumentSnapshot> {
                    if (isPickedUpOrderStatus(extractEffectiveOrderStatus(it))) 0 else 1
                }.thenBy { extractDocTimestampMillis(it) }
            ).take(getEffectiveMaxActiveOrders())

            val missingRestIds = activeDocs
                .map { extractRestaurantId(it).trim().substringAfterLast("/") }
                .filter { it.isNotBlank() && !cachedRestaurantDocs.containsKey(it) && !pendingRestaurantFetches.contains(it) }
                .distinct()

            if (missingRestIds.isNotEmpty()) {
                pendingRestaurantFetches.addAll(missingRestIds)
                missingRestIds.forEach { cleanRestId ->
                    firestore.collection(COLLECTION_RESTAURANTS).document(cleanRestId).get()
                        .addOnSuccessListener { restSnap ->
                            pendingRestaurantFetches.remove(cleanRestId)
                            cachedRestaurantDocs[cleanRestId] = restSnap
                            scheduleAssignedEvaluationRef?.invoke(false)
                        }
                        .addOnFailureListener {
                            pendingRestaurantFetches.remove(cleanRestId)
                            cachedRestaurantDocs[cleanRestId] = null
                        }
                }
            }

            val ordersList = activeDocs.map { doc ->
                val rawRestId = extractRestaurantId(doc)
                val cleanRestId = rawRestId.trim().substringAfterLast("/")
                val restDoc = if (cleanRestId.isNotBlank()) cachedRestaurantDocs[cleanRestId] else null
                buildDeliveryOrder(
                    doc = doc,
                    restaurantId = cleanRestId.ifBlank { rawRestId },
                    restaurantDoc = restDoc
                )
            }
            if (ordersList != lastEmittedAssignedOrders) {
                lastEmittedAssignedOrders = ordersList
                mainHandler.post {
                    onActiveOrdersChanged(ordersList)
                }
            }
        }

        val scheduleAssignedEvaluation: (Boolean) -> Unit = { immediate ->
            assignedEvalJob?.cancel()
            assignedEvalJob = serviceScope.launch {
                if (!immediate) delay(50L)
                runAssignedEvaluationOnBg()
            }
        }
        scheduleAssignedEvaluationRef = scheduleAssignedEvaluation
        reEvaluateAssignedCallback = { scheduleAssignedEvaluation(false) }

        val riderIdQuery = if (queryIdentifiers.size == 1) {
            firestore.collection("orders").whereEqualTo("riderId", queryIdentifiers.first())
        } else {
            firestore.collection("orders").whereIn("riderId", queryIdentifiers)
        }
        assignedActiveOrdersListener = riderIdQuery.addSnapshotListener { snap, err ->
            if (err != null) {
                Log.w(TAG, "Error listening to riderId active orders: ${err.message}")
                return@addSnapshotListener
            }
            synchronized(evalLock) {
                latestAssignedByRiderIdDocs = snap?.documents ?: emptyList()
            }
            scheduleAssignedEvaluation(false)
        }

        val assignedIdQuery = if (queryIdentifiers.size == 1) {
            firestore.collection("orders").whereEqualTo("assignedRiderId", queryIdentifiers.first())
        } else {
            firestore.collection("orders").whereIn("assignedRiderId", queryIdentifiers)
        }
        assignedActiveOrdersByFieldListener = assignedIdQuery.addSnapshotListener { snap, err ->
            if (err != null) {
                Log.w(TAG, "Error listening to assignedRiderId active orders: ${err.message}")
                return@addSnapshotListener
            }
            synchronized(evalLock) {
                latestAssignedByAssignedIdDocs = snap?.documents ?: emptyList()
            }
            scheduleAssignedEvaluation(false)
        }

        val riderSnakeQuery = if (queryIdentifiers.size == 1) {
            firestore.collection("orders").whereEqualTo("rider_id", queryIdentifiers.first())
        } else {
            firestore.collection("orders").whereIn("rider_id", queryIdentifiers)
        }
        assignedActiveOrdersRiderSnakeListener = riderSnakeQuery.addSnapshotListener { snap, err ->
            if (err != null) {
                Log.w(TAG, "Error listening to rider_id active orders: ${err.message}")
                return@addSnapshotListener
            }
            synchronized(evalLock) {
                latestAssignedByRiderSnakeIdDocs = snap?.documents ?: emptyList()
            }
            scheduleAssignedEvaluation(false)
        }

        val assignedSnakeQuery = if (queryIdentifiers.size == 1) {
            firestore.collection("orders").whereEqualTo("assigned_rider_id", queryIdentifiers.first())
        } else {
            firestore.collection("orders").whereIn("assigned_rider_id", queryIdentifiers)
        }
        assignedActiveOrdersAssignedSnakeListener = assignedSnakeQuery.addSnapshotListener { snap, err ->
            if (err != null) {
                Log.w(TAG, "Error listening to assigned_rider_id active orders: ${err.message}")
                return@addSnapshotListener
            }
            synchronized(evalLock) {
                latestAssignedByAssignedSnakeIdDocs = snap?.documents ?: emptyList()
            }
            scheduleAssignedEvaluation(false)
        }
    }

    fun stopAssignedActiveOrdersListener() {
        assignedEvalJob?.cancel()
        assignedEvalJob = null
        reEvaluateAssignedCallback = null
        assignedActiveOrdersListener?.remove()
        assignedActiveOrdersListener = null
        assignedActiveOrdersByFieldListener?.remove()
        assignedActiveOrdersByFieldListener = null
        assignedActiveOrdersRiderSnakeListener?.remove()
        assignedActiveOrdersRiderSnakeListener = null
        assignedActiveOrdersAssignedSnakeListener?.remove()
        assignedActiveOrdersAssignedSnakeListener = null
        synchronized(evalLock) {
            latestAssignedByRiderIdDocs = emptyList()
            latestAssignedByAssignedIdDocs = emptyList()
            latestAssignedByRiderSnakeIdDocs = emptyList()
            latestAssignedByAssignedSnakeIdDocs = emptyList()
        }
        lastEmittedAssignedOrders = null
    }

    /**
     * Real-time per-order listeners for all active accepted orders so pickupPin, deliveryPin, or status
     * changes from Restaurant App / Customer App sync live independently for every order.
     */
    fun listenToActiveOrders(
        orderIds: List<String>,
        onOrderUpdated: (DeliveryOrder) -> Unit,
        onOrderClosed: (String) -> Unit = {}
    ) {
        val cleanIds = orderIds.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        // Remove listeners for orders no longer active
        val toRemove = activeOrderListeners.keys.filter { it !in cleanIds }
        toRemove.forEach { id ->
            activeOrderListeners.remove(id)?.remove()
            lastEmittedActiveOrderMap.remove(id)
        }
        // Attach listeners for newly active orders
        cleanIds.filter { it !in activeOrderListeners }.forEach { orderId ->
            val reg = firestore.collection("orders").document(orderId)
                .addSnapshotListener { doc, error ->
                    if (error != null) return@addSnapshotListener
                    if (doc == null || !doc.exists()) {
                        lastEmittedActiveOrderMap.remove(orderId)
                        mainHandler.post { onOrderClosed(orderId) }
                        return@addSnapshotListener
                    }
                    serviceScope.launch {
                        if (!activeOrderListeners.containsKey(orderId)) return@launch
                        val rawStatus = extractEffectiveOrderStatus(doc)
                        val norm = normalizeStatusKey(rawStatus)
                        if (norm in TERMINAL_ORDER_STATUSES) {
                            lastEmittedActiveOrderMap.remove(orderId)
                            mainHandler.post { onOrderClosed(orderId) }
                        } else {
                            val rawRestId = extractRestaurantId(doc)
                            val cleanRestId = rawRestId.trim().substringAfterLast("/")
                            val restDoc = if (cleanRestId.isNotBlank()) cachedRestaurantDocs[cleanRestId] else null
                            val builtOrder = buildDeliveryOrder(
                                doc = doc,
                                restaurantId = cleanRestId.ifBlank { rawRestId },
                                restaurantDoc = restDoc
                            )
                            val prevEmitted = lastEmittedActiveOrderMap[orderId]
                            if (builtOrder != prevEmitted) {
                                lastEmittedActiveOrderMap[orderId] = builtOrder
                                mainHandler.post { onOrderUpdated(builtOrder) }
                            }
                        }
                    }
                }
            activeOrderListeners[orderId] = reg
        }
    }

    fun stopActiveOrderListeners() {
        activeOrderListeners.values.forEach { it.remove() }
        activeOrderListeners.clear()
        lastEmittedActiveOrderMap.clear()
    }

    fun acceptOrder(
        order: DeliveryOrder,
        profile: RiderProfile,
        lat: Double,
        lng: Double,
        keepAvailableForBatch: Boolean = true,
        isAutoAssigned: Boolean = false,
        onSuccess: (DeliveryOrder) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val riderName = profile.fullName.trim().ifBlank { "Rider" }
        val riderPhone = profile.phoneNumber.trim()
        val riderEmail = (auth.currentUser?.email ?: profile.email).trim()
        val riderIds = collectRiderIdentifiers(profile)
        val pin = order.pickupPin.filter { it.isDigit() }.takeIf { it.length == 4 }
            ?: (1000..9999).random().toString()

        val riderLocMap = hashMapOf<String, Any>(
            "lat" to lat,
            "lng" to lng,
            "latitude" to lat,
            "longitude" to lng,
            "timestamp" to System.currentTimeMillis()
        )
        val acceptDetail = resolveConfiguredRiderPayoutDetail(
            settings = currentRiderPayoutSettings,
            zoneName = order.zoneName,
            city = order.cityName,
            country = order.countryName,
            restaurantAddress = order.restaurantAddress,
            customerAddress = order.customerAddress,
            distanceKm = order.distanceKm,
            vehicleCategory = profile.effectiveVehicleCategory
        )
        val rawAcceptBase = if (acceptDetail.totalEuro > 0.0) {
            acceptDetail.totalEuro
        } else {
            (order.riderEarningsEuro - order.surgeBonusAppliedEuro - order.badWeatherBonusAppliedEuro).coerceAtLeast(0.0)
        }
        val (acceptSurgeBonus, acceptWeatherBonus) = computeControlBonusesEuro(currentRiderControlSettings, rawAcceptBase)
        val rawAcceptPayout = rawAcceptBase + acceptSurgeBonus + acceptWeatherBonus
        val lockedPayout = ((rawAcceptPayout.coerceAtLeast(0.0)) * 100.0).roundToInt() / 100.0
        val updateData = hashMapOf<String, Any>(
            "orderStatus" to "RIDER_ASSIGNED",
            "status" to "RIDER_ASSIGNED",
            "riderStatus" to "assigned",
            "riderAccepted" to true,
            "riderId" to uid,
            "assignedRiderId" to uid,
            "riderName" to riderName,
            "assignedRiderName" to riderName,
            "riderPhone" to riderPhone,
            "assignedRiderPhone" to riderPhone,
            "riderEmail" to riderEmail,
            "riderVehicleType" to profile.vehicleType,
            "riderVehicleCategory" to profile.effectiveVehicleCategory,
            "riderVehicleExtraPerKmEuro" to acceptDetail.vehicleExtraPerKmEuro,
            "pickupPin" to pin,
            "pickupOtp" to pin,
            "riderEarningsEuro" to lockedPayout,
            "configuredRiderPayoutEuro" to lockedPayout,
            "surgeBonusAppliedEuro" to acceptSurgeBonus,
            "badWeatherBonusAppliedEuro" to acceptWeatherBonus,
            "riderPayoutZoneMatched" to acceptDetail.matchedZoneLabel.ifBlank { order.matchedPayoutZoneLabel },
            "riderDeliveryFeeShare" to 0.0,
            "riderTipShare" to 0.0,
            "rider_earnings_exclude_fee_and_tips" to true,
            "autoAssigned" to isAutoAssigned,
            "assignedAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (currentRiderControlSettings.backgroundLiveGpsTracking) {
            updateData["riderLat"] = lat
            updateData["riderLng"] = lng
            updateData["riderLatitude"] = lat
            updateData["riderLongitude"] = lng
            updateData["riderLocation"] = riderLocMap
        }

        val orderRef = firestore.collection("orders").document(order.id)

        firestore.runTransaction { transaction ->
            val snap = transaction.get(orderRef)
            if (snap.exists()) {
                val existingStatus = normalizeStatusKey(extractEffectiveOrderStatus(snap))
                if (existingStatus in setOf("delivered", "completed", "cancelled", "canceled")) {
                    throw IllegalStateException("এই অর্ডারটি ইতিমধ্যে বাতিল বা সম্পন্ন হয়ে গেছে।")
                }
                val existingRiderId = snap.extractString("riderId", "rider_id", "assignedRiderId", "assigned_rider_id").lowercase()
                val existingAccepted = snap.extractSafeBoolean("riderAccepted") == true
                val existingRiderStatus = normalizeStatusKey(snap.extractString("riderStatus", "rider_status"))
                val claimedByOther = !isBlankOrUnassigned(existingRiderId) &&
                    existingRiderId !in riderIds &&
                    (existingAccepted || existingRiderStatus == "assigned" ||
                        existingStatus in setOf("rider_assigned", "assigned", "accepted", "picked_up", "out_for_delivery", "in_transit"))
                if (claimedByOther) {
                    throw IllegalStateException("অন্য একজন রাইডার ইতিমধ্যে এই অর্ডারটি গ্রহণ করেছেন।")
                }
            }
            transaction.set(orderRef, updateData, SetOptions.merge())
            null
        }
            .addOnSuccessListener {
                Log.i(TAG, "Order ${order.id} atomically accepted by rider $uid ($riderName, PIN=$pin, payout=€$lockedPayout)")
                if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
                    val dispatchUpdate = hashMapOf<String, Any>(
                        "status" to "accepted",
                        "orderStatus" to "RIDER_ASSIGNED",
                        "riderStatus" to "assigned",
                        "riderId" to uid,
                        "assignedRiderId" to uid,
                        "riderName" to riderName,
                        "riderPhone" to riderPhone,
                        "riderLat" to lat,
                        "riderLng" to lng,
                        "pickupPin" to pin,
                        "riderEarningsEuro" to lockedPayout,
                        "configuredRiderPayoutEuro" to lockedPayout,
                        "acceptedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    firestore.collection(order.sourceDispatchCollection)
                        .document(order.sourceDispatchDocId)
                        .set(dispatchUpdate, SetOptions.merge())
                }
                if (uid.isNotBlank()) {
                    firestore.collection(COLLECTION_RIDERS).document(uid)
                        .set(
                            hashMapOf<String, Any>(
                                "isAvailable" to keepAvailableForBatch,
                                "availabilityStatus" to if (keepAvailableForBatch) "online" else "busy",
                                "currentOrderId" to order.id,
                                "activeOrderIds" to FieldValue.arrayUnion(order.id),
                                "updatedAt" to FieldValue.serverTimestamp()
                            ),
                            SetOptions.merge()
                        )
                }
                onSuccess(
                    order.copy(
                        status = "RIDER_ASSIGNED",
                        pickupPin = pin,
                        riderEarningsEuro = lockedPayout,
                        surgeBonusAppliedEuro = acceptSurgeBonus,
                        badWeatherBonusAppliedEuro = acceptWeatherBonus
                    )
                )
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to atomically accept order ${order.id}: ${e.message}", e)
                onFailure(e)
            }
    }

    fun rejectOrder(
        order: DeliveryOrder,
        reason: String = "Declined by rider",
        onSuccess: () -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: ""
        val updateData = hashMapOf<String, Any>(
            "lastDeclinedByRider" to uid,
            "declinedAt" to FieldValue.serverTimestamp(),
            "declineReason" to reason,
            "rejectedBy" to FieldValue.arrayUnion(uid)
        )
        firestore.collection("orders").document(order.id)
            .set(updateData, SetOptions.merge())
            .addOnSuccessListener {
                onSuccess()
            }
            .addOnFailureListener {
                onSuccess()
            }

        if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
            val dispatchReject = hashMapOf<String, Any>(
                "lastDeclinedByRider" to uid,
                "rejectedBy" to FieldValue.arrayUnion(uid),
                "declineReason" to reason,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            firestore.collection(order.sourceDispatchCollection)
                .document(order.sourceDispatchDocId)
                .set(dispatchReject, SetOptions.merge())
        }
    }

    fun markArrivedAtRestaurant(
        order: DeliveryOrder,
        onSuccess: (Long) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val arrivedMillis = System.currentTimeMillis()
        val updateData = hashMapOf<String, Any>(
            "arrivedAtRestaurant" to true,
            "arrivedAtRestaurantAt" to FieldValue.serverTimestamp(),
            "arrivedAtRestaurantMillis" to arrivedMillis,
            "riderStatus" to "at_restaurant",
            "updatedAt" to FieldValue.serverTimestamp()
        )
        firestore.collection("orders").document(order.id)
            .set(updateData, SetOptions.merge())
            .addOnSuccessListener {
                if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
                    firestore.collection(order.sourceDispatchCollection)
                        .document(order.sourceDispatchDocId)
                        .set(
                            mapOf(
                                "arrivedAtRestaurant" to true,
                                "arrivedAtRestaurantMillis" to arrivedMillis,
                                "riderStatus" to "at_restaurant",
                                "updatedAt" to FieldValue.serverTimestamp()
                            ),
                            SetOptions.merge()
                        )
                }
                onSuccess(arrivedMillis)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to mark arrived at restaurant for ${order.id}: ${e.message}", e)
                onFailure(e)
            }
    }

    fun triggerCustomerArrivingSoon(
        order: DeliveryOrder,
        distanceMeters: Int,
        riderProfile: RiderProfile,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit = {}
    ) {
        val nowMillis = System.currentTimeMillis()
        val riderName = riderProfile.fullName.ifBlank { "Food Rider" }
        val customerMsg = "Il rider $riderName è a circa ${distanceMeters}m dal tuo indirizzo e sta arrivando!"
        val orderUpdate = hashMapOf<String, Any>(
            "arrivingSoon" to true,
            "arrivingSoonAt" to FieldValue.serverTimestamp(),
            "arrivingSoonAtMillis" to nowMillis,
            "arrivingDistanceMeters" to distanceMeters,
            "riderStatus" to "arriving_soon",
            "customerNotificationMessage" to customerMsg,
            "updatedAt" to FieldValue.serverTimestamp()
        )

        firestore.collection("orders").document(order.id)
            .set(orderUpdate, SetOptions.merge())
            .addOnSuccessListener {
                if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
                    firestore.collection(order.sourceDispatchCollection)
                        .document(order.sourceDispatchDocId)
                        .set(
                            mapOf(
                                "arrivingSoon" to true,
                                "arrivingDistanceMeters" to distanceMeters,
                                "riderStatus" to "arriving_soon",
                                "updatedAt" to FieldValue.serverTimestamp()
                            ),
                            SetOptions.merge()
                        )
                }

                // Also emit a customer-facing notification record in notifications collection
                val notifDoc = hashMapOf<String, Any>(
                    "type" to "RIDER_ARRIVING_SOON",
                    "orderId" to order.id,
                    "orderNumber" to order.orderNumber,
                    "restaurantId" to order.restaurantId,
                    "restaurantName" to order.restaurantName,
                    "customerName" to order.customerName,
                    "riderId" to (auth.currentUser?.uid ?: riderProfile.riderId),
                    "riderName" to riderName,
                    "distanceMeters" to distanceMeters,
                    "title" to "Il tuo rider sta arrivando!",
                    "message" to customerMsg,
                    "read" to false,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                firestore.collection("notifications")
                    .document("arriving_${order.id}")
                    .set(notifDoc, SetOptions.merge())

                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "Failed to trigger arriving-soon alert for ${order.id}: ${e.message}", e)
                onFailure(e)
            }
    }

    fun confirmOrderPickup(
        order: DeliveryOrder,
        verifiedPickupPin: String = "",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val waitedSeconds = if (order.arrivedAtRestaurantMillis > 0L) {
            ((System.currentTimeMillis() - order.arrivedAtRestaurantMillis) / 1000L).coerceAtLeast(0L)
        } else {
            order.restaurantWaitingSeconds
        }
        val updateData = hashMapOf<String, Any>(
            "orderStatus" to "OUT_FOR_DELIVERY",
            "status" to "OUT_FOR_DELIVERY",
            "riderStatus" to "picked_up",
            "pickedUpAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (verifiedPickupPin.isNotBlank()) {
            updateData["pickupPinVerified"] = true
            updateData["verifiedPickupPin"] = verifiedPickupPin
        }
        if (waitedSeconds > 0L) {
            updateData["restaurantWaitingSeconds"] = waitedSeconds
        }
        firestore.collection("orders").document(order.id)
            .set(updateData, SetOptions.merge())
            .addOnSuccessListener {
                if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
                    val dispatchPatch = hashMapOf<String, Any>(
                        "status" to "picked_up",
                        "orderStatus" to "OUT_FOR_DELIVERY",
                        "riderStatus" to "picked_up",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (verifiedPickupPin.isNotBlank()) {
                        dispatchPatch["pickupPinVerified"] = true
                        dispatchPatch["verifiedPickupPin"] = verifiedPickupPin
                    }
                    if (waitedSeconds > 0L) {
                        dispatchPatch["restaurantWaitingSeconds"] = waitedSeconds
                    }
                    firestore.collection(order.sourceDispatchCollection)
                        .document(order.sourceDispatchDocId)
                        .set(dispatchPatch, SetOptions.merge())
                }
                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to confirm pickup for ${order.id}: ${e.message}", e)
                onFailure(e)
            }
    }

    fun completeOrderDelivery(
        order: DeliveryOrder,
        remainingActiveOrderIds: List<String> = emptyList(),
        deliveryPhotoUrl: String = "",
        deliveryNote: String = "",
        verifiedDeliveryPin: String = "",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: ""
        val codCollected = if (order.isCodUnpaid) order.totalBillEuro else 0.0
        val platformFee = ((order.platformDeliveryFeeEuro.coerceAtLeast(0.0)) * 100.0).roundToInt() / 100.0
        val platformTips = ((order.platformTipsEuro.coerceAtLeast(0.0)) * 100.0).roundToInt() / 100.0
        val platformOwnerRevenue = ((platformFee + platformTips) * 100.0).roundToInt() / 100.0
        val completeDetail = resolveConfiguredRiderPayoutDetail(
            settings = currentRiderPayoutSettings,
            zoneName = order.zoneName,
            city = order.cityName,
            country = order.countryName,
            restaurantAddress = order.restaurantAddress,
            customerAddress = order.customerAddress,
            distanceKm = order.distanceKm,
            vehicleCategory = currentListeningProfile.effectiveVehicleCategory
        )
        val rawBasePayout = if (completeDetail.totalEuro > 0.0) {
            completeDetail.totalEuro
        } else {
            (order.riderEarningsEuro - order.surgeBonusAppliedEuro - order.badWeatherBonusAppliedEuro).coerceAtLeast(0.0)
        }
        val (completeSurgeBonus, completeWeatherBonus) = computeControlBonusesEuro(currentRiderControlSettings, rawBasePayout)
        val rawPayout = rawBasePayout + completeSurgeBonus + completeWeatherBonus
        val riderPayoutExcluded = ((rawPayout.coerceAtLeast(0.0)) * 100.0).roundToInt() / 100.0

        val updateData = hashMapOf<String, Any>(
            "orderStatus" to "DELIVERED",
            "status" to "DELIVERED",
            "riderEarningsEuro" to riderPayoutExcluded,
            "configuredRiderPayoutEuro" to riderPayoutExcluded,
            "surgeBonusAppliedEuro" to completeSurgeBonus,
            "badWeatherBonusAppliedEuro" to completeWeatherBonus,
            "riderVehicleCategory" to currentListeningProfile.effectiveVehicleCategory,
            "riderVehicleExtraPerKmEuro" to completeDetail.vehicleExtraPerKmEuro,
            "riderPayoutZoneMatched" to completeDetail.matchedZoneLabel.ifBlank { order.matchedPayoutZoneLabel },
            "riderDeliveryFeeShare" to 0.0,
            "riderTipShare" to 0.0,
            "rider_earnings_exclude_fee_and_tips" to true,
            "platformDeliveryFee" to platformFee,
            "platformTips" to platformTips,
            "platformOwnerDeliveryFeeEuro" to platformFee,
            "platformOwnerTipRevenueEuro" to platformTips,
            "platformOwnerRevenueEuro" to platformOwnerRevenue,
            "platformOwnerRevenue" to platformOwnerRevenue,
            "deliveryFeeAllocatedToPlatform" to true,
            "tipsAllocatedToPlatform" to true,
            "company_tip" to platformTips,
            "admin_fund" to platformOwnerRevenue,
            "distanceKm" to order.distanceKm,
            "codCollectedEuro" to codCollected,
            "isStripePaid" to order.isStripePaid,
            "paymentStatus" to if (order.isStripePaid || !order.isCodUnpaid) "PAID" else "CASH_COLLECTED",
            "deliveredAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (order.isStripePaid) {
            updateData["paymentMethod"] = "STRIPE"
            updateData["paymentChannel"] = order.paymentChannel.ifBlank { StripeCollectionMethod.PAYMENT_LINK_QR.wireValue }
            if (order.stripePaymentIntentId.isNotBlank()) updateData["stripePaymentIntentId"] = order.stripePaymentIntentId
            if (order.stripeCheckoutSessionId.isNotBlank()) updateData["stripeCheckoutSessionId"] = order.stripeCheckoutSessionId
        }
        if (deliveryPhotoUrl.isNotBlank()) {
            updateData["deliveryPhotoUrl"] = deliveryPhotoUrl
            updateData["proofOfDeliveryUrl"] = deliveryPhotoUrl
            updateData["proofOfDeliveryAt"] = FieldValue.serverTimestamp()
            updateData["hasPhotoProof"] = true
        }
        if (deliveryNote.isNotBlank()) {
            updateData["deliveryProofNote"] = deliveryNote
        }
        if (verifiedDeliveryPin.isNotBlank()) {
            updateData["deliveryPinVerified"] = true
            updateData["verifiedDeliveryPin"] = verifiedDeliveryPin
        }
        firestore.collection("orders").document(order.id)
            .set(updateData, SetOptions.merge())
            .addOnSuccessListener {
                if (platformOwnerRevenue > 0.0) {
                    val revenueDoc = hashMapOf<String, Any>(
                        "orderId" to order.id,
                        "orderNumber" to order.orderNumber,
                        "restaurantId" to order.restaurantId,
                        "restaurantName" to order.restaurantName,
                        "riderId" to uid,
                        "deliveryFee" to platformFee,
                        "deliveryManTips" to platformTips,
                        "platformDeliveryFee" to platformFee,
                        "platformTips" to platformTips,
                        "platformOwnerDeliveryFeeEuro" to platformFee,
                        "platformOwnerTipRevenueEuro" to platformTips,
                        "platformOwnerRevenueEuro" to platformOwnerRevenue,
                        "platformOwnerRevenue" to platformOwnerRevenue,
                        "company_tip" to platformTips,
                        "admin_fund" to platformOwnerRevenue,
                        "deliveryFeeSharePercent" to 100,
                        "tipsSharePercent" to 100,
                        "riderDeliveryFeeShare" to 0.0,
                        "riderTipShare" to 0.0,
                        "paymentType" to order.paymentType,
                        "purpose" to "platform_owner_delivery_and_tips_revenue",
                        "status" to "ALLOCATED_TO_PLATFORM_OWNER",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "timestamp" to System.currentTimeMillis()
                    )
                    firestore.collection("platform_revenue").document("rev_${order.id}")
                        .set(revenueDoc, SetOptions.merge())
                    firestore.collection("admin_funds").document(order.id)
                        .set(revenueDoc, SetOptions.merge())
                }
                if (!order.sourceDispatchCollection.isNullOrBlank() && !order.sourceDispatchDocId.isNullOrBlank()) {
                    val dispatchComplete = hashMapOf<String, Any>(
                        "status" to "completed",
                        "orderStatus" to "DELIVERED",
                        "platformOwnerDeliveryFeeEuro" to platformFee,
                        "platformOwnerTipRevenueEuro" to platformTips,
                        "platformOwnerRevenueEuro" to platformOwnerRevenue,
                        "deliveryFeeAllocatedToPlatform" to true,
                        "tipsAllocatedToPlatform" to true,
                        "riderDeliveryFeeShare" to 0.0,
                        "riderTipShare" to 0.0,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (deliveryPhotoUrl.isNotBlank()) {
                        dispatchComplete["deliveryPhotoUrl"] = deliveryPhotoUrl
                        dispatchComplete["proofOfDeliveryUrl"] = deliveryPhotoUrl
                    }
                    if (verifiedDeliveryPin.isNotBlank()) {
                        dispatchComplete["deliveryPinVerified"] = true
                        dispatchComplete["verifiedDeliveryPin"] = verifiedDeliveryPin
                    }
                    firestore.collection(order.sourceDispatchCollection)
                        .document(order.sourceDispatchDocId)
                        .set(dispatchComplete, SetOptions.merge())
                }
                if (uid.isNotBlank()) {
                    val canTakeMore = remainingActiveOrderIds.size < getEffectiveMaxActiveOrders()
                    val riderUpdate = hashMapOf<String, Any?>(
                        "isAvailable" to canTakeMore,
                        "availabilityStatus" to if (canTakeMore) "online" else "busy",
                        "status" to "online",
                        "isOnline" to true,
                        "online" to true,
                        "currentOrderId" to remainingActiveOrderIds.firstOrNull(),
                        "activeOrderIds" to remainingActiveOrderIds,
                        "lastDeliveredOrderId" to order.id,
                        "todayDeliveries" to FieldValue.increment(1L),
                        "totalDeliveries" to FieldValue.increment(1L),
                        "todayEarnings" to FieldValue.increment(riderPayoutExcluded),
                        "totalEarnings" to FieldValue.increment(riderPayoutExcluded),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (codCollected > 0.0) {
                        riderUpdate["cashInHand"] = FieldValue.increment(codCollected)
                    }
                    firestore.collection(COLLECTION_RIDERS).document(uid)
                        .set(riderUpdate, SetOptions.merge())
                }
                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to complete delivery for ${order.id}: ${e.message}", e)
                onFailure(e)
            }
    }

    private fun extractDeliveredTimestampMillis(doc: DocumentSnapshot): Long {
        val keys = listOf("deliveredAt", "completedAt", "updatedAt", "createdAt", "timestamp", "sentAt")
        for (key in keys) {
            val millis = parseFlexibleTimestampMillis(doc.get(key))
            if (millis != null && millis > 0L) return millis
        }
        return 0L
    }

    /**
     * Fetches all real completed/delivered orders assigned to this rider from Firestore
     * to power Daily Income, Monthly Report, and Yearly Report views.
     */
    fun fetchDeliveredOrderHistory(
        profile: RiderProfile,
        onResult: (List<DeliveredOrderHistoryItem>) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val queryIdentifiers = collectRawRiderIdentifiersForQuery(profile).ifEmpty {
            listOfNotNull(uid.takeIf { it.isNotBlank() })
        }
        if (queryIdentifiers.isEmpty()) {
            onResult(emptyList())
            return
        }

        fun runQuery(source: com.google.firebase.firestore.Source, allowCacheFallback: Boolean) {
            val qRiderId = if (queryIdentifiers.size == 1) {
                firestore.collection("orders").whereEqualTo("riderId", queryIdentifiers.first())
            } else {
                firestore.collection("orders").whereIn("riderId", queryIdentifiers)
            }
            val qAssignedId = if (queryIdentifiers.size == 1) {
                firestore.collection("orders").whereEqualTo("assignedRiderId", queryIdentifiers.first())
            } else {
                firestore.collection("orders").whereIn("assignedRiderId", queryIdentifiers)
            }

            val t1 = qRiderId.get(source)
            val t2 = qAssignedId.get(source)
            Tasks.whenAllComplete(t1, t2)
                .addOnSuccessListener {
                    serviceScope.launch {
                        if (!t1.isSuccessful && !t2.isSuccessful) {
                            if (allowCacheFallback) {
                                mainHandler.post {
                                    runQuery(com.google.firebase.firestore.Source.CACHE, allowCacheFallback = false)
                                }
                            } else {
                                val err = t1.exception ?: t2.exception
                                mainHandler.post {
                                    onError(err?.localizedMessage ?: err?.message ?: "রিপোর্ট লোড করা যায়নি")
                                }
                            }
                            return@launch
                        }

                        val combined = linkedMapOf<String, DocumentSnapshot>()
                        if (t1.isSuccessful) t1.result?.documents?.forEach { combined[it.id] = it }
                        if (t2.isSuccessful) t2.result?.documents?.forEach { combined[it.id] = it }

                        val deliveredDocs = combined.values.filter { doc ->
                            if (!doc.exists() || isDemoOrTestDoc(doc) || isTakeAwayOrDineIn(doc)) return@filter false
                            val norm = normalizeStatusKey(extractEffectiveOrderStatus(doc))
                            norm in setOf("delivered", "completed")
                        }

                        val missingRestIds = deliveredDocs
                            .map { extractRestaurantId(it).trim().substringAfterLast("/") }
                            .filter { it.isNotBlank() && !cachedRestaurantDocs.containsKey(it) }
                            .distinct()

                        val buildItemsAndEmit: () -> Unit = {
                            val items = deliveredDocs.map { doc ->
                                val rawRestId = extractRestaurantId(doc)
                                val cleanRestId = rawRestId.trim().substringAfterLast("/")
                                val restDoc = if (cleanRestId.isNotBlank()) cachedRestaurantDocs[cleanRestId] else null
                                val built = buildDeliveryOrder(
                                    doc = doc,
                                    restaurantId = cleanRestId.ifBlank { rawRestId },
                                    restaurantDoc = restDoc
                                )
                                val hasExcludedFlag = doc.extractSafeBoolean("rider_earnings_exclude_fee_and_tips") == true
                                val savedConfiguredPayout = doc.extractDoubleAcrossContainers("configuredRiderPayoutEuro")
                                val savedEarnings = doc.extractDoubleAcrossContainers("riderEarningsEuro", "riderEarnings", "riderPayout")
                                val savedFee = doc.extractDoubleAcrossContainers("platformOwnerDeliveryFeeEuro", "platformDeliveryFee", "deliveryFeeEuro", "deliveryFee", "delivery_fee", "deliveryCharge")
                                val savedTip = doc.extractDoubleAcrossContainers(
                                    "platformOwnerTipRevenueEuro", "platformTips",
                                    "deliveryManTips", "delivery_man_tips", "deliveryManTip",
                                    "tipEuro", "tip", "riderTip", "tipAmount"
                                ) ?: 0.0
                                val effectivePlatformFee = savedFee?.takeIf { it > 0.0 } ?: built.platformDeliveryFeeEuro
                                val effectivePlatformTip = savedTip.takeIf { it > 0.0 } ?: built.platformTipsEuro
                                val effectivePlatformRevenue = (((effectivePlatformFee + effectivePlatformTip) * 100.0).roundToInt() / 100.0)
                                    .coerceAtLeast(built.platformOwnerRevenueEuro)

                                val sanitizedSavedEarnings = when {
                                    savedConfiguredPayout != null && savedConfiguredPayout > 0.0 -> savedConfiguredPayout
                                    savedEarnings != null && hasExcludedFlag -> savedEarnings
                                    savedEarnings != null -> {
                                        val matchesFee = kotlin.math.abs(savedEarnings - effectivePlatformFee) < 0.05
                                        val matchesTip = effectivePlatformTip > 0.0 && kotlin.math.abs(savedEarnings - effectivePlatformTip) < 0.05
                                        val matchesFeePlusTip = kotlin.math.abs(savedEarnings - (effectivePlatformFee + effectivePlatformTip)) < 0.05
                                        if (matchesFee || matchesTip || matchesFeePlusTip) 0.0 else savedEarnings
                                    }
                                    else -> null
                                }
                                val effectiveEarnings = sanitizedSavedEarnings?.coerceAtLeast(0.0) ?: built.riderEarningsEuro
                                val isCod = built.isCodUnpaid
                                DeliveredOrderHistoryItem(
                                    orderId = built.id,
                                    orderNumber = built.orderNumber,
                                    restaurantName = built.restaurantName,
                                    customerName = built.customerName,
                                    distanceKm = built.distanceKm,
                                    earningsEuro = effectiveEarnings,
                                    deliveryManTipsEuro = effectivePlatformTip,
                                    platformOwnerRevenueEuro = effectivePlatformRevenue,
                                    codAmountEuro = if (isCod) built.totalBillEuro else 0.0,
                                    isCod = isCod,
                                    deliveredAtMillis = extractDeliveredTimestampMillis(doc)
                                )
                            }.sortedByDescending { it.deliveredAtMillis }
                            mainHandler.post { onResult(items) }
                        }

                        if (missingRestIds.isEmpty()) {
                            buildItemsAndEmit()
                        } else {
                            val restTasks = missingRestIds.map { restId ->
                                restId to firestore.collection(COLLECTION_RESTAURANTS).document(restId).get(source)
                            }
                            Tasks.whenAllComplete(restTasks.map { it.second })
                                .addOnSuccessListener {
                                    serviceScope.launch {
                                        restTasks.forEach { (restId, task) ->
                                            if (task.isSuccessful) cachedRestaurantDocs[restId] = task.result
                                        }
                                        buildItemsAndEmit()
                                    }
                                }
                                .addOnFailureListener {
                                    serviceScope.launch { buildItemsAndEmit() }
                                }
                        }
                    }
                }
                .addOnFailureListener { e ->
                    if (allowCacheFallback) {
                        runQuery(com.google.firebase.firestore.Source.CACHE, allowCacheFallback = false)
                    } else {
                        mainHandler.post {
                            onError(e.localizedMessage ?: e.message ?: "রিপোর্ট লোড করা যায়নি")
                        }
                    }
                }
        }

        runQuery(com.google.firebase.firestore.Source.SERVER, allowCacheFallback = true)
    }

    internal fun buildIncomeReport(
        orders: List<DeliveredOrderHistoryItem>,
        period: IncomeReportPeriod,
        nowMillis: Long = System.currentTimeMillis()
    ): RiderIncomeReport {
        fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0
        fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

        val calNow = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
        val currentYear = calNow.get(java.util.Calendar.YEAR)
        val currentMonth = calNow.get(java.util.Calendar.MONTH)
        val currentDayOfYear = calNow.get(java.util.Calendar.DAY_OF_YEAR)

        val monthNamesBn = listOf(
            "জানু", "ফেব্রু", "মার্চ", "এপ্রিল", "মে", "জুন",
            "জুলাই", "আগস্ট", "সেপ্টে", "অক্টো", "নভে", "ডিসে"
        )
        val fullMonthNamesBn = listOf(
            "জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "মে", "জুন",
            "জুলাই", "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর"
        )

        fun calendarFor(millis: Long): java.util.Calendar =
            java.util.Calendar.getInstance().apply { timeInMillis = millis }

        val periodOrders = orders.filter { item ->
            if (item.deliveredAtMillis <= 0L) return@filter false
            val c = calendarFor(item.deliveredAtMillis)
            val y = c.get(java.util.Calendar.YEAR)
            val m = c.get(java.util.Calendar.MONTH)
            val d = c.get(java.util.Calendar.DAY_OF_YEAR)
            when (period) {
                IncomeReportPeriod.DAILY -> y == currentYear && d == currentDayOfYear
                IncomeReportPeriod.MONTHLY -> y == currentYear && m == currentMonth
                IncomeReportPeriod.YEARLY -> y == currentYear
            }
        }

        val breakdown: List<PeriodBreakdownRow> = when (period) {
            IncomeReportPeriod.DAILY -> {
                // Last 7 days trend including Today
                (0..6).map { daysAgo ->
                    val dayCal = java.util.Calendar.getInstance().apply {
                        timeInMillis = nowMillis
                        add(java.util.Calendar.DAY_OF_YEAR, -daysAgo)
                    }
                    val targetYear = dayCal.get(java.util.Calendar.YEAR)
                    val targetDay = dayCal.get(java.util.Calendar.DAY_OF_YEAR)
                    val matching = orders.filter {
                        it.deliveredAtMillis > 0L && calendarFor(it.deliveredAtMillis).let { c ->
                            c.get(java.util.Calendar.YEAR) == targetYear &&
                                c.get(java.util.Calendar.DAY_OF_YEAR) == targetDay
                        }
                    }
                    val label = when (daysAgo) {
                        0 -> "আজ"
                        1 -> "গতকাল"
                        else -> "${dayCal.get(java.util.Calendar.DAY_OF_MONTH)} ${monthNamesBn[dayCal.get(java.util.Calendar.MONTH)]}"
                    }
                    PeriodBreakdownRow(
                        label = label,
                        deliveriesCount = matching.size,
                        earningsEuro = round2(matching.sumOf { it.earningsEuro }),
                        tipsEuro = round2(matching.sumOf { it.deliveryManTipsEuro }),
                        distanceKm = round1(matching.sumOf { it.distanceKm }),
                        codEuro = round2(matching.sumOf { it.codAmountEuro })
                    )
                }
            }
            IncomeReportPeriod.MONTHLY -> {
                // Week-by-week inside current month
                (1..5).mapNotNull { weekNum ->
                    val minDay = (weekNum - 1) * 7 + 1
                    val maxDay = if (weekNum == 5) 31 else weekNum * 7
                    val matching = periodOrders.filter {
                        val dayOfMonth = calendarFor(it.deliveredAtMillis).get(java.util.Calendar.DAY_OF_MONTH)
                        dayOfMonth in minDay..maxDay
                    }
                    val maxDaysInMonth = calNow.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
                    if (minDay > maxDaysInMonth && matching.isEmpty()) return@mapNotNull null
                    val cappedMax = maxDay.coerceAtMost(maxDaysInMonth)
                    PeriodBreakdownRow(
                        label = "সপ্তাহ $weekNum ($minDay-$cappedMax)",
                        deliveriesCount = matching.size,
                        earningsEuro = round2(matching.sumOf { it.earningsEuro }),
                        tipsEuro = round2(matching.sumOf { it.deliveryManTipsEuro }),
                        distanceKm = round1(matching.sumOf { it.distanceKm }),
                        codEuro = round2(matching.sumOf { it.codAmountEuro })
                    )
                }
            }
            IncomeReportPeriod.YEARLY -> {
                // Month-by-month breakdown for current year (Jan..currentMonth or active months)
                (0..11).mapNotNull { monthIndex ->
                    val matching = periodOrders.filter {
                        calendarFor(it.deliveredAtMillis).get(java.util.Calendar.MONTH) == monthIndex
                    }
                    if (monthIndex > currentMonth && matching.isEmpty()) return@mapNotNull null
                    PeriodBreakdownRow(
                        label = fullMonthNamesBn[monthIndex],
                        deliveriesCount = matching.size,
                        earningsEuro = round2(matching.sumOf { it.earningsEuro }),
                        tipsEuro = round2(matching.sumOf { it.deliveryManTipsEuro }),
                        distanceKm = round1(matching.sumOf { it.distanceKm }),
                        codEuro = round2(matching.sumOf { it.codAmountEuro })
                    )
                }.reversed()
            }
        }

        val totalEarnings = round2(periodOrders.sumOf { it.earningsEuro })
        val totalTips = round2(periodOrders.sumOf { it.deliveryManTipsEuro })
        val totalCount = periodOrders.size
        val totalDist = round1(periodOrders.sumOf { it.distanceKm })
        val totalCod = round2(periodOrders.sumOf { it.codAmountEuro })
        val avg = if (totalCount > 0) round2(totalEarnings / totalCount) else 0.0

        val title = when (period) {
            IncomeReportPeriod.DAILY -> "দৈনিক ইনকাম (${calNow.get(java.util.Calendar.DAY_OF_MONTH)} ${fullMonthNamesBn[currentMonth]})"
            IncomeReportPeriod.MONTHLY -> "মাসিক রিপোর্ট (${fullMonthNamesBn[currentMonth]} $currentYear)"
            IncomeReportPeriod.YEARLY -> "বার্ষিক রিপোর্ট ($currentYear)"
        }

        return RiderIncomeReport(
            period = period,
            periodTitle = title,
            totalEarningsEuro = totalEarnings,
            totalTipsEuro = totalTips,
            totalDeliveries = totalCount,
            totalDistanceKm = totalDist,
            totalCodCollectedEuro = totalCod,
            avgPerDeliveryEuro = avg,
            breakdown = breakdown,
            recentOrders = periodOrders.take(25)
        )
    }

    private fun parseOrderChatRoleNullable(rawRole: String?): OrderChatRole? {
        return when (normalizeStatusKey(rawRole)) {
            "customer", "client", "user", "cliente", "buyer" -> OrderChatRole.CUSTOMER
            "restaurant", "vendor", "merchant", "store", "partner", "ristorante", "kitchen", "shop" -> OrderChatRole.RESTAURANT
            "rider", "driver", "courier", "delivery_man", "deliveryman" -> OrderChatRole.RIDER
            else -> null
        }
    }

    private fun extractChatTimestampMillis(doc: DocumentSnapshot): Long {
        val tsKeys = listOf("createdAt", "timestamp", "sentAt", "updatedAt", "lastMessageAt")
        for (key in tsKeys) {
            val millis = parseFlexibleTimestampMillis(doc.get(key))
            if (millis != null && millis > 0L) return millis
        }
        return System.currentTimeMillis()
    }

    /**
     * Real-time private 1-to-1 pair Firestore chat listener across `orders/{orderId}/messages`.
     * Strictly keeps ONLY messages where `senderRole == RIDER || recipientRole == RIDER`
     * and `participants` is a 2-role array including `"rider"`.
     */
    fun listenToOrderChats(
        orderIds: List<String>,
        onMessagesChanged: (Map<String, List<OrderChatMessage>>) -> Unit
    ) {
        val cleanIds = orderIds.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val toRemove = orderChatListeners.keys.filter { it !in cleanIds }
        var removedAny = false
        toRemove.forEach { removedId ->
            orderChatListeners.remove(removedId)?.remove()
            latestOrderChatMessages.remove(removedId)
            removedAny = true
        }
        if (removedAny && cleanIds.isEmpty()) {
            val emptySnap = latestOrderChatMessages.toMap()
            mainHandler.post { onMessagesChanged(emptySnap) }
        }

        cleanIds.filter { it !in orderChatListeners }.forEach { orderId ->
            val reg = firestore.collection("orders")
                .document(orderId)
                .collection("messages")
                .addSnapshotListener { snap, error ->
                    if (error != null) {
                        Log.w(TAG, "Order chat listener error for $orderId: ${error.message}")
                        return@addSnapshotListener
                    }
                    serviceScope.launch {
                        try {
                            if (!orderChatListeners.containsKey(orderId)) return@launch
                            val uidLower = auth.currentUser?.uid?.trim()?.lowercase().orEmpty()
                            val docs = snap?.documents ?: emptyList()
                            val parsed = docs.mapNotNull { doc ->
                                val text = doc.extractString("text", "message", "body", "content")
                                if (text.isBlank()) return@mapNotNull null

                                val rawSenderRole = doc.extractString(
                                    "senderRole", "role", "senderType", "authorRole", "fromRole", "sender", "from"
                                )
                                val senderRole = parseOrderChatRoleNullable(rawSenderRole) ?: return@mapNotNull null

                                val rawParticipants = (doc.get("participants") as? List<*>)
                                    ?.mapNotNull { item ->
                                        parseOrderChatRoleNullable(item?.toString())?.wireValue
                                    }
                                    ?.distinct()
                                    ?: emptyList()

                                val rawRecipientRole = doc.extractString(
                                    "recipientRole", "toRole", "receiverRole", "targetRole",
                                    "recipientType", "toType", "receiverType", "targetType",
                                    "recipient", "to", "target"
                                )
                                val parsedRecipient = parseOrderChatRoleNullable(rawRecipientRole)
                                    ?: rawParticipants
                                        .mapNotNull { parseOrderChatRoleNullable(it) }
                                        .firstOrNull { it != senderRole }
                                    ?: if (senderRole == OrderChatRole.CUSTOMER || senderRole == OrderChatRole.RESTAURANT) {
                                        OrderChatRole.RIDER
                                    } else {
                                        null
                                    }
                                val recipientRole = parsedRecipient ?: return@mapNotNull null

                                val participants = if (rawParticipants.isNotEmpty()) {
                                    rawParticipants
                                } else {
                                    listOf(senderRole.wireValue, recipientRole.wireValue).distinct()
                                }

                                val senderId = doc.extractString("senderId", "uid", "userId", "authorId")
                                val senderName = doc.extractString("senderName", "name", "displayName", "userName", "authorName")
                                    .ifBlank {
                                        when (senderRole) {
                                            OrderChatRole.CUSTOMER -> "Customer"
                                            OrderChatRole.RESTAURANT -> "Restaurant"
                                            OrderChatRole.RIDER -> "Rider"
                                        }
                                    }
                                val tsMillis = extractChatTimestampMillis(doc)
                                val timeFormatted = doc.extractString("timeFormatted", "formattedTime")
                                    .ifBlank {
                                        java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                                            .format(java.util.Date(tsMillis))
                                    }
                                val readBy = (doc.get("readBy") as? List<*>)
                                    ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                                    ?: emptyList()
                                val readByLower = readBy.map { it.lowercase() }
                                val isReadByRider = doc.extractSafeBoolean("readByRider") == true ||
                                    "rider" in readByLower ||
                                    (uidLower.isNotBlank() && uidLower in readByLower) ||
                                    senderRole == OrderChatRole.RIDER

                                val msg = OrderChatMessage(
                                    id = doc.id,
                                    orderId = orderId,
                                    senderRole = senderRole,
                                    recipientRole = recipientRole,
                                    participants = participants,
                                    senderId = senderId,
                                    senderName = senderName,
                                    text = text,
                                    timestampMillis = tsMillis,
                                    timeFormatted = timeFormatted,
                                    readBy = readBy,
                                    isReadByRider = isReadByRider
                                )
                                if (!msg.isVisibleTo(OrderChatRole.RIDER)) {
                                    return@mapNotNull null
                                }
                                msg
                            }.sortedWith(
                                compareBy<OrderChatMessage> { it.timestampMillis }.thenBy { it.id }
                            )
                            latestOrderChatMessages[orderId] = parsed
                            val snapshotMap = latestOrderChatMessages.toMap()
                            mainHandler.post { onMessagesChanged(snapshotMap) }
                        } catch (t: Throwable) {
                            Log.e(TAG, "Order chat parse error for $orderId: ${t.message}", t)
                        }
                    }
                }
            orderChatListeners[orderId] = reg
        }
    }

    fun stopOrderChatListeners() {
        orderChatListeners.values.forEach { it.remove() }
        orderChatListeners.clear()
        latestOrderChatMessages.clear()
        markedReadChatMessageIds.clear()
    }

    fun sendOrderChatMessage(
        order: DeliveryOrder,
        profile: RiderProfile,
        recipientRole: OrderChatRole,
        text: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cleanText = text.trim()
        if (order.id.isBlank() || cleanText.isBlank()) {
            onFailure(IllegalArgumentException("Empty message or order ID"))
            return
        }
        if (recipientRole != OrderChatRole.CUSTOMER && recipientRole != OrderChatRole.RESTAURANT) {
            onFailure(IllegalArgumentException("Recipient must be Customer or Restaurant"))
            return
        }
        if (!isChatEligibleOrderStatus(order.status)) {
            onFailure(IllegalStateException("অর্ডার সম্পন্ন বা বাতিল হয়ে যাওয়ায় চ্যাট বন্ধ আছে।"))
            return
        }
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val riderName = profile.fullName.trim().ifBlank { "Food Rider" }
        val recipientName = when (recipientRole) {
            OrderChatRole.CUSTOMER -> order.customerName.trim().ifBlank { "Customer" }
            OrderChatRole.RESTAURANT -> order.restaurantName.trim().ifBlank { "Restaurant" }
            OrderChatRole.RIDER -> "Rider"
        }
        val nowMillis = System.currentTimeMillis()
        val timeFormatted = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
            .format(java.util.Date(nowMillis))
        val readByInit = listOfNotNull("rider", uid.takeIf { it.isNotBlank() }).distinct()
        val participantsPair = listOf(OrderChatRole.RIDER.wireValue, recipientRole.wireValue)

        val messagePayload = hashMapOf<String, Any>(
            "orderId" to order.id,
            "orderNumber" to order.orderNumber,
            "senderRole" to OrderChatRole.RIDER.wireValue,
            "recipientRole" to recipientRole.wireValue,
            "recipientName" to recipientName,
            "participants" to participantsPair,
            "senderId" to uid,
            "senderName" to riderName,
            "text" to cleanText,
            "message" to cleanText,
            "timestamp" to nowMillis,
            "createdAt" to FieldValue.serverTimestamp(),
            "timeFormatted" to timeFormatted,
            "readBy" to readByInit,
            "readByRider" to true
        )
        if (order.restaurantId.isNotBlank()) {
            messagePayload["restaurantId"] = order.restaurantId
        }

        firestore.collection("orders")
            .document(order.id)
            .collection("messages")
            .add(messagePayload)
            .addOnSuccessListener {
                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to send order chat message for ${order.id}: ${e.message}", e)
                onFailure(e)
            }
    }

    fun markOrderChatMessagesRead(
        orderId: String,
        messages: List<OrderChatMessage>
    ) {
        val cleanOrderId = orderId.trim()
        if (cleanOrderId.isBlank() || messages.isEmpty()) return
        val uid = auth.currentUser?.uid.orEmpty().trim()
        val unreadIncoming = messages.filter { msg ->
            msg.senderRole != OrderChatRole.RIDER &&
                !msg.isReadByRider &&
                "${cleanOrderId}_${msg.id}" !in markedReadChatMessageIds
        }
        if (unreadIncoming.isEmpty()) return
        val markers = listOfNotNull("rider", uid.takeIf { it.isNotBlank() }).distinct()
        unreadIncoming.forEach { msg ->
            val key = "${cleanOrderId}_${msg.id}"
            markedReadChatMessageIds.add(key)
            val patch = hashMapOf<String, Any>(
                "readByRider" to true,
                "readBy" to FieldValue.arrayUnion(*markers.toTypedArray())
            )
            firestore.collection("orders")
                .document(cleanOrderId)
                .collection("messages")
                .document(msg.id)
                .set(patch, SetOptions.merge())
        }
    }

    fun updateOrderStatus(
        orderId: String,
        newStatus: String,
        onSuccess: () -> Unit
    ) {
        val updateData = hashMapOf<String, Any>(
            "orderStatus" to newStatus,
            "status" to newStatus,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        firestore.collection("orders").document(orderId)
            .set(updateData, SetOptions.merge())
            .addOnSuccessListener {
                onSuccess()
            }
    }

    fun signOut() {
        stopListening()
        locallyDeclinedOrderIds.clear()
        lastSyncedPresenceKey = ""
        riderRequestsDocMissing = false
        try {
            auth.signOut()
            Log.i(TAG, "[FirebaseAuth] User signed out successfully")
        } catch (e: Exception) {
            Log.e(TAG, "signOut error: ${e.message}", e)
        }
    }

    fun stopOrdersListener() {
        isOrdersListenerActive = false
        candidateEvalJob?.cancel()
        candidateEvalJob = null
        reEvaluateIncomingCallback = null
        synchronized(evalLock) {
            ordersSnapshotVersion++
            ordersQueryBuckets.clear()
            dispatchCollectionSnapshots.clear()
            latestOrdersSnapshotDocs = emptyList()
        }
        lastDispatchedOrderSignature = null
        hadActiveIncomingOffer = false
        ordersListeners.forEach { it.remove() }
        ordersListeners.clear()
        pendingRestaurantFetches.clear()
        dispatchListeners.forEach { it.remove() }
        dispatchListeners.clear()
        activeOfferRestaurantListener?.remove()
        activeOfferRestaurantListener = null
    }

    private fun parseCashDepositRequest(
        doc: DocumentSnapshot,
        sourceCollection: String
    ): CashDepositRequest? {
        if (!doc.exists()) return null
        val amount = doc.extractDoubleAcrossContainers("amount", "amountEuro", "depositAmount", "cashAmount") ?: 0.0
        if (amount <= 0.0) return null
        val status = doc.extractString("status").ifBlank { "pending" }
        val createdAtMillis = extractDepositTimestampMillis(doc, listOf("createdAt", "timestamp", "submittedAt", "requestedAt"))
        val updatedAtMillis = extractDepositTimestampMillis(doc, listOf("updatedAt", "processedAt", "collectedAt", "approvedAt", "createdAt"))
        val slipUrl = doc.extractString("slipUrl", "paymentSlipUrl", "receiptUrl")
        val slipAttachment = doc.extractString("slipAttachment", "slipBase64").ifBlank { slipUrl }
        return CashDepositRequest(
            id = doc.id,
            riderId = doc.extractString("riderId", "riderAuthUid"),
            riderAuthUid = doc.extractString("riderAuthUid", "riderId"),
            riderName = doc.extractString("riderName", "fullName"),
            riderUsername = doc.extractString("riderUsername", "username"),
            amount = ((amount * 100.0).roundToInt() / 100.0),
            previousCashInHand = doc.extractDoubleAcrossContainers("previousCashInHand", "cashInHandAtRequest") ?: 0.0,
            slipUrl = slipUrl,
            slipAttachment = slipAttachment,
            note = doc.extractString("note", "referenceNote", "remarks"),
            status = status,
            cashDeducted = doc.extractSafeBoolean("cashDeducted", "cashInHandUpdated") == true,
            adminNote = doc.extractString("adminNote", "rejectionReason", "adminComment"),
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
            sourceCollection = sourceCollection
        )
    }

    private fun extractDepositTimestampMillis(doc: DocumentSnapshot, keys: List<String>): Long {
        for (key in keys) {
            val millis = parseFlexibleTimestampMillis(doc.get(key))
            if (millis != null && millis > 0L) return millis
        }
        return System.currentTimeMillis()
    }

    private fun mergeDepositCandidate(
        existing: CashDepositRequest,
        incoming: CashDepositRequest
    ): CashDepositRequest {
        fun rank(req: CashDepositRequest): Int = when {
            req.isApprovedOrCollected -> 3
            req.isRejected -> 2
            else -> 1
        }
        val preferred = when {
            rank(incoming) > rank(existing) -> incoming
            rank(existing) > rank(incoming) -> existing
            incoming.cashDeducted && !existing.cashDeducted -> incoming
            incoming.updatedAtMillis >= existing.updatedAtMillis -> incoming
            else -> existing
        }
        return preferred.copy(
            slipUrl = preferred.slipUrl.ifBlank { existing.slipUrl.ifBlank { incoming.slipUrl } },
            slipAttachment = preferred.slipAttachment.ifBlank { existing.slipAttachment.ifBlank { incoming.slipAttachment } },
            note = preferred.note.ifBlank { existing.note.ifBlank { incoming.note } },
            adminNote = preferred.adminNote.ifBlank { existing.adminNote.ifBlank { incoming.adminNote } },
            cashDeducted = existing.cashDeducted || incoming.cashDeducted,
            createdAtMillis = minOf(
                existing.createdAtMillis.takeIf { it > 0L } ?: Long.MAX_VALUE,
                incoming.createdAtMillis.takeIf { it > 0L } ?: Long.MAX_VALUE
            ).let { if (it == Long.MAX_VALUE) preferred.createdAtMillis else it }
        )
    }

    fun listenToCashDepositRequests(
        profile: RiderProfile,
        onRequestsChanged: (List<CashDepositRequest>) -> Unit
    ) {
        stopCashDepositListeners()
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val identifiers = collectRawRiderIdentifiersForQuery(profile).ifEmpty {
            listOfNotNull(uid.takeIf { it.isNotBlank() })
        }
        if (identifiers.isEmpty()) {
            onRequestsChanged(emptyList())
            return
        }

        val emitMerged: () -> Unit = {
            val byId = linkedMapOf<String, CashDepositRequest>()
            val bucketEntries = synchronized(evalLock) {
                cashDepositSnapshotsByBucket.entries.map { it.key to it.value }
            }
            bucketEntries.forEach { (bucketKey, docs) ->
                val sourceCollection = if (bucketKey.startsWith(COLLECTION_CASH_DEPOSITS)) {
                    COLLECTION_CASH_DEPOSITS
                } else {
                    COLLECTION_CASH_COLLECTION_REQUESTS
                }
                docs.forEach { doc ->
                    val parsed = parseCashDepositRequest(doc, sourceCollection) ?: return@forEach
                    val existing = byId[parsed.id]
                    byId[parsed.id] = if (existing == null) parsed else mergeDepositCandidate(existing, parsed)
                }
            }
            val sorted = byId.values.sortedByDescending { it.createdAtMillis }
            mainHandler.post { onRequestsChanged(sorted) }
        }

        val collections = listOf(COLLECTION_CASH_COLLECTION_REQUESTS, COLLECTION_CASH_DEPOSITS)
        val fieldNames = listOf("riderId", "riderAuthUid")
        collections.forEach { col ->
            fieldNames.forEach { field ->
                val bucketKey = "$col|$field"
                val query = if (identifiers.size == 1) {
                    firestore.collection(col).whereEqualTo(field, identifiers.first())
                } else {
                    firestore.collection(col).whereIn(field, identifiers)
                }
                val reg = query.addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w(TAG, "Cash deposit listener error [$bucketKey]: ${error.message}")
                        return@addSnapshotListener
                    }
                    synchronized(evalLock) {
                        cashDepositSnapshotsByBucket[bucketKey] = snapshot?.documents.orEmpty()
                    }
                    emitMerged()
                }
                cashDepositListeners.add(reg)
            }
        }
    }

    fun stopCashDepositListeners() {
        cashDepositListeners.forEach { it.remove() }
        cashDepositListeners.clear()
        synchronized(evalLock) {
            cashDepositSnapshotsByBucket.clear()
        }
    }

    fun submitCashDepositRequest(
        profile: RiderProfile,
        amount: Double,
        slipUrl: String,
        slipAttachment: String,
        note: String,
        onSuccess: (CashDepositRequest) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            onFailure(IllegalStateException("রাইডার আইডি পাওয়া যায়নি।"))
            return
        }
        val roundedAmount = ((amount * 100.0).roundToInt() / 100.0)
        if (roundedAmount <= 0.0) {
            onFailure(IllegalArgumentException("জমার পরিমাণ €0.00-এর বেশি হতে হবে।"))
            return
        }
        val resolvedRiderName = profile.fullName.trim()
            .ifBlank { profile.effectiveUsernameOrName }
        val resolvedUsername = profile.effectiveUsernameOrName
        val cleanNote = note.trim()
        val cleanSlipUrl = slipUrl.trim()
        val cleanSlipAttachment = slipAttachment.trim().ifBlank { cleanSlipUrl }
        val docRef = firestore.collection(COLLECTION_CASH_COLLECTION_REQUESTS).document()
        val docId = docRef.id

        val payload = hashMapOf<String, Any?>(
            "id" to docId,
            "requestId" to docId,
            "riderId" to uid,
            "riderAuthUid" to uid,
            "riderName" to resolvedRiderName,
            "riderUsername" to resolvedUsername,
            "riderEmail" to profile.email.trim(),
            "riderPhone" to profile.phoneNumber.trim(),
            "amount" to roundedAmount,
            "amountEuro" to roundedAmount,
            "previousCashInHand" to ((profile.cashInHand * 100.0).roundToInt() / 100.0),
            "cashInHandAtRequest" to ((profile.cashInHand * 100.0).roundToInt() / 100.0),
            "slipUrl" to cleanSlipUrl,
            "slipAttachment" to cleanSlipAttachment,
            "paymentSlipUrl" to cleanSlipUrl,
            "note" to cleanNote,
            "referenceNote" to cleanNote,
            "status" to "pending",
            "cashDeducted" to false,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )

        val mirrorRef = firestore.collection(COLLECTION_CASH_DEPOSITS).document(docId)
        val batch = firestore.batch()
        batch.set(docRef, payload)
        batch.set(mirrorRef, payload)
        batch.commit()
            .addOnSuccessListener {
                Log.i(TAG, "[CashDeposit SUBMITTED] id=$docId riderId=$uid ($resolvedUsername) amount=€$roundedAmount")
                val created = CashDepositRequest(
                    id = docId,
                    riderId = uid,
                    riderAuthUid = uid,
                    riderName = resolvedRiderName,
                    riderUsername = resolvedUsername,
                    amount = roundedAmount,
                    previousCashInHand = profile.cashInHand,
                    slipUrl = cleanSlipUrl,
                    slipAttachment = cleanSlipAttachment,
                    note = cleanNote,
                    status = "pending",
                    cashDeducted = false,
                    createdAtMillis = System.currentTimeMillis(),
                    updatedAtMillis = System.currentTimeMillis(),
                    sourceCollection = COLLECTION_CASH_COLLECTION_REQUESTS
                )
                onSuccess(created)
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to submit cash deposit request: ${e.message}", e)
                onFailure(e)
            }
    }

    /**
     * Ensures cashInHand updates cleanly once Admin approves/collects a cash deposit request.
     * Avoids double-deduction by checking whether Admin already decremented riders/{uid}.cashInHand
     * or marked cashDeducted = true on the deposit document.
     */
    fun reconcileApprovedCashDepositIfNeeded(
        uid: String,
        deposit: CashDepositRequest,
        onComplete: (Double?) -> Unit = {}
    ) {
        val cleanUid = uid.trim().ifBlank { auth.currentUser?.uid.orEmpty() }
        if (cleanUid.isBlank() || deposit.id.isBlank() || !deposit.isApprovedOrCollected || deposit.cashDeducted) {
            onComplete(null)
            return
        }
        val riderRef = firestore.collection(COLLECTION_RIDERS).document(cleanUid)
        val reqRef = firestore.collection(COLLECTION_CASH_COLLECTION_REQUESTS).document(deposit.id)
        val mirrorRef = firestore.collection(COLLECTION_CASH_DEPOSITS).document(deposit.id)

        firestore.runTransaction { tx ->
            val riderSnap = tx.get(riderRef)
            val reqSnap = tx.get(reqRef)
            val mirrorSnap = tx.get(mirrorRef)

            val alreadyDeductedFlag = (reqSnap.exists() && reqSnap.extractSafeBoolean("cashDeducted") == true) ||
                (mirrorSnap.exists() && mirrorSnap.extractSafeBoolean("cashDeducted") == true)
            val existingSettledIds = (riderSnap.get("settledDepositIds") as? List<*>)
                ?.mapNotNull { it?.toString()?.trim() }
                ?.toSet()
                ?: emptySet()

            if (alreadyDeductedFlag || deposit.id in existingSettledIds) {
                return@runTransaction null
            }

            val currentCash = riderSnap.extractDouble("cashInHand") ?: 0.0
            val prevCashAtRequest = deposit.previousCashInHand
            val adminAlreadyDecremented = prevCashAtRequest > 0.0 &&
                currentCash <= (prevCashAtRequest - deposit.amount + 0.01)

            val nextCash = if (adminAlreadyDecremented) {
                currentCash
            } else {
                ((currentCash - deposit.amount).coerceAtLeast(0.0) * 100.0).roundToInt() / 100.0
            }

            val riderPatch = hashMapOf<String, Any>(
                "cashInHand" to nextCash,
                "settledDepositIds" to FieldValue.arrayUnion(deposit.id),
                "lastCashCollectionAmount" to deposit.amount,
                "lastCashCollectionAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            tx.set(riderRef, riderPatch, SetOptions.merge())

            val depositPatch = hashMapOf<String, Any>(
                "cashDeducted" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (reqSnap.exists()) tx.set(reqRef, depositPatch, SetOptions.merge())
            if (mirrorSnap.exists()) tx.set(mirrorRef, depositPatch, SetOptions.merge())
            nextCash
        }.addOnSuccessListener { updatedCash ->
            onComplete(updatedCash)
        }.addOnFailureListener { e ->
            Log.w(TAG, "Cash deposit reconciliation skipped/failed for ${deposit.id}: ${e.message}")
            onComplete(null)
        }
    }

    // ==================== ADMIN LIVE HELP & SUPPORT CHAT ====================

    private val SUPPORT_THREAD_COLLECTIONS = listOf(
        "support_chats",
        "chattings",
        "supportChats",
        "chats",
        "helpdesk_chats",
        "help_support",
        "support_tickets",
        "conversations"
    )

    private val SUPPORT_FLAT_MESSAGE_COLLECTIONS = listOf(
        "support_messages",
        "supportMessages",
        "chat_messages"
    )

    private fun normalizeSupportPhoneVariants(rawPhone: String): Set<String> {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.length < 7) return emptySet()
        return buildSet {
            add(digits)
            if (digits.length >= 10) add(digits.takeLast(10))
            if (digits.length >= 9) add(digits.takeLast(9))
        }
    }

    private fun buildRiderIdentityContext(profile: RiderProfile): Triple<Set<String>, Set<String>, Set<String>> {
        val uidSet = buildSet {
            auth.currentUser?.uid?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
            profile.authUid.trim().takeIf { it.isNotBlank() }?.let { add(it) }
            profile.riderId.trim().takeIf { it.isNotBlank() }?.let { add(it) }
            profile.extraRiderIds.map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
        }
        val phoneSet = normalizeSupportPhoneVariants(profile.phoneNumber)
        val emailSet = buildSet {
            profile.email.trim().lowercase().takeIf { it.isNotBlank() }?.let { add(it) }
            auth.currentUser?.email?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
        return Triple(uidSet, phoneSet, emailSet)
    }

    private fun isRiderSupportThreadDoc(
        doc: DocumentSnapshot,
        uidSet: Set<String>,
        phoneSet: Set<String>,
        emailSet: Set<String>
    ): Boolean {
        if (!doc.exists()) return false
        val docId = doc.id.trim()
        val idMatchedByDocId = uidSet.any { uid ->
            docId == uid ||
                docId == "rider_$uid" ||
                docId == "delivery_man_$uid" ||
                docId == "deliveryman_$uid"
        }

        val docRole = doc.extractString("role", "userRole", "userType", "channel", "appType", "senderType", "participantRole")
            .lowercase()
        val isExplicitOtherRole = (docRole.contains("customer") || docRole.contains("restaurant") || docRole.contains("vendor") || docRole.contains("merchant")) &&
            !docRole.contains("rider") &&
            !docRole.contains("delivery") &&
            !docRole.contains("driver")

        val explicitRiderIds = listOf(
            doc.extractString("riderId", "rider_id", "deliveryManId", "delivery_man_id")
        ).filter { it.isNotBlank() }
        if (explicitRiderIds.any { it in uidSet }) return true

        val generalIds = listOf(
            doc.extractString("userId", "user_id"),
            doc.extractString("uid"),
            doc.extractString("authUid", "auth_uid"),
            doc.extractString("participantId", "targetUserId", "accountId", "senderId", "chatId")
        ).filter { it.isNotBlank() }

        val participantArrayMatches = (doc.get("participants") as? List<*>)
            ?.mapNotNull { it?.toString()?.trim() }
            ?.any { it in uidSet } == true

        val phoneMatches = if (phoneSet.isEmpty()) false else {
            listOf(
                doc.extractString("phone", "userPhone", "riderPhone", "phoneNumber", "mobile", "contactPhone")
            ).flatMap { normalizeSupportPhoneVariants(it) }.any { it in phoneSet }
        }

        val emailMatches = if (emailSet.isEmpty()) false else {
            listOf(
                doc.extractString("email", "userEmail", "riderEmail")
            ).map { it.lowercase() }.any { it in emailSet }
        }

        if (isExplicitOtherRole) return false
        return idMatchedByDocId || generalIds.any { it in uidSet } || participantArrayMatches || phoneMatches || emailMatches
    }

    private fun parseSupportMessageMap(
        id: String,
        threadId: String,
        sourceCollection: String,
        rawMap: Map<*, *>,
        uidSet: Set<String>,
        emailSet: Set<String>,
        fallbackTimestampMs: Long
    ): SupportChatMessage? {
        fun str(vararg keys: String): String {
            for (k in keys) {
                val v = rawMap[k]?.toString()?.trim()
                if (!v.isNullOrBlank() && !v.equals("null", ignoreCase = true)) return v
            }
            return ""
        }

        fun boolOrNull(vararg keys: String): Boolean? {
            for (k in keys) {
                when (val raw = rawMap[k]) {
                    is Boolean -> return raw
                    is String -> {
                        if (raw.equals("true", ignoreCase = true)) return true
                        if (raw.equals("false", ignoreCase = true)) return false
                    }
                    is Number -> return raw.toInt() != 0
                }
            }
            return null
        }

        val text = str("text", "message", "body", "content", "reply")
        val attachmentUrl = str("attachmentUrl", "imageUrl", "mediaUrl", "fileUrl", "attachment", "image", "slipUrl")
        if (text.isBlank() && attachmentUrl.isBlank()) return null

        val rawRole = str("senderRole", "role", "senderType", "userType", "authorRole", "from", "fromRole", "sender").lowercase()
        val senderId = str("senderId", "uid", "userId", "authorId", "fromId")
        val senderEmail = str("senderEmail", "email", "adminEmail").lowercase()
        val rawSenderName = str("senderName", "adminName", "name", "displayName", "authorName")

        val explicitAdminFlag = boolOrNull("isFromAdmin", "fromAdmin", "isAdmin", "adminReply")
        val isFromAdmin = when {
            explicitAdminFlag != null -> explicitAdminFlag
            rawRole.contains("admin") ||
                rawRole.contains("support") ||
                rawRole.contains("agent") ||
                rawRole.contains("staff") ||
                rawRole.contains("helpdesk") ||
                rawRole.contains("operator") ||
                rawRole.contains("moderator") -> true
            rawRole == "rider" ||
                rawRole.contains("delivery_man") ||
                rawRole.contains("deliveryman") ||
                rawRole.contains("delivery man") ||
                rawRole == "driver" -> false
            rawSenderName.startsWith("admin", ignoreCase = true) -> true
            senderEmail.isNotBlank() && senderEmail !in emailSet -> true
            senderId.isNotBlank() && senderId !in uidSet -> true
            else -> false
        }

        val senderRole = if (isFromAdmin) "admin" else "rider"
        val resolvedName = rawSenderName.ifBlank {
            if (isFromAdmin) {
                senderEmail.takeIf { it.isNotBlank() }?.let { "Admin ($it)" } ?: "Admin Support"
            } else {
                "You (Rider)"
            }
        }

        val rawTs = rawMap["createdAt"] ?: rawMap["timestamp"] ?: rawMap["sentAt"] ?: rawMap["created_at"] ?: rawMap["ts"]
        val tsMillis = (parseFlexibleTimestampMillis(rawTs) ?: fallbackTimestampMs)
            .takeIf { it > 0L } ?: System.currentTimeMillis()

        val timeFormatted = str("timeFormatted", "formattedTime").ifBlank {
            java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(tsMillis))
        }

        val readBy = (rawMap["readBy"] as? List<*>)
            ?.mapNotNull { it?.toString()?.trim()?.lowercase()?.takeIf { s -> s.isNotBlank() } }
            ?: emptyList()
        val isReadByRider = !isFromAdmin ||
            boolOrNull("readByRider", "read", "isRead", "seenByRider") == true ||
            "rider" in readBy ||
            uidSet.any { it.lowercase() in readBy }

        return SupportChatMessage(
            id = id,
            threadId = threadId,
            sourceCollection = sourceCollection,
            senderRole = senderRole,
            senderName = resolvedName,
            text = text,
            attachmentUrl = attachmentUrl,
            timestampMillis = tsMillis,
            timeFormatted = timeFormatted,
            isFromAdmin = isFromAdmin,
            isReadByRider = isReadByRider,
            isSyncedToServer = true
        )
    }

    private fun parseSupportMessageDoc(
        doc: DocumentSnapshot,
        threadId: String,
        sourceCollection: String,
        uidSet: Set<String>,
        emailSet: Set<String>
    ): SupportChatMessage? {
        val data = doc.data ?: return null
        val mutable = data.toMutableMap()
        if (!mutable.containsKey("createdAt") && !mutable.containsKey("timestamp")) {
            mutable["timestamp"] = extractChatTimestampMillis(doc)
        }
        return parseSupportMessageMap(
            id = doc.id,
            threadId = threadId,
            sourceCollection = sourceCollection,
            rawMap = mutable,
            uidSet = uidSet,
            emailSet = emailSet,
            fallbackTimestampMs = extractChatTimestampMillis(doc)
        )
    }

    fun listenToSupportChat(
        profile: RiderProfile,
        onUpdate: (SupportChatThreadInfo, List<SupportChatMessage>) -> Unit
    ) {
        stopSupportChatListeners()
        val (uidSet, phoneSet, emailSet) = buildRiderIdentityContext(profile)
        val primaryUid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uidSet.isEmpty() && phoneSet.isEmpty() && emailSet.isEmpty()) {
            mainHandler.post { onUpdate(SupportChatThreadInfo(), emptyList()) }
            return
        }

        fun scheduleSupportEmit() {
            supportChatEmitJob?.cancel()
            supportChatEmitJob = serviceScope.launch {
                delay(60L)
                try {
                    val (threadDocsSnap, subMsgsSnap, flatMsgsSnap) = synchronized(supportChatLock) {
                        Triple(
                            supportThreadDocsByKey.toMap(),
                            supportSubMessagesByKey.toMap(),
                            supportFlatMessagesByKey.toMap()
                        )
                    }

                    val colPriority = SUPPORT_THREAD_COLLECTIONS.withIndex().associate { (idx, col) -> col to idx }
                    val collectedMessages = mutableListOf<SupportChatMessage>()

                    // 1. Messages from subcollections of matched thread docs
                    subMsgsSnap.values.forEach { collectedMessages.addAll(it) }

                    // 2. Inline `messages` arrays on matched thread docs (if any)
                    val inlineThreadKeys = mutableSetOf<String>()
                    threadDocsSnap.forEach { (threadKey, doc) ->
                        val inlineList = doc.get("messages") as? List<*>
                        if (!inlineList.isNullOrEmpty()) {
                            inlineThreadKeys.add(threadKey)
                            val col = threadKey.substringBefore("|")
                            val docId = threadKey.substringAfter("|")
                            val baseTs = extractChatTimestampMillis(doc)
                            inlineList.forEachIndexed { idx, item ->
                                val map = item as? Map<*, *> ?: return@forEachIndexed
                                val parsed = parseSupportMessageMap(
                                    id = map["id"]?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: "inline_${docId}_$idx",
                                    threadId = docId,
                                    sourceCollection = col,
                                    rawMap = map,
                                    uidSet = uidSet,
                                    emailSet = emailSet,
                                    fallbackTimestampMs = baseTs
                                )
                                if (parsed != null) collectedMessages.add(parsed)
                            }
                        }
                    }

                    // 3. Flat messages collection fallback (e.g. support_messages)
                    val matchedDocIds = threadDocsSnap.keys.map { it.substringAfter("|") }.toSet()
                    flatMsgsSnap.values.flatten().forEach { msg ->
                        val msgThreadMatch = msg.threadId.isBlank() || msg.threadId in matchedDocIds || msg.threadId in uidSet
                        if (msgThreadMatch) {
                            collectedMessages.add(msg)
                        }
                    }

                    // Deduplicate cleanly across subcollection/inline/flat sources
                    val dedupedByContent = linkedMapOf<String, SupportChatMessage>()
                    collectedMessages
                        .sortedWith(compareBy<SupportChatMessage> { it.timestampMillis }.thenBy { it.id })
                        .forEach { msg ->
                            val bucketSec = msg.timestampMillis / 2000L
                            val sig = "${msg.senderRole}|${msg.text.trim()}|${msg.attachmentUrl}|$bucketSec"
                            val existing = dedupedByContent[sig]
                            if (existing == null || (!existing.isReadByRider && msg.isReadByRider)) {
                                dedupedByContent[sig] = msg
                            }
                        }
                    val finalMessages = dedupedByContent.values
                        .sortedWith(compareBy<SupportChatMessage> { it.timestampMillis }.thenBy { it.id })

                    // Choose best active thread doc
                    val chosenEntry = threadDocsSnap.entries.maxWithOrNull(
                        compareBy<Map.Entry<String, DocumentSnapshot>> { (key, _) ->
                            val subCount = subMsgsSnap[key]?.size ?: 0
                            val hasInline = key in inlineThreadKeys
                            if (subCount > 0 || hasInline) 1 else 0
                        }.thenBy { (_, doc) ->
                            extractChatTimestampMillis(doc)
                        }.thenByDescending { (key, _) ->
                            val col = key.substringBefore("|")
                            colPriority[col] ?: 99
                        }
                    )

                    val chosenKey = chosenEntry?.key
                    val chosenDoc = chosenEntry?.value
                    val chosenCol = chosenKey?.substringBefore("|") ?: "support_chats"
                    val chosenDocId = chosenKey?.substringAfter("|") ?: primaryUid
                    val hasSub = chosenKey != null && !subMsgsSnap[chosenKey].isNullOrEmpty()
                    val hasInline = chosenKey != null && chosenKey in inlineThreadKeys

                    activeSupportThreadCollection = chosenCol
                    activeSupportThreadDocId = chosenDocId
                    activeSupportThreadExists = chosenDoc != null
                    activeSupportThreadUsesInlineOnly = hasInline && !hasSub

                    val threadInfo = if (chosenDoc != null) {
                        SupportChatThreadInfo(
                            threadId = chosenDocId,
                            sourceCollection = chosenCol,
                            status = chosenDoc.extractString("status", "chatStatus").ifBlank { "active" },
                            channelLabel = chosenDoc.extractString("channelName", "channelLabel")
                                .ifBlank { "Rider App Helpdesk" },
                            connectedViaFirestore = true,
                            lastMessage = chosenDoc.extractString("lastMessage", "lastMessageText")
                                .ifBlank { finalMessages.lastOrNull()?.text.orEmpty() },
                            updatedAtMillis = extractChatTimestampMillis(chosenDoc)
                        )
                    } else {
                        SupportChatThreadInfo(
                            threadId = primaryUid,
                            sourceCollection = "support_chats",
                            status = "active",
                            channelLabel = "Rider App Helpdesk",
                            connectedViaFirestore = true,
                            lastMessage = finalMessages.lastOrNull()?.text.orEmpty(),
                            updatedAtMillis = finalMessages.lastOrNull()?.timestampMillis ?: 0L
                        )
                    }

                    mainHandler.post { onUpdate(threadInfo, finalMessages) }
                } catch (t: Throwable) {
                    Log.e(TAG, "Support chat emit error: ${t.message}", t)
                }
            }
        }

        fun ensureSubcollectionListener(col: String, docId: String) {
            val key = "$col|$docId"
            synchronized(supportChatLock) {
                if (supportSubcollectionListeners.containsKey(key)) return
                runCatching {
                    val reg = firestore.collection(col)
                        .document(docId)
                        .collection("messages")
                        .addSnapshotListener { snap, error ->
                            if (error != null) {
                                Log.w(TAG, "Support subcollection error [$key]: ${error.message}")
                                return@addSnapshotListener
                            }
                            runCatching {
                                val msgs = snap?.documents.orEmpty().mapNotNull { msgDoc ->
                                    parseSupportMessageDoc(
                                        doc = msgDoc,
                                        threadId = docId,
                                        sourceCollection = col,
                                        uidSet = uidSet,
                                        emailSet = emailSet
                                    )
                                }
                                synchronized(supportChatLock) {
                                    supportSubMessagesByKey[key] = msgs
                                }
                                scheduleSupportEmit()
                            }.onFailure { t ->
                                Log.e(TAG, "Support subcollection parse error [$key]: ${t.message}", t)
                            }
                        }
                    supportSubcollectionListeners[key] = reg
                }.onFailure { t ->
                    Log.w(TAG, "Failed attaching support subcollection [$key]: ${t.message}")
                }
            }
        }

        fun handleMatchedThreadSnapshot(col: String, doc: DocumentSnapshot) {
            runCatching {
                val key = "$col|${doc.id}"
                if (doc.exists() && isRiderSupportThreadDoc(doc, uidSet, phoneSet, emailSet)) {
                    synchronized(supportChatLock) {
                        supportThreadDocsByKey[key] = doc
                    }
                    ensureSubcollectionListener(col, doc.id)
                    scheduleSupportEmit()
                } else if (!doc.exists()) {
                    val removed = synchronized(supportChatLock) {
                        supportThreadDocsByKey.remove(key) != null
                    }
                    if (removed) scheduleSupportEmit()
                }
            }.onFailure { t ->
                Log.w(TAG, "Support thread match error [$col/${doc.id}]: ${t.message}")
            }
        }

        // 1. Collection listeners across candidate support thread collections
        SUPPORT_THREAD_COLLECTIONS.forEach { col ->
            runCatching {
                val reg = firestore.collection(col).addSnapshotListener { snap, error ->
                    if (error != null) {
                        Log.w(TAG, "Support thread collection listener error [$col]: ${error.message}")
                        return@addSnapshotListener
                    }
                    runCatching {
                        val docs = snap?.documents.orEmpty()
                        val matchedIds = mutableSetOf<String>()
                        synchronized(supportChatLock) {
                            val staleKeys = supportThreadDocsByKey.keys.filter { it.startsWith("$col|") }
                            val validNewKeys = mutableSetOf<String>()
                            docs.forEach { doc ->
                                if (isRiderSupportThreadDoc(doc, uidSet, phoneSet, emailSet)) {
                                    val key = "$col|${doc.id}"
                                    supportThreadDocsByKey[key] = doc
                                    validNewKeys.add(key)
                                    matchedIds.add(doc.id)
                                }
                            }
                            staleKeys.filter { it !in validNewKeys }.forEach { stale ->
                                supportThreadDocsByKey.remove(stale)
                            }
                        }
                        matchedIds.forEach { docId -> ensureSubcollectionListener(col, docId) }
                        scheduleSupportEmit()
                    }.onFailure { t ->
                        Log.e(TAG, "Support thread snapshot error [$col]: ${t.message}", t)
                    }
                }
                supportDiscoveryListeners.add(reg)
            }.onFailure { t ->
                Log.w(TAG, "Failed attaching support collection [$col]: ${t.message}")
            }
        }

        // 2. Direct document listeners on likely doc IDs in primary collections (in case list rules are restricted)
        val candidateDocIds = buildSet {
            uidSet.forEach { uid ->
                add(uid)
                add("rider_$uid")
                add("delivery_man_$uid")
                add("deliveryman_$uid")
            }
        }
        listOf("support_chats", "chattings", "supportChats", "chats").forEach { col ->
            candidateDocIds.forEach { docId ->
                runCatching {
                    val reg = firestore.collection(col).document(docId)
                        .addSnapshotListener { doc, error ->
                            if (error != null) return@addSnapshotListener
                            if (doc != null) {
                                handleMatchedThreadSnapshot(col, doc)
                            }
                        }
                    supportDiscoveryListeners.add(reg)
                }.onFailure { t ->
                    Log.w(TAG, "Failed attaching support direct doc [$col/$docId]: ${t.message}")
                }
            }
        }

        // 3. Flat support message collections fallback
        SUPPORT_FLAT_MESSAGE_COLLECTIONS.forEach { flatCol ->
            runCatching {
                val reg = firestore.collection(flatCol).addSnapshotListener { snap, error ->
                    if (error != null) {
                        Log.w(TAG, "Support flat messages error [$flatCol]: ${error.message}")
                        return@addSnapshotListener
                    }
                    runCatching {
                        val docs = snap?.documents.orEmpty()
                        val matched = docs.mapNotNull { doc ->
                            val threadId = doc.extractString("threadId", "chatId", "conversationId", "roomId")
                            val riderMatch = isRiderSupportThreadDoc(doc, uidSet, phoneSet, emailSet)
                            val activeIdMatch = threadId.isNotBlank() && synchronized(supportChatLock) {
                                supportThreadDocsByKey.keys.any { it.endsWith("|$threadId") }
                            }
                            if (!riderMatch && !activeIdMatch) return@mapNotNull null
                            parseSupportMessageDoc(
                                doc = doc,
                                threadId = threadId.ifBlank { primaryUid },
                                sourceCollection = flatCol,
                                uidSet = uidSet,
                                emailSet = emailSet
                            )
                        }
                        synchronized(supportChatLock) {
                            supportFlatMessagesByKey[flatCol] = matched
                        }
                        scheduleSupportEmit()
                    }.onFailure { t ->
                        Log.e(TAG, "Support flat messages parse error [$flatCol]: ${t.message}", t)
                    }
                }
                supportFlatMessageListeners.add(reg)
            }.onFailure { t ->
                Log.w(TAG, "Failed attaching flat support collection [$flatCol]: ${t.message}")
            }
        }
    }

    fun stopSupportChatListeners() {
        supportChatEmitJob?.cancel()
        supportChatEmitJob = null
        synchronized(supportChatLock) {
            supportDiscoveryListeners.forEach { it.remove() }
            supportDiscoveryListeners.clear()
            supportSubcollectionListeners.values.forEach { it.remove() }
            supportSubcollectionListeners.clear()
            supportFlatMessageListeners.forEach { it.remove() }
            supportFlatMessageListeners.clear()
            supportThreadDocsByKey.clear()
            supportSubMessagesByKey.clear()
            supportFlatMessagesByKey.clear()
        }
        markedReadSupportMessageKeys.clear()
        activeSupportThreadCollection = "support_chats"
        activeSupportThreadDocId = ""
        activeSupportThreadExists = false
        activeSupportThreadUsesInlineOnly = false
    }

    fun sendSupportChatMessage(
        profile: RiderProfile,
        text: String,
        attachmentUrl: String = "",
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val cleanText = text.trim()
        val cleanAttachment = attachmentUrl.trim()
        if (cleanText.isBlank() && cleanAttachment.isBlank()) {
            onFailure(IllegalArgumentException("Empty support message"))
            return
        }
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            onFailure(IllegalStateException("রাইডার আইডি পাওয়া যায়নি।"))
            return
        }

        val targetCol = activeSupportThreadCollection.ifBlank { "support_chats" }
        val targetDocId = activeSupportThreadDocId.ifBlank { uid }
        val threadExists = activeSupportThreadExists
        val usesInlineOnly = activeSupportThreadUsesInlineOnly

        val resolvedRiderName = profile.fullName.trim().ifBlank { profile.effectiveUsernameOrName }
        val nowMillis = System.currentTimeMillis()
        val timeFormatted = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(nowMillis))
        val previewText = cleanText.ifBlank { "📷 সংযুক্ত ছবি" }

        val threadRef = firestore.collection(targetCol).document(targetDocId)
        val msgRef = threadRef.collection("messages").document()

        val messagePayload = hashMapOf<String, Any>(
            "id" to msgRef.id,
            "chatId" to targetDocId,
            "threadId" to targetDocId,
            "text" to cleanText,
            "message" to cleanText,
            "body" to cleanText,
            "content" to cleanText,
            "senderRole" to "rider",
            "role" to "rider",
            "senderType" to "rider",
            "userType" to "rider",
            "channel" to "rider",
            "senderId" to uid,
            "riderId" to uid,
            "senderName" to resolvedRiderName,
            "senderPhone" to profile.phoneNumber.trim(),
            "recipientRole" to "admin",
            "isAdmin" to false,
            "isFromAdmin" to false,
            "timestamp" to nowMillis,
            "createdAt" to FieldValue.serverTimestamp(),
            "timeFormatted" to timeFormatted,
            "readByRider" to true,
            "readByAdmin" to false,
            "readBy" to listOfNotNull("rider", uid),
            "syncedToApp" to true
        )
        if (cleanAttachment.isNotBlank()) {
            messagePayload["attachmentUrl"] = cleanAttachment
            messagePayload["imageUrl"] = cleanAttachment
            messagePayload["mediaUrl"] = cleanAttachment
        }

        val threadPatch = hashMapOf<String, Any>(
            "id" to targetDocId,
            "chatId" to targetDocId,
            "userId" to uid,
            "riderId" to uid,
            "authUid" to uid,
            "phone" to profile.phoneNumber.trim(),
            "userPhone" to profile.phoneNumber.trim(),
            "riderPhone" to profile.phoneNumber.trim(),
            "email" to profile.email.trim(),
            "lastMessage" to previewText,
            "lastMessageText" to previewText,
            "lastSenderRole" to "rider",
            "lastMessageSender" to "rider",
            "lastMessageAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "status" to "active",
            "unreadByAdmin" to FieldValue.increment(1),
            "unreadCount" to FieldValue.increment(1),
            "adminUnreadCount" to FieldValue.increment(1),
            "connectedViaFirestore" to true
        )

        val existingDocName = synchronized(supportChatLock) {
            supportThreadDocsByKey["$targetCol|$targetDocId"]
                ?.extractString("name", "userName", "riderName")
                .orEmpty()
        }
        if (existingDocName.isBlank()) {
            threadPatch["name"] = resolvedRiderName
            threadPatch["userName"] = resolvedRiderName
            threadPatch["riderName"] = resolvedRiderName
        }

        if (!threadExists) {
            threadPatch["role"] = "rider"
            threadPatch["userType"] = "rider"
            threadPatch["userRole"] = "delivery_man"
            threadPatch["channel"] = "rider"
            threadPatch["channelName"] = "Rider App Helpdesk"
            threadPatch["appType"] = "rider"
            threadPatch["sourceApp"] = "Food Rider App"
            threadPatch["createdAt"] = FieldValue.serverTimestamp()
        }

        if (usesInlineOnly) {
            val inlineMap = HashMap<String, Any>(messagePayload).apply {
                this["createdAt"] = nowMillis
            }
            threadPatch["messages"] = FieldValue.arrayUnion(inlineMap)
        }

        val batch = firestore.batch()
        batch.set(threadRef, threadPatch, SetOptions.merge())
        batch.set(msgRef, messagePayload)
        batch.commit()
            .addOnSuccessListener {
                Log.i(TAG, "[SupportChat SENT] col=$targetCol doc=$targetDocId msgId=${msgRef.id}")
                onSuccess()
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to send support chat message: ${e.message}", e)
                onFailure(e)
            }
    }

    fun markSupportChatMessagesRead(messages: List<SupportChatMessage>) {
        if (messages.isEmpty()) return
        val uid = auth.currentUser?.uid.orEmpty().trim()
        val unreadIncoming = messages.filter { msg ->
            msg.isFromAdmin &&
                !msg.isReadByRider &&
                "${msg.sourceCollection}|${msg.threadId}|${msg.id}" !in markedReadSupportMessageKeys
        }
        if (unreadIncoming.isEmpty()) return

        val markers = listOfNotNull("rider", uid.takeIf { it.isNotBlank() }).distinct()
        val touchedThreads = mutableSetOf<Pair<String, String>>()
        unreadIncoming.forEach { msg ->
            val key = "${msg.sourceCollection}|${msg.threadId}|${msg.id}"
            markedReadSupportMessageKeys.add(key)
            if (msg.sourceCollection in SUPPORT_FLAT_MESSAGE_COLLECTIONS) {
                firestore.collection(msg.sourceCollection)
                    .document(msg.id)
                    .set(
                        mapOf(
                            "readByRider" to true,
                            "read" to true,
                            "readBy" to FieldValue.arrayUnion(*markers.toTypedArray())
                        ),
                        SetOptions.merge()
                    )
            } else if (msg.threadId.isNotBlank() && !msg.id.startsWith("inline_")) {
                touchedThreads.add(msg.sourceCollection to msg.threadId)
                firestore.collection(msg.sourceCollection)
                    .document(msg.threadId)
                    .collection("messages")
                    .document(msg.id)
                    .set(
                        mapOf(
                            "readByRider" to true,
                            "read" to true,
                            "readBy" to FieldValue.arrayUnion(*markers.toTypedArray())
                        ),
                        SetOptions.merge()
                    )
            }
        }

        touchedThreads.forEach { (col, threadId) ->
            firestore.collection(col)
                .document(threadId)
                .set(
                    mapOf(
                        "unreadByRider" to 0,
                        "riderUnreadCount" to 0
                    ),
                    SetOptions.merge()
                )
        }
    }

    fun computeControlBonusesEuro(
        settings: RiderControlSettings,
        baseAmountEuro: Double
    ): Pair<Double, Double> {
        fun round2(v: Double): Double = (v * 100.0).roundToInt() / 100.0
        val surgeBonus = if (settings.peakHourSurgeBonus) {
            when {
                settings.peakHourSurgeBonusEuro > 0.0 -> round2(settings.peakHourSurgeBonusEuro)
                settings.peakHourMultiplier > 1.0 -> round2(baseAmountEuro.coerceAtLeast(0.0) * (settings.peakHourMultiplier - 1.0))
                else -> 1.50
            }
        } else {
            0.0
        }
        val weatherBonus = if (settings.badWeatherDeliveryBonus) {
            if (settings.badWeatherDeliveryBonusEuro > 0.0) round2(settings.badWeatherDeliveryBonusEuro) else 1.50
        } else {
            0.0
        }
        return surgeBonus to weatherBonus
    }

    private fun extractDocIsStripePaid(doc: DocumentSnapshot, fallbackDoc: DocumentSnapshot? = null): Boolean {
        val paidStatuses = setOf("paid", "succeeded", "complete", "completed", "captured", "settled")
        val stripeFlag = doc.extractSafeBoolean("isStripePaid", "stripePaid") == true ||
            fallbackDoc?.extractSafeBoolean("isStripePaid", "stripePaid") == true
        if (stripeFlag) return true

        val payStatus = doc.extractStringAcrossContainers("paymentStatus", "payment_status", "stripePaymentStatus", "checkoutStatus")
            .ifBlank { fallbackDoc?.extractStringAcrossContainers("paymentStatus", "stripePaymentStatus", "checkoutStatus").orEmpty() }
            .trim()
            .lowercase(Locale.US)
        val methodRaw = doc.extractStringAcrossContainers("paymentMethod", "paymentType", "paymentChannel", "collectionChannel", "paidVia")
            .ifBlank { fallbackDoc?.extractStringAcrossContainers("paymentMethod", "paymentType", "paymentChannel").orEmpty() }
            .trim()
            .lowercase(Locale.US)
        val piId = doc.extractStringAcrossContainers("stripePaymentIntentId", "paymentIntentId")
        val sessionId = doc.extractStringAcrossContainers("stripeCheckoutSessionId", "checkoutSessionId", "sessionId")
        val isPaidFlag = doc.extractSafeBoolean("isPaid") == true || fallbackDoc?.extractSafeBoolean("isPaid") == true
        val hasStripeSignature = methodRaw.contains("stripe") || piId.isNotBlank() || sessionId.isNotBlank()

        return (payStatus in paidStatuses && (hasStripeSignature || doc.extractSafeBoolean("convertedFromCod") == true)) ||
            (isPaidFlag && hasStripeSignature)
    }

    private fun isDocCashOnDelivery(doc: DocumentSnapshot, fallbackDoc: DocumentSnapshot? = null): Boolean {
        if (extractDocIsStripePaid(doc, fallbackDoc)) return false
        val payStatus = doc.extractStringAcrossContainers("paymentStatus", "payment_status", "stripePaymentStatus", "checkoutStatus")
            .ifBlank { fallbackDoc?.extractStringAcrossContainers("paymentStatus", "stripePaymentStatus").orEmpty() }
            .trim()
            .lowercase(Locale.US)
        if (payStatus in setOf("paid", "succeeded", "settled", "captured")) return false
        val paymentMethodRaw = doc.extractStringAcrossContainers("paymentMethod", "paymentType", "paymentMode", "paymentStatus")
            .ifBlank { fallbackDoc?.extractStringAcrossContainers("paymentMethod", "paymentType", "paymentMode", "paymentStatus").orEmpty() }
            .ifBlank { "ONLINE" }
        val isCod = paymentMethodRaw.contains("COD", ignoreCase = true) ||
            paymentMethodRaw.contains("CASH", ignoreCase = true)
        val explicitlyPaidOnline = doc.extractSafeBoolean("isBankPaid", "isPaid") == true
        return isCod && !explicitlyPaidOnline
    }

    // ------------------------------------------------------------------------
    // Instant Wallet Withdrawals (`withdrawal_requests`)
    // ------------------------------------------------------------------------

    fun listenToWithdrawalRequests(
        profile: RiderProfile,
        onUpdate: (List<WalletWithdrawalRequest>) -> Unit
    ) {
        stopWithdrawalRequestsListener()
        val idSet = collectRiderIdentifiers(profile)
        if (idSet.isEmpty()) {
            onUpdate(emptyList())
            return
        }
        val collections = listOf("withdrawal_requests", "rider_withdrawals")

        fun emitMerged() {
            val allDocs = synchronized(withdrawalRequestsLock) {
                withdrawalSnapshotsByBucket.entries.flatMap { (bucket, docs) ->
                    docs.map { bucket to it }
                }
            }
            val parsed = linkedMapOf<String, WalletWithdrawalRequest>()
            allDocs.forEach { (col, doc) ->
                val rid = doc.extractString("riderId", "rider_id", "riderAuthUid", "authUid", "userId", "uid").trim().lowercase()
                val rEmail = doc.extractString("riderEmail", "email").trim().lowercase()
                if (rid !in idSet && rEmail !in idSet) return@forEach
                val amount = doc.extractDoubleAcrossContainers("amountEuro", "amount", "requestedAmount") ?: 0.0
                if (amount <= 0.0) return@forEach
                val createdMs = extractDocTimestampMillis(doc)
                parsed["$col|${doc.id}"] = WalletWithdrawalRequest(
                    id = doc.id,
                    riderId = doc.extractString("riderId", "rider_id").ifBlank { profile.riderId },
                    riderAuthUid = doc.extractString("riderAuthUid", "authUid", "userId").ifBlank { profile.authUid },
                    riderName = doc.extractString("riderName", "name").ifBlank { profile.fullName },
                    amountEuro = ((amount * 100.0).roundToInt() / 100.0),
                    method = doc.extractString("method", "payoutMethod").ifBlank { "IBAN" },
                    accountDetails = doc.extractString("accountDetails", "iban", "account", "destination"),
                    note = doc.extractString("note", "notes"),
                    status = doc.extractString("status").ifBlank { "pending" },
                    createdAtMillis = createdMs,
                    sourceCollection = col
                )
            }
            val sorted = parsed.values.sortedByDescending { it.createdAtMillis }
            mainHandler.post { onUpdate(sorted) }
        }

        collections.forEach { col ->
            val reg = firestore.collection(col)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.d(TAG, "Withdrawal listener [$col] skipped: ${err.message}")
                        return@addSnapshotListener
                    }
                    synchronized(withdrawalRequestsLock) {
                        withdrawalSnapshotsByBucket[col] = snap?.documents ?: emptyList()
                    }
                    emitMerged()
                }
            withdrawalListeners.add(reg)
        }
    }

    fun stopWithdrawalRequestsListener() {
        synchronized(withdrawalRequestsLock) {
            withdrawalListeners.forEach { it.remove() }
            withdrawalListeners.clear()
            withdrawalSnapshotsByBucket.clear()
        }
    }

    fun submitWalletWithdrawalRequest(
        profile: RiderProfile,
        amountEuro: Double,
        method: String,
        accountDetails: String,
        note: String,
        onSuccess: (WalletWithdrawalRequest) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            onFailure(IllegalStateException("রাইডার আইডি পাওয়া যায়নি।"))
            return
        }
        val roundedAmount = ((amountEuro * 100.0).roundToInt() / 100.0)
        if (roundedAmount <= 0.0) {
            onFailure(IllegalArgumentException("সঠিক পরিমাণ (০ ইউরোর বেশি) লিখুন।"))
            return
        }
        val cleanDetails = accountDetails.trim()
        if (cleanDetails.isBlank()) {
            onFailure(IllegalArgumentException("IBAN বা পেমেন্ট একাউন্টের তথ্য দিন।"))
            return
        }
        val ref = firestore.collection("withdrawal_requests").document()
        val nowMs = System.currentTimeMillis()
        val payload = hashMapOf<String, Any>(
            "id" to ref.id,
            "riderId" to profile.riderId.ifBlank { uid },
            "riderAuthUid" to uid,
            "userId" to uid,
            "riderName" to profile.fullName.trim().ifBlank { profile.effectiveUsernameOrName },
            "riderEmail" to profile.email.trim(),
            "riderPhone" to profile.phoneNumber.trim(),
            "amountEuro" to roundedAmount,
            "amount" to roundedAmount,
            "currency" to "EUR",
            "method" to method.trim().ifBlank { "IBAN" },
            "accountDetails" to cleanDetails,
            "note" to note.trim(),
            "status" to "pending",
            "instantRequest" to true,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "timestamp" to nowMs
        )
        ref.set(payload)
            .addOnSuccessListener {
                onSuccess(
                    WalletWithdrawalRequest(
                        id = ref.id,
                        riderId = profile.riderId.ifBlank { uid },
                        riderAuthUid = uid,
                        riderName = profile.fullName.trim().ifBlank { profile.effectiveUsernameOrName },
                        amountEuro = roundedAmount,
                        method = method.trim().ifBlank { "IBAN" },
                        accountDetails = cleanDetails,
                        note = note.trim(),
                        status = "pending",
                        createdAtMillis = nowMs,
                        sourceCollection = "withdrawal_requests"
                    )
                )
            }
            .addOnFailureListener { onFailure(it) }
    }

    // ------------------------------------------------------------------------
    // In-App Shift Slot Booking (`shift_slots`, `rider_shifts`)
    // ------------------------------------------------------------------------

    fun listenToShiftSlots(
        profile: RiderProfile,
        onUpdate: (List<ShiftSlotItem>) -> Unit
    ) {
        stopShiftSlotsListeners()
        val idSet = collectRiderIdentifiers(profile)
        val collections = listOf("shift_slots", "rider_shifts")

        fun emitMerged() {
            val allDocs = synchronized(shiftSlotsLock) {
                shiftSlotsSnapshotsByBucket.entries.flatMap { (col, docs) ->
                    docs.map { col to it }
                }
            }
            val result = linkedMapOf<String, ShiftSlotItem>()
            allDocs.forEach { (col, doc) ->
                val activeFlag = doc.extractSafeBoolean("isActive", "active", "enabled")
                if (activeFlag == false) return@forEach
                val title = doc.extractString("title", "name", "shiftName", "slotName", "label")
                val startTime = doc.extractString("startTime", "start", "from", "openTime")
                val endTime = doc.extractString("endTime", "end", "to", "closeTime")
                if (title.isBlank() && startTime.isBlank()) return@forEach
                val dateLabel = doc.extractString("dateLabel", "date", "day", "shiftDate")
                val zoneName = doc.extractString("zoneName", "zone", "city", "area")
                val capacity = (doc.extractDoubleAcrossContainers("capacity", "maxRiders", "maxSlots", "limit")?.toInt() ?: 10).coerceAtLeast(1)
                val bookedIds = (doc.extractArrayStrings("bookedRiderIds") + doc.extractArrayStrings("riderIds")).distinct()
                val isMine = bookedIds.any { it.trim().lowercase() in idSet }
                val bonusNote = doc.extractString("bonusNote", "incentiveText", "bonusLabel", "note")
                result[doc.id] = ShiftSlotItem(
                    id = doc.id,
                    title = title.ifBlank { "Shift $startTime - $endTime" },
                    dateLabel = dateLabel.ifBlank { "Today" },
                    startTime = startTime,
                    endTime = endTime,
                    zoneName = zoneName,
                    capacity = capacity,
                    bookedRiderIds = bookedIds,
                    isBookedByMe = isMine,
                    bonusNote = bonusNote,
                    sourceCollection = col
                )
            }
            val sorted = result.values.sortedWith(
                compareByDescending<ShiftSlotItem> { it.isBookedByMe }
                    .thenBy { it.dateLabel }
                    .thenBy { it.startTime }
            )
            mainHandler.post { onUpdate(sorted) }
        }

        collections.forEach { col ->
            val reg = firestore.collection(col)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.d(TAG, "Shift slots listener [$col] skipped: ${err.message}")
                        return@addSnapshotListener
                    }
                    synchronized(shiftSlotsLock) {
                        shiftSlotsSnapshotsByBucket[col] = snap?.documents ?: emptyList()
                    }
                    emitMerged()
                }
            shiftSlotsListeners.add(reg)
        }
    }

    fun stopShiftSlotsListeners() {
        synchronized(shiftSlotsLock) {
            shiftSlotsListeners.forEach { it.remove() }
            shiftSlotsListeners.clear()
            shiftSlotsSnapshotsByBucket.clear()
        }
    }

    fun toggleShiftSlotBooking(
        slot: ShiftSlotItem,
        profile: RiderProfile,
        book: Boolean,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            onFailure(IllegalStateException("রাইডার আইডি পাওয়া যায়নি।"))
            return
        }
        val docRef = firestore.collection(slot.sourceCollection.ifBlank { "shift_slots" }).document(slot.id)
        firestore.runTransaction { tx ->
            val snap = tx.get(docRef)
            val existing = snap.extractArrayStrings("bookedRiderIds").toMutableList()
            val cap = (snap.extractDoubleAcrossContainers("capacity", "maxRiders", "maxSlots")?.toInt() ?: slot.capacity).coerceAtLeast(1)
            if (book) {
                if (uid !in existing && existing.size >= cap) {
                    throw IllegalStateException("এই শিফট স্লটটি ইতিমধ্যে পূর্ণ হয়ে গেছে।")
                }
                if (uid !in existing) existing.add(uid)
            } else {
                existing.removeAll { it.equals(uid, ignoreCase = true) }
            }
            tx.set(
                docRef,
                mapOf(
                    "bookedRiderIds" to existing,
                    "bookedCount" to existing.size,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            null
        }
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    // ------------------------------------------------------------------------
    // Busy Zone Demand Heatmap (`zones`, `delivery_zones`, `orders`, `riders`)
    // ------------------------------------------------------------------------

    fun listenToBusyZoneDemand(onUpdate: (List<BusyZoneDemandItem>) -> Unit) {
        stopBusyZoneDemandListeners()

        fun recomputeAndEmit() {
            val zoneDocs: List<DocumentSnapshot>
            val orderDocs: List<DocumentSnapshot>
            val riderDocs: List<DocumentSnapshot>
            synchronized(busyZoneLock) {
                zoneDocs = busyZoneZonesByKey.values.flatten()
                orderDocs = busyZoneOrdersSnapshot.toList()
                riderDocs = busyZoneRidersSnapshot.toList()
            }

            val statsByZone = linkedMapOf<String, BusyZoneDemandItem>()

            zoneDocs.forEach { zDoc ->
                val rawName = zDoc.extractString("name", "zoneName", "title", "city", "area").trim()
                if (rawName.isBlank()) return@forEach
                val normKey = normalizeGeoToken(rawName).ifBlank { rawName.lowercase(Locale.US) }
                val lat = zDoc.extractDoubleAcrossContainers("lat", "latitude", "centerLat") ?: currentRiderLat
                val lng = zDoc.extractDoubleAcrossContainers("lng", "longitude", "centerLng") ?: currentRiderLng
                val zoneSurge = zDoc.extractDoubleAcrossContainers("surgeBonusEuro", "surgeBonus", "peakBonusEuro") ?: 0.0
                val explicitLevel = zDoc.extractString("demandLevel", "busyLevel", "demand").trim().uppercase(Locale.US)
                val existing = statsByZone[normKey]
                if (existing == null) {
                    statsByZone[normKey] = BusyZoneDemandItem(
                        id = zDoc.id,
                        zoneName = rawName,
                        demandLevel = explicitLevel.ifBlank { "LOW" },
                        surgeBonusEuro = zoneSurge,
                        latitude = lat,
                        longitude = lng
                    )
                }
            }

            orderDocs.forEach { oDoc ->
                val st = normalizeStatusKey(extractEffectiveOrderStatus(oDoc))
                if (st in TERMINAL_ORDER_STATUSES) return@forEach
                val zoneRaw = extractZoneName(oDoc, null, null).ifBlank { extractCityName(oDoc, null, null) }.trim()
                if (zoneRaw.isBlank()) return@forEach
                val normKey = normalizeGeoToken(zoneRaw).ifBlank { zoneRaw.lowercase(Locale.US) }
                val cur = statsByZone[normKey] ?: BusyZoneDemandItem(
                    id = normKey,
                    zoneName = zoneRaw,
                    latitude = oDoc.extractDoubleAcrossContainers("restaurantLat", "pickupLat", "lat") ?: currentRiderLat,
                    longitude = oDoc.extractDoubleAcrossContainers("restaurantLng", "pickupLng", "lng") ?: currentRiderLng
                )
                val isPending = isEligibleIncomingOrderStatus(st) &&
                    isBlankOrUnassigned(oDoc.extractString("riderId", "assignedRiderId"))
                statsByZone[normKey] = cur.copy(
                    activeOrdersCount = cur.activeOrdersCount + 1,
                    pendingDispatchCount = cur.pendingDispatchCount + if (isPending) 1 else 0
                )
            }

            riderDocs.forEach { rDoc ->
                val isOnline = rDoc.extractSafeBoolean("isOnline", "online") == true ||
                    rDoc.extractString("availabilityStatus", "status").lowercase(Locale.US) in setOf("online", "available", "busy")
                if (!isOnline) return@forEach
                val cityRaw = rDoc.extractString("city", "zone", "zoneName").trim()
                val normKey = normalizeGeoToken(cityRaw)
                if (normKey.isNotBlank() && statsByZone.containsKey(normKey)) {
                    val cur = statsByZone[normKey]!!
                    statsByZone[normKey] = cur.copy(activeRidersCount = cur.activeRidersCount + 1)
                }
            }

            val ctrlSurge = if (currentRiderControlSettings.peakHourSurgeBonus) {
                computeControlBonusesEuro(currentRiderControlSettings, 4.0).first
            } else 0.0

            val finalized = statsByZone.values.map { item ->
                val computedLevel = when {
                    item.demandLevel in setOf("HIGH", "MEDIUM", "LOW") &&
                        (item.activeOrdersCount == 0 && item.pendingDispatchCount == 0) -> item.demandLevel
                    item.pendingDispatchCount >= 2 || item.activeOrdersCount >= 4 -> "HIGH"
                    item.pendingDispatchCount == 1 || item.activeOrdersCount >= 2 -> "MEDIUM"
                    else -> "LOW"
                }
                item.copy(
                    demandLevel = computedLevel,
                    surgeBonusEuro = if (item.surgeBonusEuro > 0.0) item.surgeBonusEuro else if (computedLevel == "HIGH") ctrlSurge else 0.0
                )
            }.sortedWith(
                compareByDescending<BusyZoneDemandItem> { it.pendingDispatchCount }
                    .thenByDescending { it.activeOrdersCount }
                    .thenBy { it.zoneName }
            )

            mainHandler.post { onUpdate(finalized) }
        }

        listOf("zones", "delivery_zones").forEach { col ->
            val reg = firestore.collection(col)
                .addSnapshotListener { snap, _ ->
                    if (snap == null) return@addSnapshotListener
                    synchronized(busyZoneLock) {
                        busyZoneZonesByKey[col] = snap.documents
                    }
                    recomputeAndEmit()
                }
            busyZoneListeners.add(reg)
        }

        val ordersReg = firestore.collection("orders")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                synchronized(busyZoneLock) {
                    busyZoneOrdersSnapshot = snap.documents
                }
                recomputeAndEmit()
            }
        busyZoneListeners.add(ordersReg)

        val ridersReg = firestore.collection(COLLECTION_RIDERS)
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                synchronized(busyZoneLock) {
                    busyZoneRidersSnapshot = snap.documents
                }
                recomputeAndEmit()
            }
        busyZoneListeners.add(ridersReg)
    }

    fun stopBusyZoneDemandListeners() {
        synchronized(busyZoneLock) {
            busyZoneListeners.forEach { it.remove() }
            busyZoneListeners.clear()
            busyZoneOrdersSnapshot = emptyList()
            busyZoneZonesByKey.clear()
            busyZoneRidersSnapshot = emptyList()
        }
    }

    // ------------------------------------------------------------------------
    // SOS Emergency Panic Alert (`sos_alerts` & `notifications`)
    // ------------------------------------------------------------------------

    fun submitSosEmergencyAlert(
        profile: RiderProfile,
        lat: Double,
        lng: Double,
        activeOrder: DeliveryOrder?,
        note: String,
        onSuccess: (SosAlertRecord) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val riderName = profile.fullName.trim().ifBlank { profile.effectiveUsernameOrName }
        val nowMs = System.currentTimeMillis()
        val ref = firestore.collection("sos_alerts").document()
        val cleanNote = note.trim().ifBlank { "Emergency SOS panic alert triggered from Food Rider app" }
        val payload = hashMapOf<String, Any>(
            "id" to ref.id,
            "riderId" to profile.riderId.ifBlank { uid },
            "riderAuthUid" to uid,
            "riderName" to riderName,
            "riderPhone" to profile.phoneNumber.trim(),
            "latitude" to lat,
            "longitude" to lng,
            "lat" to lat,
            "lng" to lng,
            "activeOrderId" to (activeOrder?.id ?: ""),
            "activeOrderNumber" to (activeOrder?.orderNumber ?: ""),
            "note" to cleanNote,
            "status" to "active",
            "priority" to "critical",
            "createdAt" to FieldValue.serverTimestamp(),
            "timestamp" to nowMs
        )
        ref.set(payload)
            .addOnSuccessListener {
                firestore.collection("notifications").add(
                    hashMapOf(
                        "type" to "RIDER_SOS_EMERGENCY",
                        "alertId" to ref.id,
                        "riderId" to uid,
                        "riderName" to riderName,
                        "riderPhone" to profile.phoneNumber.trim(),
                        "latitude" to lat,
                        "longitude" to lng,
                        "title" to "SOS Emergency: $riderName",
                        "message" to "$riderName triggered SOS at ($lat, $lng) — $cleanNote",
                        "read" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                onSuccess(
                    SosAlertRecord(
                        id = ref.id,
                        riderId = uid,
                        riderName = riderName,
                        riderPhone = profile.phoneNumber.trim(),
                        latitude = lat,
                        longitude = lng,
                        note = cleanNote,
                        activeOrderId = activeOrder?.id ?: "",
                        activeOrderNumber = activeOrder?.orderNumber ?: "",
                        createdAtMillis = nowMs
                    )
                )
            }
            .addOnFailureListener { onFailure(it) }
    }

    // ------------------------------------------------------------------------
    // Rider Referral Rewards (`riders` & `referrals`)
    // ------------------------------------------------------------------------

    fun fetchRiderReferralSummary(
        profile: RiderProfile,
        onResult: (RiderReferralSummary) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            onResult(RiderReferralSummary())
            return
        }
        val riderDocRef = firestore.collection(COLLECTION_RIDERS).document(uid)
        val fallbackCode = "JOT-${uid.take(6).uppercase(Locale.US)}"

        riderDocRef.get()
            .addOnSuccessListener { riderSnap ->
                var code = riderSnap.extractString("referralCode", "myReferralCode", "inviteCode")
                val appliedBy = riderSnap.extractString("referredByCode", "appliedReferralCode")
                if (code.isBlank()) {
                    code = fallbackCode
                    riderDocRef.set(mapOf("referralCode" to code), SetOptions.merge())
                }
                firestore.collection("referrals")
                    .whereEqualTo("referrerRiderId", uid)
                    .get()
                    .addOnSuccessListener { refSnap ->
                        val total = refSnap.size()
                        val qualified = refSnap.documents.count {
                            it.extractString("status").lowercase(Locale.US) in setOf("qualified", "completed", "paid", "rewarded", "approved")
                        }
                        val earned = refSnap.documents.sumOf {
                            it.extractDoubleAcrossContainers("rewardEuro", "rewardAmount", "amountEuro") ?: 0.0
                        }.let { sum ->
                            if (sum > 0.0) sum else (riderSnap.extractDoubleAcrossContainers("referralEarnedEuro") ?: 0.0)
                        }
                        onResult(
                            RiderReferralSummary(
                                referralCode = code,
                                totalReferred = total,
                                qualifiedCount = qualified,
                                earnedRewardsEuro = ((earned * 100.0).roundToInt() / 100.0),
                                appliedByCode = appliedBy
                            )
                        )
                    }
                    .addOnFailureListener {
                        val earned = riderSnap.extractDoubleAcrossContainers("referralEarnedEuro") ?: 0.0
                        onResult(
                            RiderReferralSummary(
                                referralCode = code,
                                earnedRewardsEuro = earned,
                                appliedByCode = appliedBy
                            )
                        )
                    }
            }
            .addOnFailureListener {
                onResult(RiderReferralSummary(referralCode = fallbackCode))
            }
    }

    fun applyReferralCode(
        profile: RiderProfile,
        codeInput: String,
        onSuccess: (String) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        val uid = auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val cleanCode = codeInput.trim().uppercase(Locale.US)
        if (uid.isBlank() || cleanCode.length < 4) {
            onFailure(IllegalArgumentException("সঠিক রেফারেল কোড লিখুন।"))
            return
        }
        firestore.collection(COLLECTION_RIDERS)
            .whereEqualTo("referralCode", cleanCode)
            .limit(1)
            .get()
            .addOnSuccessListener { snaps ->
                val referrerDoc = snaps.documents.firstOrNull()
                if (referrerDoc == null) {
                    onFailure(IllegalStateException("এই রেফারেল কোডটি পাওয়া যায়নি।"))
                    return@addOnSuccessListener
                }
                if (referrerDoc.id == uid) {
                    onFailure(IllegalStateException("নিজের রেফারেল কোড ব্যবহার করা যাবে না।"))
                    return@addOnSuccessListener
                }
                val rewardEuro = currentRiderControlSettings.referralRewardEuro.coerceAtLeast(0.0)
                val refRecord = hashMapOf<String, Any>(
                    "referrerRiderId" to referrerDoc.id,
                    "referrerName" to referrerDoc.extractString("fullName", "name"),
                    "referredRiderId" to uid,
                    "referredRiderName" to profile.fullName.trim().ifBlank { profile.effectiveUsernameOrName },
                    "referralCode" to cleanCode,
                    "rewardEuro" to rewardEuro,
                    "status" to "pending",
                    "createdAt" to FieldValue.serverTimestamp()
                )
                firestore.collection("referrals").document("${referrerDoc.id}_$uid")
                    .set(refRecord, SetOptions.merge())
                    .addOnSuccessListener {
                        firestore.collection(COLLECTION_RIDERS).document(uid)
                            .set(mapOf("referredByCode" to cleanCode), SetOptions.merge())
                        onSuccess("রেফারেল কোড ($cleanCode) সফলভাবে যুক্ত হয়েছে!")
                    }
                    .addOnFailureListener { onFailure(it) }
            }
            .addOnFailureListener { onFailure(it) }
    }

    fun stopListening() {
        requestsListener?.remove()
        requestsListener = null
        ridersListener?.remove()
        ridersListener = null
        stopDashboardRiderProfileListener()
        stopCashDepositListeners()
        stopWithdrawalRequestsListener()
        stopShiftSlotsListeners()
        stopBusyZoneDemandListeners()
        stopOrdersListener()
        stopAssignedActiveOrdersListener()
        stopActiveOrderListeners()
        stopOrderChatListeners()
        stopSupportChatListeners()
    }
}

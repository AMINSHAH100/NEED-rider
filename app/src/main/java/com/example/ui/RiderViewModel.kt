package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class RiderViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "RiderViewModel"
    }

    // Screen State: Default is AUTH (Login / Register option screen)
    private val _screenState = MutableStateFlow(ScreenState.AUTH)
    val screenState: StateFlow<ScreenState> = _screenState.asStateFlow()

    // Auth Mode: LOGIN or REGISTER
    private val _authMode = MutableStateFlow(AuthMode.LOGIN)
    val authMode: StateFlow<AuthMode> = _authMode.asStateFlow()

    // Form inputs for Login (Email + Password)
    private val _loginIdentifier = MutableStateFlow("")
    val loginIdentifier: StateFlow<String> = _loginIdentifier.asStateFlow()

    private val _loginPassword = MutableStateFlow("")
    val loginPassword: StateFlow<String> = _loginPassword.asStateFlow()

    // Form inputs for Registration
    private val _registrationForm = MutableStateFlow(RiderRegistrationData())
    val registrationForm: StateFlow<RiderRegistrationData> = _registrationForm.asStateFlow()

    // Pending registration data held while completing verification
    private val _pendingRegistrationData = MutableStateFlow(RiderRegistrationData())
    val pendingRegistrationData: StateFlow<RiderRegistrationData> = _pendingRegistrationData.asStateFlow()

    // Email Verification States
    private val _isEmailVerified = MutableStateFlow(false)
    val isEmailVerified: StateFlow<Boolean> = _isEmailVerified.asStateFlow()

    private val _emailVerificationNotice = MutableStateFlow<String?>(
        "Verification email sent, check your inbox and spam folder."
    )
    val emailVerificationNotice: StateFlow<String?> = _emailVerificationNotice.asStateFlow()

    private val _isResendingEmail = MutableStateFlow(false)
    val isResendingEmail: StateFlow<Boolean> = _isResendingEmail.asStateFlow()

    private val _emailCooldownSeconds = MutableStateFlow(0)
    val emailCooldownSeconds: StateFlow<Int> = _emailCooldownSeconds.asStateFlow()

    private val _verificationError = MutableStateFlow<String?>(null)
    val verificationError: StateFlow<String?> = _verificationError.asStateFlow()

    private val _verificationSuccessMessage = MutableStateFlow<String?>(null)
    val verificationSuccessMessage: StateFlow<String?> = _verificationSuccessMessage.asStateFlow()

    private var emailCooldownJob: Job? = null

    private val _isSubmitting = MutableStateFlow(false)
    val isSubmitting: StateFlow<Boolean> = _isSubmitting.asStateFlow()

    private val _uploadProgressText = MutableStateFlow<String?>(null)
    val uploadProgressText: StateFlow<String?> = _uploadProgressText.asStateFlow()

    private val _uploadedDocuments = MutableStateFlow(UploadedRiderDocuments())
    val uploadedDocuments: StateFlow<UploadedRiderDocuments> = _uploadedDocuments.asStateFlow()

    private val _isCheckingStatus = MutableStateFlow(false)
    val isCheckingStatus: StateFlow<Boolean> = _isCheckingStatus.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _resetPasswordSuccess = MutableStateFlow<String?>(null)
    val resetPasswordSuccess: StateFlow<String?> = _resetPasswordSuccess.asStateFlow()

    private val _onboardingSettings = MutableStateFlow(RiderOnboardingSettings())
    val onboardingSettings: StateFlow<RiderOnboardingSettings> = _onboardingSettings.asStateFlow()

    private val _isLoadingOnboardingSettings = MutableStateFlow(true)
    val isLoadingOnboardingSettings: StateFlow<Boolean> = _isLoadingOnboardingSettings.asStateFlow()

    private val _onboardingSettingsError = MutableStateFlow<String?>(null)
    val onboardingSettingsError: StateFlow<String?> = _onboardingSettingsError.asStateFlow()

    private val _requirePhotoProofOfDelivery = MutableStateFlow(false)
    val requirePhotoProofOfDelivery: StateFlow<Boolean> = _requirePhotoProofOfDelivery.asStateFlow()

    private val _riderControlSettings = MutableStateFlow(RiderControlSettings())
    val riderControlSettings: StateFlow<RiderControlSettings> = _riderControlSettings.asStateFlow()

    private val _deliveryManTipsVisibleToRider = MutableStateFlow(true)
    val deliveryManTipsVisibleToRider: StateFlow<Boolean> = _deliveryManTipsVisibleToRider.asStateFlow()

    private val _pinVerificationEnabled = MutableStateFlow(true)
    val pinVerificationEnabled: StateFlow<Boolean> = _pinVerificationEnabled.asStateFlow()

    private val _restaurants = MutableStateFlow<List<RestaurantOption>>(emptyList())
    val restaurants: StateFlow<List<RestaurantOption>> = _restaurants.asStateFlow()

    private val _riderProfile = MutableStateFlow(RiderProfile())
    val riderProfile: StateFlow<RiderProfile> = _riderProfile.asStateFlow()

    // Real-time Incoming Order offer before acceptance
    private val _incomingOrder = MutableStateFlow<DeliveryOrder?>(null)
    val incomingOrder: StateFlow<DeliveryOrder?> = _incomingOrder.asStateFlow()

    // Currently accepted and active orders being delivered simultaneously (up to 4)
    private val _activeOrders = MutableStateFlow<List<DeliveryOrder>>(emptyList())
    val activeOrders: StateFlow<List<DeliveryOrder>> = _activeOrders.asStateFlow()

    private val _isRefreshingOrders = MutableStateFlow(false)
    val isRefreshingOrders: StateFlow<Boolean> = _isRefreshingOrders.asStateFlow()

    private val _refreshStatusMessage = MutableStateFlow<String?>(null)
    val refreshStatusMessage: StateFlow<String?> = _refreshStatusMessage.asStateFlow()

    private val _deliveredOrderHistory = MutableStateFlow<List<DeliveredOrderHistoryItem>>(emptyList())
    private val _selectedReportPeriod = MutableStateFlow<IncomeReportPeriod?>(null)
    val selectedReportPeriod: StateFlow<IncomeReportPeriod?> = _selectedReportPeriod.asStateFlow()

    private val _incomeReport = MutableStateFlow<RiderIncomeReport?>(null)
    val incomeReport: StateFlow<RiderIncomeReport?> = _incomeReport.asStateFlow()

    private val _isLoadingReport = MutableStateFlow(false)
    val isLoadingReport: StateFlow<Boolean> = _isLoadingReport.asStateFlow()

    private val _reportError = MutableStateFlow<String?>(null)
    val reportError: StateFlow<String?> = _reportError.asStateFlow()

    private val _isUploadingDeliveryProof = MutableStateFlow(false)
    val isUploadingDeliveryProof: StateFlow<Boolean> = _isUploadingDeliveryProof.asStateFlow()

    private val _isAcceptingOrder = MutableStateFlow(false)
    val isAcceptingOrder: StateFlow<Boolean> = _isAcceptingOrder.asStateFlow()

    // Cash in Hand & Send Cash to Admin Deposit Requests
    private val _cashDepositRequests = MutableStateFlow<List<CashDepositRequest>>(emptyList())
    val cashDepositRequests: StateFlow<List<CashDepositRequest>> = _cashDepositRequests.asStateFlow()

    private val _isSubmittingCashDeposit = MutableStateFlow(false)
    val isSubmittingCashDeposit: StateFlow<Boolean> = _isSubmittingCashDeposit.asStateFlow()

    private val _cashDepositSuccessMessage = MutableStateFlow<String?>(null)
    val cashDepositSuccessMessage: StateFlow<String?> = _cashDepositSuccessMessage.asStateFlow()

    private val _cashDepositError = MutableStateFlow<String?>(null)
    val cashDepositError: StateFlow<String?> = _cashDepositError.asStateFlow()

    private val scheduledDepositReconciliations = mutableSetOf<String>()
    private val notifiedApprovedDepositIds = mutableSetOf<String>()

    // Real-time strict 1-to-1 private pair Order Chat (orders/{orderId}/messages)
    private val _orderChatMessagesByOrderId = MutableStateFlow<Map<String, List<OrderChatMessage>>>(emptyMap())
    val orderChatMessagesByOrderId: StateFlow<Map<String, List<OrderChatMessage>>> = _orderChatMessagesByOrderId.asStateFlow()

    private val _unreadChatCountByOrderId = MutableStateFlow<Map<String, Int>>(emptyMap())
    val unreadChatCountByOrderId: StateFlow<Map<String, Int>> = _unreadChatCountByOrderId.asStateFlow()

    private val _unreadChatCountByOrderAndRole = MutableStateFlow<Map<String, Map<OrderChatRole, Int>>>(emptyMap())
    val unreadChatCountByOrderAndRole: StateFlow<Map<String, Map<OrderChatRole, Int>>> = _unreadChatCountByOrderAndRole.asStateFlow()

    private val _activeChatOrderId = MutableStateFlow<String?>(null)
    val activeChatOrderId: StateFlow<String?> = _activeChatOrderId.asStateFlow()

    private val _selectedChatRecipient = MutableStateFlow(OrderChatRole.CUSTOMER)
    val selectedChatRecipient: StateFlow<OrderChatRole> = _selectedChatRecipient.asStateFlow()

    private val _isSendingChatMessage = MutableStateFlow(false)
    val isSendingChatMessage: StateFlow<Boolean> = _isSendingChatMessage.asStateFlow()

    private val _chatNotificationBanner = MutableStateFlow<String?>(null)
    val chatNotificationBanner: StateFlow<String?> = _chatNotificationBanner.asStateFlow()

    private val initializedChatOrderIds = mutableSetOf<String>()
    private val lastSeenChatTimestampByOrderId = mutableMapOf<String, MutableMap<OrderChatRole, Long>>()
    private val lastNotifiedChatMessageIdByOrderId = mutableMapOf<String, MutableMap<OrderChatRole, String>>()

    // Admin Panel Live Help & Support Chat (HELP & SUPPORT / CHATTINGS)
    private val _supportChatMessages = MutableStateFlow<List<SupportChatMessage>>(emptyList())
    val supportChatMessages: StateFlow<List<SupportChatMessage>> = _supportChatMessages.asStateFlow()

    private val _supportChatThreadInfo = MutableStateFlow(SupportChatThreadInfo())
    val supportChatThreadInfo: StateFlow<SupportChatThreadInfo> = _supportChatThreadInfo.asStateFlow()

    private val _unreadSupportChatCount = MutableStateFlow(0)
    val unreadSupportChatCount: StateFlow<Int> = _unreadSupportChatCount.asStateFlow()

    private val _isSupportChatOpen = MutableStateFlow(false)
    val isSupportChatOpen: StateFlow<Boolean> = _isSupportChatOpen.asStateFlow()

    private val _isSendingSupportMessage = MutableStateFlow(false)
    val isSendingSupportMessage: StateFlow<Boolean> = _isSendingSupportMessage.asStateFlow()

    private var supportChatInitialized = false
    private var lastSeenSupportTimestampMillis = 0L
    private var lastNotifiedSupportMessageId: String? = null

    // Instant Wallet Withdrawals
    private val _walletWithdrawals = MutableStateFlow<List<WalletWithdrawalRequest>>(emptyList())
    val walletWithdrawals: StateFlow<List<WalletWithdrawalRequest>> = _walletWithdrawals.asStateFlow()

    private val _isSubmittingWithdrawal = MutableStateFlow(false)
    val isSubmittingWithdrawal: StateFlow<Boolean> = _isSubmittingWithdrawal.asStateFlow()

    private val _withdrawalMessage = MutableStateFlow<String?>(null)
    val withdrawalMessage: StateFlow<String?> = _withdrawalMessage.asStateFlow()

    private val _withdrawalError = MutableStateFlow<String?>(null)
    val withdrawalError: StateFlow<String?> = _withdrawalError.asStateFlow()

    // In-App Shift Slot Booking
    private val _shiftSlots = MutableStateFlow<List<ShiftSlotItem>>(emptyList())
    val shiftSlots: StateFlow<List<ShiftSlotItem>> = _shiftSlots.asStateFlow()

    private val _updatingShiftId = MutableStateFlow<String?>(null)
    val updatingShiftId: StateFlow<String?> = _updatingShiftId.asStateFlow()

    // Busy Zone Demand Heatmap
    private val _busyZoneDemand = MutableStateFlow<List<BusyZoneDemandItem>>(emptyList())
    val busyZoneDemand: StateFlow<List<BusyZoneDemandItem>> = _busyZoneDemand.asStateFlow()

    // Rider Referral Rewards
    private val _referralSummary = MutableStateFlow(RiderReferralSummary())
    val referralSummary: StateFlow<RiderReferralSummary> = _referralSummary.asStateFlow()

    private val _isApplyingReferral = MutableStateFlow(false)
    val isApplyingReferral: StateFlow<Boolean> = _isApplyingReferral.asStateFlow()

    private val _referralFeedbackMessage = MutableStateFlow<String?>(null)
    val referralFeedbackMessage: StateFlow<String?> = _referralFeedbackMessage.asStateFlow()

    // SOS Emergency Panic Alert
    private val _isSendingSosAlert = MutableStateFlow(false)
    val isSendingSosAlert: StateFlow<Boolean> = _isSendingSosAlert.asStateFlow()

    private val _sosAlertSentMessage = MutableStateFlow<String?>(null)
    val sosAlertSentMessage: StateFlow<String?> = _sosAlertSentMessage.asStateFlow()

    // Flexible Stripe Payment Collection (Dynamic Payment Link/QR + Tap to Pay / Terminal + Webhook Sync)
    private val _stripeConfig = MutableStateFlow(StripePublicConfig())
    val stripeConfig: StateFlow<StripePublicConfig> = _stripeConfig.asStateFlow()

    private val _stripePaymentSession = MutableStateFlow<StripePaymentSessionState?>(null)
    val stripePaymentSession: StateFlow<StripePaymentSessionState?> = _stripePaymentSession.asStateFlow()

    private var stripeActiveTargetOrder: DeliveryOrder? = null
    private var stripeRequestJob: Job? = null

    private val localPickupPinByOrderId = mutableMapOf<String, String>()
    private val localArrivedMillisByOrderId = mutableMapOf<String, Long>()
    private val arrivingSoonSentOrderIds = mutableSetOf<String>()
    private val recentlyAcceptedGraceUntilByOrderId = mutableMapOf<String, Long>()
    private val autoAssignAttemptedOrderIds = mutableSetOf<String>()
    private var listeningActiveOrderIds: Set<String> = emptySet()
    private var lastSyncedCanTakeMore: Boolean? = null

    val locationStreamingManager = LocationStreamingManager(application)

    private fun currentMaxActiveOrders(): Int = _riderControlSettings.value.effectiveMaxActiveOrders

    init {
        runCatching { startPhotoProofSettingSync() }
            .onFailure { Log.e(TAG, "Photo proof sync init error: ${it.message}", it) }
        runCatching { startRiderControlSettingsSync() }
            .onFailure { Log.e(TAG, "Control settings sync init error: ${it.message}", it) }
        runCatching { startStripePublicConfigSync() }
            .onFailure { Log.e(TAG, "Stripe config sync init error: ${it.message}", it) }
        runCatching { startOnboardingSettingsSync(forceRefresh = true) }
            .onFailure { Log.e(TAG, "Onboarding settings sync init error: ${it.message}", it) }
        runCatching { startPayoutSettingsSync() }
            .onFailure { Log.e(TAG, "Payout settings sync init error: ${it.message}", it) }
        runCatching { loadRestaurantsForRegistration() }
            .onFailure { Log.e(TAG, "Restaurants load init error: ${it.message}", it) }
        runCatching { checkCurrentUserSession() }
            .onFailure {
                Log.e(TAG, "Session check init error: ${it.message}", it)
                _screenState.value = ScreenState.AUTH
            }
        runCatching { observeProximityForArrivingSoon() }
            .onFailure { Log.e(TAG, "Proximity observer init error: ${it.message}", it) }
    }

    private fun startPhotoProofSettingSync() {
        FirebaseRiderService.setPhotoProofSettingListener { required ->
            _requirePhotoProofOfDelivery.value = required
        }
    }

    private fun startStripePublicConfigSync() {
        FirebaseRiderService.setStripePublicConfigListener { cfg ->
            _stripeConfig.value = cfg
        }
    }

    private fun startRiderControlSettingsSync() {
        FirebaseRiderService.setRiderControlSettingsListener { settings ->
            val prevSettings = _riderControlSettings.value
            _riderControlSettings.value = settings
            _requirePhotoProofOfDelivery.value = settings.photoProofOfDelivery
            _deliveryManTipsVisibleToRider.value = settings.deliveryManTipsVisibleToRider
            _pinVerificationEnabled.value = settings.pinVerificationEnabled

            val allowGpsNow = settings.backgroundLiveGpsTracking && !settings.riderAppMaintenanceMode
            locationStreamingManager.setLiveGpsTrackingEnabled(allowGpsNow)
            if (settings.riderAppMaintenanceMode) {
                locationStreamingManager.stopLocationUpdates()
            } else if (allowGpsNow &&
                (!prevSettings.backgroundLiveGpsTracking || prevSettings.riderAppMaintenanceMode) &&
                _screenState.value == ScreenState.DASHBOARD &&
                _riderProfile.value.isOnline
            ) {
                locationStreamingManager.startLocationUpdates()
            }

            if (!settings.riderAppSelfRegistration && _authMode.value == AuthMode.REGISTER) {
                _authMode.value = AuthMode.LOGIN
            }

            if (!settings.cashOnDeliveryHandling && _incomingOrder.value?.paymentType == "CASH_ON_DELIVERY") {
                _incomingOrder.value = null
            }

            if (!settings.riderSupportChat247 && _isSupportChatOpen.value) {
                closeSupportChat()
            }

            if (settings.peakHourSurgeBonus != prevSettings.peakHourSurgeBonus ||
                settings.peakHourSurgeBonusEuro != prevSettings.peakHourSurgeBonusEuro ||
                settings.peakHourMultiplier != prevSettings.peakHourMultiplier ||
                settings.badWeatherDeliveryBonus != prevSettings.badWeatherDeliveryBonus ||
                settings.badWeatherDeliveryBonusEuro != prevSettings.badWeatherDeliveryBonusEuro
            ) {
                recalculateLiveOrdersPayout()
            }

            val maxActive = settings.effectiveMaxActiveOrders
            val currentActive = _activeOrders.value
            if (currentActive.size >= maxActive && _incomingOrder.value != null) {
                _incomingOrder.value = null
            }

            val profile = _riderProfile.value
            if (_screenState.value == ScreenState.DASHBOARD && profile.isOnline) {
                val canTakeMore = currentActive.size < maxActive
                if (canTakeMore != lastSyncedCanTakeMore ||
                    settings.backgroundLiveGpsTracking != prevSettings.backgroundLiveGpsTracking
                ) {
                    lastSyncedCanTakeMore = canTakeMore
                    val loc = locationStreamingManager.currentLocation.value
                    FirebaseRiderService.syncRiderOnlineStatus(
                        profile = profile,
                        isOnline = true,
                        isAvailable = canTakeMore,
                        lat = loc.first,
                        lng = loc.second
                    )
                    if (canTakeMore && maxActive > prevSettings.effectiveMaxActiveOrders) {
                        startIncomingOrdersListener(profile)
                    }
                }
            }

            if (settings.autoAssignNearestRider) {
                maybeAutoAssignIncomingOrder(_incomingOrder.value, settings)
            }
        }
    }

    private fun maybeAutoAssignIncomingOrder(
        order: DeliveryOrder?,
        settings: RiderControlSettings = _riderControlSettings.value
    ) {
        if (order == null || !settings.autoAssignNearestRider) return
        val profile = _riderProfile.value
        if (_screenState.value != ScreenState.DASHBOARD || !profile.isApproved || !profile.isOnline) return
        if (_isAcceptingOrder.value) return
        val currentActive = _activeOrders.value
        if (currentActive.size >= settings.effectiveMaxActiveOrders) return
        if (currentActive.any { it.id == order.id }) return
        if (!autoAssignAttemptedOrderIds.add(order.id)) return

        _refreshStatusMessage.value = "অটো-অ্যাসাইন: সবচেয়ে কাছের অর্ডার (${order.orderNumber.ifBlank { order.id.take(6) }}) যুক্ত হচ্ছে..."
        acceptOrder(order = order, isAutoAssigned = true)
    }

    private fun startPayoutSettingsSync() {
        FirebaseRiderService.listenToPayoutSettings { settings ->
            recalculateLiveOrdersPayout(settings = settings)
        }
    }

    private fun recalculateLiveOrdersPayout(
        settings: RiderPayoutSettings = FirebaseRiderService.getCurrentPayoutSettings(),
        profile: RiderProfile = _riderProfile.value
    ) {
        val vehicleCat = profile.effectiveVehicleCategory
        val controls = _riderControlSettings.value
        val currentIncoming = _incomingOrder.value
        if (currentIncoming != null) {
            val detail = FirebaseRiderService.resolveConfiguredRiderPayoutDetail(
                settings = settings,
                zoneName = currentIncoming.zoneName,
                city = currentIncoming.cityName,
                country = currentIncoming.countryName,
                restaurantAddress = currentIncoming.restaurantAddress,
                customerAddress = currentIncoming.customerAddress,
                distanceKm = currentIncoming.distanceKm,
                vehicleCategory = vehicleCat
            )
            val baseAmount = if (detail.totalEuro > 0.0) {
                detail.totalEuro
            } else {
                (currentIncoming.riderEarningsEuro - currentIncoming.surgeBonusAppliedEuro - currentIncoming.badWeatherBonusAppliedEuro).coerceAtLeast(0.0)
            }
            val (surgeBonus, weatherBonus) = FirebaseRiderService.computeControlBonusesEuro(controls, baseAmount)
            val nextTotal = ((baseAmount + surgeBonus + weatherBonus) * 100.0).roundToInt() / 100.0
            if (nextTotal > 0.0 && (
                    nextTotal != currentIncoming.riderEarningsEuro ||
                        surgeBonus != currentIncoming.surgeBonusAppliedEuro ||
                        weatherBonus != currentIncoming.badWeatherBonusAppliedEuro ||
                        detail.matchedZoneLabel != currentIncoming.matchedPayoutZoneLabel ||
                        detail.basePayoutEuro != currentIncoming.riderBasePayoutEuro ||
                        detail.perKmRateEuro != currentIncoming.riderPerKmRateEuro ||
                        detail.vehicleExtraPerKmEuro != currentIncoming.riderVehicleExtraPerKmEuro ||
                        detail.vehicleCategoryLabel != currentIncoming.riderVehicleCategory ||
                        detail.includedDistanceKm != currentIncoming.riderIncludedKm
                    )
            ) {
                _incomingOrder.value = currentIncoming.copy(
                    riderEarningsEuro = nextTotal,
                    riderBasePayoutEuro = detail.basePayoutEuro,
                    riderPerKmRateEuro = detail.perKmRateEuro,
                    riderVehicleExtraPerKmEuro = detail.vehicleExtraPerKmEuro,
                    riderVehicleCategory = detail.vehicleCategoryLabel,
                    riderIncludedKm = detail.includedDistanceKm,
                    surgeBonusAppliedEuro = surgeBonus,
                    badWeatherBonusAppliedEuro = weatherBonus,
                    matchedPayoutZoneLabel = detail.matchedZoneLabel
                )
            }
        }
        val currentActives = _activeOrders.value
        if (currentActives.isNotEmpty()) {
            var anyChanged = false
            val updatedActives = currentActives.map { active ->
                if (!FirebaseRiderService.isTerminalOrderStatus(active.status)) {
                    val detail = FirebaseRiderService.resolveConfiguredRiderPayoutDetail(
                        settings = settings,
                        zoneName = active.zoneName,
                        city = active.cityName,
                        country = active.countryName,
                        restaurantAddress = active.restaurantAddress,
                        customerAddress = active.customerAddress,
                        distanceKm = active.distanceKm,
                        vehicleCategory = vehicleCat
                    )
                    val baseAmount = if (detail.totalEuro > 0.0) {
                        detail.totalEuro
                    } else {
                        (active.riderEarningsEuro - active.surgeBonusAppliedEuro - active.badWeatherBonusAppliedEuro).coerceAtLeast(0.0)
                    }
                    val (surgeBonus, weatherBonus) = FirebaseRiderService.computeControlBonusesEuro(controls, baseAmount)
                    val nextTotal = ((baseAmount + surgeBonus + weatherBonus) * 100.0).roundToInt() / 100.0
                    if (nextTotal > 0.0 && (
                            nextTotal != active.riderEarningsEuro ||
                                surgeBonus != active.surgeBonusAppliedEuro ||
                                weatherBonus != active.badWeatherBonusAppliedEuro ||
                                detail.matchedZoneLabel != active.matchedPayoutZoneLabel ||
                                detail.basePayoutEuro != active.riderBasePayoutEuro ||
                                detail.perKmRateEuro != active.riderPerKmRateEuro ||
                                detail.vehicleExtraPerKmEuro != active.riderVehicleExtraPerKmEuro ||
                                detail.vehicleCategoryLabel != active.riderVehicleCategory ||
                                detail.includedDistanceKm != active.riderIncludedKm
                            )
                    ) {
                        anyChanged = true
                        active.copy(
                            riderEarningsEuro = nextTotal,
                            riderBasePayoutEuro = detail.basePayoutEuro,
                            riderPerKmRateEuro = detail.perKmRateEuro,
                            riderVehicleExtraPerKmEuro = detail.vehicleExtraPerKmEuro,
                            riderVehicleCategory = detail.vehicleCategoryLabel,
                            riderIncludedKm = detail.includedDistanceKm,
                            surgeBonusAppliedEuro = surgeBonus,
                            badWeatherBonusAppliedEuro = weatherBonus,
                            matchedPayoutZoneLabel = detail.matchedZoneLabel
                        )
                    } else active
                } else active
            }
            if (anyChanged) {
                _activeOrders.value = updatedActives
            }
        }
    }

    private fun observeProximityForArrivingSoon() {
        viewModelScope.launch {
            combine(
                locationStreamingManager.currentLocation,
                locationStreamingManager.hasRealLocationFix,
                _activeOrders
            ) { loc, hasFix, orders ->
                Triple(loc, hasFix, orders)
            }.collect { (loc, hasFix, orders) ->
                if (!hasFix) return@collect
                checkArrivingSoonProximity(loc.first, loc.second, orders)
            }
        }
    }

    private fun checkArrivingSoonProximity(
        riderLat: Double,
        riderLng: Double,
        orders: List<DeliveryOrder>
    ) {
        if (!FirebaseRiderService.isValidCoordinatePair(riderLat, riderLng)) return
        val profile = _riderProfile.value
        orders.forEach { order ->
            val isPickedUp = FirebaseRiderService.isPickedUpOrderStatus(order.status)
            if (!isPickedUp || order.arrivingSoonNotified || order.id in arrivingSoonSentOrderIds) {
                return@forEach
            }
            if (!FirebaseRiderService.isValidCoordinatePair(order.customerLat, order.customerLng)) {
                return@forEach
            }
            val meters = FirebaseRiderService.distanceMetersBetween(
                riderLat, riderLng,
                order.customerLat, order.customerLng
            )
            if (meters <= 200.0) {
                arrivingSoonSentOrderIds.add(order.id)
                val roundedMeters = meters.roundToInt().coerceAtLeast(1)
                Log.i(TAG, "Rider within ${roundedMeters}m of customer for ${order.orderNumber}. Triggering Arriving Soon alert.")
                FirebaseRiderService.triggerCustomerArrivingSoon(
                    order = order,
                    distanceMeters = roundedMeters,
                    riderProfile = profile,
                    onSuccess = {
                        _activeOrders.value = _activeOrders.value.map { existing ->
                            if (existing.id == order.id) {
                                existing.copy(
                                    arrivingSoonNotified = true,
                                    arrivingSoonAtMillis = System.currentTimeMillis()
                                )
                            } else existing
                        }
                        _refreshStatusMessage.value = "গ্রাহককে 'Arriving Soon' (${roundedMeters}m) অ্যালার্ট পাঠানো হয়েছে (${order.orderNumber})"
                    },
                    onFailure = {
                        arrivingSoonSentOrderIds.remove(order.id)
                    }
                )
            }
        }
    }

    fun loadRestaurantsForRegistration() {
        FirebaseRiderService.fetchRestaurants { list ->
            _restaurants.value = list
        }
    }

    /**
     * Check if a Firebase Authentication user session exists on app start.
     */
    fun checkCurrentUserSession() {
        val currentUser = runCatching { FirebaseRiderService.auth.currentUser }
            .onFailure { Log.e(TAG, "Failed to read FirebaseAuth currentUser: ${it.message}", it) }
            .getOrNull()
        if (currentUser != null && !currentUser.isAnonymous) {
            val uid = currentUser.uid
            val email = currentUser.email.orEmpty()
            Log.i(TAG, "Existing authenticated Firebase user found: $uid ($email). Verifying approval in riders collection...")

            FirebaseRiderService.checkApprovalStatus(uid) { isApproved, status, profile ->
                val resolvedProfile = if (profile != null) {
                    profile
                } else {
                    _riderProfile.value.copy(
                        riderId = uid,
                        authUid = uid,
                        email = email,
                        status = status,
                        isApproved = isApproved
                    )
                }
                _riderProfile.value = resolvedProfile
                if (isApproved) {
                    Log.i(TAG, "Rider is approved. Opening app dashboard.")
                    activateDashboardSession(resolvedProfile)
                } else if (status != "not_registered") {
                    Log.i(TAG, "Rider is registered and pending (status=$status). Opening pending approval screen.")
                    _screenState.value = ScreenState.PENDING_APPROVAL
                    startApprovalListener(uid)
                } else {
                    // Not registered yet or verification pending
                    _screenState.value = ScreenState.AUTH
                }
            }
        } else {
            _screenState.value = ScreenState.AUTH
        }
    }

    fun startOnboardingSettingsSync(forceRefresh: Boolean = false) {
        if (forceRefresh) {
            _isLoadingOnboardingSettings.value = true
            _onboardingSettingsError.value = null
            FirebaseRiderService.listenToOnboardingSettings(
                onUpdate = { settings ->
                    _onboardingSettings.value = settings
                },
                onError = { err ->
                    _onboardingSettingsError.value = err
                },
                onServerReady = {
                    _isLoadingOnboardingSettings.value = false
                }
            )
        } else {
            ensureOnboardingSettingsListening()
        }
    }

    fun ensureOnboardingSettingsListening() {
        FirebaseRiderService.ensureOnboardingSettingsListening(
            onUpdate = { settings ->
                _onboardingSettings.value = settings
            },
            onError = { err ->
                _onboardingSettingsError.value = err
            },
            onServerReady = {
                _isLoadingOnboardingSettings.value = false
            }
        )
    }

    fun setAuthMode(mode: AuthMode) {
        if (mode == AuthMode.REGISTER && !_riderControlSettings.value.riderAppSelfRegistration) {
            _authMode.value = AuthMode.LOGIN
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে নতুন রাইডার রেজিস্ট্রেশন সাময়িকভাবে বন্ধ রাখা হয়েছে।"
            return
        }
        _authMode.value = mode
        _errorMessage.value = null
        _resetPasswordSuccess.value = null
        if (mode == AuthMode.REGISTER) {
            ensureOnboardingSettingsListening()
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun clearResetSuccess() {
        _resetPasswordSuccess.value = null
    }

    fun clearVerificationMessages() {
        _verificationError.value = null
        _verificationSuccessMessage.value = null
    }

    fun updateLoginFields(identifier: String? = null, password: String? = null) {
        if (identifier != null) _loginIdentifier.value = identifier
        if (password != null) _loginPassword.value = password
        _errorMessage.value = null
        _resetPasswordSuccess.value = null
    }

    fun updateFormField(
        fullName: String? = null,
        phoneNumber: String? = null,
        email: String? = null,
        password: String? = null,
        nidNumber: String? = null,
        vehicleType: String? = null,
        vehicleNumber: String? = null,
        licenseNumber: String? = null,
        emergencyContact: String? = null,
        city: String? = null,
        isEuCitizen: Boolean? = null,
        isPlatformRider: Boolean? = null,
        restaurantId: String? = null
    ) {
        val current = _registrationForm.value
        val nextVehicleType = vehicleType ?: current.vehicleType
        val isBicycle = nextVehicleType.equals("Bicycle", ignoreCase = true)
        val nextIsPlatform = isPlatformRider ?: current.isPlatformRider
        val nextRestaurantId = when {
            nextIsPlatform -> null
            restaurantId != null -> restaurantId
            else -> current.restaurantId
        }
        _registrationForm.value = current.copy(
            fullName = fullName ?: current.fullName,
            phoneNumber = phoneNumber ?: current.phoneNumber,
            email = email ?: current.email,
            password = password ?: current.password,
            nidNumber = nidNumber ?: current.nidNumber,
            vehicleType = nextVehicleType,
            vehicleNumber = if (isBicycle && vehicleType != null) "" else (vehicleNumber ?: current.vehicleNumber),
            licenseNumber = if (isBicycle && vehicleType != null) "" else (licenseNumber ?: current.licenseNumber),
            patenteFrontUri = if (isBicycle && vehicleType != null) "" else current.patenteFrontUri,
            patenteBackUri = if (isBicycle && vehicleType != null) "" else current.patenteBackUri,
            emergencyContact = emergencyContact ?: current.emergencyContact,
            city = city ?: current.city,
            isEuCitizen = isEuCitizen ?: current.isEuCitizen,
            isPlatformRider = nextIsPlatform,
            restaurantId = nextRestaurantId,
            workContractUri = if (nextIsPlatform) "" else current.workContractUri,
            workContractName = if (nextIsPlatform) "" else current.workContractName,
            insuranceUri = if (nextIsPlatform) "" else current.insuranceUri,
            insuranceName = if (nextIsPlatform) "" else current.insuranceName
        )
        _errorMessage.value = null
    }

    fun updateDocumentUri(
        selfieUri: String? = null,
        cartaIdentitaFrontUri: String? = null,
        cartaIdentitaBackUri: String? = null,
        permessoFrontUri: String? = null,
        permessoBackUri: String? = null,
        simOwnershipUri: String? = null,
        simOwnershipName: String? = null,
        patenteFrontUri: String? = null,
        patenteBackUri: String? = null,
        workContractUri: String? = null,
        workContractName: String? = null,
        insuranceUri: String? = null,
        insuranceName: String? = null
    ) {
        val current = _registrationForm.value
        _registrationForm.value = current.copy(
            selfieUri = selfieUri ?: current.selfieUri,
            cartaIdentitaFrontUri = cartaIdentitaFrontUri ?: current.cartaIdentitaFrontUri,
            cartaIdentitaBackUri = cartaIdentitaBackUri ?: current.cartaIdentitaBackUri,
            permessoFrontUri = permessoFrontUri ?: current.permessoFrontUri,
            permessoBackUri = permessoBackUri ?: current.permessoBackUri,
            simOwnershipUri = simOwnershipUri ?: current.simOwnershipUri,
            simOwnershipName = simOwnershipName ?: current.simOwnershipName,
            patenteFrontUri = patenteFrontUri ?: current.patenteFrontUri,
            patenteBackUri = patenteBackUri ?: current.patenteBackUri,
            workContractUri = workContractUri ?: current.workContractUri,
            workContractName = workContractName ?: current.workContractName,
            insuranceUri = insuranceUri ?: current.insuranceUri,
            insuranceName = insuranceName ?: current.insuranceName
        )
        _errorMessage.value = null
    }

    /**
     * Start 60-second cooldown timer for Resend Email button.
     */
    private fun startEmailCooldown(seconds: Int = 60) {
        emailCooldownJob?.cancel()
        emailCooldownJob = viewModelScope.launch {
            for (i in seconds downTo 1) {
                _emailCooldownSeconds.value = i
                delay(1000L)
            }
            _emailCooldownSeconds.value = 0
        }
    }

    /**
     * 1. Registration: Create account with createUserWithEmailAndPassword.
     * Calls sendEmailVerification() on the new user and shows notice.
     * Transitions to VERIFICATION screen with a 60-second cooldown on Resend button.
     * Request is NOT sent to admin panel until email is verified.
     */
    fun submitRegistration() {
        if (!_riderControlSettings.value.riderAppSelfRegistration) {
            _authMode.value = AuthMode.LOGIN
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে নতুন রাইডার রেজিস্ট্রেশন বন্ধ রয়েছে।"
            return
        }
        if (_isLoadingOnboardingSettings.value) {
            _errorMessage.value = "অ্যাডমিন সেটিংস সার্ভার থেকে লোড হচ্ছে, অনুগ্রহ করে একটু অপেক্ষা করুন..."
            return
        }
        val rawForm = _registrationForm.value
        val settings = _onboardingSettings.value
        val isBicycle = rawForm.vehicleType.equals("Bicycle", ignoreCase = true)

        // Resolve assigned restaurantId (allows matching by restaurant ID or restaurant code)
        val resolvedRestaurantId: String? = if (rawForm.isPlatformRider) {
            null
        } else {
            val entered = rawForm.restaurantId?.trim().orEmpty()
            val matched = _restaurants.value.firstOrNull {
                it.id.equals(entered, ignoreCase = true) ||
                    (it.code.isNotBlank() && it.code.equals(entered, ignoreCase = true))
            }
            (matched?.id ?: entered).takeIf { it.isNotBlank() }
        }
        val form = rawForm.copy(restaurantId = resolvedRestaurantId)

        // Strict Dynamic Validation (checks ONLY currently visible fields)
        if (!form.isPlatformRider && form.restaurantId.isNullOrBlank()) {
            _errorMessage.value = "Restaurant Private Rider হিসেবে নিবন্ধনের জন্য আপনার নির্ধারিত Restaurant ID অথবা কোড নির্বাচন/লিখুন"
            return
        }
        if (form.fullName.trim().length < 3) {
            _errorMessage.value = "দয়া করে আপনার পূর্ণ নাম লিখুন (কমপক্ষে ৩ অক্ষর)"
            return
        }
        if (form.phoneNumber.trim().length < 8) {
            _errorMessage.value = "দয়া করে সঠিক মোবাইল নম্বর লিখুন"
            return
        }
        if (form.email.trim().isBlank() || !form.email.contains("@")) {
            _errorMessage.value = "দয়া করে সঠিক ইমেইল ঠিকানা দিন (Firebase Auth-এর জন্য আবশ্যক)"
            return
        }
        if (form.password.trim().length < 6) {
            _errorMessage.value = "নিরাপদ লগইনের জন্য কমপক্ষে ৬ অক্ষরের পাসওয়ার্ড দিন"
            return
        }
        if (!isBicycle && settings.requirePatente) {
            if (form.vehicleNumber.trim().isBlank()) {
                _errorMessage.value = "যানবাহনের প্লেট নম্বর লিখুন (যেমন: LI 123 AA)"
                return
            }
            if (form.licenseNumber.trim().isBlank()) {
                _errorMessage.value = "${form.vehicleType}-এর জন্য Patente (ড্রাইভিং লাইসেন্স নম্বর) দেওয়া বাধ্যতামূলক"
                return
            }
            if (form.patenteFrontUri.isBlank() || form.patenteBackUri.isBlank()) {
                _errorMessage.value = "${form.vehicleType}-এর জন্য Patente-এর সামনে এবং পিছনের ছবি আপলোড করুন"
                return
            }
        }
        if (settings.requireLiveSelfieVerification && form.selfieUri.isBlank()) {
            _errorMessage.value = "পরিচয় যাচাইয়ের জন্য সরাসরি ফ্রন্ট ক্যামেরা দিয়ে লাইভ সেলফি (Take Live Selfie) তুলুন"
            return
        }
        if (settings.requireCartaIdentita && (form.cartaIdentitaFrontUri.isBlank() || form.cartaIdentitaBackUri.isBlank())) {
            _errorMessage.value = "Carta d'Identità-এর সামনে এবং পিছনের ছবি আপলোড করা বাধ্যতামূলক"
            return
        }
        if (settings.requirePermesso && !form.isEuCitizen && (form.permessoFrontUri.isBlank() || form.permessoBackUri.isBlank())) {
            _errorMessage.value = "Permesso di Soggiorno-এর সামনে ও পিছনের ছবি আপলোড করুন (অথবা Italian/EU Citizen চেকবক্স নির্বাচন করুন)"
            return
        }
        if (settings.requireSimProof && form.simOwnershipUri.isBlank()) {
            _errorMessage.value = "SIM Ownership Document / Contratto SIM (ছবি বা PDF) আপলোড করা বাধ্যতামূলক"
            return
        }

        val hidePatenteAndPlate = isBicycle || !settings.requirePatente
        val sanitizedForm = if (hidePatenteAndPlate) {
            form.copy(
                vehicleNumber = "",
                licenseNumber = "",
                patenteFrontUri = "",
                patenteBackUri = ""
            )
        } else {
            form
        }

        _isSubmitting.value = true
        _errorMessage.value = null
        _uploadProgressText.value = "অ্যাকাউন্ট তৈরি হচ্ছে..."

        FirebaseRiderService.ensureAuthUserForRegistration(
            emailInput = sanitizedForm.email,
            passwordInput = sanitizedForm.password,
            onReady = { user ->
                viewModelScope.launch {
                    try {
                        val uploadedDocs = RiderDocumentStorageService.uploadAllRegistrationDocuments(
                            context = getApplication(),
                            uid = user.uid,
                            rider = sanitizedForm,
                            settings = settings,
                            onProgress = { completed, total, label ->
                                if (total > 0) {
                                    _uploadProgressText.value = "ডকুমেন্ট আপলোড হচ্ছে ($completed/$total): $label..."
                                }
                            }
                        )
                        _uploadedDocuments.value = uploadedDocs
                        _uploadProgressText.value = "তথ্য ফায়ারস্টোরে সংরক্ষণ হচ্ছে..."

                        FirebaseRiderService.saveRegistrationAndSendVerificationEmail(
                            user = user,
                            rider = sanitizedForm,
                            uploadedDocs = uploadedDocs,
                            onSuccess = { uid ->
                                _isSubmitting.value = false
                                _uploadProgressText.value = null
                                Log.i(TAG, "Rider auth, docs, riders/$uid & rider_requests/$uid saved! Moving to VERIFICATION.")

                                // Keep form in pending state without password
                                _pendingRegistrationData.value = sanitizedForm.copy(password = "")
                                _registrationForm.value = RiderRegistrationData()
                                _loginIdentifier.value = sanitizedForm.email
                                _loginPassword.value = ""

                                // Populate riderProfile immediately with form data and Storage URLs
                                _riderProfile.value = RiderProfile(
                                    riderId = uid,
                                    authUid = uid,
                                    fullName = sanitizedForm.fullName,
                                    phoneNumber = sanitizedForm.phoneNumber,
                                    email = sanitizedForm.email,
                                    vehicleType = sanitizedForm.vehicleType,
                                    vehicleNumber = if (hidePatenteAndPlate) "" else sanitizedForm.vehicleNumber,
                                    licenseNumber = if (hidePatenteAndPlate) "" else sanitizedForm.licenseNumber,
                                    nidNumber = sanitizedForm.nidNumber,
                                    emergencyContact = sanitizedForm.emergencyContact,
                                    city = sanitizedForm.city,
                                    isPlatformRider = sanitizedForm.isPlatformRider,
                                    restaurantId = sanitizedForm.restaurantId,
                                    status = "pending",
                                    isApproved = false,
                                    emailVerified = false,
                                    isEuCitizen = uploadedDocs.isEuCitizen,
                                    selfieUrl = uploadedDocs.selfieUrl,
                                    cartaIdentitaFrontUrl = uploadedDocs.cartaIdentitaFrontUrl,
                                    cartaIdentitaBackUrl = uploadedDocs.cartaIdentitaBackUrl,
                                    permessoFrontUrl = uploadedDocs.permessoFrontUrl,
                                    permessoBackUrl = uploadedDocs.permessoBackUrl,
                                    simOwnershipUrl = uploadedDocs.simOwnershipUrl,
                                    patenteFrontUrl = uploadedDocs.patenteFrontUrl,
                                    patenteBackUrl = uploadedDocs.patenteBackUrl,
                                    workContractUrl = uploadedDocs.workContractUrl,
                                    insuranceUrl = uploadedDocs.insuranceUrl
                                )

                                // Reset verification states
                                _isEmailVerified.value = false
                                _verificationError.value = null
                                _emailVerificationNotice.value = "Verification email sent, check your inbox and spam folder."
                                _verificationSuccessMessage.value = "অ্যাকাউন্ট সফলভাবে তৈরি হয়েছে! এবার ইমেইল ভেরিফিকেশন সম্পন্ন করুন।"

                                // Start 60-second cooldown on Resend email button
                                startEmailCooldown(60)

                                // Transition to VERIFICATION screen
                                _screenState.value = ScreenState.VERIFICATION
                            },
                            onFailure = { e ->
                                _isSubmitting.value = false
                                _uploadProgressText.value = null
                                val msg = when {
                                    e.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true ->
                                        "Firestore Permission Denied: ${e.message}"
                                    else -> "Firestore ত্রুটি: ${e.localizedMessage ?: e.message}"
                                }
                                _errorMessage.value = msg
                                Log.e(TAG, "Firestore registration save failed: $msg", e)
                            }
                        )
                    } catch (e: Exception) {
                        _isSubmitting.value = false
                        _uploadProgressText.value = null
                        val msg = "ফাইল আপলোড ত্রুটি (Firebase Storage): ${e.localizedMessage ?: e.message}"
                        _errorMessage.value = msg
                        Log.e(TAG, "Storage upload failed: $msg", e)
                    }
                }
            },
            onFailure = { e ->
                _isSubmitting.value = false
                _uploadProgressText.value = null
                val msg = when {
                    e.message?.contains("email-already-in-use", ignoreCase = true) == true ->
                        "এই ইমেইলটি ইতিমধ্যে ব্যবহৃত হয়েছে। লগইন করুন অথবা অন্য ইমেইল দিন।"
                    e.message?.contains("weak-password", ignoreCase = true) == true ->
                        "পাসওয়ার্ডটি অন্তত ৬ অক্ষরের হতে হবে।"
                    e.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true ->
                        "Firestore Permission Denied: ${e.message}"
                    else -> "ত্রুটি: ${e.localizedMessage ?: e.message}"
                }
                _errorMessage.value = msg
                Log.e(TAG, "Registration failed: $msg", e)
            }
        )
    }

    /**
     * 1. Resend verification email with a 60-second cooldown.
     */
    fun resendVerificationEmail() {
        if (_emailCooldownSeconds.value > 0) return

        _isResendingEmail.value = true
        _verificationError.value = null
        _verificationSuccessMessage.value = null

        FirebaseRiderService.resendEmailVerification(
            onSuccess = {
                _isResendingEmail.value = false
                _emailVerificationNotice.value = "Verification email sent, check your inbox and spam folder."
                _verificationSuccessMessage.value = "Verification email sent, check your inbox and spam folder."
                startEmailCooldown(60)
            },
            onFailure = { err ->
                _isResendingEmail.value = false
                _verificationError.value = err
            }
        )
    }

    /**
     * 2. "I have verified" button: calls user.reload() and checks emailVerified.
     * Shows a clear error if it is not verified yet.
     * 3 & 4. After email is verified, saves emailVerified: true in rider_requests document (never stores password),
     * and sends rider's request to admin panel.
     */
    fun onIHaveVerifiedClicked() {
        _isCheckingStatus.value = true
        _verificationError.value = null
        _verificationSuccessMessage.value = null

        FirebaseRiderService.checkEmailVerified { isVerified ->
            _isCheckingStatus.value = false
            _isEmailVerified.value = isVerified

            if (isVerified) {
                _verificationSuccessMessage.value = "ইমেইল সফলভাবে ভেরিফাইড হয়েছে! আবেদন অ্যাডমিন প্যানেলে পাঠানো হচ্ছে..."
                val form = _pendingRegistrationData.value
                Log.i(TAG, "Email is verified! Submitting request to Admin Panel...")

                _isSubmitting.value = true
                val docs = _uploadedDocuments.value
                val isBicycle = form.vehicleType.equals("Bicycle", ignoreCase = true)
                FirebaseRiderService.saveRiderRequestAfterEmailVerified(
                    rider = form,
                    uploadedDocs = docs,
                    onSuccess = { uid ->
                        _isSubmitting.value = false
                        _riderProfile.value = RiderProfile(
                            riderId = uid,
                            authUid = uid,
                            fullName = form.fullName,
                            phoneNumber = form.phoneNumber,
                            email = form.email,
                            vehicleType = form.vehicleType,
                            vehicleNumber = if (isBicycle) "" else form.vehicleNumber,
                            licenseNumber = if (isBicycle) "" else form.licenseNumber,
                            nidNumber = form.nidNumber,
                            emergencyContact = form.emergencyContact,
                            city = form.city,
                            isPlatformRider = form.isPlatformRider,
                            restaurantId = form.restaurantId,
                            status = "pending",
                            isApproved = false,
                            emailVerified = true,
                            isEuCitizen = docs.isEuCitizen,
                            selfieUrl = docs.selfieUrl,
                            cartaIdentitaFrontUrl = docs.cartaIdentitaFrontUrl,
                            cartaIdentitaBackUrl = docs.cartaIdentitaBackUrl,
                            permessoFrontUrl = docs.permessoFrontUrl,
                            permessoBackUrl = docs.permessoBackUrl,
                            simOwnershipUrl = docs.simOwnershipUrl,
                            patenteFrontUrl = docs.patenteFrontUrl,
                            patenteBackUrl = docs.patenteBackUrl,
                            workContractUrl = docs.workContractUrl,
                            insuranceUrl = docs.insuranceUrl
                        )

                        // Transition to PENDING_APPROVAL screen
                        _screenState.value = ScreenState.PENDING_APPROVAL
                        startApprovalListener(uid)
                    },
                    onFailure = { e ->
                        _isSubmitting.value = false
                        _verificationError.value = "এডমিন প্যানেলে আবেদন জমা দিতে সমস্যা হয়েছে: ${e.localizedMessage}"
                    }
                )
            } else {
                _verificationError.value = "ইমেইল এখনও ভেরিফাই হয়নি। আপনার ইনবক্স অথবা স্প্যাম ফোল্ডারে পাঠানো লিংকে ক্লিক করুন এবং তারপর 'I have verified' বাটনে চাপ দিন।"
            }
        }
    }

    fun cancelVerification() {
        _screenState.value = ScreenState.AUTH
        _verificationError.value = null
        _verificationSuccessMessage.value = null
    }

    /**
     * 2. Login: signInWithEmailAndPassword.
     * After login, read riders/{auth uid}. Only if isApproved is true, open the app.
     * Otherwise show the pending approval screen.
     */
    fun login() {
        val email = _loginIdentifier.value.trim()
        val pwd = _loginPassword.value.trim()

        if (email.isBlank() || !email.contains("@")) {
            _errorMessage.value = "দয়া করে সঠিক ইমেইল ঠিকানা লিখুন"
            return
        }
        if (pwd.isBlank()) {
            _errorMessage.value = "দয়া করে আপনার পাসওয়ার্ড লিখুন"
            return
        }

        _isSubmitting.value = true
        _errorMessage.value = null
        _resetPasswordSuccess.value = null

        FirebaseRiderService.loginRiderWithAuth(
            emailInput = email,
            passwordInput = pwd,
            onSuccess = { profile, isApproved ->
                _isSubmitting.value = false
                _riderProfile.value = profile
                _loginPassword.value = "" // Clear password from memory

                if (isApproved) {
                    Log.i(TAG, "User is APPROVED in riders/${profile.authUid}. Entering DASHBOARD.")
                    activateDashboardSession(profile)
                } else {
                    _screenState.value = ScreenState.AUTH
                    _errorMessage.value = "Waiting for admin approval"
                }
            },
            onFailure = { errorMsg ->
                _isSubmitting.value = false
                _errorMessage.value = errorMsg
            }
        )
    }

    /**
     * 3. Forgot Password: Send reset email via sendPasswordResetEmail.
     */
    fun sendPasswordReset(emailInput: String) {
        val email = emailInput.trim().ifBlank { _loginIdentifier.value.trim() }
        if (email.isBlank() || !email.contains("@")) {
            _errorMessage.value = "পাসওয়ার্ড রিসেটের জন্য একটি সঠিক ইমেইল ঠিকানা লিখুন"
            return
        }

        _isSubmitting.value = true
        _errorMessage.value = null
        _resetPasswordSuccess.value = null

        FirebaseRiderService.sendPasswordReset(
            email = email,
            onSuccess = {
                _isSubmitting.value = false
                _resetPasswordSuccess.value = "পাসওয়ার্ড রিসেট লিংক $email ঠিকানায় পাঠানো হয়েছে। আপনার ইমেইল ইনবক্স চেক করুন।"
            },
            onFailure = { errorMsg ->
                _isSubmitting.value = false
                _errorMessage.value = errorMsg
            }
        )
    }

    /**
     * Listen in real-time to Admin Approval from needadmin.jotpot.it.
     * The rider app only observes changes; it never sets isApproved or approvalStatus.
     */
    fun startApprovalListener(riderId: String) {
        FirebaseRiderService.listenToApprovalStatus(riderId) { isApproved, status ->
            if (isApproved) {
                Log.i(TAG, "Rider approved by admin! Transitioning to DASHBOARD.")
                val updated = _riderProfile.value.copy(
                    status = if (_riderProfile.value.isOnline) "online" else "approved",
                    isApproved = true
                )
                _riderProfile.value = updated
                activateDashboardSession(updated)
            } else {
                _riderProfile.value = _riderProfile.value.copy(status = status, isApproved = false)
            }
        }
    }

    fun refreshApprovalStatus() {
        val riderId = _riderProfile.value.riderId.ifBlank { FirebaseRiderService.auth.currentUser?.uid.orEmpty() }
        if (riderId.isBlank()) return

        _isCheckingStatus.value = true
        FirebaseRiderService.checkApprovalStatus(riderId) { isApproved, status, profile ->
            _isCheckingStatus.value = false
            val resolved = if (profile != null) {
                profile
            } else {
                _riderProfile.value.copy(status = status, isApproved = isApproved)
            }
            _riderProfile.value = resolved
            if (isApproved) {
                activateDashboardSession(resolved)
            }
        }
    }

    private fun activateDashboardSession(profile: RiderProfile) {
        _screenState.value = ScreenState.DASHBOARD
        FirebaseRiderService.updateCurrentProfileForPayout(profile)
        FirebaseRiderService.ensurePayoutSettingsListening()
        if (!_riderControlSettings.value.riderAppMaintenanceMode &&
            _riderControlSettings.value.backgroundLiveGpsTracking
        ) {
            locationStreamingManager.startLocationUpdates()
        }

        val uid = FirebaseRiderService.auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        val initLoc = locationStreamingManager.currentLocation.value
        FirebaseRiderService.updateBatchContext(_activeOrders.value, initLoc.first, initLoc.second)

        FirebaseRiderService.listenToWithdrawalRequests(profile) { items ->
            _walletWithdrawals.value = items
        }
        FirebaseRiderService.listenToShiftSlots(profile) { slots ->
            _shiftSlots.value = slots
        }
        FirebaseRiderService.listenToBusyZoneDemand { demand ->
            _busyZoneDemand.value = demand
        }
        FirebaseRiderService.fetchRiderReferralSummary(profile) { summary ->
            _referralSummary.value = summary
        }

        if (uid.isNotBlank()) {
            startDashboardProfileAndDepositsSync(uid, profile)
            startSupportChatSync(profile)
            attachAssignedActiveOrdersListener(uid, profile)
            if (profile.isOnline) {
                val loc = locationStreamingManager.currentLocation.value
                val canAcceptMore = _activeOrders.value.size < currentMaxActiveOrders()
                lastSyncedCanTakeMore = canAcceptMore
                FirebaseRiderService.syncRiderOnlineStatus(
                    profile = profile,
                    isOnline = true,
                    isAvailable = canAcceptMore,
                    lat = loc.first,
                    lng = loc.second,
                    forceSync = true
                )
                startIncomingOrdersListener(profile)
            }
        } else if (profile.isOnline) {
            startIncomingOrdersListener(profile)
        }
        loadDeliveredOrderHistory()
    }

    private fun startDashboardProfileAndDepositsSync(uid: String, initialProfile: RiderProfile) {
        FirebaseRiderService.listenToDashboardRiderProfile(uid) { liveProfile ->
            val current = _riderProfile.value
            val merged = current.copy(
                riderId = liveProfile.riderId.ifBlank { current.riderId },
                authUid = liveProfile.authUid.ifBlank { current.authUid },
                fullName = liveProfile.fullName.ifBlank { current.fullName },
                username = liveProfile.username.ifBlank { current.username },
                phoneNumber = liveProfile.phoneNumber.ifBlank { current.phoneNumber },
                email = liveProfile.email.ifBlank { current.email },
                vehicleType = liveProfile.vehicleType.ifBlank { current.vehicleType },
                vehicleCategory = liveProfile.vehicleCategory.ifBlank { current.vehicleCategory },
                status = liveProfile.status,
                isApproved = liveProfile.isApproved,
                todayEarnings = if (liveProfile.todayDeliveries > 0 || liveProfile.todayEarnings > 0.0) {
                    liveProfile.todayEarnings
                } else {
                    current.todayEarnings
                },
                todayDeliveries = maxOf(current.todayDeliveries, liveProfile.todayDeliveries),
                cashInHand = if (liveProfile.hasServerCashInHandField) liveProfile.cashInHand else current.cashInHand,
                hasServerCashInHandField = liveProfile.hasServerCashInHandField || current.hasServerCashInHandField,
                settledDepositIds = liveProfile.settledDepositIds,
                extraRiderIds = (current.extraRiderIds + liveProfile.extraRiderIds).distinct()
            )
            _riderProfile.value = merged
            FirebaseRiderService.updateCurrentProfileForPayout(merged)
            if (FirebaseRiderService.normalizeVehicleCategoryKey(current.effectiveVehicleCategory) !=
                FirebaseRiderService.normalizeVehicleCategoryKey(merged.effectiveVehicleCategory)
            ) {
                recalculateLiveOrdersPayout(profile = merged)
            }
        }

        FirebaseRiderService.listenToCashDepositRequests(initialProfile) { requests ->
            val prevRequests = _cashDepositRequests.value
            _cashDepositRequests.value = requests

            val currentSettled = _riderProfile.value.settledDepositIds.toSet()
            requests.forEach { req ->
                if (req.isApprovedOrCollected) {
                    val wasPreviouslyPending = prevRequests.any { it.id == req.id && it.isPending }
                    if (wasPreviouslyPending && notifiedApprovedDepositIds.add(req.id)) {
                        _refreshStatusMessage.value =
                            "ক্যাশ ডিপোজিট €${String.format(java.util.Locale.US, "%.2f", req.amount)} অ্যাডমিন কর্তৃক অনুমোদিত/সংগৃহীত হয়েছে!"
                    }
                    if (!req.cashDeducted && req.id !in currentSettled && scheduledDepositReconciliations.add(req.id)) {
                        viewModelScope.launch {
                            delay(2500L)
                            FirebaseRiderService.reconcileApprovedCashDepositIfNeeded(uid, req) { nextCash ->
                                if (nextCash != null) {
                                    _riderProfile.value = _riderProfile.value.copy(
                                        cashInHand = nextCash,
                                        hasServerCashInHandField = true,
                                        settledDepositIds = (_riderProfile.value.settledDepositIds + req.id).distinct()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun applyAssignedOrdersUpdate(assignedList: List<DeliveryOrder>, profile: RiderProfile = _riderProfile.value) {
        val prevList = _activeOrders.value
        val mergedList = assignedList.map { order ->
            val savedPin = localPickupPinByOrderId[order.id]
            val resolvedPin = order.pickupPin.ifBlank { savedPin.orEmpty() }
            if (resolvedPin.isNotBlank()) {
                localPickupPinByOrderId[order.id] = resolvedPin
            }
            val prevMatching = prevList.firstOrNull { it.id == order.id }
            val resolvedArrived = when {
                order.arrivedAtRestaurantMillis > 0L -> order.arrivedAtRestaurantMillis
                localArrivedMillisByOrderId.containsKey(order.id) -> localArrivedMillisByOrderId[order.id] ?: 0L
                prevMatching != null && prevMatching.arrivedAtRestaurantMillis > 0L -> prevMatching.arrivedAtRestaurantMillis
                else -> 0L
            }
            if (resolvedArrived > 0L) {
                localArrivedMillisByOrderId[order.id] = resolvedArrived
            }
            val resolvedArrivingSoon = order.arrivingSoonNotified ||
                (prevMatching?.arrivingSoonNotified == true) ||
                (order.id in arrivingSoonSentOrderIds)
            if (resolvedArrivingSoon) {
                arrivingSoonSentOrderIds.add(order.id)
            }
            order.copy(
                pickupPin = resolvedPin,
                deliveryPin = order.deliveryPin.ifBlank { prevMatching?.deliveryPin.orEmpty() },
                arrivedAtRestaurantMillis = resolvedArrived,
                arrivingSoonNotified = resolvedArrivingSoon,
                arrivingSoonAtMillis = order.arrivingSoonAtMillis.takeIf { it > 0L }
                    ?: prevMatching?.arrivingSoonAtMillis ?: 0L,
                deliveryPhotoUrl = order.deliveryPhotoUrl.ifBlank { prevMatching?.deliveryPhotoUrl.orEmpty() }
            )
        }.toMutableList()

        val nowMs = System.currentTimeMillis()
        val serverIds = mergedList.map { it.id }.toSet()
        prevList.forEach { prevOrder ->
            if (prevOrder.id !in serverIds && !FirebaseRiderService.isTerminalOrderStatus(prevOrder.status)) {
                val graceUntil = recentlyAcceptedGraceUntilByOrderId[prevOrder.id] ?: 0L
                if (nowMs < graceUntil) {
                    mergedList.add(prevOrder)
                }
            }
        }
        recentlyAcceptedGraceUntilByOrderId.entries.removeAll { it.value <= nowMs }

        val maxAllowed = currentMaxActiveOrders()
        val finalList = mergedList.take(maxAllowed)
        if (finalList != prevList) {
            _activeOrders.value = finalList
        }
        finalList.firstOrNull { it.id == _stripePaymentSession.value?.orderId }?.let { matched ->
            syncStripeSessionFromOrderUpdate(matched)
        }
        val activeIds = finalList.map { it.id }
        val activeIdSet = activeIds.toSet()
        locationStreamingManager.activeOrderIds = activeIds

        val loc = locationStreamingManager.currentLocation.value
        FirebaseRiderService.updateBatchContext(finalList, loc.first, loc.second)

        val currentIncoming = _incomingOrder.value
        if (currentIncoming != null &&
            (currentIncoming.id in activeIds || finalList.size >= maxAllowed)
        ) {
            _incomingOrder.value = null
        }

        if (activeIdSet != listeningActiveOrderIds) {
            listeningActiveOrderIds = activeIdSet
            if (activeIds.isNotEmpty()) {
                attachActiveOrdersListeners(activeIds)
            } else {
                FirebaseRiderService.stopActiveOrderListeners()
            }
        }
        syncOrderChatLifecycle(finalList)

        val canAcceptMore = finalList.size < maxAllowed
        if (_riderProfile.value.isOnline) {
            if (canAcceptMore != lastSyncedCanTakeMore) {
                lastSyncedCanTakeMore = canAcceptMore
                FirebaseRiderService.syncRiderOnlineStatus(
                    profile = _riderProfile.value,
                    isOnline = true,
                    isAvailable = canAcceptMore,
                    lat = loc.first,
                    lng = loc.second
                )
            }
            if (prevList.size >= maxAllowed && canAcceptMore) {
                startIncomingOrdersListener(_riderProfile.value)
            }
        }
    }

    private fun attachAssignedActiveOrdersListener(uid: String, profile: RiderProfile) {
        FirebaseRiderService.listenToAssignedActiveOrders(uid, profile) { assignedList ->
            applyAssignedOrdersUpdate(assignedList, profile)
        }
    }

    fun clearRefreshStatusMessage() {
        _refreshStatusMessage.value = null
    }

    fun refreshOrders() {
        val current = _riderProfile.value
        if (!current.isApproved || _isRefreshingOrders.value) return

        val effectiveProfile = if (!current.isOnline) {
            val updated = current.copy(isOnline = true)
            _riderProfile.value = updated
            updated
        } else {
            current
        }

        _isRefreshingOrders.value = true
        _refreshStatusMessage.value = null
        _errorMessage.value = null
        locationStreamingManager.startLocationUpdates()

        val loc = locationStreamingManager.currentLocation.value
        val canTakeMore = _activeOrders.value.size < currentMaxActiveOrders()
        lastSyncedCanTakeMore = canTakeMore
        FirebaseRiderService.updateBatchContext(_activeOrders.value, loc.first, loc.second)
        FirebaseRiderService.syncRiderOnlineStatus(
            profile = effectiveProfile,
            isOnline = true,
            isAvailable = canTakeMore,
            lat = loc.first,
            lng = loc.second,
            forceSync = true
        )

        val uid = FirebaseRiderService.auth.currentUser?.uid
            ?: effectiveProfile.authUid.ifBlank { effectiveProfile.riderId }
        if (uid.isNotBlank()) {
            attachAssignedActiveOrdersListener(uid, effectiveProfile)
        }
        startIncomingOrdersListener(effectiveProfile)

        FirebaseRiderService.forceRefreshOrdersFromServer(
            riderProfile = effectiveProfile,
            onIncomingFound = { order ->
                val currentActive = _activeOrders.value
                if (_riderProfile.value.isOnline &&
                    currentActive.size < currentMaxActiveOrders() &&
                    currentActive.none { it.id == order.id }
                ) {
                    _incomingOrder.value = order
                    maybeAutoAssignIncomingOrder(order)
                }
            },
            onActiveOrdersFound = { assignedList ->
                applyAssignedOrdersUpdate(assignedList, effectiveProfile)
            },
            onCompleted = { foundIncoming, activeCount, err ->
                _isRefreshingOrders.value = false
                _refreshStatusMessage.value = when {
                    !err.isNullOrBlank() -> "রিফ্রেশ ব্যর্থ: $err"
                    foundIncoming != null -> "নতুন অর্ডার পাওয়া গেছে: ${foundIncoming.orderNumber}"
                    activeCount > 0 -> "$activeCount টি সক্রিয় অর্ডার সিঙ্ক হয়েছে"
                    else -> "চেক সম্পন্ন — এই মুহূর্তে কোনো নতুন অর্ডার নেই"
                }
            }
        )
    }

    private fun startIncomingOrdersListener(profile: RiderProfile = _riderProfile.value) {
        val loc = locationStreamingManager.currentLocation.value
        FirebaseRiderService.updateBatchContext(_activeOrders.value, loc.first, loc.second)
        FirebaseRiderService.listenToDispatchedOrders(
            riderProfile = profile,
            onOrderReceived = { order ->
                val currentActive = _activeOrders.value
                if (_riderProfile.value.isOnline &&
                    currentActive.size < currentMaxActiveOrders() &&
                    currentActive.none { it.id == order.id }
                ) {
                    _incomingOrder.value = order
                    maybeAutoAssignIncomingOrder(order)
                }
            },
            onNoEligibleOrders = {
                _incomingOrder.value = null
            },
            onListenerError = { errMsg ->
                _errorMessage.value = errMsg
            }
        )
    }

    private fun attachActiveOrdersListeners(orderIds: List<String>) {
        FirebaseRiderService.listenToActiveOrders(
            orderIds = orderIds,
            onOrderUpdated = { updatedOrder ->
                val savedPin = localPickupPinByOrderId[updatedOrder.id]
                _activeOrders.value = _activeOrders.value.map { existing ->
                    if (existing.id == updatedOrder.id) {
                        val mergedPin = updatedOrder.pickupPin
                            .ifBlank { existing.pickupPin }
                            .ifBlank { savedPin.orEmpty() }
                        if (mergedPin.isNotBlank()) {
                            localPickupPinByOrderId[existing.id] = mergedPin
                        }
                        updatedOrder.copy(
                            pickupPin = mergedPin,
                            deliveryPin = updatedOrder.deliveryPin.ifBlank { existing.deliveryPin },
                            arrivedAtRestaurantMillis = updatedOrder.arrivedAtRestaurantMillis.takeIf { it > 0L }
                                ?: existing.arrivedAtRestaurantMillis.takeIf { it > 0L }
                                ?: (localArrivedMillisByOrderId[existing.id] ?: 0L),
                            arrivingSoonNotified = updatedOrder.arrivingSoonNotified ||
                                existing.arrivingSoonNotified ||
                                (existing.id in arrivingSoonSentOrderIds),
                            arrivingSoonAtMillis = updatedOrder.arrivingSoonAtMillis.takeIf { it > 0L }
                                ?: existing.arrivingSoonAtMillis,
                            deliveryPhotoUrl = updatedOrder.deliveryPhotoUrl.ifBlank { existing.deliveryPhotoUrl }
                        )
                    } else {
                        existing
                    }
                }
                syncOrderChatLifecycle(_activeOrders.value)
                syncStripeSessionFromOrderUpdate(updatedOrder)
            },
            onOrderClosed = { closedOrderId ->
                localPickupPinByOrderId.remove(closedOrderId)
                localArrivedMillisByOrderId.remove(closedOrderId)
                arrivingSoonSentOrderIds.remove(closedOrderId)
                recentlyAcceptedGraceUntilByOrderId.remove(closedOrderId)
                val remaining = _activeOrders.value.filterNot { it.id == closedOrderId }
                _activeOrders.value = remaining
                syncOrderChatLifecycle(remaining)
                val remainingIds = remaining.map { it.id }
                listeningActiveOrderIds = remainingIds.toSet()
                locationStreamingManager.activeOrderIds = remainingIds
                val loc = locationStreamingManager.currentLocation.value
                FirebaseRiderService.updateBatchContext(remaining, loc.first, loc.second)
                if (remainingIds.isEmpty()) {
                    FirebaseRiderService.stopActiveOrderListeners()
                } else {
                    attachActiveOrdersListeners(remainingIds)
                }
                val currentProfile = _riderProfile.value
                if (currentProfile.isOnline) {
                    val canTakeMore = remaining.size < currentMaxActiveOrders()
                    if (canTakeMore != lastSyncedCanTakeMore) {
                        lastSyncedCanTakeMore = canTakeMore
                        FirebaseRiderService.syncRiderOnlineStatus(
                            profile = currentProfile,
                            isOnline = true,
                            isAvailable = canTakeMore,
                            lat = loc.first,
                            lng = loc.second
                        )
                    }
                    if (canTakeMore) {
                        startIncomingOrdersListener(currentProfile)
                    }
                }
            }
        )
    }

    fun toggleDutyStatus() {
        val current = _riderProfile.value
        if (!current.isApproved) return
        if (!_riderControlSettings.value.onlineOfflineDutyToggle) {
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে অনলাইন/অফলাইন ডিউটি পরিবর্তন সাময়িকভাবে লক করা আছে।"
            return
        }

        val newOnline = !current.isOnline
        val updatedProfile = current.copy(isOnline = newOnline)
        _riderProfile.value = updatedProfile
        _errorMessage.value = null

        if (newOnline) {
            // Automatically detect live location & broadcast to Firestore (respects Admin GPS toggle)
            locationStreamingManager.startLocationUpdates()
            val loc = locationStreamingManager.currentLocation.value
            val canTakeMore = _activeOrders.value.size < currentMaxActiveOrders()
            lastSyncedCanTakeMore = canTakeMore
            FirebaseRiderService.updateBatchContext(_activeOrders.value, loc.first, loc.second)
            FirebaseRiderService.syncRiderOnlineStatus(
                profile = updatedProfile,
                isOnline = true,
                isAvailable = canTakeMore,
                lat = loc.first,
                lng = loc.second,
                forceSync = true
            ) { ok, err ->
                if (!ok && !err.isNullOrBlank()) {
                    _errorMessage.value = "অনলাইন স্ট্যাটাস সিঙ্ক ব্যর্থ হয়েছে: $err"
                }
            }
            // Start listening for real incoming orders in Firestore
            startIncomingOrdersListener(updatedProfile)
        } else {
            lastSyncedCanTakeMore = null
            FirebaseRiderService.stopOrdersListener()
            locationStreamingManager.stopLocationUpdates()
            _incomingOrder.value = null
            val loc = locationStreamingManager.currentLocation.value
            FirebaseRiderService.syncRiderOnlineStatus(
                profile = updatedProfile,
                isOnline = false,
                isAvailable = false,
                lat = loc.first,
                lng = loc.second,
                forceSync = true
            )
        }
    }

    /**
     * Accept real incoming order from Firestore (respects dynamic Admin maxActiveOrders & multiOrderStacking)
     */
    fun acceptOrder(order: DeliveryOrder, isAutoAssigned: Boolean = false) {
        if (_isAcceptingOrder.value) return
        val controls = _riderControlSettings.value
        if (controls.riderAppMaintenanceMode) {
            _errorMessage.value = "রাইডার অ্যাপ মেইনটেনেন্স মোডে আছে।"
            return
        }
        if (!controls.cashOnDeliveryHandling && order.paymentType == "CASH_ON_DELIVERY") {
            _errorMessage.value = "অ্যাডমিন সেটিংস অনুযায়ী ক্যাশ অন ডেলিভারি (COD) অর্ডার সাময়িকভাবে বন্ধ আছে।"
            _incomingOrder.value = null
            return
        }
        val maxAllowed = currentMaxActiveOrders()
        val currentActive = _activeOrders.value
        if (currentActive.any { it.id == order.id }) {
            _incomingOrder.value = null
            return
        }
        if (currentActive.size >= maxAllowed) {
            _errorMessage.value = if (!_riderControlSettings.value.multiOrderStacking) {
                "অ্যাডমিন সেটিংস অনুযায়ী একসাথে ১টির বেশি অর্ডার নেওয়া যাবে না (Batching বন্ধ)।"
            } else {
                "সর্বোচ্চ ${maxAllowed}টি অর্ডার একসাথে সক্রিয় রাখা যাবে। আগে চলমান অর্ডার সম্পন্ন করুন।"
            }
            _incomingOrder.value = null
            return
        }

        val profile = _riderProfile.value
        val loc = locationStreamingManager.currentLocation.value
        val keepAvailable = (currentActive.size + 1) < maxAllowed
        _errorMessage.value = null
        _isAcceptingOrder.value = true

        FirebaseRiderService.acceptOrder(
            order = order,
            profile = profile,
            lat = loc.first,
            lng = loc.second,
            keepAvailableForBatch = keepAvailable,
            isAutoAssigned = isAutoAssigned,
            onSuccess = { acceptedOrder ->
                _isAcceptingOrder.value = false
                recentlyAcceptedGraceUntilByOrderId[acceptedOrder.id] = System.currentTimeMillis() + 6_000L
                if (acceptedOrder.pickupPin.isNotBlank()) {
                    localPickupPinByOrderId[acceptedOrder.id] = acceptedOrder.pickupPin
                }
                val updatedList = (_activeOrders.value.filterNot { it.id == acceptedOrder.id } + acceptedOrder)
                    .take(currentMaxActiveOrders())
                _activeOrders.value = updatedList
                _incomingOrder.value = null
                val activeIds = updatedList.map { it.id }
                listeningActiveOrderIds = activeIds.toSet()
                lastSyncedCanTakeMore = activeIds.size < currentMaxActiveOrders()
                locationStreamingManager.activeOrderIds = activeIds
                attachActiveOrdersListeners(activeIds)
                syncOrderChatLifecycle(updatedList)
                FirebaseRiderService.updateBatchContext(updatedList, loc.first, loc.second)
            },
            onFailure = { e ->
                _isAcceptingOrder.value = false
                if (e is IllegalStateException) {
                    FirebaseRiderService.markOrderLocallyDeclined(order.id)
                    _incomingOrder.value = null
                }
                _errorMessage.value = "অর্ডার গ্রহণ করা যায়নি: ${e.localizedMessage ?: e.message}"
            }
        )
    }

    /**
     * Decline / Pass incoming order (guarded by Admin selfOrderAcceptReject toggle)
     */
    fun rejectOrder(order: DeliveryOrder, reason: String = "Declined by rider") {
        if (!_riderControlSettings.value.selfOrderAcceptReject) {
            _errorMessage.value = "অ্যাডমিন সেটিংস অনুযায়ী রাইডার নিজে অর্ডার পাস/রিজেক্ট করতে পারবেন না।"
            return
        }
        FirebaseRiderService.markOrderLocallyDeclined(order.id)
        if (_incomingOrder.value?.id == order.id) {
            _incomingOrder.value = null
        }
        FirebaseRiderService.rejectOrder(order, reason) {}
    }

    /**
     * Mark that rider arrived at the restaurant and start tracking waiting duration
     */
    fun markArrivedAtRestaurant(order: DeliveryOrder) {
        val localNow = System.currentTimeMillis()
        localArrivedMillisByOrderId[order.id] = localNow
        _activeOrders.value = _activeOrders.value.map { existing ->
            if (existing.id == order.id && existing.arrivedAtRestaurantMillis <= 0L) {
                existing.copy(arrivedAtRestaurantMillis = localNow)
            } else {
                existing
            }
        }
        FirebaseRiderService.markArrivedAtRestaurant(
            order = order,
            onSuccess = { serverLocalMillis ->
                localArrivedMillisByOrderId[order.id] = serverLocalMillis
                _activeOrders.value = _activeOrders.value.map { existing ->
                    if (existing.id == order.id) {
                        existing.copy(arrivedAtRestaurantMillis = serverLocalMillis)
                    } else existing
                }
            },
            onFailure = { e ->
                _errorMessage.value = "রেস্তোরাঁয় পৌঁছানোর সময় সেভ করা যায়নি: ${e.localizedMessage ?: e.message}"
            }
        )
    }

    /**
     * Confirm food pickup at the restaurant for a specific active order -> OUT_FOR_DELIVERY
     * Validates 4-digit Pickup PIN when pinVerificationEnabled is true.
     */
    fun confirmOrderPickup(order: DeliveryOrder, enteredPickupPin: String = "") {
        val requirePickupPin = _riderControlSettings.value.effectiveRequirePickupPin
        val cleanPin = if (requirePickupPin) {
            enteredPickupPin.filter { it.isDigit() }.take(4)
        } else {
            ""
        }
        if (requirePickupPin) {
            if (cleanPin.length != 4) {
                _errorMessage.value = "পিকআপ নিশ্চিত করতে রেস্তোরাঁর ৪-ডিজিটের পিকআপ পিন দিন।"
                return
            }
            val expectedPin = order.pickupPin.filter { it.isDigit() }.take(4)
            if (expectedPin.length == 4 && cleanPin != expectedPin) {
                _errorMessage.value = "ভুল পিকআপ পিন! রেস্তোরাঁ স্টাফের কাছ থেকে সঠিক ৪-ডিজিটের পিন নিন।"
                return
            }
        }
        _errorMessage.value = null
        val prevSnapshot = _activeOrders.value
        val waitedSec = if (order.arrivedAtRestaurantMillis > 0L) {
            ((System.currentTimeMillis() - order.arrivedAtRestaurantMillis) / 1000L).coerceAtLeast(0L)
        } else {
            order.restaurantWaitingSeconds
        }
        _activeOrders.value = prevSnapshot.map { existing ->
            if (existing.id == order.id) {
                existing.copy(
                    status = "OUT_FOR_DELIVERY",
                    restaurantWaitingSeconds = waitedSec
                )
            } else {
                existing
            }
        }
        FirebaseRiderService.confirmOrderPickup(
            order = order,
            verifiedPickupPin = cleanPin,
            onSuccess = { },
            onFailure = { e ->
                val prevOrder = prevSnapshot.firstOrNull { it.id == order.id }
                if (prevOrder != null) {
                    _activeOrders.value = _activeOrders.value.map { existing ->
                        if (existing.id == order.id) prevOrder else existing
                    }
                }
                _errorMessage.value = "পিকআপ স্ট্যাটাস আপডেট করা যায়নি: ${e.localizedMessage ?: e.message}"
            }
        )
    }

    /**
     * Complete a specific active order delivery independently (validates Delivery PIN & Photo Proof per Admin Controls)
     */
    fun completeActiveOrder(
        order: DeliveryOrder,
        proofPhotoUriString: String? = null,
        deliveryNote: String = "",
        enteredDeliveryPin: String = "",
        onDone: (Boolean) -> Unit = {}
    ) {
        val controls = _riderControlSettings.value
        val requireDeliveryPin = controls.effectiveRequireDeliveryPin
        val cleanDeliveryPin = if (requireDeliveryPin) {
            enteredDeliveryPin.filter { it.isDigit() }.take(4)
        } else {
            ""
        }
        if (requireDeliveryPin) {
            if (cleanDeliveryPin.length != 4) {
                _errorMessage.value = "অ্যাডমিন সেটিংস অনুযায়ী ডেলিভারি সম্পন্ন করতে গ্রাহকের ৪-ডিজিটের ডেলিভারি পিন যাচাই আবশ্যক।"
                onDone(false)
                return
            }
            val expectedDeliveryPin = order.deliveryPin.filter { it.isDigit() }.take(4)
            if (expectedDeliveryPin.length == 4 && cleanDeliveryPin != expectedDeliveryPin) {
                _errorMessage.value = "ডেলিভারি পিন মেলেনি! গ্রাহকের সঠিক ৪-ডিজিটের পিন দিন।"
                onDone(false)
                return
            }
        }
        val cleanPhotoUri = proofPhotoUriString?.trim().orEmpty()
        if (controls.photoProofOfDelivery && cleanPhotoUri.isEmpty()) {
            _errorMessage.value = "অ্যাডমিন সেটিংস অনুযায়ী ডেলিভারি সম্পন্ন করতে ফটো প্রুফ ছবি আবশ্যক।"
            onDone(false)
            return
        }
        if (cleanPhotoUri.isNotEmpty()) {
            _isUploadingDeliveryProof.value = true
            _errorMessage.value = null
            viewModelScope.launch {
                try {
                    val downloadUrl = RiderDocumentStorageService.uploadDeliveryProofPhoto(
                        context = getApplication(),
                        orderId = order.id,
                        uri = Uri.parse(cleanPhotoUri)
                    )
                    _isUploadingDeliveryProof.value = false
                    finalizeCompleteActiveOrder(
                        order = order,
                        deliveryPhotoUrl = downloadUrl,
                        deliveryNote = deliveryNote,
                        verifiedDeliveryPin = cleanDeliveryPin,
                        onDone = onDone
                    )
                } catch (e: Exception) {
                    _isUploadingDeliveryProof.value = false
                    _errorMessage.value = "ডেলিভারি প্রুফ ছবি আপলোড ব্যর্থ: ${e.localizedMessage ?: e.message}"
                    onDone(false)
                }
            }
        } else {
            finalizeCompleteActiveOrder(
                order = order,
                deliveryPhotoUrl = "",
                deliveryNote = deliveryNote,
                verifiedDeliveryPin = cleanDeliveryPin,
                onDone = onDone
            )
        }
    }

    private fun finalizeCompleteActiveOrder(
        order: DeliveryOrder,
        deliveryPhotoUrl: String,
        deliveryNote: String,
        verifiedDeliveryPin: String,
        onDone: (Boolean) -> Unit
    ) {
        val currentProfile = _riderProfile.value
        val earned = if (order.riderEarningsEuro > 0.0) {
            order.riderEarningsEuro
        } else {
            FirebaseRiderService.resolveConfiguredRiderPayout(
                settings = FirebaseRiderService.getCurrentPayoutSettings(),
                zoneName = order.zoneName,
                city = order.cityName,
                country = order.countryName,
                restaurantAddress = order.restaurantAddress,
                customerAddress = order.customerAddress,
                distanceKm = order.distanceKm,
                vehicleCategory = currentProfile.effectiveVehicleCategory
            ).first
        }
        val codCollected = if (order.isCodUnpaid) order.totalBillEuro else 0.0
        val remaining = _activeOrders.value.filterNot { it.id == order.id }
        val remainingIds = remaining.map { it.id }

        _errorMessage.value = null
        FirebaseRiderService.completeOrderDelivery(
            order = order,
            remainingActiveOrderIds = remainingIds,
            deliveryPhotoUrl = deliveryPhotoUrl,
            deliveryNote = deliveryNote,
            verifiedDeliveryPin = verifiedDeliveryPin,
            onSuccess = {
                localPickupPinByOrderId.remove(order.id)
                localArrivedMillisByOrderId.remove(order.id)
                arrivingSoonSentOrderIds.remove(order.id)
                recentlyAcceptedGraceUntilByOrderId.remove(order.id)
                _activeOrders.value = remaining
                listeningActiveOrderIds = remainingIds.toSet()
                lastSyncedCanTakeMore = remainingIds.size < currentMaxActiveOrders()
                locationStreamingManager.activeOrderIds = remainingIds
                if (remainingIds.isEmpty()) {
                    FirebaseRiderService.stopActiveOrderListeners()
                } else {
                    attachActiveOrdersListeners(remainingIds)
                }
                syncOrderChatLifecycle(remaining)
                val loc = locationStreamingManager.currentLocation.value
                FirebaseRiderService.updateBatchContext(remaining, loc.first, loc.second)

                val updated = currentProfile.copy(
                    todayEarnings = currentProfile.todayEarnings + earned,
                    todayTipsEuro = currentProfile.todayTipsEuro + order.platformTipsEuro.coerceAtLeast(0.0),
                    todayDeliveries = currentProfile.todayDeliveries + 1,
                    cashInHand = currentProfile.cashInHand + codCollected
                )
                _riderProfile.value = updated
                loadDeliveredOrderHistory()
                if (updated.isOnline && remaining.size < currentMaxActiveOrders()) {
                    startIncomingOrdersListener(updated)
                }
                onDone(true)
            },
            onFailure = { e ->
                _errorMessage.value = "ডেলিভারি সম্পন্ন করতে সমস্যা হয়েছে: ${e.localizedMessage ?: e.message}"
                onDone(false)
            }
        )
    }

    fun openIncomeReport(period: IncomeReportPeriod) {
        _selectedReportPeriod.value = period
        _reportError.value = null
        val cached = _deliveredOrderHistory.value
        if (cached.isNotEmpty()) {
            _incomeReport.value = FirebaseRiderService.buildIncomeReport(cached, period)
        }
        loadDeliveredOrderHistory(showLoading = true)
    }

    fun selectIncomeReportPeriod(period: IncomeReportPeriod) {
        _selectedReportPeriod.value = period
        _incomeReport.value = FirebaseRiderService.buildIncomeReport(_deliveredOrderHistory.value, period)
    }

    fun refreshIncomeReport() {
        loadDeliveredOrderHistory(showLoading = true)
    }

    fun closeIncomeReport() {
        _selectedReportPeriod.value = null
        _reportError.value = null
    }

    private fun loadDeliveredOrderHistory(showLoading: Boolean = false) {
        val profile = _riderProfile.value
        if (profile.riderId.isBlank() && profile.authUid.isBlank() && FirebaseRiderService.auth.currentUser == null) {
            return
        }
        if (showLoading) {
            _isLoadingReport.value = true
            _reportError.value = null
        }
        FirebaseRiderService.fetchDeliveredOrderHistory(
            profile = profile,
            onResult = { items ->
                _isLoadingReport.value = false
                _reportError.value = null
                _deliveredOrderHistory.value = items

                val activePeriod = _selectedReportPeriod.value
                if (activePeriod != null) {
                    _incomeReport.value = FirebaseRiderService.buildIncomeReport(items, activePeriod)
                }

                // Keep today's dashboard earnings/delivery counters accurate from delivered orders,
                // while respecting Firestore riders/{uid}.cashInHand (updated when Admin collects cash deposits)
                val dailyReport = FirebaseRiderService.buildIncomeReport(items, IncomeReportPeriod.DAILY)
                val currentProf = _riderProfile.value
                val approvedDepositsTotal = _cashDepositRequests.value
                    .filter { it.isApprovedOrCollected }
                    .sumOf { it.amount }
                val updatedCashInHand = if (currentProf.hasServerCashInHandField) {
                    currentProf.cashInHand
                } else {
                    val computed = (dailyReport.totalCodCollectedEuro - approvedDepositsTotal).coerceAtLeast(0.0)
                    if (computed > 0.0 || approvedDepositsTotal > 0.0) computed else currentProf.cashInHand
                }
                if (dailyReport.totalDeliveries >= currentProf.todayDeliveries ||
                    dailyReport.totalTipsEuro != currentProf.todayTipsEuro ||
                    updatedCashInHand != currentProf.cashInHand
                ) {
                    _riderProfile.value = currentProf.copy(
                        todayDeliveries = maxOf(dailyReport.totalDeliveries, currentProf.todayDeliveries),
                        todayEarnings = if (dailyReport.totalDeliveries >= currentProf.todayDeliveries) {
                            dailyReport.totalEarningsEuro
                        } else {
                            currentProf.todayEarnings
                        },
                        todayTipsEuro = if (dailyReport.totalDeliveries >= currentProf.todayDeliveries) {
                            dailyReport.totalTipsEuro
                        } else {
                            currentProf.todayTipsEuro
                        },
                        cashInHand = updatedCashInHand
                    )
                }
            },
            onError = { err ->
                _isLoadingReport.value = false
                if (showLoading) {
                    _reportError.value = err
                    val activePeriod = _selectedReportPeriod.value
                    if (activePeriod != null && _incomeReport.value == null) {
                        _incomeReport.value = FirebaseRiderService.buildIncomeReport(_deliveredOrderHistory.value, activePeriod)
                    }
                }
            }
        )
    }

    fun clearCashDepositMessages() {
        _cashDepositError.value = null
        _cashDepositSuccessMessage.value = null
    }

    fun submitCashDepositRequest(
        amountInput: Double,
        slipUriString: String?,
        note: String,
        onSuccess: () -> Unit = {}
    ) {
        if (_isSubmittingCashDeposit.value) return
        val profile = _riderProfile.value
        val availableCash = ((profile.cashInHand * 100.0).roundToInt() / 100.0)
        val cleanAmount = ((amountInput * 100.0).roundToInt() / 100.0)
        val cleanNote = note.trim()
        val cleanSlip = slipUriString?.trim().orEmpty()

        _cashDepositError.value = null
        _cashDepositSuccessMessage.value = null

        if (availableCash <= 0.0) {
            _cashDepositError.value = "আপনার ক্যাশ ইন হ্যান্ড বর্তমানে €0.00 — জমা দেওয়ার মতো ক্যাশ নেই।"
            return
        }
        if (cleanAmount <= 0.0) {
            _cashDepositError.value = "অনুগ্রহ করে €0.00-এর বেশি সঠিক পরিমাণ লিখুন।"
            return
        }
        if (cleanAmount > availableCash + 0.009) {
            _cashDepositError.value = "ক্যাশ ইন হ্যান্ড (€${String.format(java.util.Locale.US, "%.2f", availableCash)})-এর চেয়ে বেশি পরিমাণ পাঠানো যাবে না।"
            return
        }
        if (cleanSlip.isBlank() && cleanNote.isBlank()) {
            _cashDepositError.value = "পেমেন্ট স্লিপ ছবি যোগ করুন অথবা ব্যাংক/রিসিট রেফারেন্স নোট লিখুন।"
            return
        }

        val uid = FirebaseRiderService.auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            _cashDepositError.value = "রাইডার আইডি পাওয়া যায়নি।"
            return
        }

        _isSubmittingCashDeposit.value = true
        viewModelScope.launch {
            try {
                val (slipUrl, slipAttachment) = if (cleanSlip.isNotBlank()) {
                    RiderDocumentStorageService.uploadCashDepositSlip(
                        context = getApplication(),
                        riderId = uid,
                        uri = Uri.parse(cleanSlip)
                    )
                } else {
                    "" to ""
                }

                FirebaseRiderService.submitCashDepositRequest(
                    profile = profile,
                    amount = cleanAmount,
                    slipUrl = slipUrl,
                    slipAttachment = slipAttachment,
                    note = cleanNote,
                    onSuccess = { created ->
                        _isSubmittingCashDeposit.value = false
                        val existing = _cashDepositRequests.value.filterNot { it.id == created.id }
                        _cashDepositRequests.value = listOf(created) + existing
                        _cashDepositSuccessMessage.value =
                            "€${String.format(java.util.Locale.US, "%.2f", created.amount)} ক্যাশ ডিপোজিট রিকোয়েস্ট অ্যাডমিনের কাছে পাঠানো হয়েছে (Pending)"
                        onSuccess()
                    },
                    onFailure = { e ->
                        _isSubmittingCashDeposit.value = false
                        _cashDepositError.value = "ক্যাশ ডিপোজিট পাঠানো যায়নি: ${e.localizedMessage ?: e.message}"
                    }
                )
            } catch (e: Exception) {
                _isSubmittingCashDeposit.value = false
                _cashDepositError.value = "স্লিপ আপলোড ব্যর্থ হয়েছে: ${e.localizedMessage ?: e.message}"
            }
        }
    }

    private fun syncOrderChatLifecycle(orders: List<DeliveryOrder>) {
        val eligibleOrders = orders.filter {
            it.id.isNotBlank() && FirebaseRiderService.isChatEligibleOrderStatus(it.status)
        }
        val eligibleIds = eligibleOrders.map { it.id }.toSet()

        val currentlyOpenOrderId = _activeChatOrderId.value
        if (currentlyOpenOrderId != null && currentlyOpenOrderId !in eligibleIds) {
            _activeChatOrderId.value = null
            _isSendingChatMessage.value = false
        }

        initializedChatOrderIds.retainAll(eligibleIds)
        lastSeenChatTimestampByOrderId.keys.retainAll(eligibleIds)
        lastNotifiedChatMessageIdByOrderId.keys.retainAll(eligibleIds)

        _orderChatMessagesByOrderId.value = _orderChatMessagesByOrderId.value.filterKeys { it in eligibleIds }
        _unreadChatCountByOrderId.value = _unreadChatCountByOrderId.value.filterKeys { it in eligibleIds }
        _unreadChatCountByOrderAndRole.value = _unreadChatCountByOrderAndRole.value.filterKeys { it in eligibleIds }

        if (eligibleIds.isEmpty()) {
            FirebaseRiderService.stopOrderChatListeners()
            return
        }

        FirebaseRiderService.listenToOrderChats(eligibleIds.toList()) { messagesMap ->
            handleOrderChatMessagesUpdate(messagesMap)
        }
    }

    private fun handleOrderChatMessagesUpdate(messagesMap: Map<String, List<OrderChatMessage>>) {
        val eligibleOrdersById = _activeOrders.value
            .filter { it.id.isNotBlank() && FirebaseRiderService.isChatEligibleOrderStatus(it.status) }
            .associateBy { it.id }

        val currentlyOpenId = _activeChatOrderId.value
        if (currentlyOpenId != null && currentlyOpenId !in eligibleOrdersById) {
            _activeChatOrderId.value = null
            _isSendingChatMessage.value = false
        }

        val currentRecipient = _selectedChatRecipient.value
        val filteredMap = mutableMapOf<String, List<OrderChatMessage>>()
        val newUnreadCounts = mutableMapOf<String, Int>()
        val newUnreadCountsByRole = mutableMapOf<String, Map<OrderChatRole, Int>>()

        eligibleOrdersById.forEach { (orderId, order) ->
            // Strict private pair enforcement: keep ONLY messages visible to Rider
            val visibleMsgs = messagesMap[orderId].orEmpty()
                .filter { it.isVisibleTo(OrderChatRole.RIDER) }
            filteredMap[orderId] = visibleMsgs

            val seenByRole = lastSeenChatTimestampByOrderId.getOrPut(orderId) { mutableMapOf() }
            val notifiedByRole = lastNotifiedChatMessageIdByOrderId.getOrPut(orderId) { mutableMapOf() }
            val wasInitialized = orderId in initializedChatOrderIds
            initializedChatOrderIds.add(orderId)

            val perRoleUnread = mutableMapOf<OrderChatRole, Int>()
            listOf(OrderChatRole.CUSTOMER, OrderChatRole.RESTAURANT).forEach { counterpart ->
                val pairMsgs = visibleMsgs.filter { it.isInPairThread(OrderChatRole.RIDER, counterpart) }
                val seenTs = seenByRole[counterpart] ?: 0L

                if (currentlyOpenId == orderId && currentRecipient == counterpart) {
                    val maxTs = pairMsgs.maxOfOrNull { it.timestampMillis }
                    if (maxTs != null && maxTs > seenTs) {
                        seenByRole[counterpart] = maxTs
                    }
                    perRoleUnread[counterpart] = 0
                    if (pairMsgs.isNotEmpty()) {
                        FirebaseRiderService.markOrderChatMessagesRead(orderId, pairMsgs)
                    }
                } else {
                    val unreadList = pairMsgs.filter { msg ->
                        msg.senderRole == counterpart &&
                            !msg.isReadByRider &&
                            msg.timestampMillis > seenTs
                    }
                    perRoleUnread[counterpart] = unreadList.size
                    if (wasInitialized) {
                        val newestIncoming = unreadList.lastOrNull()
                        if (newestIncoming != null && newestIncoming.id != notifiedByRole[counterpart]) {
                            notifiedByRole[counterpart] = newestIncoming.id
                            val roleLabel = if (counterpart == OrderChatRole.CUSTOMER) "Customer" else "Restaurant"
                            val orderLabel = order.orderNumber.ifBlank { "#${orderId.take(6).uppercase()}" }
                            _chatNotificationBanner.value =
                                "💬 $orderLabel • ${newestIncoming.senderName} ($roleLabel): ${newestIncoming.text}"
                        }
                    }
                }
            }

            newUnreadCountsByRole[orderId] = perRoleUnread
            newUnreadCounts[orderId] = perRoleUnread.values.sum()
        }

        _orderChatMessagesByOrderId.value = filteredMap
        _unreadChatCountByOrderAndRole.value = newUnreadCountsByRole
        _unreadChatCountByOrderId.value = newUnreadCounts
    }

    fun openOrderChat(orderId: String, preferredRecipient: OrderChatRole? = null) {
        val targetOrder = _activeOrders.value.firstOrNull { it.id == orderId } ?: return
        if (!FirebaseRiderService.isChatEligibleOrderStatus(targetOrder.status)) {
            _activeChatOrderId.value = null
            return
        }
        val roleUnread = _unreadChatCountByOrderAndRole.value[orderId].orEmpty()
        val customerUnread = roleUnread[OrderChatRole.CUSTOMER] ?: 0
        val restaurantUnread = roleUnread[OrderChatRole.RESTAURANT] ?: 0
        val initialRecipient = when {
            preferredRecipient == OrderChatRole.CUSTOMER -> OrderChatRole.CUSTOMER
            preferredRecipient == OrderChatRole.RESTAURANT -> OrderChatRole.RESTAURANT
            customerUnread > 0 -> OrderChatRole.CUSTOMER
            restaurantUnread > 0 -> OrderChatRole.RESTAURANT
            FirebaseRiderService.isPickedUpOrderStatus(targetOrder.status) -> OrderChatRole.CUSTOMER
            else -> OrderChatRole.RESTAURANT
        }
        _activeChatOrderId.value = orderId
        initializedChatOrderIds.add(orderId)
        selectChatRecipient(initialRecipient)
    }

    fun selectChatRecipient(recipient: OrderChatRole) {
        if (recipient != OrderChatRole.CUSTOMER && recipient != OrderChatRole.RESTAURANT) return
        _selectedChatRecipient.value = recipient

        val orderId = _activeChatOrderId.value ?: return
        val pairMsgs = _orderChatMessagesByOrderId.value[orderId].orEmpty()
            .filter { it.isInPairThread(OrderChatRole.RIDER, recipient) }

        val latestTs = pairMsgs.maxOfOrNull { it.timestampMillis } ?: System.currentTimeMillis()
        val seenByRole = lastSeenChatTimestampByOrderId.getOrPut(orderId) { mutableMapOf() }
        seenByRole[recipient] = maxOf(seenByRole[recipient] ?: 0L, latestTs)

        val currentPerOrder = _unreadChatCountByOrderAndRole.value[orderId].orEmpty().toMutableMap()
        currentPerOrder[recipient] = 0
        _unreadChatCountByOrderAndRole.value = _unreadChatCountByOrderAndRole.value.toMutableMap().apply {
            this[orderId] = currentPerOrder
        }
        _unreadChatCountByOrderId.value = _unreadChatCountByOrderId.value.toMutableMap().apply {
            this[orderId] = currentPerOrder.values.sum()
        }

        if (pairMsgs.isNotEmpty()) {
            FirebaseRiderService.markOrderChatMessagesRead(orderId, pairMsgs)
        }
    }

    fun closeOrderChat() {
        val currentId = _activeChatOrderId.value
        val currentRecipient = _selectedChatRecipient.value
        if (currentId != null && (currentRecipient == OrderChatRole.CUSTOMER || currentRecipient == OrderChatRole.RESTAURANT)) {
            val latestTs = _orderChatMessagesByOrderId.value[currentId].orEmpty()
                .filter { it.isInPairThread(OrderChatRole.RIDER, currentRecipient) }
                .maxOfOrNull { it.timestampMillis }
            if (latestTs != null) {
                val seenByRole = lastSeenChatTimestampByOrderId.getOrPut(currentId) { mutableMapOf() }
                seenByRole[currentRecipient] = maxOf(seenByRole[currentRecipient] ?: 0L, latestTs)
            }
        }
        _activeChatOrderId.value = null
    }

    fun clearChatNotificationBanner() {
        _chatNotificationBanner.value = null
    }

    fun sendOrderChatMessage(
        order: DeliveryOrder,
        recipientRole: OrderChatRole,
        text: String
    ) {
        val cleanText = text.trim()
        if (cleanText.isBlank() || _isSendingChatMessage.value) return
        if (recipientRole != OrderChatRole.CUSTOMER && recipientRole != OrderChatRole.RESTAURANT) return
        if (!FirebaseRiderService.isChatEligibleOrderStatus(order.status)) {
            _activeChatOrderId.value = null
            return
        }
        _isSendingChatMessage.value = true
        _errorMessage.value = null
        FirebaseRiderService.sendOrderChatMessage(
            order = order,
            profile = _riderProfile.value,
            recipientRole = recipientRole,
            text = cleanText,
            onSuccess = {
                _isSendingChatMessage.value = false
            },
            onFailure = { e ->
                _isSendingChatMessage.value = false
                _errorMessage.value = "মেসেজ পাঠানো যায়নি: ${e.localizedMessage ?: e.message}"
            }
        )
    }

    private fun startSupportChatSync(profile: RiderProfile) {
        FirebaseRiderService.listenToSupportChat(profile) { threadInfo, messages ->
            _supportChatThreadInfo.value = threadInfo
            _supportChatMessages.value = messages

            val isOpen = _isSupportChatOpen.value
            val wasInitialized = supportChatInitialized
            supportChatInitialized = true

            if (isOpen) {
                val maxTs = messages.maxOfOrNull { it.timestampMillis }
                if (maxTs != null && maxTs > lastSeenSupportTimestampMillis) {
                    lastSeenSupportTimestampMillis = maxTs
                }
                _unreadSupportChatCount.value = 0
                FirebaseRiderService.markSupportChatMessagesRead(messages)
            } else {
                val unreadIncoming = messages.filter { msg ->
                    msg.isFromAdmin &&
                        !msg.isReadByRider &&
                        msg.timestampMillis > lastSeenSupportTimestampMillis
                }
                _unreadSupportChatCount.value = unreadIncoming.size
                if (wasInitialized) {
                    val newest = unreadIncoming.lastOrNull()
                    if (newest != null && newest.id != lastNotifiedSupportMessageId) {
                        lastNotifiedSupportMessageId = newest.id
                        val preview = newest.text.ifBlank { "সংযুক্ত ছবি পাঠিয়েছেন" }
                        _chatNotificationBanner.value = "🛟 অ্যাডমিন সাপোর্ট: $preview"
                    }
                }
            }
        }
    }

    fun openSupportChat() {
        if (!_riderControlSettings.value.riderSupportChat247) {
            _isSupportChatOpen.value = false
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে ২৪/৭ সাপোর্ট চ্যাট সাময়িকভাবে বন্ধ রাখা হয়েছে।"
            return
        }
        _isSupportChatOpen.value = true
        val currentMsgs = _supportChatMessages.value
        val maxTs = currentMsgs.maxOfOrNull { it.timestampMillis } ?: System.currentTimeMillis()
        lastSeenSupportTimestampMillis = maxOf(lastSeenSupportTimestampMillis, maxTs)
        _unreadSupportChatCount.value = 0
        FirebaseRiderService.markSupportChatMessagesRead(currentMsgs)
    }

    fun closeSupportChat() {
        val maxTs = _supportChatMessages.value.maxOfOrNull { it.timestampMillis }
        if (maxTs != null && maxTs > lastSeenSupportTimestampMillis) {
            lastSeenSupportTimestampMillis = maxTs
        }
        _isSupportChatOpen.value = false
    }

    fun sendSupportMessage(text: String, attachmentUriString: String?) {
        val cleanText = text.trim()
        val cleanUri = attachmentUriString?.trim().orEmpty()
        if ((cleanText.isBlank() && cleanUri.isBlank()) || _isSendingSupportMessage.value) return

        val profile = _riderProfile.value
        val uid = FirebaseRiderService.auth.currentUser?.uid ?: profile.authUid.ifBlank { profile.riderId }
        if (uid.isBlank()) {
            _errorMessage.value = "রাইডার আইডি পাওয়া যায়নি।"
            return
        }

        _isSendingSupportMessage.value = true
        _errorMessage.value = null
        viewModelScope.launch {
            try {
                val uploadedUrl = if (cleanUri.isNotBlank()) {
                    RiderDocumentStorageService.uploadSupportChatAttachment(
                        context = getApplication(),
                        riderId = uid,
                        uri = Uri.parse(cleanUri)
                    )
                } else {
                    ""
                }

                FirebaseRiderService.sendSupportChatMessage(
                    profile = profile,
                    text = cleanText,
                    attachmentUrl = uploadedUrl,
                    onSuccess = {
                        _isSendingSupportMessage.value = false
                    },
                    onFailure = { e ->
                        _isSendingSupportMessage.value = false
                        _errorMessage.value = "সাপোর্টে মেসেজ পাঠানো যায়নি: ${e.localizedMessage ?: e.message}"
                    }
                )
            } catch (e: Exception) {
                _isSendingSupportMessage.value = false
                _errorMessage.value = "ছবি আপলোড ব্যর্থ হয়েছে: ${e.localizedMessage ?: e.message}"
            }
        }
    }

    fun clearWithdrawalMessages() {
        _withdrawalMessage.value = null
        _withdrawalError.value = null
    }

    fun submitWalletWithdrawal(
        amountEuro: Double,
        method: String,
        accountDetails: String,
        note: String,
        onSuccess: () -> Unit = {}
    ) {
        if (_isSubmittingWithdrawal.value) return
        if (!_riderControlSettings.value.instantWalletWithdrawals) {
            _withdrawalError.value = "অ্যাডমিন প্যানেল থেকে ইনস্ট্যান্ট ওয়ালেট উত্তোলন বন্ধ রাখা হয়েছে।"
            return
        }
        _withdrawalError.value = null
        _withdrawalMessage.value = null
        _isSubmittingWithdrawal.value = true
        FirebaseRiderService.submitWalletWithdrawalRequest(
            profile = _riderProfile.value,
            amountEuro = amountEuro,
            method = method,
            accountDetails = accountDetails,
            note = note,
            onSuccess = { created ->
                _isSubmittingWithdrawal.value = false
                val existing = _walletWithdrawals.value.filterNot { it.id == created.id }
                _walletWithdrawals.value = listOf(created) + existing
                _withdrawalMessage.value =
                    "€${String.format(java.util.Locale.US, "%.2f", created.amountEuro)} উত্তোলনের অনুরোধ পাঠানো হয়েছে (Pending)"
                onSuccess()
            },
            onFailure = { e ->
                _isSubmittingWithdrawal.value = false
                _withdrawalError.value = e.localizedMessage ?: e.message ?: "উত্তোলন অনুরোধ ব্যর্থ হয়েছে।"
            }
        )
    }

    fun toggleShiftSlotBooking(slot: ShiftSlotItem) {
        if (!_riderControlSettings.value.inAppShiftSlotBooking) {
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে শিফট বুকিং সাময়িকভাবে বন্ধ রাখা হয়েছে।"
            return
        }
        if (_updatingShiftId.value != null) return
        val shouldBook = !slot.isBookedByMe
        _updatingShiftId.value = slot.id
        _errorMessage.value = null
        FirebaseRiderService.toggleShiftSlotBooking(
            slot = slot,
            profile = _riderProfile.value,
            book = shouldBook,
            onSuccess = {
                _updatingShiftId.value = null
                _refreshStatusMessage.value = if (shouldBook) {
                    "শিফট বুকিং সম্পন্ন হয়েছে: ${slot.title} (${slot.startTime} - ${slot.endTime})"
                } else {
                    "শিফট বুকিং বাতিল করা হয়েছে: ${slot.title}"
                }
            },
            onFailure = { e ->
                _updatingShiftId.value = null
                _errorMessage.value = e.localizedMessage ?: e.message ?: "শিফট আপডেট করা যায়নি।"
            }
        )
    }

    fun clearSosAlertMessage() {
        _sosAlertSentMessage.value = null
    }

    fun sendSosEmergencyAlert(note: String = "", onDone: (Boolean) -> Unit = {}) {
        if (!_riderControlSettings.value.sosEmergencyPanicButton) {
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে SOS প্যানিক বাটন বন্ধ রাখা হয়েছে।"
            onDone(false)
            return
        }
        if (_isSendingSosAlert.value) return
        _isSendingSosAlert.value = true
        _sosAlertSentMessage.value = null
        val loc = locationStreamingManager.currentLocation.value
        val activeOrder = _activeOrders.value.firstOrNull()
        FirebaseRiderService.submitSosEmergencyAlert(
            profile = _riderProfile.value,
            lat = loc.first,
            lng = loc.second,
            activeOrder = activeOrder,
            note = note,
            onSuccess = {
                _isSendingSosAlert.value = false
                _sosAlertSentMessage.value = "জরুরি SOS অ্যালার্ট ও আপনার লাইভ GPS লোকেশন অ্যাডমিন ডিসপ্যাচে পাঠানো হয়েছে!"
                onDone(true)
            },
            onFailure = { e ->
                _isSendingSosAlert.value = false
                _errorMessage.value = "SOS অ্যালার্ট পাঠানো যায়নি: ${e.localizedMessage ?: e.message}"
                onDone(false)
            }
        )
    }

    fun clearReferralFeedback() {
        _referralFeedbackMessage.value = null
    }

    fun refreshReferralSummary() {
        FirebaseRiderService.fetchRiderReferralSummary(_riderProfile.value) { summary ->
            _referralSummary.value = summary
        }
    }

    fun applyReferralCode(codeInput: String) {
        if (!_riderControlSettings.value.riderReferralRewards) {
            _errorMessage.value = "রেফারেল রিওয়ার্ড প্রোগ্রাম বর্তমানে বন্ধ আছে।"
            return
        }
        if (_isApplyingReferral.value) return
        _isApplyingReferral.value = true
        _referralFeedbackMessage.value = null
        FirebaseRiderService.applyReferralCode(
            profile = _riderProfile.value,
            codeInput = codeInput,
            onSuccess = { msg ->
                _isApplyingReferral.value = false
                _referralFeedbackMessage.value = msg
                refreshReferralSummary()
            },
            onFailure = { e ->
                _isApplyingReferral.value = false
                _referralFeedbackMessage.value = e.localizedMessage ?: e.message ?: "কোড যুক্ত করা যায়নি।"
            }
        )
    }

    fun openStripePaymentCollection(
        order: DeliveryOrder,
        preferredMethod: StripeCollectionMethod = StripeCollectionMethod.PAYMENT_LINK_QR
    ) {
        _stripePaymentSession.value = null
        return
        val controls = _riderControlSettings.value
        val config = _stripeConfig.value
        if (!controls.stripePaymentCollectionEnabled || !config.isEnabled) {
            _errorMessage.value = "অ্যাডমিন প্যানেল থেকে Stripe পেমেন্ট সংগ্রহ সাময়িকভাবে বন্ধ রাখা হয়েছে।"
            return
        }
        val latestOrder = _activeOrders.value.firstOrNull { it.id == order.id } ?: order
        val dueAmount = latestOrder.effectiveOrderTotalEuro
        if (dueAmount <= 0.0 && !latestOrder.isStripePaid) {
            _errorMessage.value = "এই অর্ডারের কোনো বকেয়া পেমেন্ট পরিমাণ পাওয়া যায়নি।"
            return
        }
        stripeActiveTargetOrder = latestOrder
        val capabilities = StripeTerminalBridge.inspectCapabilities(getApplication())

        if (latestOrder.isStripePaid) {
            _stripePaymentSession.value = StripePaymentSessionState(
                orderId = latestOrder.id,
                orderNumber = latestOrder.orderNumber,
                amountEuro = dueAmount,
                activeMethod = preferredMethod,
                phase = StripeCollectionPhase.PAID_CONFIRMED,
                paymentUrl = latestOrder.stripePaymentUrl,
                sessionId = latestOrder.stripeCheckoutSessionId,
                paymentIntentId = latestOrder.stripePaymentIntentId,
                statusMessage = "Stripe পেমেন্ট ইতিমধ্যেই সম্পন্ন হয়েছে",
                isPaid = true,
                paidChannel = latestOrder.paymentChannel,
                paidAtMillis = latestOrder.stripePaidAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                terminalCapabilities = capabilities
            )
            return
        }

        _stripePaymentSession.value = StripePaymentSessionState(
            orderId = latestOrder.id,
            orderNumber = latestOrder.orderNumber,
            amountEuro = dueAmount,
            activeMethod = preferredMethod,
            phase = StripeCollectionPhase.IDLE,
            paymentUrl = latestOrder.stripePaymentUrl,
            sessionId = latestOrder.stripeCheckoutSessionId,
            paymentIntentId = latestOrder.stripePaymentIntentId,
            terminalCapabilities = capabilities
        )

        StripePaymentService.listenToOrderStripeWebhook(
            order = latestOrder,
            riderProfile = _riderProfile.value
        ) { liveUpdate ->
            handleStripeWebhookLiveUpdate(latestOrder, liveUpdate)
        }

        when (preferredMethod) {
            StripeCollectionMethod.PAYMENT_LINK_QR -> generateStripePaymentLinkAndQr(latestOrder)
            StripeCollectionMethod.TAP_TO_PAY -> startStripeTerminalFlow(latestOrder, useBluetoothReader = false)
            StripeCollectionMethod.BLUETOOTH_READER -> startStripeTerminalFlow(latestOrder, useBluetoothReader = true)
        }
    }

    fun switchStripeCollectionMethod(method: StripeCollectionMethod) {
        val targetOrder = stripeActiveTargetOrder ?: return
        val currentSession = _stripePaymentSession.value ?: return
        if (currentSession.isPaid) {
            _stripePaymentSession.value = currentSession.copy(activeMethod = method)
            return
        }
        val capabilities = StripeTerminalBridge.inspectCapabilities(getApplication())
        _stripePaymentSession.value = currentSession.copy(
            activeMethod = method,
            errorMessage = null,
            terminalCapabilities = capabilities
        )
        when (method) {
            StripeCollectionMethod.PAYMENT_LINK_QR -> {
                if (currentSession.paymentUrl.isBlank()) {
                    generateStripePaymentLinkAndQr(targetOrder)
                } else {
                    _stripePaymentSession.value = _stripePaymentSession.value?.copy(
                        phase = StripeCollectionPhase.AWAITING_CUSTOMER_PAYMENT,
                        statusMessage = "গ্রাহককে QR স্ক্যান করে Card, Apple Pay বা Google Pay-তে পেমেন্ট করতে বলুন"
                    )
                }
            }
            StripeCollectionMethod.TAP_TO_PAY -> startStripeTerminalFlow(targetOrder, useBluetoothReader = false)
            StripeCollectionMethod.BLUETOOTH_READER -> startStripeTerminalFlow(targetOrder, useBluetoothReader = true)
        }
    }

    fun refreshStripeHardwareCapabilities() {
        val session = _stripePaymentSession.value ?: return
        val capabilities = StripeTerminalBridge.inspectCapabilities(getApplication())
        _stripePaymentSession.value = session.copy(terminalCapabilities = capabilities)
    }

    fun generateStripePaymentLinkAndQr(orderInput: DeliveryOrder? = null) {
        val targetOrder = orderInput ?: stripeActiveTargetOrder ?: return
        val current = _stripePaymentSession.value ?: return
        if (current.isPaid) return
        val amountDue = targetOrder.effectiveOrderTotalEuro.coerceAtLeast(current.amountEuro)

        stripeRequestJob?.cancel()
        _stripePaymentSession.value = current.copy(
            activeMethod = StripeCollectionMethod.PAYMENT_LINK_QR,
            phase = StripeCollectionPhase.GENERATING_LINK,
            errorMessage = null,
            statusMessage = "ডাইনামিক Stripe পেমেন্ট লিংক ও QR কোড তৈরি হচ্ছে..."
        )

        stripeRequestJob = viewModelScope.launch {
            try {
                val res = StripePaymentService.requestDynamicPaymentLink(
                    order = targetOrder,
                    amountEuro = amountDue,
                    riderProfile = _riderProfile.value,
                    config = _stripeConfig.value
                )
                val latest = _stripePaymentSession.value ?: return@launch
                if (latest.orderId != targetOrder.id || latest.isPaid) return@launch

                if (res.paymentUrl.startsWith("https://", ignoreCase = true)) {
                    _stripePaymentSession.value = latest.copy(
                        phase = StripeCollectionPhase.AWAITING_CUSTOMER_PAYMENT,
                        paymentUrl = res.paymentUrl,
                        sessionId = res.sessionId.ifBlank { latest.sessionId },
                        paymentIntentId = res.paymentIntentId.ifBlank { latest.paymentIntentId },
                        statusMessage = "গ্রাহকের ফোনে QR স্ক্যান করে Card, Apple Pay বা Google Pay-তে পেমেন্ট সম্পন্ন করুন",
                        errorMessage = null,
                        usedEndpointOrBackend = res.fromHttpEndpoint
                    )
                } else {
                    _stripePaymentSession.value = latest.copy(
                        phase = StripeCollectionPhase.ERROR,
                        paymentUrl = "",
                        errorMessage = res.errorMessage ?: "পেমেন্ট লিংক তৈরি করা যায়নি। আবার চেষ্টা করুন।",
                        usedEndpointOrBackend = false
                    )
                }
            } catch (e: Exception) {
                val latest = _stripePaymentSession.value ?: return@launch
                if (latest.orderId == targetOrder.id && !latest.isPaid) {
                    _stripePaymentSession.value = latest.copy(
                        phase = StripeCollectionPhase.ERROR,
                        errorMessage = "পেমেন্ট লিংক তৈরি ব্যর্থ: ${e.localizedMessage ?: e.message}"
                    )
                }
            }
        }
    }

    fun startStripeTerminalFlow(
        orderInput: DeliveryOrder? = null,
        useBluetoothReader: Boolean = false
    ) {
        val targetOrder = orderInput ?: stripeActiveTargetOrder ?: return
        val current = _stripePaymentSession.value ?: return
        if (current.isPaid) return

        val controls = _riderControlSettings.value
        val config = _stripeConfig.value
        val method = if (useBluetoothReader) StripeCollectionMethod.BLUETOOTH_READER else StripeCollectionMethod.TAP_TO_PAY
        if (useBluetoothReader && !controls.stripeBluetoothReaderEnabled) {
            _stripePaymentSession.value = current.copy(
                activeMethod = method,
                phase = StripeCollectionPhase.ERROR,
                errorMessage = "অ্যাডমিন প্যানেল থেকে ব্লুটুথ / স্মার্ট রিডার অপশন বন্ধ রাখা হয়েছে।"
            )
            return
        }
        if (!useBluetoothReader && !controls.stripeTapToPayEnabled) {
            _stripePaymentSession.value = current.copy(
                activeMethod = method,
                phase = StripeCollectionPhase.ERROR,
                errorMessage = "অ্যাডমিন প্যানেল থেকে NFC Tap to Pay অপশন বন্ধ রাখা হয়েছে।"
            )
            return
        }

        val capabilities = StripeTerminalBridge.inspectCapabilities(getApplication())
        stripeRequestJob?.cancel()
        if (!useBluetoothReader) {
            StripeTerminalBridge.cancelActiveOperation()
        }
        _stripePaymentSession.value = current.copy(
            activeMethod = method,
            phase = StripeCollectionPhase.CHECKING_HARDWARE,
            terminalCapabilities = capabilities,
            errorMessage = null,
            statusMessage = if (!useBluetoothReader) "1. Initializing Terminal..." else "ডিভাইসের Bluetooth ও Stripe Terminal হার্ডওয়্যার যাচাই করা হচ্ছে..."
        )

        stripeRequestJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            val reqId = try {
                StripePaymentService.publishTerminalCollectionRequest(
                    order = targetOrder,
                    amountEuro = targetOrder.effectiveOrderTotalEuro.coerceAtLeast(current.amountEuro),
                    riderProfile = _riderProfile.value,
                    method = method
                )
            } catch (e: Exception) {
                android.util.Log.w("RiderViewModel", "publishTerminalCollectionRequest failed (continuing Tap to Pay): ${e.message}")
                "term_local_${targetOrder.id}_${System.currentTimeMillis()}"
            }

            val riderId = _riderProfile.value.riderId.ifBlank { _riderProfile.value.authUid }
            val hardwareReady = if (useBluetoothReader) capabilities.isBluetoothReaderHardwareReady else capabilities.isTapToPayHardwareReady
            if (!useBluetoothReader && !capabilities.hasNfcHardware) {
                val latest = _stripePaymentSession.value ?: return@launch
                if (latest.orderId == targetOrder.id && !latest.isPaid) {
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        phase = StripeCollectionPhase.ERROR,
                        errorMessage = "এই ডিভাইসে NFC হার্ডওয়্যার নেই। Tap to Pay-এর পরিবর্তে 'QR ও পেমেন্ট লিংক' ব্যবহার করুন।"
                    )
                }
                return@launch
            }
            if (!useBluetoothReader && !capabilities.isNfcEnabled) {
                val latest = _stripePaymentSession.value ?: return@launch
                if (latest.orderId == targetOrder.id && !latest.isPaid) {
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        phase = StripeCollectionPhase.ERROR,
                        errorMessage = "ডিভাইসের NFC বন্ধ আছে। Tap to Pay ব্যবহার করতে NFC চালু করুন অথবা QR কোড ব্যবহার করুন।"
                    )
                }
                return@launch
            }

            val tokenEndpoint = config.terminalConnectionTokenEndpoint
                .trim()
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: StripePaymentService.DEFAULT_TERMINAL_CONNECTION_TOKEN_ENDPOINT
            val paymentIntentEndpoint = config.terminalPaymentIntentEndpoint
                .trim()
                .takeIf { it.startsWith("https://", ignoreCase = true) }
                ?: StripePaymentService.DEFAULT_TERMINAL_PAYMENT_INTENT_ENDPOINT
            val resolvedLocationId = config.terminalLocationId
                .trim()
                .takeIf { it.startsWith("tml_") }
                ?: StripePaymentService.DEFAULT_TERMINAL_LOCATION_ID
            val amountDue = targetOrder.effectiveOrderTotalEuro.coerceAtLeast(current.amountEuro)

            if (!useBluetoothReader) {
                val tapResult = try {
                    StripeTerminalBridge.collectAndProcessTapToPayPayment(
                        context = getApplication(),
                        order = targetOrder,
                        amountEuro = amountDue,
                        riderId = riderId,
                        tokenEndpoint = tokenEndpoint,
                        paymentIntentEndpoint = paymentIntentEndpoint,
                        locationId = resolvedLocationId,
                        isSimulated = false,
                        onStatusUpdate = { status ->
                            android.util.Log.i("RiderViewModel", "TapToPay status: $status")
                            val updateBlock = {
                                val cur = _stripePaymentSession.value
                                if (cur != null && cur.orderId == targetOrder.id && !cur.isPaid) {
                                    val nextPhase = when {
                                        status.startsWith("1.") -> StripeCollectionPhase.CHECKING_HARDWARE
                                        status.startsWith("2.") || status.startsWith("3.") -> StripeCollectionPhase.DISCOVERING_READER
                                        status.startsWith("6.") -> StripeCollectionPhase.PROCESSING_TERMINAL
                                        else -> StripeCollectionPhase.WAITING_FOR_TAP
                                    }
                                    _stripePaymentSession.value = cur.copy(
                                        requestId = reqId,
                                        phase = nextPhase,
                                        statusMessage = status,
                                        errorMessage = null
                                    )
                                }
                            }
                            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                                updateBlock()
                            } else {
                                viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
                                    updateBlock()
                                }
                            }
                        }
                    )
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    android.util.Log.e("RiderViewModel", "TapToPay uncaught exception", e)
                    Result.failure(e)
                }

                val latest = _stripePaymentSession.value ?: return@launch
                if (latest.orderId != targetOrder.id || latest.isPaid) return@launch

                tapResult.onSuccess { res ->
                    StripePaymentService.syncStripePaymentPaidAcrossAppsAndAccounting(
                        order = targetOrder,
                        riderProfile = _riderProfile.value,
                        channel = StripeCollectionMethod.TAP_TO_PAY.wireValue,
                        amountEuro = res.amountEuro,
                        paymentIntentId = res.paymentIntentId
                    )
                    applyOrderStripePaidLocally(
                        orderId = targetOrder.id,
                        paidChannel = StripeCollectionMethod.TAP_TO_PAY.wireValue,
                        amountEuro = res.amountEuro,
                        paymentIntentId = res.paymentIntentId,
                        sessionId = latest.sessionId,
                        paymentLinkId = "",
                        paymentUrl = latest.paymentUrl
                    )
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        paymentIntentId = res.paymentIntentId.ifBlank { latest.paymentIntentId },
                        phase = StripeCollectionPhase.PAID_CONFIRMED,
                        isPaid = true,
                        paidChannel = StripeCollectionMethod.TAP_TO_PAY.wireValue,
                        paidAtMillis = System.currentTimeMillis(),
                        errorMessage = null,
                        statusMessage = "Stripe Tap to Pay পেমেন্ট সফল হয়েছে! (€${String.format(java.util.Locale.US, "%.2f", res.amountEuro)})"
                    )
                    _refreshStatusMessage.value = "✅ ${targetOrder.orderNumber.ifBlank { targetOrder.id }} — Stripe Tap to Pay সফল (€${String.format(java.util.Locale.US, "%.2f", res.amountEuro)})"
                }.onFailure { err ->
                    val errMsg = err.message?.takeIf { it.isNotBlank() }
                        ?: "Tap to Pay exception [${err::class.java.simpleName}]: $err"
                    android.util.Log.e("RiderViewModel", "TapToPay failed: $errMsg", err)
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        phase = StripeCollectionPhase.ERROR,
                        errorMessage = errMsg
                    )
                }
                return@launch
            }

            val tokenResult = StripePaymentService.fetchTerminalConnectionToken(
                riderId = riderId,
                endpointUrl = tokenEndpoint,
                locationId = resolvedLocationId
            )

            val intentResult = if (tokenResult.isSuccess && paymentIntentEndpoint.startsWith("https://", ignoreCase = true)) {
                StripeTerminalBridge.createTerminalPaymentIntent(
                    endpointUrl = paymentIntentEndpoint,
                    order = targetOrder,
                    amountEuro = amountDue,
                    riderId = riderId,
                    method = method,
                    locationId = resolvedLocationId
                )
            } else {
                null
            }

            val latest = _stripePaymentSession.value ?: return@launch
            if (latest.orderId != targetOrder.id || latest.isPaid) return@launch

            val nextPiId = intentResult?.getOrNull()?.paymentIntentId ?: latest.paymentIntentId
            when {
                tokenResult.isFailure -> {
                    val tokenErr = tokenResult.exceptionOrNull()?.message ?: "Terminal connection token পাওয়া যায়নি।"
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        paymentIntentId = nextPiId,
                        phase = StripeCollectionPhase.ERROR,
                        errorMessage = "$tokenErr এখন দ্রুত পেমেন্ট নিতে 'QR ও পেমেন্ট লিংক' ব্যবহার করুন।"
                    )
                }
                !capabilities.isTerminalSdkLinked && !config.hasTerminalEndpoints -> {
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        paymentIntentId = nextPiId,
                        phase = StripeCollectionPhase.WAITING_FOR_TAP,
                        statusMessage = "Terminal হার্ডওয়্যার (${if (hardwareReady) "প্রস্তুত" else "সীমিত"}) — সার্ভার Terminal এন্ডপয়েন্ট / SDK যুক্ত হলেই ট্যাপ-টু-পে সংগ্রহ শুরু হবে। এখন দ্রুত পেমেন্ট নিতে QR ও পেমেন্ট লিংক ব্যবহার করুন।"
                    )
                }
                else -> {
                    _stripePaymentSession.value = latest.copy(
                        requestId = reqId,
                        paymentIntentId = nextPiId,
                        phase = StripeCollectionPhase.WAITING_FOR_TAP,
                        statusMessage = "Stripe Terminal সংযুক্ত — স্মার্ট/ব্লুটুথ রিডার সংযোগের জন্য প্রস্তুত। কার্ড ট্যাপ করুন (রিয়েল-টাইম ওয়েবহুক সিঙ্ক চালু)..."
                    )
                }
            }
        }
    }

    private fun handleStripeWebhookLiveUpdate(
        order: DeliveryOrder,
        liveUpdate: StripePaymentService.LiveWebhookUpdate
    ) {
        val current = _stripePaymentSession.value
        if (current != null && current.orderId == order.id) {
            val resolvedUrl = liveUpdate.paymentUrl.ifBlank { current.paymentUrl }
            val resolvedSessionId = liveUpdate.sessionId.ifBlank { current.sessionId }
            val resolvedPiId = liveUpdate.paymentIntentId.ifBlank { current.paymentIntentId }
            if (liveUpdate.isPaid) {
                val paidAmt = liveUpdate.paidAmountEuro.takeIf { it > 0.0 } ?: current.amountEuro
                _stripePaymentSession.value = current.copy(
                    phase = StripeCollectionPhase.PAID_CONFIRMED,
                    paymentUrl = resolvedUrl,
                    sessionId = resolvedSessionId,
                    paymentIntentId = resolvedPiId,
                    isPaid = true,
                    paidChannel = liveUpdate.paidChannel,
                    paidAtMillis = liveUpdate.paidAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    errorMessage = null,
                    statusMessage = "Stripe ওয়েবহুক নিশ্চিত হয়েছে! €${String.format(java.util.Locale.US, "%.2f", paidAmt)} পেমেন্ট সম্পন্ন (ক্যাশ সংগ্রহ €0.00)।"
                )
                applyOrderStripePaidLocally(
                    orderId = order.id,
                    paidChannel = liveUpdate.paidChannel,
                    amountEuro = paidAmt,
                    paymentIntentId = resolvedPiId,
                    sessionId = resolvedSessionId,
                    paymentLinkId = liveUpdate.paymentLinkId,
                    paymentUrl = resolvedUrl
                )
                _refreshStatusMessage.value = "✅ ${order.orderNumber.ifBlank { order.id }} — Stripe পেমেন্ট সফল হয়েছে (€${String.format(java.util.Locale.US, "%.2f", paidAmt)})"
            } else if (resolvedUrl.isNotBlank() && resolvedUrl != current.paymentUrl) {
                _stripePaymentSession.value = current.copy(
                    paymentUrl = resolvedUrl,
                    sessionId = resolvedSessionId,
                    paymentIntentId = resolvedPiId,
                    phase = StripeCollectionPhase.AWAITING_CUSTOMER_PAYMENT,
                    statusMessage = "ডাইনামিক Stripe QR ও পেমেন্ট লিংক প্রস্তুত — গ্রাহক এখন স্ক্যান করে পেমেন্ট করতে পারবেন"
                )
            }
        } else if (liveUpdate.isPaid) {
            applyOrderStripePaidLocally(
                orderId = order.id,
                paidChannel = liveUpdate.paidChannel,
                amountEuro = liveUpdate.paidAmountEuro,
                paymentIntentId = liveUpdate.paymentIntentId,
                sessionId = liveUpdate.sessionId,
                paymentLinkId = liveUpdate.paymentLinkId,
                paymentUrl = liveUpdate.paymentUrl
            )
        }
    }

    private fun syncStripeSessionFromOrderUpdate(updatedOrder: DeliveryOrder) {
        val current = _stripePaymentSession.value ?: return
        if (current.orderId != updatedOrder.id) return
        if (updatedOrder.isStripePaid && !current.isPaid) {
            val paidAmt = updatedOrder.effectiveOrderTotalEuro.takeIf { it > 0.0 } ?: current.amountEuro
            _stripePaymentSession.value = current.copy(
                phase = StripeCollectionPhase.PAID_CONFIRMED,
                paymentUrl = updatedOrder.stripePaymentUrl.ifBlank { current.paymentUrl },
                sessionId = updatedOrder.stripeCheckoutSessionId.ifBlank { current.sessionId },
                paymentIntentId = updatedOrder.stripePaymentIntentId.ifBlank { current.paymentIntentId },
                isPaid = true,
                paidChannel = updatedOrder.paymentChannel,
                paidAtMillis = updatedOrder.stripePaidAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                errorMessage = null,
                statusMessage = "Stripe পেমেন্ট সফল! অর্ডারটি 'Paid' হিসেবে সিঙ্ক হয়েছে।"
            )
        } else if (updatedOrder.stripePaymentUrl.isNotBlank() && current.paymentUrl.isBlank()) {
            _stripePaymentSession.value = current.copy(
                paymentUrl = updatedOrder.stripePaymentUrl,
                sessionId = updatedOrder.stripeCheckoutSessionId.ifBlank { current.sessionId },
                paymentIntentId = updatedOrder.stripePaymentIntentId.ifBlank { current.paymentIntentId },
                phase = StripeCollectionPhase.AWAITING_CUSTOMER_PAYMENT
            )
        }
    }

    private fun applyOrderStripePaidLocally(
        orderId: String,
        paidChannel: String,
        amountEuro: Double,
        paymentIntentId: String,
        sessionId: String,
        paymentLinkId: String,
        paymentUrl: String
    ) {
        _activeOrders.value = _activeOrders.value.map { existing ->
            if (existing.id == orderId) {
                val resolvedTotal = existing.effectiveOrderTotalEuro.takeIf { it > 0.0 } ?: amountEuro
                existing.copy(
                    isBankPaidToRestaurant = true,
                    paymentType = "BANK_PAID",
                    totalBillEuro = 0.0,
                    orderAmountEuro = resolvedTotal,
                    paymentStatus = "PAID",
                    paymentChannel = paidChannel.ifBlank { StripeCollectionMethod.PAYMENT_LINK_QR.wireValue },
                    isStripePaid = true,
                    stripePaymentUrl = paymentUrl.ifBlank { existing.stripePaymentUrl },
                    stripePaymentLinkId = paymentLinkId.ifBlank { existing.stripePaymentLinkId },
                    stripeCheckoutSessionId = sessionId.ifBlank { existing.stripeCheckoutSessionId },
                    stripePaymentIntentId = paymentIntentId.ifBlank { existing.stripePaymentIntentId },
                    stripePaidAmountEuro = resolvedTotal,
                    stripePaidAtMillis = System.currentTimeMillis()
                )
            } else {
                existing
            }
        }
    }

    fun closeStripePaymentCollection() {
        stripeRequestJob?.cancel()
        stripeRequestJob = null
        stripeActiveTargetOrder = null
        StripeTerminalBridge.cancelActiveOperation()
        StripePaymentService.stopListeners()
        _stripePaymentSession.value = null
    }

    fun recheckMaintenanceStatus() {
        startOnboardingSettingsSync(forceRefresh = true)
        FirebaseRiderService.listenToPayoutSettings()
    }

    fun logout() {
        val current = _riderProfile.value
        if (current.isOnline) {
            val loc = locationStreamingManager.currentLocation.value
            FirebaseRiderService.syncRiderOnlineStatus(
                profile = current,
                isOnline = false,
                isAvailable = false,
                lat = loc.first,
                lng = loc.second,
                forceSync = true
            )
        }
        FirebaseRiderService.signOut()
        localPickupPinByOrderId.clear()
        localArrivedMillisByOrderId.clear()
        arrivingSoonSentOrderIds.clear()
        recentlyAcceptedGraceUntilByOrderId.clear()
        autoAssignAttemptedOrderIds.clear()
        scheduledDepositReconciliations.clear()
        notifiedApprovedDepositIds.clear()
        initializedChatOrderIds.clear()
        lastSeenChatTimestampByOrderId.clear()
        lastNotifiedChatMessageIdByOrderId.clear()
        supportChatInitialized = false
        lastSeenSupportTimestampMillis = 0L
        lastNotifiedSupportMessageId = null
        listeningActiveOrderIds = emptySet()
        lastSyncedCanTakeMore = null
        _isAcceptingOrder.value = false
        _cashDepositRequests.value = emptyList()
        _isSubmittingCashDeposit.value = false
        _cashDepositSuccessMessage.value = null
        _cashDepositError.value = null
        _walletWithdrawals.value = emptyList()
        _isSubmittingWithdrawal.value = false
        _withdrawalMessage.value = null
        _withdrawalError.value = null
        _shiftSlots.value = emptyList()
        _updatingShiftId.value = null
        _busyZoneDemand.value = emptyList()
        _referralSummary.value = RiderReferralSummary()
        _isApplyingReferral.value = false
        _referralFeedbackMessage.value = null
        _isSendingSosAlert.value = false
        _sosAlertSentMessage.value = null
        closeStripePaymentCollection()
        locationStreamingManager.activeOrderIds = emptyList()
        locationStreamingManager.stopLocationUpdates()
        FirebaseRiderService.updateBatchContext(emptyList(), 43.5933, 10.4735)
        _incomingOrder.value = null
        _activeOrders.value = emptyList()
        _orderChatMessagesByOrderId.value = emptyMap()
        _unreadChatCountByOrderId.value = emptyMap()
        _unreadChatCountByOrderAndRole.value = emptyMap()
        _activeChatOrderId.value = null
        _selectedChatRecipient.value = OrderChatRole.CUSTOMER
        _isSendingChatMessage.value = false
        _chatNotificationBanner.value = null
        _supportChatMessages.value = emptyList()
        _supportChatThreadInfo.value = SupportChatThreadInfo()
        _unreadSupportChatCount.value = 0
        _isSupportChatOpen.value = false
        _isSendingSupportMessage.value = false
        _deliveredOrderHistory.value = emptyList()
        _selectedReportPeriod.value = null
        _incomeReport.value = null
        _isLoadingReport.value = false
        _reportError.value = null
        _isUploadingDeliveryProof.value = false
        _riderProfile.value = RiderProfile()
        _loginIdentifier.value = ""
        _loginPassword.value = ""
        _registrationForm.value = RiderRegistrationData()
        _errorMessage.value = null
        _resetPasswordSuccess.value = null
        _screenState.value = ScreenState.AUTH
        _authMode.value = AuthMode.LOGIN
    }

    override fun onCleared() {
        super.onCleared()
        StripePaymentService.stopListeners()
        FirebaseRiderService.clearStripePublicConfigListener()
        FirebaseRiderService.clearPhotoProofSettingListener()
        FirebaseRiderService.clearRiderControlSettingsListener()
        FirebaseRiderService.stopListening()
        FirebaseRiderService.stopOnboardingSettingsListener()
        FirebaseRiderService.stopPayoutSettingsListener()
        locationStreamingManager.stopLocationUpdates()
    }
}

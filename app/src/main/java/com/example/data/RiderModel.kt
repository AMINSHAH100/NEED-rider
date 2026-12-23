package com.example.data

data class RiderOnboardingSettings(
    val requireLiveSelfieVerification: Boolean = true,
    val requireCartaIdentita: Boolean = true,
    val requirePermesso: Boolean = true,
    val requireSimProof: Boolean = true,
    val requirePatente: Boolean = true
) {
    val requireAnyBottomVerificationOrDocument: Boolean
        get() = requireLiveSelfieVerification || requireCartaIdentita || requirePermesso || requireSimProof

    val requireAnyDocumentUpload: Boolean
        get() = requireCartaIdentita || requirePermesso || requireSimProof || requirePatente
}

data class RiderControlSettings(
    // Section 1: Order Dispatch & Delivery Operations
    val maxActiveOrders: Int = 4,
    val acceptTimeoutSeconds: Int = 45,
    val selfOrderAcceptReject: Boolean = true,
    val autoAssignNearestRider: Boolean = false,
    val multiOrderStacking: Boolean = true,
    val inAppTurnByTurnNavigation: Boolean = true,
    val backgroundLiveGpsTracking: Boolean = true,
    val showCustomerPhoneNumber: Boolean = true,
    val requirePickupPin: Boolean = false,
    val requireDeliveryPin: Boolean = false,
    val photoProofOfDelivery: Boolean = false,
    // Section 2: Earnings & Incentives
    val instantWalletWithdrawals: Boolean = true,
    val cashOnDeliveryHandling: Boolean = true,
    val riderReferralRewards: Boolean = true,
    val detailedPerOrderPayoutBreakdown: Boolean = true,
    val peakHourSurgeBonus: Boolean = false,
    val peakHourSurgeBonusEuro: Double = 0.0,
    val peakHourMultiplier: Double = 1.0,
    val badWeatherDeliveryBonus: Boolean = false,
    val badWeatherDeliveryBonusEuro: Double = 0.0,
    val referralRewardEuro: Double = 25.0,
    // Section 3: Onboarding, KYC & Shifts
    val riderAppSelfRegistration: Boolean = true,
    val inAppShiftSlotBooking: Boolean = true,
    // Section 4: Communication, Safety & App Controls
    val inAppChatWithCustomer: Boolean = true,
    val inAppChatWithRestaurant: Boolean = true,
    val riderSupportChat247: Boolean = true,
    val sosEmergencyPanicButton: Boolean = true,
    val busyZoneDemandHeatmap: Boolean = true,
    val onlineOfflineDutyToggle: Boolean = true,
    val riderAppMaintenanceMode: Boolean = false,
    val maintenanceMessage: String = "",
    // Section 5: Business Setup Visibility & Verification Controls
    val deliveryManTipsVisibleToRider: Boolean = true,
    val pinVerificationEnabled: Boolean = true,
    // Section 6: Stripe Flexible Payment Collection Controls (non-secret Rider capabilities)
    val stripePaymentCollectionEnabled: Boolean = true,
    val stripeTapToPayEnabled: Boolean = true,
    val stripeBluetoothReaderEnabled: Boolean = true
) {
    val effectiveMaxActiveOrders: Int
        get() = if (!multiOrderStacking) 1 else maxActiveOrders.coerceIn(1, 10)

    val isAnyOrderChatEnabled: Boolean
        get() = inAppChatWithCustomer || inAppChatWithRestaurant

    val effectiveRequirePickupPin: Boolean
        get() = pinVerificationEnabled

    val effectiveRequireDeliveryPin: Boolean
        get() = pinVerificationEnabled
}

data class RestaurantOption(
    val id: String = "",
    val name: String = "",
    val code: String = "",
    val city: String = ""
)

data class RiderRegistrationData(
    val fullName: String = "",
    val phoneNumber: String = "",
    val email: String = "",
    val password: String = "",
    val nidNumber: String = "",
    val vehicleType: String = "Motorcycle",
    val vehicleNumber: String = "",
    val licenseNumber: String = "",
    val emergencyContact: String = "",
    val city: String = "Collesalvetti / Livorno (Italy)",
    // Dual-Category Rider Registration
    val isPlatformRider: Boolean = true,
    val restaurantId: String? = null,
    // Restaurant Private Rider Extra Documents (Work Contract & Insurance)
    val workContractUri: String = "",
    val workContractName: String = "",
    val insuranceUri: String = "",
    val insuranceName: String = "",
    // Italian Legal Documents & Live Selfie Verification
    val isEuCitizen: Boolean = false,
    val selfieUri: String = "",
    val cartaIdentitaFrontUri: String = "",
    val cartaIdentitaBackUri: String = "",
    val permessoFrontUri: String = "",
    val permessoBackUri: String = "",
    val simOwnershipUri: String = "",
    val simOwnershipName: String = "",
    val patenteFrontUri: String = "",
    val patenteBackUri: String = ""
)

data class UploadedRiderDocuments(
    val isEuCitizen: Boolean = false,
    val selfieUrl: String = "",
    val cartaIdentitaFrontUrl: String = "",
    val cartaIdentitaBackUrl: String = "",
    val permessoFrontUrl: String = "",
    val permessoBackUrl: String = "",
    val simOwnershipUrl: String = "",
    val patenteFrontUrl: String = "",
    val patenteBackUrl: String = "",
    val workContractUrl: String = "",
    val insuranceUrl: String = ""
)

data class RiderProfile(
    val riderId: String = "",
    val authUid: String = "",
    val fullName: String = "",
    val username: String = "",
    val phoneNumber: String = "",
    val email: String = "",
    val vehicleType: String = "Motorcycle",
    val vehicleCategory: String = "",
    val vehicleNumber: String = "",
    val licenseNumber: String = "",
    val nidNumber: String = "",
    val emergencyContact: String = "",
    val city: String = "Collesalvetti / Livorno (Italy)",
    val isPlatformRider: Boolean = true,
    val restaurantId: String? = null,
    val workContractUrl: String = "",
    val insuranceUrl: String = "",
    val status: String = "pending",
    val isApproved: Boolean = false,
    val isOnline: Boolean = false,
    val latitude: Double = 43.5933,
    val longitude: Double = 10.4735,
    val todayEarnings: Double = 0.0,
    val todayTipsEuro: Double = 0.0,
    val todayDeliveries: Int = 0,
    val cashInHand: Double = 0.0,
    val hasServerCashInHandField: Boolean = false,
    val settledDepositIds: List<String> = emptyList(),
    val emailVerified: Boolean = false,
    val phoneVerified: Boolean = false,
    val isEuCitizen: Boolean = false,
    val selfieUrl: String = "",
    val cartaIdentitaFrontUrl: String = "",
    val cartaIdentitaBackUrl: String = "",
    val permessoFrontUrl: String = "",
    val permessoBackUrl: String = "",
    val simOwnershipUrl: String = "",
    val patenteFrontUrl: String = "",
    val patenteBackUrl: String = "",
    val extraRiderIds: List<String> = emptyList()
) {
    val effectiveUsernameOrName: String
        get() = username.trim().ifBlank {
            fullName.trim().ifBlank {
                email.substringBefore("@").trim().ifBlank { "Rider" }
            }
        }

    val effectiveVehicleCategory: String
        get() = vehicleCategory.trim().ifBlank { vehicleType.trim() }.ifBlank { "Motorcycle" }
}

data class VehicleCategoryConfig(
    val categoryKey: String = "",
    val displayName: String = "",
    val extraFeePerKm: Double = 0.0,
    val isActive: Boolean = true
)

data class ZonePayoutOverride(
    val zone: String = "",
    val country: String = "",
    val payoutEuro: Double = 0.0,
    val hasBasePayoutOverride: Boolean = true,
    val perKmRateEuro: Double? = null,
    val includedDistanceKm: Double? = null,
    val isActive: Boolean = true
)

data class RiderPayoutSettings(
    val defaultPayoutEuro: Double = 0.0,
    val perKmRateEuro: Double = 0.0,
    val includedDistanceKm: Double = 0.0,
    val zoneOverrides: List<ZonePayoutOverride> = emptyList(),
    val vehicleCategories: List<VehicleCategoryConfig> = emptyList()
)

data class DeliveryOrder(
    val id: String = "",
    val orderNumber: String = "",
    // Restaurant Details
    val restaurantId: String = "",
    val restaurantName: String = "",
    val restaurantAddress: String = "",
    val restaurantPhone: String = "",
    val restaurantLat: Double = 43.5933,
    val restaurantLng: Double = 10.4735,
    // Customer Details
    val customerName: String = "",
    val customerPhone: String = "",
    val customerAddress: String = "",
    val customerNote: String = "",
    val customerLat: Double = 43.5850,
    val customerLng: Double = 10.4850,
    // Distance in KM
    val distanceKm: Double = 0.0,
    val estimatedMinutes: Int = 15,
    // Rider Earnings in Euros (€) — admin-configured per-order/km/zone + vehicle category extraFeePerKm payout, strictly excludes deliveryFee & deliveryManTips
    val riderEarningsEuro: Double = 0.0,
    val riderBasePayoutEuro: Double = 0.0,
    val riderPerKmRateEuro: Double = 0.0,
    val riderVehicleExtraPerKmEuro: Double = 0.0,
    val riderVehicleCategory: String = "",
    val riderIncludedKm: Double = 0.0,
    val surgeBonusAppliedEuro: Double = 0.0,
    val badWeatherBonusAppliedEuro: Double = 0.0,
    // 100% of deliveryFee & deliveryManTips routed to Platform Owner Revenue (never shown to rider)
    val platformDeliveryFeeEuro: Double = 0.0,
    val platformTipsEuro: Double = 0.0,
    val platformOwnerRevenueEuro: Double = 0.0,
    // Payment Settlement: Bank Paid, Stripe Paid, vs Cash On Delivery
    val isBankPaidToRestaurant: Boolean = true,
    val paymentType: String = "BANK_PAID", // "BANK_PAID" or "CASH_ON_DELIVERY"
    val totalBillEuro: Double = 0.0, // Remaining COD cash to collect from customer (0.0 once paid online/Stripe)
    val orderAmountEuro: Double = 0.0, // Full order total bill regardless of payment status
    val paymentStatus: String = "PENDING", // "PAID", "PENDING", "PROCESSING", "FAILED"
    val paymentChannel: String = "", // "COD", "ONLINE", "STRIPE_PAYMENT_LINK_QR", "STRIPE_TAP_TO_PAY", "STRIPE_TERMINAL_READER"
    val isStripePaid: Boolean = false,
    val stripePaymentUrl: String = "",
    val stripePaymentLinkId: String = "",
    val stripeCheckoutSessionId: String = "",
    val stripePaymentIntentId: String = "",
    val stripePaidAmountEuro: Double = 0.0,
    val stripePaidAtMillis: Long = 0L,
    val itemsSummary: String = "",
    val status: String = "READY_FOR_PICKUP",
    val isPlatformRiderEnabled: Boolean = false,
    val pickupPin: String = "",
    val deliveryPin: String = "",
    val zoneName: String = "",
    val cityName: String = "",
    val countryName: String = "",
    val matchedPayoutZoneLabel: String = "",
    val pickupDistanceKm: Double? = null,
    val isSameRestaurantBatch: Boolean = false,
    val isSameZoneBatch: Boolean = false,
    val isNearbyBatch: Boolean = false,
    val batchMatchLabel: String = "",
    val sourceDispatchCollection: String? = null,
    val sourceDispatchDocId: String? = null,
    // Operational tracking fields
    val arrivedAtRestaurantMillis: Long = 0L,
    val restaurantWaitingSeconds: Long = 0L,
    val arrivingSoonNotified: Boolean = false,
    val arrivingSoonAtMillis: Long = 0L,
    val deliveryPhotoUrl: String = "",
    // Customer requested delivery time / slot (ASAP vs scheduled slot/time)
    val requestedDeliveryTime: String = "",
    val isScheduledDeliveryTime: Boolean = false
) {
    val deliveryManTipEuro: Double
        get() = platformTipsEuro

    val effectiveOrderTotalEuro: Double
        get() = orderAmountEuro.takeIf { it > 0.0 }
            ?: stripePaidAmountEuro.takeIf { it > 0.0 }
            ?: totalBillEuro

    val isCodUnpaid: Boolean
        get() = paymentType == "CASH_ON_DELIVERY" &&
            !isBankPaidToRestaurant &&
            !isStripePaid &&
            !paymentStatus.equals("PAID", ignoreCase = true)

    val canCollectViaStripe: Boolean
        get() = !isStripePaid && !isBankPaidToRestaurant && effectiveOrderTotalEuro > 0.0
}

enum class ScreenState {
    AUTH,             // Shows Login and Registration options
    VERIFICATION,     // Email & Phone OTP verification before sending to admin
    PENDING_APPROVAL, // Shows pending status until Admin on needadmin.jotpot.it approves
    DASHBOARD         // Full app access when approved
}

enum class AuthMode {
    LOGIN,
    REGISTER
}

enum class IncomeReportPeriod {
    DAILY,
    MONTHLY,
    YEARLY
}

data class DeliveredOrderHistoryItem(
    val orderId: String = "",
    val orderNumber: String = "",
    val restaurantName: String = "",
    val customerName: String = "",
    val distanceKm: Double = 0.0,
    val earningsEuro: Double = 0.0,
    val deliveryManTipsEuro: Double = 0.0,
    val platformOwnerRevenueEuro: Double = 0.0,
    val codAmountEuro: Double = 0.0,
    val isCod: Boolean = false,
    val deliveredAtMillis: Long = 0L
)

data class PeriodBreakdownRow(
    val label: String,
    val deliveriesCount: Int,
    val earningsEuro: Double,
    val tipsEuro: Double = 0.0,
    val distanceKm: Double,
    val codEuro: Double
)

data class RiderIncomeReport(
    val period: IncomeReportPeriod,
    val periodTitle: String,
    val totalEarningsEuro: Double,
    val totalTipsEuro: Double = 0.0,
    val totalDeliveries: Int,
    val totalDistanceKm: Double,
    val totalCodCollectedEuro: Double,
    val avgPerDeliveryEuro: Double,
    val breakdown: List<PeriodBreakdownRow>,
    val recentOrders: List<DeliveredOrderHistoryItem>
)

data class SystemHealthReport(
    val hasFineLocation: Boolean = false,
    val hasCoarseLocation: Boolean = false,
    val hasBackgroundLocation: Boolean = true,
    val isGpsProviderEnabled: Boolean = false,
    val isNetworkProviderEnabled: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val isBackgroundRestricted: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val areNotificationsEnabled: Boolean = true,
    val ringerModeLabel: String = "Normal",
    val isRingerNormal: Boolean = true,
    val alertVolumePercent: Int = 100
) {
    val isLocationReady: Boolean
        get() = (hasFineLocation || hasCoarseLocation) && (isGpsProviderEnabled || isNetworkProviderEnabled)

    val isBackgroundReady: Boolean
        get() = isIgnoringBatteryOptimizations && !isBackgroundRestricted

    val isNotificationSoundReady: Boolean
        get() = hasNotificationPermission && areNotificationsEnabled && isRingerNormal && alertVolumePercent > 0
}

enum class OrderChatRole(val wireValue: String) {
    CUSTOMER("customer"),
    RESTAURANT("restaurant"),
    RIDER("rider")
}

data class OrderChatMessage(
    val id: String = "",
    val orderId: String = "",
    val senderRole: OrderChatRole = OrderChatRole.RIDER,
    val recipientRole: OrderChatRole? = null,
    val participants: List<String> = emptyList(),
    val senderId: String = "",
    val senderName: String = "",
    val text: String = "",
    val timestampMillis: Long = 0L,
    val timeFormatted: String = "",
    val readBy: List<String> = emptyList(),
    val isReadByRider: Boolean = false
) {
    fun isVisibleTo(myRole: OrderChatRole = OrderChatRole.RIDER): Boolean {
        val target = recipientRole ?: return false
        if (senderRole == target) return false
        val normalizedParticipants = participants.map { it.trim().lowercase() }.distinct()
        if (normalizedParticipants.isNotEmpty()) {
            if (myRole.wireValue !in normalizedParticipants) return false
            if (normalizedParticipants.size == 2 &&
                (senderRole.wireValue !in normalizedParticipants || target.wireValue !in normalizedParticipants)
            ) {
                return false
            }
        }
        return senderRole == myRole || target == myRole
    }

    fun isInPairThread(
        myRole: OrderChatRole = OrderChatRole.RIDER,
        counterpartRole: OrderChatRole
    ): Boolean {
        if (counterpartRole == myRole || !isVisibleTo(myRole)) return false
        val normalizedParticipants = participants.map { it.trim().lowercase() }.toSet()
        val rolesMatch = (senderRole == myRole && recipientRole == counterpartRole) ||
            (senderRole == counterpartRole && recipientRole == myRole)
        return rolesMatch && (normalizedParticipants.isEmpty() || counterpartRole.wireValue in normalizedParticipants)
    }
}

data class CashDepositRequest(
    val id: String = "",
    val riderId: String = "",
    val riderAuthUid: String = "",
    val riderName: String = "",
    val riderUsername: String = "",
    val amount: Double = 0.0,
    val previousCashInHand: Double = 0.0,
    val slipUrl: String = "",
    val slipAttachment: String = "",
    val note: String = "",
    val status: String = "pending",
    val cashDeducted: Boolean = false,
    val adminNote: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val sourceCollection: String = "cash_collection_requests"
) {
    val normalizedStatus: String
        get() = status.trim().lowercase()

    val isPending: Boolean
        get() = normalizedStatus in setOf("pending", "submitted", "requested", "in_review", "reviewing")

    val isApprovedOrCollected: Boolean
        get() = normalizedStatus in setOf(
            "approved", "collected", "completed", "confirmed", "verified", "settled", "paid", "accepted"
        )

    val isRejected: Boolean
        get() = normalizedStatus in setOf("rejected", "declined", "cancelled", "canceled", "failed")

    val displaySlipSource: String
        get() = slipUrl.trim().ifBlank { slipAttachment.trim() }
}

data class SupportChatMessage(
    val id: String = "",
    val threadId: String = "",
    val sourceCollection: String = "support_chats",
    val senderRole: String = "rider",
    val senderName: String = "",
    val text: String = "",
    val attachmentUrl: String = "",
    val timestampMillis: Long = 0L,
    val timeFormatted: String = "",
    val isFromAdmin: Boolean = false,
    val isReadByRider: Boolean = false,
    val isSyncedToServer: Boolean = true
)

data class SupportChatThreadInfo(
    val threadId: String = "",
    val sourceCollection: String = "support_chats",
    val status: String = "active",
    val channelLabel: String = "Rider App Helpdesk",
    val connectedViaFirestore: Boolean = false,
    val lastMessage: String = "",
    val updatedAtMillis: Long = 0L
)

data class WalletWithdrawalRequest(
    val id: String = "",
    val riderId: String = "",
    val riderAuthUid: String = "",
    val riderName: String = "",
    val amountEuro: Double = 0.0,
    val method: String = "IBAN",
    val accountDetails: String = "",
    val note: String = "",
    val status: String = "pending",
    val createdAtMillis: Long = 0L,
    val sourceCollection: String = "withdrawal_requests"
) {
    val isPending: Boolean
        get() = status.trim().lowercase() in setOf("pending", "submitted", "requested", "processing")

    val isPaidOrApproved: Boolean
        get() = status.trim().lowercase() in setOf("paid", "approved", "completed", "settled")
}

data class ShiftSlotItem(
    val id: String = "",
    val title: String = "",
    val dateLabel: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val zoneName: String = "",
    val capacity: Int = 10,
    val bookedRiderIds: List<String> = emptyList(),
    val isBookedByMe: Boolean = false,
    val bonusNote: String = "",
    val sourceCollection: String = "shift_slots"
) {
    val bookedCount: Int get() = bookedRiderIds.size
    val spotsLeft: Int get() = (capacity - bookedCount).coerceAtLeast(0)
    val isFull: Boolean get() = !isBookedByMe && bookedCount >= capacity
}

data class BusyZoneDemandItem(
    val id: String = "",
    val zoneName: String = "",
    val demandLevel: String = "LOW", // HIGH, MEDIUM, LOW
    val activeOrdersCount: Int = 0,
    val pendingDispatchCount: Int = 0,
    val activeRidersCount: Int = 0,
    val surgeBonusEuro: Double = 0.0,
    val latitude: Double = 43.5933,
    val longitude: Double = 10.4735
)

data class RiderReferralSummary(
    val referralCode: String = "",
    val totalReferred: Int = 0,
    val qualifiedCount: Int = 0,
    val earnedRewardsEuro: Double = 0.0,
    val appliedByCode: String = ""
)

data class SosAlertRecord(
    val id: String = "",
    val riderId: String = "",
    val riderName: String = "",
    val riderPhone: String = "",
    val latitude: Double = 43.5933,
    val longitude: Double = 10.4735,
    val note: String = "",
    val activeOrderId: String = "",
    val activeOrderNumber: String = "",
    val createdAtMillis: Long = 0L
)


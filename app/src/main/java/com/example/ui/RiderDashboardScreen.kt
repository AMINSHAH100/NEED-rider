package com.example.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.example.data.DeliveryOrder
import com.example.data.FirebaseRiderService
import com.example.data.IncomeReportPeriod
import com.example.data.OrderChatRole
import com.example.data.StripeCollectionMethod
import com.example.ui.components.BusyZoneHeatmapDialog
import com.example.ui.components.CashDepositDialog
import com.example.ui.components.DeliveryCompletionDialog
import com.example.ui.components.DeliveryRouteMapView
import com.example.ui.components.EmergencySosDialog
import com.example.ui.components.IncomeReportDialog
import com.example.ui.components.InstantWithdrawalDialog
import com.example.ui.components.OrderChatDialog
import com.example.ui.components.OrderIncomingDialog
import com.example.ui.components.PickupPinVerificationDialog
import com.example.ui.components.ReferralRewardsDialog
import com.example.ui.components.RiderProfileDialog
import com.example.ui.components.ShiftBookingDialog
import com.example.ui.components.StripePaymentCollectionDialog
import com.example.ui.components.SupportChatDialog
import com.example.ui.components.SystemHealthDialog
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RiderDashboardScreen(
    viewModel: RiderViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val profile by viewModel.riderProfile.collectAsState()
    val location by viewModel.locationStreamingManager.currentLocation.collectAsState()
    val locationAddress by viewModel.locationStreamingManager.locationAddress.collectAsState()
    val hasRealLocationFix by viewModel.locationStreamingManager.hasRealLocationFix.collectAsState()

    val incomingOrder by viewModel.incomingOrder.collectAsState()
    val activeOrders by viewModel.activeOrders.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val isRefreshingOrders by viewModel.isRefreshingOrders.collectAsState()
    val refreshStatusMessage by viewModel.refreshStatusMessage.collectAsState()

    val selectedReportPeriod by viewModel.selectedReportPeriod.collectAsState()
    val incomeReport by viewModel.incomeReport.collectAsState()
    val isLoadingReport by viewModel.isLoadingReport.collectAsState()
    val reportError by viewModel.reportError.collectAsState()
    val isUploadingDeliveryProof by viewModel.isUploadingDeliveryProof.collectAsState()
    val requirePhotoProofOfDelivery by viewModel.requirePhotoProofOfDelivery.collectAsState()
    val riderControlSettings by viewModel.riderControlSettings.collectAsState()
    val isAcceptingOrder by viewModel.isAcceptingOrder.collectAsState()
    val orderChatMessagesByOrderId by viewModel.orderChatMessagesByOrderId.collectAsState()
    val unreadChatCountByOrderId by viewModel.unreadChatCountByOrderId.collectAsState()
    val unreadChatCountByOrderAndRole by viewModel.unreadChatCountByOrderAndRole.collectAsState()
    val activeChatOrderId by viewModel.activeChatOrderId.collectAsState()
    val selectedChatRecipient by viewModel.selectedChatRecipient.collectAsState()
    val isSendingChatMessage by viewModel.isSendingChatMessage.collectAsState()
    val chatNotificationBanner by viewModel.chatNotificationBanner.collectAsState()
    val cashDepositRequests by viewModel.cashDepositRequests.collectAsState()
    val isSubmittingCashDeposit by viewModel.isSubmittingCashDeposit.collectAsState()
    val cashDepositError by viewModel.cashDepositError.collectAsState()
    val cashDepositSuccessMessage by viewModel.cashDepositSuccessMessage.collectAsState()
    val supportChatMessages by viewModel.supportChatMessages.collectAsState()
    val supportChatThreadInfo by viewModel.supportChatThreadInfo.collectAsState()
    val unreadSupportChatCount by viewModel.unreadSupportChatCount.collectAsState()
    val isSupportChatOpen by viewModel.isSupportChatOpen.collectAsState()
    val isSendingSupportMessage by viewModel.isSendingSupportMessage.collectAsState()
    val walletWithdrawals by viewModel.walletWithdrawals.collectAsState()
    val isSubmittingWithdrawal by viewModel.isSubmittingWithdrawal.collectAsState()
    val withdrawalMessage by viewModel.withdrawalMessage.collectAsState()
    val withdrawalError by viewModel.withdrawalError.collectAsState()
    val shiftSlots by viewModel.shiftSlots.collectAsState()
    val updatingShiftId by viewModel.updatingShiftId.collectAsState()
    val busyZoneDemand by viewModel.busyZoneDemand.collectAsState()
    val referralSummary by viewModel.referralSummary.collectAsState()
    val isApplyingReferral by viewModel.isApplyingReferral.collectAsState()
    val referralFeedbackMessage by viewModel.referralFeedbackMessage.collectAsState()
    val isSendingSosAlert by viewModel.isSendingSosAlert.collectAsState()
    val sosAlertSentMessage by viewModel.sosAlertSentMessage.collectAsState()
    val stripeConfig by viewModel.stripeConfig.collectAsState()
    val stripePaymentSession by viewModel.stripePaymentSession.collectAsState()

    var showCodDialog by remember { mutableStateOf(false) }
    var showCashDepositDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showSystemHealthDialog by remember { mutableStateOf(false) }
    var showInstantWithdrawalDialog by remember { mutableStateOf(false) }
    var showShiftBookingDialog by remember { mutableStateOf(false) }
    var showHeatmapDialog by remember { mutableStateOf(false) }
    var showReferralDialog by remember { mutableStateOf(false) }
    var showSosDialog by remember { mutableStateOf(false) }
    var pickupPinDialogOrder by remember { mutableStateOf<DeliveryOrder?>(null) }
    var completionDialogOrder by remember { mutableStateOf<DeliveryOrder?>(null) }
    var dismissedPopupOrderId by remember { mutableStateOf<String?>(null) }
    var expandedMapOrderId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(riderControlSettings) {
        if (!riderControlSettings.instantWalletWithdrawals) showInstantWithdrawalDialog = false
        if (!riderControlSettings.inAppShiftSlotBooking) showShiftBookingDialog = false
        if (!riderControlSettings.busyZoneDemandHeatmap) showHeatmapDialog = false
        if (!riderControlSettings.riderReferralRewards) showReferralDialog = false
        if (!riderControlSettings.sosEmergencyPanicButton) showSosDialog = false
        if (!riderControlSettings.effectiveRequirePickupPin) pickupPinDialogOrder = null
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    LaunchedEffect(refreshStatusMessage) {
        val msg = refreshStatusMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearRefreshStatusMessage()
        }
    }

    LaunchedEffect(chatNotificationBanner) {
        val msg = chatNotificationBanner
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.clearChatNotificationBanner()
        }
    }

    LaunchedEffect(incomingOrder?.id) {
        if (incomingOrder != null) {
            dismissedPopupOrderId = null
        }
    }

    LaunchedEffect(activeOrders) {
        if (activeOrders.isNotEmpty() && activeOrders.none { it.id == expandedMapOrderId }) {
            expandedMapOrderId = activeOrders.first().id
        }
        val currentPinTarget = pickupPinDialogOrder
        if (currentPinTarget != null) {
            val latestMatch = activeOrders.firstOrNull { it.id == currentPinTarget.id }
            if (latestMatch == null || FirebaseRiderService.isPickedUpOrderStatus(latestMatch.status)) {
                pickupPinDialogOrder = null
            } else if (latestMatch != currentPinTarget) {
                pickupPinDialogOrder = latestMatch
            }
        }
    }

    val activeChatOrder = remember(activeChatOrderId, activeOrders) {
        val id = activeChatOrderId ?: return@remember null
        activeOrders.firstOrNull {
            it.id == id && FirebaseRiderService.isChatEligibleOrderStatus(it.status)
        }
    }
    LaunchedEffect(activeChatOrderId, activeChatOrder) {
        if (activeChatOrderId != null && activeChatOrder == null) {
            viewModel.closeOrderChat()
        }
    }

    activeChatOrder?.let { chatOrder ->
        OrderChatDialog(
            order = chatOrder,
            messages = orderChatMessagesByOrderId[chatOrder.id].orEmpty(),
            selectedRecipient = selectedChatRecipient,
            unreadByRecipient = unreadChatCountByOrderAndRole[chatOrder.id].orEmpty(),
            isSending = isSendingChatMessage,
            allowCustomerChat = true,
            allowRestaurantChat = true,
            onSelectRecipient = { recipient -> viewModel.selectChatRecipient(recipient) },
            onSendMessage = { recipient, text ->
                viewModel.sendOrderChatMessage(chatOrder, recipient, text)
            },
            onDismiss = { viewModel.closeOrderChat() }
        )
    }

    // Display Pre-Accept Order Dialog when a new incoming order arrives (respects Admin Controls)
    incomingOrder?.let { order ->
        if (dismissedPopupOrderId != order.id) {
            OrderIncomingDialog(
                order = order,
                activeOrdersCount = activeOrders.size,
                maxActiveOrders = riderControlSettings.effectiveMaxActiveOrders,
                acceptTimeoutSeconds = riderControlSettings.acceptTimeoutSeconds,
                allowSelfAcceptReject = riderControlSettings.selfOrderAcceptReject,
                showInAppNavigation = riderControlSettings.inAppTurnByTurnNavigation,
                showCustomerPhoneNumber = riderControlSettings.showCustomerPhoneNumber,
                detailedPerOrderBreakdown = riderControlSettings.detailedPerOrderPayoutBreakdown,
                showDeliveryManTips = riderControlSettings.deliveryManTipsVisibleToRider,
                isAccepting = isAcceptingOrder,
                onAccept = { viewModel.acceptOrder(order) },
                onReject = { viewModel.rejectOrder(order) },
                onMinimize = { dismissedPopupOrderId = order.id },
                onTimeoutExpired = { viewModel.rejectOrder(order, "Offer timed out") }
            )
        }
    }

    // Display Full Rider Profile Dialog
    if (showProfileDialog) {
        RiderProfileDialog(
            profile = profile,
            allowDutyToggle = riderControlSettings.onlineOfflineDutyToggle,
            allowSosButton = riderControlSettings.sosEmergencyPanicButton,
            showDeliveryManTips = riderControlSettings.deliveryManTipsVisibleToRider,
            onDismiss = { showProfileDialog = false },
            onToggleDuty = { viewModel.toggleDutyStatus() },
            onOpenCashDeposit = {
                viewModel.clearCashDepositMessages()
                showCashDepositDialog = true
            },
            onOpenSos = {
                viewModel.clearSosAlertMessage()
                showSosDialog = true
            },
            onLogout = { viewModel.logout() }
        )
    }

    if (showInstantWithdrawalDialog && riderControlSettings.instantWalletWithdrawals) {
        InstantWithdrawalDialog(
            profile = profile,
            withdrawals = walletWithdrawals,
            isSubmitting = isSubmittingWithdrawal,
            successMessage = withdrawalMessage,
            errorMessage = withdrawalError,
            onClearMessages = { viewModel.clearWithdrawalMessages() },
            onSubmitWithdrawal = { amountEuro, method, accountDetails, note ->
                viewModel.submitWalletWithdrawal(amountEuro, method, accountDetails, note)
            },
            onDismiss = {
                if (!isSubmittingWithdrawal) {
                    viewModel.clearWithdrawalMessages()
                    showInstantWithdrawalDialog = false
                }
            }
        )
    }

    if (showShiftBookingDialog && riderControlSettings.inAppShiftSlotBooking) {
        ShiftBookingDialog(
            shifts = shiftSlots,
            updatingShiftId = updatingShiftId,
            onToggleShiftBooking = { slot -> viewModel.toggleShiftSlotBooking(slot) },
            onDismiss = { showShiftBookingDialog = false }
        )
    }

    if (showHeatmapDialog && riderControlSettings.busyZoneDemandHeatmap) {
        BusyZoneHeatmapDialog(
            zones = busyZoneDemand,
            onDismiss = { showHeatmapDialog = false }
        )
    }

    if (showReferralDialog && riderControlSettings.riderReferralRewards) {
        ReferralRewardsDialog(
            summary = referralSummary,
            rewardEuro = riderControlSettings.referralRewardEuro,
            isApplying = isApplyingReferral,
            feedbackMessage = referralFeedbackMessage,
            onApplyCode = { code -> viewModel.applyReferralCode(code) },
            onRefresh = { viewModel.refreshReferralSummary() },
            onDismiss = {
                viewModel.clearReferralFeedback()
                showReferralDialog = false
            }
        )
    }

    if (showSosDialog && riderControlSettings.sosEmergencyPanicButton) {
        EmergencySosDialog(
            isSendingSosAlert = isSendingSosAlert,
            sosAlertSentMessage = sosAlertSentMessage,
            onSendSosAlert = { note -> viewModel.sendSosEmergencyAlert(note) },
            onCallEmergency = { number ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
                }.onFailure {
                    Toast.makeText(context, "ডায়ালার খোলা যায়নি", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = {
                viewModel.clearSosAlertMessage()
                showSosDialog = false
            }
        )
    }

    // Display Send Cash to Admin / Cash Deposit Dialog
    if (showCashDepositDialog) {
        CashDepositDialog(
            profile = profile,
            depositRequests = cashDepositRequests,
            isSubmitting = isSubmittingCashDeposit,
            errorMessage = cashDepositError,
            successMessage = cashDepositSuccessMessage,
            onClearMessages = { viewModel.clearCashDepositMessages() },
            onSubmitDeposit = { amountEuro, slipUriString, note ->
                viewModel.submitCashDepositRequest(
                    amountInput = amountEuro,
                    slipUriString = slipUriString,
                    note = note
                )
            },
            onDismiss = {
                if (!isSubmittingCashDeposit) {
                    viewModel.clearCashDepositMessages()
                    showCashDepositDialog = false
                }
            }
        )
    }

    // Display Daily Income / Monthly Report / Yearly Report Dialog
    selectedReportPeriod?.let { period ->
        IncomeReportDialog(
            selectedPeriod = period,
            report = incomeReport,
            isLoading = isLoadingReport,
            errorMessage = reportError,
            showDeliveryManTips = riderControlSettings.deliveryManTipsVisibleToRider,
            onSelectPeriod = { viewModel.selectIncomeReportPeriod(it) },
            onRefresh = { viewModel.refreshIncomeReport() },
            onDismiss = { viewModel.closeIncomeReport() }
        )
    }

    // Display Background & Battery Health Check Dialog
    if (showSystemHealthDialog) {
        SystemHealthDialog(
            onDismiss = { showSystemHealthDialog = false }
        )
    }

    // Display Admin Panel Live Help & Support Chat Dialog
    if (isSupportChatOpen) {
        SupportChatDialog(
            profile = profile,
            threadInfo = supportChatThreadInfo,
            messages = supportChatMessages,
            isSending = isSendingSupportMessage,
            errorMessage = errorMessage,
            onSendMessage = { text, attachmentUri ->
                viewModel.sendSupportMessage(text, attachmentUri)
            },
            onDismiss = { viewModel.closeSupportChat() }
        )
    }

    // Display 4-Digit Restaurant Pickup PIN Verification Dialog (when pinVerificationEnabled is ON in Business Setup)
    if (riderControlSettings.effectiveRequirePickupPin) {
        pickupPinDialogOrder?.let { targetOrder ->
            PickupPinVerificationDialog(
                order = targetOrder,
                onConfirmPickupWithPin = { enteredPin ->
                    viewModel.confirmOrderPickup(targetOrder, enteredPin)
                    pickupPinDialogOrder = null
                },
                onDismiss = { pickupPinDialogOrder = null }
            )
        }
    }

    // Display Delivery PIN & Photo Proof of Delivery Completion Dialog
    completionDialogOrder?.let { targetOrder ->
        val latestTargetOrder = activeOrders.firstOrNull { it.id == targetOrder.id } ?: targetOrder
        DeliveryCompletionDialog(
            order = latestTargetOrder,
            requirePhotoProof = riderControlSettings.photoProofOfDelivery || requirePhotoProofOfDelivery,
            requireDeliveryPin = riderControlSettings.effectiveRequireDeliveryPin,
            showDeliveryManTips = riderControlSettings.deliveryManTipsVisibleToRider,
            enableStripeCollection = riderControlSettings.stripePaymentCollectionEnabled && stripeConfig.isEnabled,
            isUploading = isUploadingDeliveryProof,
            onOpenStripePayment = {
                viewModel.openStripePaymentCollection(latestTargetOrder, StripeCollectionMethod.PAYMENT_LINK_QR)
            },
            onConfirmComplete = { photoUriString, note, verifiedDeliveryPin ->
                viewModel.completeActiveOrder(
                    order = latestTargetOrder,
                    proofPhotoUriString = photoUriString,
                    deliveryNote = note,
                    enteredDeliveryPin = verifiedDeliveryPin
                ) { ok ->
                    if (ok) {
                        completionDialogOrder = null
                    }
                }
            },
            onDismiss = {
                if (!isUploadingDeliveryProof) {
                    completionDialogOrder = null
                }
            }
        )
    }

    // Display Flexible Stripe Payment Collection Dialog (QR Payment Link + Tap to Pay / Terminal + Live Webhook)
    stripePaymentSession?.let { activeStripeSession ->
        StripePaymentCollectionDialog(
            session = activeStripeSession,
            stripeConfig = stripeConfig,
            onSelectMethod = { method -> viewModel.switchStripeCollectionMethod(method) },
            onRegenerateQrLink = { viewModel.generateStripePaymentLinkAndQr() },
            onRetryTerminal = { useBt -> viewModel.startStripeTerminalFlow(useBluetoothReader = useBt) },
            onRefreshCapabilities = { viewModel.refreshStripeHardwareCapabilities() },
            onDismiss = { viewModel.closeStripePaymentCollection() }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = DarkSurface,
                drawerContentColor = Color.White,
                modifier = Modifier.widthIn(max = 300.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 16.dp)
                ) {
                    // Rider Drawer Header
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(OrangePrimary.copy(alpha = 0.2f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = "রাইডার",
                                    tint = OrangePrimary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.fullName.ifBlank { "Food Rider" },
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = profile.phoneNumber.ifBlank { profile.email },
                                    fontSize = 12.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (profile.isOnline) SuccessGreen.copy(alpha = 0.16f) else Color.DarkGray.copy(alpha = 0.5f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(if (profile.isOnline) SuccessGreen else Color.Gray, CircleShape)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (profile.isOnline) "অনলাইন (সক্রিয়)" else "অফলাইন",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (profile.isOnline) SuccessGreen else Color.LightGray
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = Color.DarkGray.copy(alpha = 0.5f)
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                    ) {
                    // 1. Profile Option (Moved from bottom row)
                    NavigationDrawerItem(
                        label = { Text("প্রোফাইল", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            showProfileDialog = true
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "প্রোফাইল",
                                tint = OrangePrimary
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("btn_dashboard_open_profile")
                    )

                    // 2. COD Calculator Option (shown when Cash On Delivery handling is active or cash balance > 0)
                    if (riderControlSettings.cashOnDeliveryHandling || profile.cashInHand > 0.0) {
                        NavigationDrawerItem(
                            label = { Text("COD হিসাব", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                showCodDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Calculate,
                                    contentDescription = "COD হিসাব",
                                    tint = OrangePrimary
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = Color.Transparent,
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("btn_cod_calculator")
                        )

                        // 2b. Send Cash to Admin / Cash Wallet Option
                        NavigationDrawerItem(
                            label = {
                                Column {
                                    Text("ক্যাশ ওয়ালেট / Send Cash", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(
                                        text = "ক্যাশ ইন হ্যান্ড: €${String.format(Locale.US, "%.2f", profile.cashInHand)}",
                                        fontSize = 11.sp,
                                        color = BlueAccent
                                    )
                                }
                            },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.clearCashDepositMessages()
                                showCashDepositDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.AccountBalanceWallet,
                                    contentDescription = "ক্যাশ ওয়ালেট",
                                    tint = BlueAccent
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = Color.Transparent,
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_item_cash_wallet")
                        )
                    }

                    // 2c. Instant Wallet Withdrawals (Admin-controlled)
                    if (riderControlSettings.instantWalletWithdrawals) {
                        NavigationDrawerItem(
                            label = { Text("ইনস্ট্যান্ট উত্তোলন (Withdraw)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.clearWithdrawalMessages()
                                showInstantWithdrawalDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.AccountBalance,
                                    contentDescription = "ইনস্ট্যান্ট উত্তোলন",
                                    tint = SuccessGreen
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = Color.Transparent,
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_item_instant_withdrawal")
                        )
                    }

                    // 2d. Shift Slot Booking (Admin-controlled)
                    if (riderControlSettings.inAppShiftSlotBooking) {
                        val bookedShiftCount = shiftSlots.count { it.isBookedByMe }
                        NavigationDrawerItem(
                            label = {
                                Column {
                                    Text("শিফট স্লট বুকিং (Shifts)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    if (bookedShiftCount > 0) {
                                        Text(
                                            text = "$bookedShiftCount টি শিফট বুক করা",
                                            fontSize = 11.sp,
                                            color = SuccessGreen
                                        )
                                    }
                                }
                            },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                showShiftBookingDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.EventAvailable,
                                    contentDescription = "শিফট বুকিং",
                                    tint = BlueAccent
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = Color.Transparent,
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_item_shift_booking")
                        )
                    }

                    // 2e. Busy Zone Demand Heatmap (Admin-controlled)
                    if (riderControlSettings.busyZoneDemandHeatmap) {
                        NavigationDrawerItem(
                            label = { Text("ব্যস্ত জোন হিটম্যাপ (Heatmap)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                showHeatmapDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.LocalFireDepartment,
                                    contentDescription = "ব্যস্ত জোন হিটম্যাপ",
                                    tint = OrangePrimary
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = Color.Transparent,
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_item_busy_heatmap")
                        )
                    }

                    // 2f. Rider Referral Rewards (Admin-controlled)
                    if (riderControlSettings.riderReferralRewards) {
                        NavigationDrawerItem(
                            label = { Text("রেফারেল রিওয়ার্ড (Referral)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.clearReferralFeedback()
                                showReferralDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.CardGiftcard,
                                    contentDescription = "রেফারেল রিওয়ার্ড",
                                    tint = OrangeSecondary
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = Color.Transparent,
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_item_referral_rewards")
                        )
                    }

                    // 3. Help / Support Option (Connected live to Admin Help & Support Console, gated by riderSupportChat247)
                    if (riderControlSettings.riderSupportChat247) {
                        NavigationDrawerItem(
                            label = {
                                Column {
                                    Text("হেল্প / সাপোর্ট (Help & Support)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(
                                        text = "এডমিন লাইভ চ্যাট • Connected",
                                        fontSize = 11.sp,
                                        color = SuccessGreen
                                    )
                                }
                            },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.openSupportChat()
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.SupportAgent,
                                    contentDescription = "হেল্প ও সাপোর্ট",
                                    tint = BlueAccent
                                )
                            },
                            badge = if (unreadSupportChatCount > 0) {
                                {
                                    Badge(
                                        containerColor = OrangePrimary,
                                        contentColor = Color.White
                                    ) {
                                        Text(
                                            text = unreadSupportChatCount.toString(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            } else null,
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = BlueAccent.copy(alpha = 0.14f),
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                                .testTag("btn_help_support")
                        )
                    }

                    // 3b. Emergency SOS Panic Option (Admin-controlled)
                    if (riderControlSettings.sosEmergencyPanicButton) {
                        NavigationDrawerItem(
                            label = {
                                Column {
                                    Text("SOS প্যানিক (112)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text(
                                        text = "লাইভ GPS অ্যাডমিন অ্যালার্ট",
                                        fontSize = 11.sp,
                                        color = ErrorRed
                                    )
                                }
                            },
                            selected = false,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.clearSosAlertMessage()
                                showSosDialog = true
                            },
                            icon = {
                                Icon(
                                    imageVector = Icons.Default.Sos,
                                    contentDescription = "SOS Emergency",
                                    tint = ErrorRed
                                )
                            },
                            colors = NavigationDrawerItemDefaults.colors(
                                unselectedContainerColor = ErrorRed.copy(alpha = 0.12f),
                                unselectedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .testTag("drawer_item_sos_panic")
                        )
                    }

                    // 4. Quick Order Refresh Option
                    NavigationDrawerItem(
                        label = { Text("অর্ডার রিফ্রেশ করুন", fontWeight = FontWeight.Medium, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.refreshOrders()
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "রিফ্রেশ",
                                tint = BlueAccent
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("drawer_item_refresh")
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = Color.DarkGray.copy(alpha = 0.4f)
                    )

                    Text(
                        text = "আয় ও রিপোর্ট",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                    )

                    // 5. Daily Income
                    NavigationDrawerItem(
                        label = { Text("দৈনিক ইনকাম", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.openIncomeReport(IncomeReportPeriod.DAILY)
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Today,
                                contentDescription = "দৈনিক ইনকাম",
                                tint = SuccessGreen
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("drawer_item_daily_income")
                    )

                    // 6. Monthly Report
                    NavigationDrawerItem(
                        label = { Text("মাসিক রিপোর্ট", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.openIncomeReport(IncomeReportPeriod.MONTHLY)
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = "মাসিক রিপোর্ট",
                                tint = OrangeSecondary
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("drawer_item_monthly_report")
                    )

                    // 7. Yearly Report
                    NavigationDrawerItem(
                        label = { Text("বার্ষিক রিপোর্ট", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.openIncomeReport(IncomeReportPeriod.YEARLY)
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = "বার্ষিক রিপোর্ট",
                                tint = BlueAccent
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("drawer_item_yearly_report")
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = Color.DarkGray.copy(alpha = 0.4f)
                    )

                    Text(
                        text = "টুলস ও সেটিংস",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                    )

                    // 8. Background & Battery Health Check
                    NavigationDrawerItem(
                        label = { Text("ব্যাটারি ও সিস্টেম চেক", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            showSystemHealthDialog = true
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.HealthAndSafety,
                                contentDescription = "ব্যাটারি ও সিস্টেম চেক",
                                tint = SuccessGreen
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .testTag("drawer_item_system_health")
                    )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = Color.DarkGray.copy(alpha = 0.5f)
                    )

                    NavigationDrawerItem(
                        label = { Text("লগআউট", fontWeight = FontWeight.SemiBold, fontSize = 14.sp) },
                        selected = false,
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.logout()
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Logout,
                                contentDescription = "লগআউট",
                                tint = Color.LightGray
                            )
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = Color.Transparent,
                            unselectedTextColor = Color.LightGray
                        ),
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("drawer_item_logout")
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("btn_open_drawer")
                        ) {
                            if (unreadSupportChatCount > 0 && riderControlSettings.riderSupportChat247) {
                                BadgedBox(
                                    badge = {
                                        Badge(containerColor = OrangePrimary)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Menu,
                                        contentDescription = "মেনু খুলুন",
                                        tint = Color.White
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = "মেনু খুলুন",
                                    tint = Color.White
                                )
                            }
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showProfileDialog = true }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(if (profile.isOnline) SuccessGreen else Color.Gray, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = if (profile.isOnline) "Food Rider (অনলাইন)" else "Food Rider (অফলাইন)",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = profile.fullName.ifBlank { "আমার প্রোফাইল" },
                                    fontSize = 11.sp,
                                    color = OrangeSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        if (riderControlSettings.sosEmergencyPanicButton) {
                            IconButton(
                                onClick = {
                                    viewModel.clearSosAlertMessage()
                                    showSosDialog = true
                                },
                                modifier = Modifier.testTag("btn_topbar_sos")
                            ) {
                                Icon(Icons.Default.Sos, contentDescription = "SOS Emergency", tint = ErrorRed)
                            }
                        }

                        // Online/Offline Switch (gated by onlineOfflineDutyToggle)
                        Switch(
                            checked = profile.isOnline,
                            enabled = riderControlSettings.onlineOfflineDutyToggle,
                            onCheckedChange = {
                                if (riderControlSettings.onlineOfflineDutyToggle) {
                                    viewModel.toggleDutyStatus()
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OrangePrimary,
                                checkedTrackColor = OrangePrimary.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .testTag("toggle_online_status")
                        )

                        // Logout Icon
                        IconButton(
                            onClick = { viewModel.logout() },
                            modifier = Modifier.testTag("btn_dashboard_logout")
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = "লগআউট", tint = Color.LightGray)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkSurface)
                )
        },
        containerColor = DarkBackground
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            if (!errorMessage.isNullOrBlank()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF4A1515)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "ত্রুটি",
                            tint = ErrorRed,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = errorMessage ?: "",
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearError() }) {
                            Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.LightGray, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            // Live GPS Status Banner: Automatically detected on Online + Manual Order Refresh Button
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val gpsStreamingActive = profile.isOnline && riderControlSettings.backgroundLiveGpsTracking
                    val gpsPausedByAdmin = profile.isOnline && !riderControlSettings.backgroundLiveGpsTracking
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(
                                when {
                                    gpsStreamingActive -> SuccessGreen.copy(alpha = 0.2f)
                                    gpsPausedByAdmin -> OrangePrimary.copy(alpha = 0.2f)
                                    else -> Color.DarkGray
                                },
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.GpsFixed,
                            contentDescription = "GPS",
                            tint = when {
                                gpsStreamingActive -> SuccessGreen
                                gpsPausedByAdmin -> OrangePrimary
                                else -> Color.Gray
                            },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when {
                                    gpsStreamingActive -> "স্বয়ংক্রিয় লাইভ অবস্থান সক্রিয়"
                                    gpsPausedByAdmin -> "লাইভ GPS ট্র্যাকিং বন্ধ (অ্যাডমিন)"
                                    else -> "GPS ট্র্যাকিং স্ট্যান্ডবাই"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = when {
                                    gpsStreamingActive -> SuccessGreen.copy(alpha = 0.2f)
                                    gpsPausedByAdmin -> OrangePrimary.copy(alpha = 0.22f)
                                    else -> Color.DarkGray
                                }
                            ) {
                                Text(
                                    text = when {
                                        gpsStreamingActive -> "LIVE"
                                        gpsPausedByAdmin -> "PAUSED"
                                        else -> "OFFLINE"
                                    },
                                    color = when {
                                        gpsStreamingActive -> SuccessGreen
                                        gpsPausedByAdmin -> OrangeSecondary
                                        else -> Color.LightGray
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (gpsPausedByAdmin) {
                                "অ্যাডমিন প্যানেল থেকে Background Live GPS Tracking বন্ধ রাখা হয়েছে"
                            } else {
                                locationAddress
                            },
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!gpsPausedByAdmin) {
                            Text(
                                text = "Lat: ${"%.4f".format(location.first)}, Lng: ${"%.4f".format(location.second)}",
                                fontSize = 11.sp,
                                color = OrangeSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OrangePrimary.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 56.dp, minHeight = 52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isRefreshingOrders) { viewModel.refreshOrders() }
                            .testTag("btn_refresh_orders")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            if (isRefreshingOrders) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                    color = OrangePrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "অর্ডার রিফ্রেশ করুন",
                                    tint = OrangePrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = if (isRefreshingOrders) "খুঁজছি..." else "রিফ্রেশ",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Quick Stats Grid
            val pendingDepositTotal = remember(cashDepositRequests) {
                cashDepositRequests.filter { it.isPending }.sumOf { it.amount }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max)
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatCard(
                    title = "আজকের আয়",
                    value = "€${String.format(Locale.US, "%.2f", profile.todayEarnings)}",
                    icon = Icons.Default.Euro,
                    iconTint = OrangePrimary,
                    subtitleBadge = if (riderControlSettings.deliveryManTipsVisibleToRider && profile.todayTipsEuro > 0.0) {
                        "টিপস €${String.format(Locale.US, "%.2f", profile.todayTipsEuro)}"
                    } else null,
                    subtitleColor = CashGold,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                StatCard(
                    title = "ডেলিভারি",
                    value = "${profile.todayDeliveries} টি",
                    icon = Icons.Default.CheckCircle,
                    iconTint = SuccessGreen,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                StatCard(
                    title = "ক্যাশ ইন হ্যান্ড",
                    value = "€${String.format(Locale.US, "%.2f", profile.cashInHand)}",
                    icon = Icons.Default.AccountBalanceWallet,
                    iconTint = BlueAccent,
                    subtitleBadge = if (pendingDepositTotal > 0.0) {
                        "পেন্ডিং €${String.format(Locale.US, "%.2f", pendingDepositTotal)}"
                    } else {
                        "জমা দিন →"
                    },
                    subtitleColor = if (pendingDepositTotal > 0.0) PendingYellow else BlueAccent,
                    onClick = {
                        viewModel.clearCashDepositMessages()
                        showCashDepositDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("card_cash_in_hand_wallet")
                )
            }

            // Active Admin Incentive / Policy Banners (Surge Bonus, Bad Weather Bonus, Duty Lock, COD Paused)
            if (riderControlSettings.peakHourSurgeBonus ||
                riderControlSettings.badWeatherDeliveryBonus ||
                !riderControlSettings.onlineOfflineDutyToggle ||
                !riderControlSettings.cashOnDeliveryHandling
            ) {
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .testTag("admin_incentive_status_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (riderControlSettings.peakHourSurgeBonus) {
                        val surgeTag = when {
                            riderControlSettings.peakHourSurgeBonusEuro > 0.0 ->
                                "⚡ Surge +€${String.format(Locale.US, "%.2f", riderControlSettings.peakHourSurgeBonusEuro)}/অর্ডার"
                            riderControlSettings.peakHourMultiplier > 1.0 ->
                                "⚡ Surge ${String.format(Locale.US, "%.2f", riderControlSettings.peakHourMultiplier)}x"
                            else -> "⚡ Peak Hour Surge ON"
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = OrangePrimary.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = surgeTag,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = OrangeSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (riderControlSettings.badWeatherDeliveryBonus) {
                        val weatherTag = if (riderControlSettings.badWeatherDeliveryBonusEuro > 0.0) {
                            "🌧️ Weather +€${String.format(Locale.US, "%.2f", riderControlSettings.badWeatherDeliveryBonusEuro)}"
                        } else {
                            "🌧️ Bad Weather Bonus ON"
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = BlueAccent.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = weatherTag,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = BlueAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (!riderControlSettings.onlineOfflineDutyToggle) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF332914),
                            border = BorderStroke(1.dp, PendingYellow.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = "🔒 ডিউটি টগল অ্যাডমিন দ্বারা লক",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = PendingYellow,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (!riderControlSettings.cashOnDeliveryHandling) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = DarkCard,
                            border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "💳 COD অর্ডার বন্ধ (শুধু Online পেমেন্ট)",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            // Incoming Dispatch Request Card (respects Admin Max Active Orders, Timeout, Stacking & Self-Accept/Reject controls)
            incomingOrder?.let { offer ->
                IncomingDispatchCard(
                    order = offer,
                    activeOrdersCount = activeOrders.size,
                    acceptTimeoutSeconds = riderControlSettings.acceptTimeoutSeconds,
                    allowSelfAcceptReject = riderControlSettings.selfOrderAcceptReject,
                    showInAppNavigation = riderControlSettings.inAppTurnByTurnNavigation,
                    detailedPerOrderBreakdown = riderControlSettings.detailedPerOrderPayoutBreakdown,
                    showDeliveryManTips = riderControlSettings.deliveryManTipsVisibleToRider,
                    isAccepting = isAcceptingOrder,
                    onAccept = { viewModel.acceptOrder(offer) },
                    onReject = { viewModel.rejectOrder(offer) },
                    onTimeoutExpired = { viewModel.rejectOrder(offer, "Offer timed out") },
                    onOpenDetails = { dismissedPopupOrderId = null }
                )
            }

            // Active Batch Orders List (dynamically capped by Admin Max Active Orders & Multi-Order Stacking)
            if (activeOrders.isNotEmpty()) {
                val maxBatchLimit = riderControlSettings.effectiveMaxActiveOrders
                val totalBatchEarnings = activeOrders.sumOf { it.riderEarningsEuro }
                val totalBatchTips = activeOrders.sumOf { it.platformTipsEuro }
                val totalBatchCod = activeOrders.filter { it.isCodUnpaid }.sumOf { it.totalBillEuro }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OrangePrimary.copy(alpha = 0.14f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("active_batch_summary_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "চলমান ব্যাচ অর্ডার (${activeOrders.size}/$maxBatchLimit)",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = when {
                                    !riderControlSettings.multiOrderStacking ->
                                        "অ্যাডমিন সেটিংস অনুযায়ী ব্যাচিং বন্ধ (Single Order Mode)"
                                    activeOrders.size < maxBatchLimit ->
                                        "কাছাকাছি আরও ${maxBatchLimit - activeOrders.size}টি অর্ডার একসাথে নিতে পারবেন"
                                    else ->
                                        "সর্বোচ্চ ${maxBatchLimit}টি অর্ডার চলমান আছে"
                                },
                                fontSize = 11.sp,
                                color = OrangeSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (totalBatchEarnings > 0.0) {
                                Text(
                                    text = "মোট: €${String.format(Locale.US, "%.2f", totalBatchEarnings)}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = OrangePrimary
                                )
                            }
                            if (riderControlSettings.deliveryManTipsVisibleToRider && totalBatchTips > 0.0) {
                                Text(
                                    text = "টিপস: €${String.format(Locale.US, "%.2f", totalBatchTips)}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = CashGold,
                                    modifier = Modifier.testTag("active_batch_tips_label")
                                )
                            }
                            if (totalBatchCod > 0.0) {
                                Text(
                                    text = "COD: €${String.format(Locale.US, "%.2f", totalBatchCod)}",
                                    fontSize = 11.sp,
                                    color = Color(0xFFFFB74D)
                                )
                            }
                        }
                    }
                }

                val shouldAnimateActiveMap = riderControlSettings.inAppTurnByTurnNavigation &&
                    incomingOrder == null &&
                    !drawerState.isOpen &&
                    !showProfileDialog &&
                    !showCashDepositDialog &&
                    selectedReportPeriod == null &&
                    !showSystemHealthDialog &&
                    !isSupportChatOpen &&
                    pickupPinDialogOrder == null &&
                    completionDialogOrder == null &&
                    activeChatOrder == null

                activeOrders.forEachIndexed { index, order ->
                    key(order.id) {
                        val unreadChatCount = unreadChatCountByOrderId[order.id] ?: 0
                        val perRoleUnread = unreadChatCountByOrderAndRole[order.id].orEmpty()
                        val customerUnreadCount = perRoleUnread[OrderChatRole.CUSTOMER] ?: 0
                        val restaurantUnreadCount = perRoleUnread[OrderChatRole.RESTAURANT] ?: 0
                        ActiveOrderCard(
                            order = order,
                            batchIndex = index + 1,
                            batchTotal = activeOrders.size,
                            riderLat = location.first,
                            riderLng = location.second,
                            hasRealLocationFix = hasRealLocationFix,
                            isMapExpanded = expandedMapOrderId == order.id,
                            animateMapPulse = shouldAnimateActiveMap,
                            unreadChatCount = unreadChatCount,
                            customerUnreadCount = customerUnreadCount,
                            restaurantUnreadCount = restaurantUnreadCount,
                            requirePhotoProof = riderControlSettings.photoProofOfDelivery || requirePhotoProofOfDelivery,
                            showInAppNavigation = riderControlSettings.inAppTurnByTurnNavigation,
                            showCustomerPhoneNumber = riderControlSettings.showCustomerPhoneNumber,
                            requirePickupPin = riderControlSettings.effectiveRequirePickupPin,
                            requireDeliveryPin = riderControlSettings.effectiveRequireDeliveryPin,
                            detailedPerOrderBreakdown = riderControlSettings.detailedPerOrderPayoutBreakdown,
                            showDeliveryManTips = riderControlSettings.deliveryManTipsVisibleToRider,
                            isOrderChatEnabled = true,
                            allowCustomerChat = true,
                            allowRestaurantChat = true,
                            enableStripeCollection = riderControlSettings.stripePaymentCollectionEnabled && stripeConfig.isEnabled,
                            enableTapToPay = riderControlSettings.stripeTapToPayEnabled && stripeConfig.tapToPayEnabled,
                            onOpenStripePayment = { preferredMethod ->
                                viewModel.openStripePaymentCollection(order, preferredMethod)
                            },
                            onToggleMap = {
                                expandedMapOrderId = if (expandedMapOrderId == order.id) null else order.id
                            },
                            onOpenChat = { preferredRole ->
                                viewModel.openOrderChat(order.id, preferredRole)
                            },
                            onCallRestaurant = {
                                val phone = order.restaurantPhone.trim()
                                if (phone.isBlank()) {
                                    Toast.makeText(context, "রেস্তোরাঁর ফোন নম্বর পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                                } else {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                                    }.onFailure {
                                        Toast.makeText(context, "ডায়ালার খোলা যায়নি", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onCallCustomer = {
                                if (!riderControlSettings.showCustomerPhoneNumber) {
                                    Toast.makeText(context, "অ্যাডমিন সেটিংস অনুযায়ী গ্রাহকের ফোন নম্বর লুকানো আছে", Toast.LENGTH_SHORT).show()
                                    return@ActiveOrderCard
                                }
                                val phone = order.customerPhone.trim()
                                if (phone.isBlank()) {
                                    Toast.makeText(context, "গ্রাহকের ফোন নম্বর পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                                } else {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                                    }.onFailure {
                                        Toast.makeText(context, "ডায়ালার খোলা যায়নি", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onWhatsAppCustomer = { message ->
                                if (!riderControlSettings.showCustomerPhoneNumber) {
                                    Toast.makeText(context, "অ্যাডমিন সেটিংস অনুযায়ী গ্রাহকের ফোন নম্বর লুকানো আছে", Toast.LENGTH_SHORT).show()
                                    return@ActiveOrderCard
                                }
                                openWhatsAppForCustomer(
                                    context = context,
                                    rawPhone = order.customerPhone,
                                    message = message
                                )
                            },
                            onArrivedAtRestaurant = { viewModel.markArrivedAtRestaurant(order) },
                            onConfirmPickup = {
                                if (riderControlSettings.effectiveRequirePickupPin) {
                                    pickupPinDialogOrder = order
                                } else {
                                    viewModel.confirmOrderPickup(order)
                                }
                            },
                            onComplete = { completionDialogOrder = order }
                        )
                    }
                }
            } else if (incomingOrder == null) {
                // Idle / Waiting for Order Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .background(
                                    if (profile.isOnline) SuccessGreen.copy(alpha = 0.15f) else Color.DarkGray,
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (profile.isOnline) Icons.Default.TwoWheeler else Icons.Default.PowerSettingsNew,
                                contentDescription = null,
                                tint = if (profile.isOnline) SuccessGreen else Color.LightGray,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = if (profile.isOnline)
                                "কোনো সক্রিয় অর্ডার নেই"
                            else
                                "আপনি বর্তমানে অফলাইনে আছেন",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = if (profile.isOnline)
                                "No active order / Waiting for real orders\nলাইভ জিপিএস সক্রিয় রয়েছে। রেস্তোরাঁ থেকে কোনো রিয়েল ডেলিভারি অর্ডার ডিসপ্যাচ হলে এখানে সাথে সাথে দেখা যাবে।"
                            else
                                "No active order • রিয়েল অর্ডার পেতে উপরের ডান পাশের সুইচটি অনলাইন (Online) করুন।",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
    }

    if (showCodDialog) {
        val defaultBill = activeOrders
            .filter { it.isCodUnpaid }
            .sumOf { it.totalBillEuro }
        var billText by remember(showCodDialog, defaultBill) {
            mutableStateOf(if (defaultBill > 0.0) String.format(Locale.US, "%.2f", defaultBill) else "")
        }
        var cashGivenText by remember(showCodDialog) { mutableStateOf("") }
        val billVal = billText.toDoubleOrNull() ?: 0.0
        val cashGivenVal = cashGivenText.toDoubleOrNull() ?: 0.0
        val changeVal = (cashGivenVal - billVal).coerceAtLeast(0.0)

        AlertDialog(
            onDismissRequest = { showCodDialog = false },
            title = { Text("ক্যাশ অন ডেলিভারি (COD) হিসাব", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = billText,
                        onValueChange = { billText = it },
                        label = { Text("অর্ডারের বিল (€)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = cashGivenText,
                        onValueChange = { cashGivenText = it },
                        label = { Text("গ্রাহকের দেওয়া ক্যাশ (€)") },
                        singleLine = true
                    )
                    Text(
                        text = "ফেরতযোগ্য বাকি: €${String.format(Locale.US, "%.2f", changeVal)}",
                        color = OrangePrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showCodDialog = false }) {
                    Text("ঠিক আছে", color = OrangePrimary)
                }
            },
            containerColor = DarkSurface
        )
    }
}

@Composable
private fun IncomingDispatchCard(
    order: DeliveryOrder,
    activeOrdersCount: Int = 0,
    acceptTimeoutSeconds: Int = 45,
    allowSelfAcceptReject: Boolean = true,
    showInAppNavigation: Boolean = true,
    detailedPerOrderBreakdown: Boolean = true,
    showDeliveryManTips: Boolean = true,
    isAccepting: Boolean = false,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onTimeoutExpired: () -> Unit = onReject,
    onOpenDetails: () -> Unit
) {
    val totalTimeoutSec = acceptTimeoutSeconds.coerceIn(5, 300)
    var secondsLeft by remember(order.id, totalTimeoutSec) { mutableIntStateOf(totalTimeoutSec) }
    val latestAccepting by rememberUpdatedState(isAccepting)
    val latestTimeoutExpired by rememberUpdatedState(onTimeoutExpired)
    val latestAccept by rememberUpdatedState(onAccept)
    val latestAllowReject by rememberUpdatedState(allowSelfAcceptReject)

    LaunchedEffect(order.id, totalTimeoutSec) {
        secondsLeft = totalTimeoutSec
        while (secondsLeft > 0) {
            delay(1000L)
            if (!latestAccepting) {
                secondsLeft--
            }
        }
        if (secondsLeft == 0 && !latestAccepting) {
            if (latestAllowReject) {
                latestTimeoutExpired()
            } else {
                latestAccept()
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .testTag("incoming_dispatch_banner_card"),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = OrangePrimary.copy(alpha = 0.22f)
                    ) {
                        Text(
                            text = "নতুন অর্ডার অফার",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = OrangePrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (secondsLeft <= 10) ErrorRed.copy(alpha = 0.22f) else SuccessGreen.copy(alpha = 0.2f),
                        modifier = Modifier.testTag("incoming_card_countdown_badge")
                    ) {
                        Text(
                            text = "${secondsLeft}s",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (secondsLeft <= 10) ErrorRed else SuccessGreen,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                    if (activeOrdersCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = BlueAccent.copy(alpha = 0.2f)
                        ) {
                            Text(
                                text = "+ব্যাচ #${activeOrdersCount + 1}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = BlueAccent,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                val cardOrderNum = order.orderNumber.ifBlank { "#${order.id.take(8).uppercase()}" }
                Text(
                    text = cardOrderNum,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (order.batchMatchLabel.isNotBlank() || order.zoneName.isNotBlank() || order.pickupDistanceKm != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (order.batchMatchLabel.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (order.isSameRestaurantBatch || order.isSameZoneBatch)
                                SuccessGreen.copy(alpha = 0.2f)
                            else
                                OrangePrimary.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = order.batchMatchLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (order.isSameRestaurantBatch || order.isSameZoneBatch) SuccessGreen else OrangeSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (order.zoneName.isNotBlank() && !order.batchMatchLabel.contains(order.zoneName, ignoreCase = true)) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = DarkSurface
                        ) {
                            Text(
                                text = "জোন: ${order.zoneName}",
                                fontSize = 10.sp,
                                color = OrangeSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (order.pickupDistanceKm != null) {
                        Text(
                            text = "• পিকআপ ${String.format(Locale.US, "%.1f", order.pickupDistanceKm)} কি.মি.",
                            fontSize = 10.sp,
                            color = SuccessGreen,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Consolidated Payout + Tip + Distance + Cash-to-Collect Strip
            val isCardBankPaid = order.paymentType == "BANK_PAID" || order.isBankPaidToRestaurant
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DarkSurface,
                border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("incoming_card_payout_badge")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "আপনার আয়",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = OrangeSecondary
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "€${String.format(Locale.US, "%.2f", order.riderEarningsEuro)}",
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = OrangePrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (showDeliveryManTips && order.platformTipsEuro > 0.0) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = CashGold.copy(alpha = 0.18f),
                                        modifier = Modifier.testTag("incoming_card_tip_badge")
                                    ) {
                                        Text(
                                            text = "টিপস +€${String.format(Locale.US, "%.2f", order.platformTipsEuro)}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = CashGold,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = (if (isCardBankPaid) SuccessGreen else CashGold).copy(alpha = 0.15f)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalAlignment = Alignment.End
                            ) {
                                Text(
                                    text = if (isCardBankPaid) "অনলাইন পেইড" else "ক্যাশ সংগ্রহ",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isCardBankPaid) SuccessGreen else CashGold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = if (isCardBankPaid) "€0.00" else "€${String.format(Locale.US, "%.2f", order.totalBillEuro)}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${String.format(Locale.US, "%.1f", order.distanceKm)} কি.মি. • ~${order.estimatedMinutes} মি.",
                            fontSize = 10.sp,
                            color = BlueAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (detailedPerOrderBreakdown &&
                            (order.riderVehicleExtraPerKmEuro > 0.0 || order.surgeBonusAppliedEuro > 0.0 || order.badWeatherBonusAppliedEuro > 0.0)
                        ) {
                            val tags = buildList {
                                if (order.riderVehicleExtraPerKmEuro > 0.0) {
                                    add("+€${String.format(Locale.US, "%.2f", order.riderVehicleExtraPerKmEuro)}/কি.মি.")
                                }
                                if (order.surgeBonusAppliedEuro > 0.0) {
                                    add("+সার্জ €${String.format(Locale.US, "%.2f", order.surgeBonusAppliedEuro)}")
                                }
                                if (order.badWeatherBonusAppliedEuro > 0.0) {
                                    add("+আবহাওয়া €${String.format(Locale.US, "%.2f", order.badWeatherBonusAppliedEuro)}")
                                }
                            }.joinToString(" • ")
                            Text(
                                text = tags,
                                fontSize = 9.sp,
                                color = OrangeSecondary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Pickup & Drop-off Details + Delivery Time Row
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = DarkSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "পিকআপ: ${order.restaurantName}" + if (order.restaurantAddress.isNotBlank()) " • ${order.restaurantAddress}" else "",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "ডেলিভারি: ${order.customerName}" + if (order.customerAddress.isNotBlank()) " • ${order.customerAddress}" else "",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SuccessGreen,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val cardIsScheduled = order.isScheduledDeliveryTime
                    val cardDeliveryTimeLabel = if (cardIsScheduled) {
                        order.requestedDeliveryTime.ifBlank { "নির্ধারিত সময়" }
                    } else {
                        "যত দ্রুত সম্ভব (ASAP)"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("incoming_card_delivery_time_banner"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "সময়: $cardDeliveryTimeLabel",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (cardIsScheduled) BlueAccent else OrangeSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onOpenDetails,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (showInAppNavigation) "ম্যাপ ও বিস্তারিত" else "বিস্তারিত",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = BlueAccent
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (allowSelfAcceptReject) {
                    OutlinedButton(
                        onClick = onReject,
                        enabled = !isAccepting,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("btn_banner_decline_order"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
                    ) {
                        Text("পাস করুন", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }

                Button(
                    onClick = onAccept,
                    enabled = !isAccepting,
                    modifier = Modifier
                        .weight(1.7f)
                        .height(48.dp)
                        .testTag("btn_banner_accept_order"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary)
                ) {
                    if (isAccepting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "গ্রহণ হচ্ছে...",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (allowSelfAcceptReject) "গ্রহণ করুন" else "নিশ্চিত করুন",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveOrderCard(
    order: DeliveryOrder,
    batchIndex: Int = 1,
    batchTotal: Int = 1,
    riderLat: Double = 43.5933,
    riderLng: Double = 10.4735,
    hasRealLocationFix: Boolean = false,
    isMapExpanded: Boolean = true,
    animateMapPulse: Boolean = true,
    unreadChatCount: Int = 0,
    customerUnreadCount: Int = 0,
    restaurantUnreadCount: Int = 0,
    requirePhotoProof: Boolean = false,
    showInAppNavigation: Boolean = true,
    showCustomerPhoneNumber: Boolean = true,
    requirePickupPin: Boolean = false,
    requireDeliveryPin: Boolean = false,
    detailedPerOrderBreakdown: Boolean = true,
    showDeliveryManTips: Boolean = true,
    isOrderChatEnabled: Boolean = true,
    allowCustomerChat: Boolean = true,
    allowRestaurantChat: Boolean = true,
    enableStripeCollection: Boolean = true,
    enableTapToPay: Boolean = true,
    onOpenStripePayment: (StripeCollectionMethod) -> Unit = { _ -> },
    onToggleMap: () -> Unit = {},
    onOpenChat: (OrderChatRole?) -> Unit = { _ -> },
    onCallRestaurant: () -> Unit,
    onCallCustomer: () -> Unit,
    onWhatsAppCustomer: (String) -> Unit,
    onArrivedAtRestaurant: () -> Unit,
    onConfirmPickup: () -> Unit,
    onComplete: () -> Unit
) {
    val isStripePaid = order.isStripePaid
    val isBankPaid = isStripePaid || order.paymentType == "BANK_PAID" || order.isBankPaidToRestaurant
    val isPickedUp = FirebaseRiderService.isPickedUpOrderStatus(order.status)
    val isReadyForHandover = !isPickedUp && FirebaseRiderService.isReadyForHandoverStatus(order.status)
    val isChatEligible = FirebaseRiderService.isChatEligibleOrderStatus(order.status)
    var isNavigatingToCustomer by remember(order.id) { mutableStateOf(isPickedUp) }

    var nowTickMillis by remember(order.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(order.id, order.arrivedAtRestaurantMillis, isPickedUp) {
        if (!isPickedUp && order.arrivedAtRestaurantMillis > 0L) {
            while (true) {
                nowTickMillis = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val italianMessagePresets = remember {
        listOf(
            "Ciao, sono il tuo rider, sto arrivando!",
            "Ciao, sono arrivato davanti al tuo indirizzo!",
            "Ciao, non riesco a trovare il citofono, puoi aiutarmi?"
        )
    }
    var selectedItalianMessage by remember(order.id) { mutableStateOf(italianMessagePresets.first()) }

    val waitingSecondsLive = if (!isPickedUp && order.arrivedAtRestaurantMillis > 0L) {
        ((nowTickMillis - order.arrivedAtRestaurantMillis) / 1000L).coerceAtLeast(0L)
    } else {
        order.restaurantWaitingSeconds
    }
    val customerMetersAway = remember(riderLat, riderLng, order.customerLat, order.customerLng, hasRealLocationFix) {
        if (hasRealLocationFix &&
            FirebaseRiderService.isValidCoordinatePair(riderLat, riderLng) &&
            FirebaseRiderService.isValidCoordinatePair(order.customerLat, order.customerLng)
        ) {
            FirebaseRiderService.distanceMetersBetween(
                riderLat, riderLng,
                order.customerLat, order.customerLng
            ).roundToInt()
        } else {
            null
        }
    }

    LaunchedEffect(order.id, isPickedUp) {
        if (isPickedUp) {
            isNavigatingToCustomer = true
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .testTag("active_order_card"),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (batchTotal > 1) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = BlueAccent.copy(alpha = 0.22f)
                        ) {
                            Text(
                                text = "#$batchIndex",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = BlueAccent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = when {
                            isPickedUp -> SuccessGreen.copy(alpha = 0.2f)
                            isReadyForHandover -> Color(0xFFFFB74D).copy(alpha = 0.22f)
                            else -> OrangePrimary.copy(alpha = 0.2f)
                        }
                    ) {
                        Text(
                            text = when {
                                isPickedUp -> "পথে আছেন (Out For Delivery)"
                                isReadyForHandover -> "হ্যান্ডওভারের জন্য প্রস্তুত (Ready)"
                                else -> "রেস্তোরাঁয় যান (Pickup)"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                isPickedUp -> SuccessGreen
                                isReadyForHandover -> Color(0xFFFFB74D)
                                else -> OrangePrimary
                            },
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("active_order_status_badge_${order.id}")
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = order.orderNumber.ifBlank { "#${order.id.take(8).uppercase()}" },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    if (order.id.isNotBlank()) {
                        Text(
                            text = "ID: ${order.id}",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (order.zoneName.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "জোন: ${order.zoneName}",
                    fontSize = 11.sp,
                    color = OrangeSecondary,
                    fontWeight = FontWeight.Medium
                )
            }

            // Customer Requested Delivery Time / Slot Banner (Scheduled vs ASAP)
            Spacer(modifier = Modifier.height(10.dp))
            val activeDeliveryTimeLabel = order.requestedDeliveryTime.ifBlank { "ASAP / As soon as possible" }
            val activeIsScheduled = order.isScheduledDeliveryTime
            val activeSlotAccent = if (activeIsScheduled) BlueAccent else SuccessGreen
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (activeIsScheduled) Color(0xFF10243E) else SuccessGreen.copy(alpha = 0.13f),
                border = BorderStroke(1.dp, activeSlotAccent.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_card_delivery_time_banner_${order.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (activeIsScheduled) Icons.Default.EventAvailable else Icons.Default.Bolt,
                            contentDescription = "কাস্টমার ডেলিভারি সময়",
                            tint = activeSlotAccent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "গ্রাহকের ডেলিভারি সময় (Requested Delivery Time)",
                                fontSize = 10.sp,
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = activeDeliveryTimeLabel,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = activeSlotAccent.copy(alpha = 0.22f),
                        modifier = Modifier.testTag("active_card_delivery_time_badge_${order.id}")
                    ) {
                        Text(
                            text = if (activeIsScheduled) "নির্ধারিত (SCHEDULED)" else "ASAP",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = activeSlotAccent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            // 4-Digit Pickup PIN Display & Verification Requirement (synced with Admin pinVerificationEnabled)
            if (requirePickupPin && !isPickedUp) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF2B2110),
                    border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pickup_pin_required_banner_${order.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Pin,
                                contentDescription = "Pickup PIN Required",
                                tint = OrangePrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "পিকআপ পিন যাচাই আবশ্যক (4-Digit Pickup PIN)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = OrangeSecondary
                                )
                                Text(
                                    text = "খাবার নেওয়ার সময় রেস্তোরাঁ স্টাফ থেকে ৪-ডিজিটের পিন নিয়ে পিকআপ নিশ্চিত করুন",
                                    fontSize = 10.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        if (order.pickupPin.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = OrangePrimary
                            ) {
                                Text(
                                    text = order.pickupPin.take(4),
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    letterSpacing = 3.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Customer Delivery PIN Display & Verification Requirement (synced with Admin pinVerificationEnabled)
            if (requireDeliveryPin) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF102A22),
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delivery_pin_required_banner_${order.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = "Delivery PIN Required",
                                tint = SuccessGreen,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "ডেলিভারি পিন যাচাই আবশ্যক (4-Digit Delivery PIN)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen
                                )
                                Text(
                                    text = "ডেলিভারি সম্পন্ন করার আগে গ্রাহকের ৪-ডিজিটের ডেলিভারি পিন যাচাই করতে হবে",
                                    fontSize = 10.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        if (order.deliveryPin.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = SuccessGreen
                            ) {
                                Text(
                                    text = order.deliveryPin.take(4),
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    letterSpacing = 3.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Route Distance & ETA Banner (deliveryFee stays hidden; tips visibility synced in real time with Admin Business Setup)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OrangePrimary.copy(alpha = 0.15f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                            .testTag("active_card_payout_amount_${order.id}")
                    ) {
                        Text(
                            text = "আপনার আয় (Your Payout):",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = OrangeSecondary
                        )
                        Text(
                            text = "€${String.format(Locale.US, "%.2f", order.riderEarningsEuro)}",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = OrangePrimary
                        )
                        if (showDeliveryManTips && order.platformTipsEuro > 0.0) {
                            Text(
                                text = "কাস্টমার টিপস (Tip): +€${String.format(Locale.US, "%.2f", order.platformTipsEuro)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = CashGold,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .testTag("active_card_tip_line_${order.id}")
                            )
                        }
                        if (detailedPerOrderBreakdown) {
                            if (order.riderPerKmRateEuro > 0.0 || order.riderVehicleExtraPerKmEuro > 0.0) {
                                val basePerKm = (order.riderPerKmRateEuro - order.riderVehicleExtraPerKmEuro).coerceAtLeast(0.0)
                                val vehicleLabel = order.riderVehicleCategory.ifBlank { "Vehicle" }
                                val kmPart = if (order.riderVehicleExtraPerKmEuro > 0.0) {
                                    "€${String.format(Locale.US, "%.2f", basePerKm)}/km + €${String.format(Locale.US, "%.2f", order.riderVehicleExtraPerKmEuro)}/km ($vehicleLabel)"
                                } else {
                                    "€${String.format(Locale.US, "%.2f", order.riderPerKmRateEuro)}/km"
                                }
                                val kmFormula = if (order.riderIncludedKm > 0.0) {
                                    "বেস €${String.format(Locale.US, "%.2f", order.riderBasePayoutEuro)} + $kmPart (>${String.format(Locale.US, "%.1f", order.riderIncludedKm)}km)"
                                } else {
                                    "বেস €${String.format(Locale.US, "%.2f", order.riderBasePayoutEuro)} + $kmPart"
                                }
                                Text(
                                    text = kmFormula,
                                    fontSize = 10.sp,
                                    color = Color.White.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (order.surgeBonusAppliedEuro > 0.0 || order.badWeatherBonusAppliedEuro > 0.0) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 2.dp)
                                ) {
                                    if (order.surgeBonusAppliedEuro > 0.0) {
                                        Text(
                                            text = "⚡ Surge +€${String.format(Locale.US, "%.2f", order.surgeBonusAppliedEuro)}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = OrangeSecondary
                                        )
                                    }
                                    if (order.badWeatherBonusAppliedEuro > 0.0) {
                                        Text(
                                            text = "🌧️ Weather +€${String.format(Locale.US, "%.2f", order.badWeatherBonusAppliedEuro)}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = BlueAccent
                                        )
                                    }
                                }
                            }
                            if (order.matchedPayoutZoneLabel.isNotBlank()) {
                                Text(
                                    text = "জোন পে: ${order.matchedPayoutZoneLabel}",
                                    fontSize = 10.sp,
                                    color = SuccessGreen,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "মোট দূরত্ব:",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                        Text(
                            text = "${String.format(Locale.US, "%.1f", order.distanceKm)} কি.মি.",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }

            if (showInAppNavigation) {
                Spacer(modifier = Modifier.height(10.dp))

                // Expand/Collapse Map Header so multiple active orders stay clean & smooth
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleMap() }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "লাইভ রুট ম্যাপ ও নেভিগেশন:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = if (isMapExpanded) "ম্যাপ লুকান ▲" else "ম্যাপ দেখুন ▼",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = BlueAccent
                    )
                }

                if (isMapExpanded) {
                    Spacer(modifier = Modifier.height(6.dp))

                    DeliveryRouteMapView(
                        order = order,
                        isNavigationToCustomer = isNavigatingToCustomer,
                        showExternalNavButton = true,
                        animatePulse = animateMapPulse,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Target selector: Navigate to Restaurant OR Navigate to Customer
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { isNavigatingToCustomer = false },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (!isNavigatingToCustomer) OrangePrimary else DarkSurface,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 8.dp)
                        ) {
                            Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("১. রেস্তোরাঁ পিকআপ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        FilledTonalButton(
                            onClick = { isNavigatingToCustomer = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isNavigatingToCustomer) SuccessGreen else DarkSurface,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 8.dp)
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("২. কাস্টমার ড্রপঅফ", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Payment Settlement Banner + Flexible Stripe Collection Actions (QR / Payment Link / Tap to Pay)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isBankPaid) SuccessGreen.copy(alpha = 0.15f) else Color(0xFF4A3410),
                border = if (isStripePaid) BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.55f)) else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("active_order_payment_banner_${order.id}")
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when {
                                isStripePaid -> Icons.Default.Verified
                                isBankPaid -> Icons.Default.CheckCircle
                                else -> Icons.Default.Payments
                            },
                            contentDescription = "পেমেন্ট স্ট্যাটাস",
                            tint = if (isBankPaid) SuccessGreen else Color(0xFFFFB74D),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                isStripePaid ->
                                    "✅ Stripe পেইড: €${String.format(Locale.US, "%.2f", order.effectiveOrderTotalEuro)} সম্পন্ন (ক্যাশ সংগ্রহ নেই)"
                                isBankPaid ->
                                    "✅ রেস্তোরাঁ পেইড: ব্যাংকে পরিশোধিত (ক্যাশ সংগ্রহ নেই)"
                                else ->
                                    "💵 ক্যাশ অন ডেলিভারি: গ্রাহক থেকে €${String.format(Locale.US, "%.2f", order.totalBillEuro)} সংগ্রহ করুন"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isBankPaid) SuccessGreen else Color(0xFFFFB74D),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (order.canCollectViaStripe && enableStripeCollection) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenStripePayment(StripeCollectionMethod.PAYMENT_LINK_QR) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_stripe_qr_${order.id}"),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = BlueAccent.copy(alpha = 0.24f),
                                    contentColor = Color.White
                                ),
                                border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.65f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCode2,
                                    contentDescription = "Stripe QR Payment Link",
                                    tint = BlueAccent,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "QR পেমেন্ট",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (enableTapToPay) {
                                FilledTonalButton(
                                    onClick = { onOpenStripePayment(StripeCollectionMethod.TAP_TO_PAY) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("btn_stripe_tap_${order.id}"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = OrangePrimary.copy(alpha = 0.22f),
                                        contentColor = Color.White
                                    ),
                                    border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.65f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Contactless,
                                        contentDescription = "Tap to Pay",
                                        tint = OrangeSecondary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = "Tap to Pay",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Divider(color = Color.DarkGray.copy(alpha = 0.4f))
            Spacer(modifier = Modifier.height(10.dp))

            // 1. Restaurant Details
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(OrangePrimary.copy(alpha = 0.2f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Storefront, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(order.restaurantName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                    Text(order.restaurantAddress, fontSize = 11.sp, color = TextSecondary)
                }
                if (isChatEligible && allowRestaurantChat) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        IconButton(
                            onClick = { onOpenChat(OrderChatRole.RESTAURANT) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_chat_restaurant_icon_${order.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forum,
                                contentDescription = "রেস্তোরাঁকে মেসেজ করুন",
                                tint = OrangeSecondary
                            )
                        }
                        if (restaurantUnreadCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = ErrorRed,
                                modifier = Modifier.padding(top = 6.dp, end = 6.dp)
                            ) {
                                Text(
                                    text = if (restaurantUnreadCount > 9) "9+" else restaurantUnreadCount.toString(),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = onCallRestaurant,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = "রেস্তোরাঁয় কল করুন", tint = OrangePrimary)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 2. Customer Delivery Details + Quick Contact (Call & WhatsApp with Italian presets)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(SuccessGreen.copy(alpha = 0.2f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("গ্রাহক: ${order.customerName}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                    Text(order.customerAddress, fontSize = 11.sp, color = TextSecondary)
                    if (isPickedUp && customerMetersAway != null) {
                        Text(
                            text = if (customerMetersAway >= 1000) {
                                "দূরত্ব: ${String.format(Locale.US, "%.1f", customerMetersAway / 1000.0)} কি.মি."
                            } else {
                                "দূরত্ব: $customerMetersAway মিটার"
                            },
                            fontSize = 10.sp,
                            color = if (customerMetersAway <= 200) SuccessGreen else BlueAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (isChatEligible && allowCustomerChat) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        IconButton(
                            onClick = { onOpenChat(OrderChatRole.CUSTOMER) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("btn_chat_customer_icon_${order.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forum,
                                contentDescription = "গ্রাহককে মেসেজ করুন",
                                tint = BlueAccent
                            )
                        }
                        if (customerUnreadCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = ErrorRed,
                                modifier = Modifier.padding(top = 6.dp, end = 6.dp)
                            ) {
                                Text(
                                    text = if (customerUnreadCount > 9) "9+" else customerUnreadCount.toString(),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
                if (showCustomerPhoneNumber) {
                    IconButton(
                        onClick = onCallCustomer,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_call_customer_${order.id}")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = "গ্রাহককে কল করুন", tint = SuccessGreen)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    FilledTonalButton(
                        onClick = { onWhatsAppCustomer(selectedItalianMessage) },
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("btn_whatsapp_customer_${order.id}"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFF1B5E20),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Chat,
                            contentDescription = "WhatsApp",
                            tint = Color(0xFF69F0AE),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("WhatsApp", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (showCustomerPhoneNumber) {
                // Quick Italian WhatsApp Message Options (1-tap select & send)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val chipTitles = listOf("Sto arrivando!", "Sono arrivato!", "Citofono?")
                    italianMessagePresets.forEachIndexed { idx, fullMessage ->
                        val isSelected = selectedItalianMessage == fullMessage
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) Color(0xFF1B5E20).copy(alpha = 0.6f) else DarkSurface,
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) Color(0xFF69F0AE).copy(alpha = 0.7f) else Color.DarkGray.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    selectedItalianMessage = fullMessage
                                    onWhatsAppCustomer(fullMessage)
                                }
                                .testTag("btn_whatsapp_preset_${idx}_${order.id}")
                        ) {
                            Text(
                                text = "IT: ${chipTitles[idx]}",
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Color(0xFF69F0AE) else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DarkSurface,
                    border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customer_phone_hidden_notice_${order.id}")
                ) {
                    Text(
                        text = "অ্যাডমিন পলিসি অনুযায়ী গ্রাহকের ফোন নম্বর গোপন রাখা হয়েছে (Order Chat ব্যবহার করুন)",
                        fontSize = 10.sp,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Private 1-to-1 Order Chat Buttons for Customer & Restaurant (auto-active on order acceptance, auto-hidden on terminal statuses)
            if (isChatEligible && isOrderChatEnabled) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_order_chat_${order.id}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forum,
                                contentDescription = "Order Chat",
                                tint = BlueAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "ইন-অ্যাপ মেসেজ (Order Chat)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                        if (unreadChatCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = ErrorRed,
                                modifier = Modifier.testTag("badge_order_chat_unread_${order.id}")
                            ) {
                                Text(
                                    text = if (unreadChatCount > 99) "99+" else "$unreadChatCount নতুন",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (allowCustomerChat) {
                            FilledTonalButton(
                                onClick = { onOpenChat(OrderChatRole.CUSTOMER) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_order_chat_customer_${order.id}"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (customerUnreadCount > 0) BlueAccent.copy(alpha = 0.28f) else Color(0xFF142B3E),
                                    contentColor = Color.White
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (customerUnreadCount > 0) BlueAccent else BlueAccent.copy(alpha = 0.55f)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = "Customer Message",
                                    tint = BlueAccent,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "কাস্টমার",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (customerUnreadCount > 0) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(shape = CircleShape, color = ErrorRed) {
                                        Text(
                                            text = if (customerUnreadCount > 99) "99+" else customerUnreadCount.toString(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (allowRestaurantChat) {
                            FilledTonalButton(
                                onClick = { onOpenChat(OrderChatRole.RESTAURANT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_order_chat_restaurant_${order.id}"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (restaurantUnreadCount > 0) OrangePrimary.copy(alpha = 0.28f) else Color(0xFF2B2110),
                                    contentColor = Color.White
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (restaurantUnreadCount > 0) OrangePrimary else OrangePrimary.copy(alpha = 0.55f)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Storefront,
                                    contentDescription = "Restaurant Message",
                                    tint = OrangeSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "রেস্তোরাঁ",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (restaurantUnreadCount > 0) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(shape = CircleShape, color = ErrorRed) {
                                        Text(
                                            text = if (restaurantUnreadCount > 99) "99+" else restaurantUnreadCount.toString(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // "Arriving Soon" Auto-Alert Badge (triggered automatically within 200m of customer)
            if (isPickedUp && order.arrivingSoonNotified) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SuccessGreen.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("arriving_soon_badge_${order.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = "Arriving Soon",
                            tint = SuccessGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "গ্রাহককে 'Arriving Soon' (<২০০ মি.) অ্যালার্ট পাঠানো হয়েছে",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = SuccessGreen
                        )
                    }
                }
            }

            // Restaurant Waiting Time Tracker (Before Pickup + Wait summary)
            if (!isPickedUp) {
                Spacer(modifier = Modifier.height(12.dp))
                if (order.arrivedAtRestaurantMillis <= 0L) {
                    OutlinedButton(
                        onClick = onArrivedAtRestaurant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_arrived_restaurant_${order.id}"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, OrangeSecondary.copy(alpha = 0.75f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = null,
                            tint = OrangeSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "রেস্তোরাঁয় পৌঁছেছি (Arrived at Restaurant)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = OrangeSecondary
                        )
                    }
                } else {
                    val mins = waitingSecondsLive / 60L
                    val secs = waitingSecondsLive % 60L
                    val isLongWait = waitingSecondsLive >= 600L
                    val timerColor = if (isLongWait) ErrorRed else PendingYellow
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = timerColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, timerColor.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("waiting_timer_banner_${order.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Default.Timer,
                                    contentDescription = "অপেক্ষার সময়",
                                    tint = timerColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = if (isLongWait) "দীর্ঘ অপেক্ষা চলছে!" else "রেস্তোরাঁয় অপেক্ষার সময়",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = timerColor
                                    )
                                    Text(
                                        text = if (isLongWait)
                                            "খাবার প্রস্তুতিতে স্বাভাবিকের চেয়ে বেশি সময় লাগছে"
                                        else
                                            "রেস্তোরাঁয় পৌঁছানোর সময় রেকর্ড করা হয়েছে",
                                        fontSize = 10.sp,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Text(
                                text = String.format(Locale.US, "%02d:%02d", mins, secs),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = timerColor
                            )
                        }
                    }
                }
            } else if (order.restaurantWaitingSeconds > 0L) {
                val mins = order.restaurantWaitingSeconds / 60L
                val secs = order.restaurantWaitingSeconds % 60L
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "রেস্তোরাঁয় অপেক্ষা ছিল: ${String.format(Locale.US, "%02d:%02d", mins, secs)}",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Step 1: Confirm Pickup at Restaurant (with Pickup PIN modal when enabled) OR Step 2: Complete Delivery
            if (!isPickedUp) {
                Button(
                    onClick = {
                        if (!requirePickupPin) {
                            isNavigatingToCustomer = true
                        }
                        onConfirmPickup()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_confirm_pickup"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary)
                ) {
                    Icon(
                        imageVector = if (requirePickupPin) Icons.Default.Pin else Icons.Default.ShoppingBag,
                        contentDescription = null,
                        tint = Color.White
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (requirePickupPin) {
                            "পিন দিয়ে পিকআপ সম্পন্ন করুন"
                        } else {
                            "পিকআপ সম্পন্ন (Confirm Pickup)"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            } else {
                Button(
                    onClick = onComplete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_complete_delivery"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                ) {
                    Icon(
                        imageVector = when {
                            requirePhotoProof -> Icons.Default.AddAPhoto
                            requireDeliveryPin -> Icons.Default.Pin
                            else -> Icons.Default.CheckCircle
                        },
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            requireDeliveryPin && requirePhotoProof -> "পিন ও ফটো প্রুফ দিয়ে সম্পন্ন করুন"
                            requireDeliveryPin -> "পিন যাচাই করে ডেলিভারি সম্পন্ন করুন"
                            requirePhotoProof -> "ডেলিভারি সম্পন্ন / ফটো প্রুফ"
                            else -> "ডেলিভারি সম্পন্ন করুন (Complete Delivery)"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            }
        }
    }
}

private fun openWhatsAppForCustomer(
    context: android.content.Context,
    rawPhone: String,
    message: String
) {
    val digitsOnly = rawPhone.filter { it.isDigit() }
    if (digitsOnly.isBlank()) {
        Toast.makeText(context, "WhatsApp-এর জন্য গ্রাহকের নম্বর পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
        return
    }
    val internationalDigits = when {
        rawPhone.trim().startsWith("+") -> digitsOnly
        digitsOnly.startsWith("00") -> digitsOnly.drop(2)
        digitsOnly.startsWith("39") && digitsOnly.length >= 11 -> digitsOnly
        digitsOnly.startsWith("3") && digitsOnly.length in 9..10 -> "39$digitsOnly"
        else -> digitsOnly
    }
    val encodedText = Uri.encode(message)
    val waUri = Uri.parse("https://wa.me/$internationalDigits?text=$encodedText")
    val intent = Intent(Intent.ACTION_VIEW, waUri)
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "WhatsApp খোলা যায়নি", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    subtitleBadge: String? = null,
    subtitleColor: Color = iconTint,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onClick() }
                } else {
                    Modifier
                }
            ),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = if (onClick != null) BorderStroke(1.dp, iconTint.copy(alpha = 0.4f)) else null,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(imageVector = icon, contentDescription = title, tint = iconTint, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, softWrap = false)
            Spacer(modifier = Modifier.height(2.dp))
            Text(text = title, fontSize = 11.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitleBadge.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = subtitleColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = subtitleBadge,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

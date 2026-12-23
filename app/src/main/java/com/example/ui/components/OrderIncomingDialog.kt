package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DeliveryOrder
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderIncomingDialog(
    order: DeliveryOrder,
    activeOrdersCount: Int = 0,
    maxActiveOrders: Int = 4,
    acceptTimeoutSeconds: Int = 45,
    allowSelfAcceptReject: Boolean = true,
    showInAppNavigation: Boolean = true,
    showCustomerPhoneNumber: Boolean = true,
    detailedPerOrderBreakdown: Boolean = true,
    showDeliveryManTips: Boolean = true,
    isAccepting: Boolean = false,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onMinimize: () -> Unit = {},
    onTimeoutExpired: () -> Unit = onReject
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
            delay(1000)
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

    val progress by animateFloatAsState(
        targetValue = (secondsLeft.toFloat() / totalTimeoutSec.toFloat()).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 1000, easing = LinearEasing),
        label = "timerProgress"
    )

    val displayOrderNumber = order.orderNumber.ifBlank { "#${order.id.take(8).uppercase()}" }
    val displayOrderIdLine = if (
        order.id.isNotBlank() &&
        !displayOrderNumber.contains(order.id, ignoreCase = true)
    ) {
        "$displayOrderNumber • আইডি: ${order.id}"
    } else {
        displayOrderNumber
    }

    val isBankPaid = order.paymentType == "BANK_PAID" || order.isBankPaidToRestaurant
    val isScheduledSlot = order.isScheduledDeliveryTime
    val deliveryTimeLabel = if (isScheduledSlot) {
        order.requestedDeliveryTime.ifBlank { "নির্ধারিত সময়" }
    } else {
        "যত দ্রুত সম্ভব (ASAP)"
    }

    Dialog(
        onDismissRequest = { if (!isAccepting && allowSelfAcceptReject) onMinimize() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isAccepting && allowSelfAcceptReject,
            dismissOnClickOutside = false
        )
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .padding(vertical = 10.dp)
                .testTag("incoming_order_dialog"),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, Color(0xFF2E3648))
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1. Clean Compact Header + Countdown Ring
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = OrangePrimary.copy(alpha = 0.2f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeliveryDining,
                                contentDescription = "নতুন অর্ডার অফার",
                                tint = OrangePrimary,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "নতুন অর্ডার অফার",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = displayOrderIdLine,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = OrangeSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.size(42.dp),
                            color = if (secondsLeft > 10) SuccessGreen else ErrorRed,
                            trackColor = Color(0xFF2C3240),
                            strokeWidth = 3.5.dp
                        )
                        Text(
                            text = "${secondsLeft}s",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (secondsLeft > 10) SuccessGreen else ErrorRed
                        )
                    }
                }

                // Compact Status / Slot / Batch Meta Pills
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("incoming_dialog_delivery_time_banner"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val slotAccent = if (isScheduledSlot) BlueAccent else SuccessGreen
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = slotAccent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, slotAccent.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("incoming_dialog_delivery_time_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isScheduledSlot) Icons.Default.EventAvailable else Icons.Default.Bolt,
                                contentDescription = "ডেলিভারি সময়",
                                tint = slotAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isScheduledSlot) "নির্ধারিত: $deliveryTimeLabel" else "সময়: ASAP",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = slotAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (activeOrdersCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = BlueAccent.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = "ব্যাচ #${activeOrdersCount + 1}/$maxActiveOrders",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = BlueAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (order.batchMatchLabel.isNotBlank()) {
                        val matchBg = when {
                            order.isSameRestaurantBatch || order.isSameZoneBatch -> SuccessGreen.copy(alpha = 0.2f)
                            order.isNearbyBatch -> OrangePrimary.copy(alpha = 0.2f)
                            else -> DarkSurface
                        }
                        val matchTint = when {
                            order.isSameRestaurantBatch || order.isSameZoneBatch -> SuccessGreen
                            order.isNearbyBatch -> OrangePrimary
                            else -> TextSecondary
                        }
                        Surface(shape = RoundedCornerShape(8.dp), color = matchBg) {
                            Text(
                                text = order.batchMatchLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = matchTint,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (order.zoneName.isNotBlank() && !order.batchMatchLabel.contains(order.zoneName, ignoreCase = true)) {
                        Surface(shape = RoundedCornerShape(8.dp), color = DarkSurface) {
                            Text(
                                text = "জোন: ${order.zoneName}",
                                fontSize = 11.sp,
                                color = OrangeSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (order.pickupDistanceKm != null) {
                        Surface(shape = RoundedCornerShape(8.dp), color = DarkSurface) {
                            Text(
                                text = "পিকআপ ${String.format(Locale.US, "%.1f", order.pickupDistanceKm)} কি.মি.",
                                fontSize = 11.sp,
                                color = SuccessGreen,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // 2. Consolidated Payout, Tip & Cash-to-Collect Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = DarkSurface,
                    border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Payout + Consolidated Tip
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("incoming_dialog_payout_badge")
                            ) {
                                Text(
                                    text = "আপনার আয়",
                                    fontSize = 11.sp,
                                    color = OrangeSecondary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "€${String.format(Locale.US, "%.2f", order.riderEarningsEuro)}",
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = OrangePrimary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    if (showDeliveryManTips && order.platformTipsEuro > 0.0) {
                                        Surface(
                                            shape = RoundedCornerShape(7.dp),
                                            color = CashGold.copy(alpha = 0.18f),
                                            border = BorderStroke(1.dp, CashGold.copy(alpha = 0.5f)),
                                            modifier = Modifier.testTag("incoming_dialog_tip_badge")
                                        ) {
                                            Text(
                                                text = "টিপস +€${String.format(Locale.US, "%.2f", order.platformTipsEuro)}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = CashGold,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            // Cash to Collect Summary Pill
                            val cashAccent = if (isBankPaid) SuccessGreen else CashGold
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = cashAccent.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, cashAccent.copy(alpha = 0.45f)),
                                modifier = Modifier.testTag("incoming_dialog_cash_badge")
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text(
                                        text = if (isBankPaid) "অনলাইন পেইড" else "ক্যাশ সংগ্রহ",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = cashAccent,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = if (isBankPaid) "€0.00" else "€${String.format(Locale.US, "%.2f", order.totalBillEuro)}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = Color.DarkGray.copy(alpha = 0.45f))

                        // Distance + Detailed Breakdown Strip inside Main Payout Card
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "রুট: ${String.format(Locale.US, "%.1f", order.distanceKm)} কি.মি. • ~${order.estimatedMinutes} মি.",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BlueAccent
                            )
                            if (detailedPerOrderBreakdown && order.matchedPayoutZoneLabel.isNotBlank()) {
                                Text(
                                    text = "জোন: ${order.matchedPayoutZoneLabel}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = SuccessGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (detailedPerOrderBreakdown &&
                            (order.riderPerKmRateEuro > 0.0 ||
                                order.riderVehicleExtraPerKmEuro > 0.0 ||
                                order.surgeBonusAppliedEuro > 0.0 ||
                                order.badWeatherBonusAppliedEuro > 0.0)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (order.riderPerKmRateEuro > 0.0 || order.riderVehicleExtraPerKmEuro > 0.0) {
                                    val basePerKm = (order.riderPerKmRateEuro - order.riderVehicleExtraPerKmEuro).coerceAtLeast(0.0)
                                    val vehicleLabel = order.riderVehicleCategory.ifBlank { "যানবাহন" }
                                    val kmPart = if (order.riderVehicleExtraPerKmEuro > 0.0) {
                                        "€${String.format(Locale.US, "%.2f", basePerKm)}/কি.মি. + €${String.format(Locale.US, "%.2f", order.riderVehicleExtraPerKmEuro)}/কি.মি. ($vehicleLabel)"
                                    } else {
                                        "€${String.format(Locale.US, "%.2f", order.riderPerKmRateEuro)}/কি.মি."
                                    }
                                    val distNote = if (order.riderIncludedKm > 0.0) {
                                        "বেস €${String.format(Locale.US, "%.2f", order.riderBasePayoutEuro)} + $kmPart (>${String.format(Locale.US, "%.1f", order.riderIncludedKm)} কি.মি.)"
                                    } else {
                                        "বেস €${String.format(Locale.US, "%.2f", order.riderBasePayoutEuro)} + $kmPart"
                                    }
                                    Text(
                                        text = distNote,
                                        fontSize = 10.sp,
                                        color = TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (order.surgeBonusAppliedEuro > 0.0) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = OrangePrimary.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = "+সার্জ €${String.format(Locale.US, "%.2f", order.surgeBonusAppliedEuro)}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = OrangeSecondary,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (order.badWeatherBonusAppliedEuro > 0.0) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = BlueAccent.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = "+আবহাওয়া €${String.format(Locale.US, "%.2f", order.badWeatherBonusAppliedEuro)}",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = BlueAccent,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Focused Route & Distance Map Preview (no duplicate payout or pin overlays)
                if (showInAppNavigation) {
                    DeliveryRouteMapView(
                        order = order,
                        isNavigationToCustomer = false,
                        showExternalNavButton = true,
                        animatePulse = !isAccepting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
                    )
                }

                // 4. Clean Pickup, Drop-off & Contact Details Card
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = DarkSurface,
                    border = BorderStroke(1.dp, Color(0xFF2A3242))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Pickup Details
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(OrangePrimary.copy(alpha = 0.2f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Storefront,
                                    contentDescription = "পিকআপ ঠিকানা",
                                    tint = OrangePrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "পিকআপ • ${order.restaurantName}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (order.restaurantAddress.isNotBlank()) {
                                    Text(
                                        text = order.restaurantAddress,
                                        fontSize = 11.sp,
                                        color = TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (order.restaurantPhone.isNotBlank()) {
                                    Text(
                                        text = "ফোন: ${order.restaurantPhone}",
                                        fontSize = 11.sp,
                                        color = BlueAccent,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = Color.DarkGray.copy(alpha = 0.45f))

                        // Drop-off Details
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(SuccessGreen.copy(alpha = 0.2f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = "ডেলিভারি ঠিকানা",
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ডেলিভারি • ${order.customerName}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (order.customerAddress.isNotBlank()) {
                                    Text(
                                        text = order.customerAddress,
                                        fontSize = 11.sp,
                                        color = TextSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (order.customerPhone.isNotBlank()) {
                                    Text(
                                        text = if (showCustomerPhoneNumber) {
                                            "ফোন: ${order.customerPhone}"
                                        } else {
                                            "ফোন: গ্রহণ করলে দেখা যাবে"
                                        },
                                        fontSize = 11.sp,
                                        color = if (showCustomerPhoneNumber) BlueAccent else TextSecondary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                if (order.customerNote.isNotBlank()) {
                                    Text(
                                        text = "নোট: ${order.customerNote}",
                                        fontSize = 11.sp,
                                        color = CashGold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (order.itemsSummary.isNotBlank()) {
                            HorizontalDivider(color = Color.DarkGray.copy(alpha = 0.45f))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Fastfood,
                                    contentDescription = "অর্ডার আইটেম",
                                    tint = OrangeSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = order.itemsSummary,
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (!allowSelfAcceptReject) {
                    Text(
                        text = "অ্যাডমিন সেটিংস অনুযায়ী এই অর্ডার সরাসরি গ্রহণ করতে হবে",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OrangeSecondary
                    )
                }

                // 5. Consistent Action Buttons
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
                                .testTag("btn_decline_order"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed)
                        ) {
                            Text(
                                text = "পাস করুন",
                                color = ErrorRed,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    Button(
                        onClick = onAccept,
                        enabled = !isAccepting,
                        modifier = Modifier
                            .weight(1.6f)
                            .height(48.dp)
                            .testTag("btn_accept_order"),
                        shape = RoundedCornerShape(12.dp),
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
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (allowSelfAcceptReject) "গ্রহণ করুন" else "নিশ্চিত করুন",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

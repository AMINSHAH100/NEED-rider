package com.example.ui.components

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DeliveredOrderHistoryItem
import com.example.data.IncomeReportPeriod
import com.example.data.PeriodBreakdownRow
import com.example.data.RiderIncomeReport
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun IncomeReportDialog(
    selectedPeriod: IncomeReportPeriod,
    report: RiderIncomeReport?,
    isLoading: Boolean,
    errorMessage: String?,
    showDeliveryManTips: Boolean = true,
    onSelectPeriod: (IncomeReportPeriod) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .widthIn(max = 560.dp)
                .testTag("income_report_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkSurface,
            border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DarkCard)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(OrangePrimary.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (selectedPeriod) {
                                IncomeReportPeriod.DAILY -> Icons.Default.Today
                                IncomeReportPeriod.MONTHLY -> Icons.Default.CalendarMonth
                                IncomeReportPeriod.YEARLY -> Icons.Default.BarChart
                            },
                            contentDescription = "রিপোর্ট",
                            tint = OrangePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (selectedPeriod) {
                                IncomeReportPeriod.DAILY -> "দৈনিক ইনকাম"
                                IncomeReportPeriod.MONTHLY -> "মাসিক রিপোর্ট"
                                IncomeReportPeriod.YEARLY -> "বার্ষিক রিপোর্ট"
                            },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = report?.periodTitle ?: "রিয়েল অর্ডার ডাটা থেকে গণনা",
                            fontSize = 11.sp,
                            color = OrangeSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_refresh_income_report")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = OrangePrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "রিপোর্ট রিফ্রেশ",
                                tint = BlueAccent
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_income_report")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "বন্ধ করুন",
                            tint = Color.LightGray
                        )
                    }
                }

                // Period Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeriodFilterTab(
                        label = "দৈনিক",
                        selected = selectedPeriod == IncomeReportPeriod.DAILY,
                        onClick = { onSelectPeriod(IncomeReportPeriod.DAILY) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_report_daily")
                    )
                    PeriodFilterTab(
                        label = "মাসিক",
                        selected = selectedPeriod == IncomeReportPeriod.MONTHLY,
                        onClick = { onSelectPeriod(IncomeReportPeriod.MONTHLY) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_report_monthly")
                    )
                    PeriodFilterTab(
                        label = "বার্ষিক",
                        selected = selectedPeriod == IncomeReportPeriod.YEARLY,
                        onClick = { onSelectPeriod(IncomeReportPeriod.YEARLY) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tab_report_yearly")
                    )
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!errorMessage.isNullOrBlank()) {
                        Card(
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
                                    text = errorMessage,
                                    fontSize = 12.sp,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onRefresh) {
                                    Text("আবার চেষ্টা", color = OrangePrimary, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    if (isLoading && report == null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = OrangePrimary)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "ফায়ারস্টোর থেকে ডেলিভারি ও আয়ের হিসাব লোড হচ্ছে...",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    } else if (report != null) {
                        // Hero Earnings Summary Card
                        Card(
                            colors = CardDefaults.cardColors(containerColor = DarkCard),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.35f))
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "মোট নিট আয়",
                                            fontSize = 12.sp,
                                            color = TextSecondary
                                        )
                                        Text(
                                            text = "€${String.format(Locale.US, "%.2f", report.totalEarningsEuro)}",
                                            fontSize = 30.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = OrangePrimary
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = SuccessGreen.copy(alpha = 0.16f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            horizontalAlignment = Alignment.End
                                        ) {
                                            Text(
                                                text = "${report.totalDeliveries} টি",
                                                fontSize = 18.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = SuccessGreen
                                            )
                                            Text(
                                                text = "সম্পন্ন ডেলিভারি",
                                                fontSize = 10.sp,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    color = Color.DarkGray.copy(alpha = 0.5f)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ReportMetricChip(
                                        label = "গড় আয়/অর্ডার",
                                        value = "€${String.format(Locale.US, "%.2f", report.avgPerDeliveryEuro)}",
                                        tint = OrangeSecondary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ReportMetricChip(
                                        label = "মোট দূরত্ব",
                                        value = "${String.format(Locale.US, "%.1f", report.totalDistanceKm)} কি.মি.",
                                        tint = BlueAccent,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ReportMetricChip(
                                        label = "COD সংগ্রহ",
                                        value = "€${String.format(Locale.US, "%.2f", report.totalCodCollectedEuro)}",
                                        tint = CashGold,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (showDeliveryManTips && report.totalTipsEuro > 0.0) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = CashGold.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, CashGold.copy(alpha = 0.4f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("income_report_tips_chip")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 7.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "কাস্টমার টিপস (Delivery Man Tips)",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextSecondary
                                            )
                                            Text(
                                                text = "€${String.format(Locale.US, "%.2f", report.totalTipsEuro)}",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = CashGold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Period Breakdown Section
                        if (report.breakdown.isNotEmpty()) {
                            val maxEarning = report.breakdown.maxOf { it.earningsEuro }.coerceAtLeast(1.0)
                            Card(
                                colors = CardDefaults.cardColors(containerColor = DarkCard),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = when (selectedPeriod) {
                                            IncomeReportPeriod.DAILY -> "গত ৭ দিনের দৈনিক তুলনা"
                                            IncomeReportPeriod.MONTHLY -> "এই মাসের সাপ্তাহিক বিভাজন"
                                            IncomeReportPeriod.YEARLY -> "এই বছরের মাসিক বিভাজন"
                                        },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    report.breakdown.forEach { row ->
                                        BreakdownProgressItem(
                                            row = row,
                                            maxEarnings = maxEarning,
                                            showDeliveryManTips = showDeliveryManTips
                                        )
                                    }
                                }
                            }
                        }

                        // Real Delivered Orders List
                        Card(
                            colors = CardDefaults.cardColors(containerColor = DarkCard),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "সম্পন্ন অর্ডার তালিকা",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "${report.recentOrders.size} টি",
                                        fontSize = 12.sp,
                                        color = OrangeSecondary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                if (report.recentOrders.isEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ReceiptLong,
                                            contentDescription = null,
                                            tint = Color.Gray,
                                            modifier = Modifier.size(34.dp)
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "এই সময়কালে কোনো সম্পন্ন ডেলিভারি অর্ডার পাওয়া যায়নি",
                                            fontSize = 12.sp,
                                            color = TextSecondary,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                } else {
                                    report.recentOrders.forEach { item ->
                                        DeliveredOrderRow(
                                            item = item,
                                            showDeliveryManTips = showDeliveryManTips
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun PeriodFilterTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) OrangePrimary else DarkCard,
        border = if (selected) null else BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.6f)),
        modifier = modifier
            .defaultMinSize(minHeight = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.White else TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ReportMetricChip(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = DarkSurface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BreakdownProgressItem(
    row: PeriodBreakdownRow,
    maxEarnings: Double,
    showDeliveryManTips: Boolean = true
) {
    val progress = (row.earningsEuro / maxEarnings).toFloat().coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = row.label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            val tipSummary = if (showDeliveryManTips && row.tipsEuro > 0.0) {
                " • টিপস €${String.format(Locale.US, "%.2f", row.tipsEuro)}"
            } else {
                ""
            }
            Text(
                text = "${row.deliveriesCount} টি • ${String.format(Locale.US, "%.1f", row.distanceKm)} km$tipSummary",
                fontSize = 11.sp,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "€${String.format(Locale.US, "%.2f", row.earningsEuro)}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (row.earningsEuro > 0.0) OrangePrimary else TextSecondary
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            color = if (row.earningsEuro > 0.0) OrangePrimary else Color.DarkGray,
            trackColor = DarkSurface
        )
    }
}

@Composable
private fun DeliveredOrderRow(
    item: DeliveredOrderHistoryItem,
    showDeliveryManTips: Boolean = true
) {
    val dateFormat = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
    val formattedDate = if (item.deliveredAtMillis > 0L) {
        dateFormat.format(Date(item.deliveredAtMillis))
    } else {
        "তারিখ অজানা"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = DarkSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.orderNumber.ifBlank { "#${item.orderId.take(6).uppercase()}" },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (item.isCod) CashGold.copy(alpha = 0.18f) else SuccessGreen.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = if (item.isCod) "COD" else "Online",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (item.isCod) CashGold else SuccessGreen,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${item.restaurantName.ifBlank { "Restaurant" }} → ${item.customerName.ifBlank { "Customer" }}",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$formattedDate • ${String.format(Locale.US, "%.1f", item.distanceKm)} কি.মি.",
                    fontSize = 10.sp,
                    color = Color.Gray
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "+€${String.format(Locale.US, "%.2f", item.earningsEuro)}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SuccessGreen
                )
                if (showDeliveryManTips && item.deliveryManTipsEuro > 0.0) {
                    Text(
                        text = "টিপস €${String.format(Locale.US, "%.2f", item.deliveryManTipsEuro)}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CashGold,
                        modifier = Modifier.testTag("history_order_tip_${item.orderId}")
                    )
                }
                if (item.isCod && item.codAmountEuro > 0.0) {
                    Text(
                        text = "COD €${String.format(Locale.US, "%.2f", item.codAmountEuro)}",
                        fontSize = 10.sp,
                        color = CashGold
                    )
                }
            }
        }
    }
}

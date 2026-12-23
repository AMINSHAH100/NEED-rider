package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.BusyZoneDemandItem
import com.example.data.ShiftSlotItem
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun ShiftBookingDialog(
    shifts: List<ShiftSlotItem>,
    updatingShiftId: String?,
    onToggleShiftBooking: (ShiftSlotItem) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f)
                .testTag("shift_booking_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(BlueAccent.copy(alpha = 0.2f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.EventAvailable,
                                contentDescription = "Shift Slots",
                                tint = BlueAccent
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "শিফট স্লট বুকিং (Shifts)",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Text(
                                text = "অ্যাডমিন অনুমোদিত লাইভ শিফট স্লট",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_shift_dialog")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = TextSecondary)
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = DarkCard)

                if (shifts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "এই মুহূর্তে কোনো শিফট স্লট প্রকাশিত হয়নি",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "অ্যাডমিন প্যানেল থেকে নতুন শিফট যোগ করলে এখানে দেখাবে।",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(shifts, key = { it.id }) { slot ->
                            val isUpdating = updatingShiftId == slot.id
                            val borderColor = when {
                                slot.isBookedByMe -> SuccessGreen
                                slot.isFull -> Color.DarkGray
                                else -> BlueAccent.copy(alpha = 0.45f)
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = DarkCard,
                                border = BorderStroke(1.dp, borderColor),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("shift_slot_card_${slot.id}")
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = slot.title.ifBlank { "Delivery Shift" },
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                            val timeWindow = listOf(slot.dateLabel, "${slot.startTime} - ${slot.endTime}")
                                                .filter { it.isNotBlank() && it != " - " }
                                                .joinToString(" • ")
                                            if (timeWindow.isNotBlank()) {
                                                Text(
                                                    text = timeWindow,
                                                    fontSize = 12.sp,
                                                    color = OrangeSecondary,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }

                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (slot.isBookedByMe) SuccessGreen.copy(alpha = 0.2f) else DarkSurface
                                        ) {
                                            Text(
                                                text = "${slot.bookedCount}/${slot.capacity}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (slot.isBookedByMe) SuccessGreen else TextSecondary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    if (slot.zoneName.isNotBlank() || slot.bonusNote.isNotBlank()) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = listOfNotNull(
                                                slot.zoneName.takeIf { it.isNotBlank() }?.let { "জোন: $it" },
                                                slot.bonusNote.takeIf { it.isNotBlank() }
                                            ).joinToString(" • "),
                                            fontSize = 11.sp,
                                            color = TextSecondary
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    Button(
                                        onClick = { onToggleShiftBooking(slot) },
                                        enabled = !isUpdating && (!slot.isFull || slot.isBookedByMe),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("btn_toggle_shift_${slot.id}"),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = when {
                                                slot.isBookedByMe -> Color(0xFF4A1515)
                                                slot.isFull -> Color.DarkGray
                                                else -> BlueAccent
                                            }
                                        )
                                    ) {
                                        if (isUpdating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = Color.White
                                            )
                                        } else {
                                            Text(
                                                text = when {
                                                    slot.isBookedByMe -> "বুকিং বাতিল করুন (Booked)"
                                                    slot.isFull -> "স্লট পূর্ণ (Full)"
                                                    else -> "শিফট বুক করুন (${slot.spotsLeft} বাকি)"
                                                },
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BusyZoneHeatmapDialog(
    zones: List<BusyZoneDemandItem>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f)
                .testTag("busy_zone_heatmap_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkBackground,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .background(OrangePrimary.copy(alpha = 0.2f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocalFireDepartment,
                                contentDescription = "Busy Zone Heatmap",
                                tint = OrangePrimary
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "ব্যস্ত জোন ডিমান্ড হিটম্যাপ",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Text(
                                text = "লাইভ অর্ডার ও রাইডার চাপ অনুযায়ী জোন তালিকা",
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_heatmap_dialog")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = TextSecondary)
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = DarkCard)

                if (zones.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Map,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "এই মুহূর্তে কোনো জোন ডেটা পাওয়া যায়নি",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(zones, key = { it.id }) { zone ->
                            val level = zone.demandLevel.uppercase()
                            val (levelLabel, levelColor) = when (level) {
                                "HIGH" -> "HIGH DEMAND 🔥" to ErrorRed
                                "MEDIUM" -> "MEDIUM DEMAND" to OrangePrimary
                                else -> "NORMAL" to SuccessGreen
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = DarkCard,
                                border = BorderStroke(1.dp, levelColor.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("heatmap_zone_${zone.id}")
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = zone.zoneName,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = levelColor.copy(alpha = 0.2f)
                                        ) {
                                            Text(
                                                text = levelLabel,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = levelColor,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = "অর্ডার: ${zone.activeOrdersCount}",
                                            fontSize = 12.sp,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "পেন্ডিং ডিসপ্যাচ: ${zone.pendingDispatchCount}",
                                            fontSize = 12.sp,
                                            color = OrangeSecondary
                                        )
                                        Text(
                                            text = "অনলাইন রাইডার: ${zone.activeRidersCount}",
                                            fontSize = 12.sp,
                                            color = BlueAccent
                                        )
                                    }

                                    if (zone.surgeBonusEuro > 0.0) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = "⚡ সক্রিয় সার্জ বোনাস: +€${String.format(Locale.US, "%.2f", zone.surgeBonusEuro)}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = OrangeSecondary
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))

                                    OutlinedButton(
                                        onClick = {
                                            val geoUri = Uri.parse(
                                                "geo:${zone.latitude},${zone.longitude}?q=${zone.latitude},${zone.longitude}(${Uri.encode(zone.zoneName)})"
                                            )
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, geoUri))
                                            }.onFailure {
                                                Toast.makeText(context, "ম্যাপ অ্যাপ খোলা যায়নি", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.6f))
                                    ) {
                                        Icon(Icons.Default.Map, contentDescription = null, tint = BlueAccent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("ম্যাপে জোন দেখুন", color = BlueAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

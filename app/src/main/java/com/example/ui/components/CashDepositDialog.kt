package com.example.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.CashDepositRequest
import com.example.data.RiderProfile
import com.example.ui.theme.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CashDepositDialog(
    profile: RiderProfile,
    depositRequests: List<CashDepositRequest>,
    isSubmitting: Boolean,
    errorMessage: String?,
    successMessage: String?,
    onClearMessages: () -> Unit,
    onSubmitDeposit: (amountEuro: Double, slipUriString: String?, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    val availableCash = profile.cashInHand.coerceAtLeast(0.0)
    val pendingDeposits = remember(depositRequests) { depositRequests.filter { it.isPending } }
    val pendingTotalEuro = remember(pendingDeposits) { pendingDeposits.sumOf { it.amount } }
    val approvedTotalEuro = remember(depositRequests) {
        depositRequests.filter { it.isApprovedOrCollected }.sumOf { it.amount }
    }
    val suggestedAmount = remember(availableCash, pendingTotalEuro) {
        val remaining = (availableCash - pendingTotalEuro).coerceAtLeast(0.0)
        if (remaining > 0.0) remaining else availableCash
    }

    var amountText by remember(availableCash) {
        mutableStateOf(
            if (suggestedAmount > 0.0) String.format(Locale.US, "%.2f", suggestedAmount) else ""
        )
    }
    var referenceNote by remember { mutableStateOf("") }
    var selectedSlipUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var fullScreenSlipSource by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(successMessage) {
        if (!successMessage.isNullOrBlank()) {
            selectedSlipUri = null
            referenceNote = ""
        }
    }

    val takeSlipPictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            selectedSlipUri = uri
            onClearMessages()
        }
        pendingCameraUri = null
    }

    fun launchCameraForSlip() {
        try {
            val file = File(context.cacheDir, "cash_slip_${System.currentTimeMillis()}.jpg")
            val uri = createFileProviderUri(context, file)
            pendingCameraUri = uri
            takeSlipPictureLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(context, "ক্যামেরা খোলা যায়নি: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraForSlip()
        } else {
            Toast.makeText(context, "স্লিপের ছবি তুলতে ক্যামেরা পারমিশন প্রয়োজন।", Toast.LENGTH_SHORT).show()
        }
    }

    val slipGalleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedSlipUri = uri
            onClearMessages()
        }
    }

    val parsedAmount = amountText.trim().replace(",", ".").toDoubleOrNull()
    val isAmountPositive = parsedAmount != null && parsedAmount > 0.0
    val exceedsCashInHand = parsedAmount != null && parsedAmount > availableCash + 0.009
    val hasSlipOrNote = selectedSlipUri != null || referenceNote.trim().isNotBlank()
    val canSubmit = !isSubmitting && availableCash > 0.0 && isAmountPositive && !exceedsCashInHand && hasSlipOrNote

    fullScreenSlipSource?.let { slipSrc ->
        Dialog(
            onDismissRequest = { fullScreenSlipSource = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .widthIn(max = 560.dp),
                shape = RoundedCornerShape(18.dp),
                color = DarkSurface,
                border = BorderStroke(1.dp, Color.DarkGray)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "পেমেন্ট স্লিপ প্রিভিউ",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        IconButton(
                            onClick = { fullScreenSlipSource = null },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.White)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    SlipImageRenderer(
                        source = slipSrc,
                        contentDescription = "পেমেন্ট স্লিপ",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 240.dp, max = 440.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(DarkCard)
                    )
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .widthIn(max = 600.dp)
                .testTag("cash_deposit_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkSurface,
            border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(BlueAccent.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = "ক্যাশ ওয়ালেট",
                            tint = BlueAccent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Send Cash to Admin",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Text(
                            text = "ক্যাশ ইন হ্যান্ড ও ডিপোজিট রিকোয়েস্ট",
                            fontSize = 11.sp,
                            color = OrangeSecondary
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_cash_deposit")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.LightGray)
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Balance & Auto-filled Rider Info Card
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.45f)),
                        color = DarkCard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_cash_wallet_summary")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color(0xFF15253B),
                                            Color(0xFF1A1E29)
                                        )
                                    )
                                )
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "বর্তমান ক্যাশ ইন হ্যান্ড (Cash in Hand)",
                                        fontSize = 11.sp,
                                        color = TextSecondary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "€${String.format(Locale.US, "%.2f", availableCash)}",
                                        fontSize = 30.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (availableCash > 0.0) CashGold else SuccessGreen,
                                        modifier = Modifier.testTag("txt_wallet_cash_in_hand")
                                    )
                                }

                                if (pendingTotalEuro > 0.0) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = PendingYellow.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, PendingYellow.copy(alpha = 0.55f))
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalAlignment = Alignment.End
                                        ) {
                                            Text(
                                                text = "পেন্ডিং ডিপোজিট",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = PendingYellow
                                            )
                                            Text(
                                                text = "€${String.format(Locale.US, "%.2f", pendingTotalEuro)}",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = PendingYellow
                                            )
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                            // Auto-filled Rider Info Row
                            val displayName = buildString {
                                append(profile.fullName.ifBlank { profile.effectiveUsernameOrName })
                                val handle = profile.username.trim()
                                if (handle.isNotBlank() && !handle.equals(profile.fullName.trim(), ignoreCase = true)) {
                                    append(" ($handle)")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = DarkSurface.copy(alpha = 0.8f),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                        Text("রাইডার নাম / ইউজারনেম", fontSize = 9.sp, color = TextSecondary)
                                        Text(
                                            text = displayName,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = DarkSurface.copy(alpha = 0.8f),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            val idToCopy = profile.riderId.ifBlank { profile.authUid }
                                            if (idToCopy.isNotBlank()) {
                                                clipboard?.setPrimaryClip(ClipData.newPlainText("Rider ID", idToCopy))
                                                Toast.makeText(context, "রাইডার আইডি কপি করা হয়েছে", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                                        Text("রাইডার আইডি (Rider ID)", fontSize = 9.sp, color = TextSecondary)
                                        Text(
                                            text = profile.riderId.ifBlank { profile.authUid },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = OrangeSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (approvedTotalEuro > 0.0) {
                                Text(
                                    text = "মোট অ্যাডমিন অনুমোদিত / সংগৃহীত: €${String.format(Locale.US, "%.2f", approvedTotalEuro)}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SuccessGreen
                                )
                            }
                        }
                    }

                    // Alerts
                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ErrorRed.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = errorMessage,
                                    fontSize = 12.sp,
                                    color = Color(0xFFFF8A80),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (!successMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SuccessGreen.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("banner_cash_deposit_success")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = successMessage,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SuccessGreen,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Request Form Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = DarkCard,
                        border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "নতুন ক্যাশ ডিপোজিট রিকোয়েস্ট",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )

                            OutlinedTextField(
                                value = amountText,
                                onValueChange = { raw ->
                                    val filtered = raw.replace(",", ".").filter { it.isDigit() || it == '.' }
                                    val dotCount = filtered.count { it == '.' }
                                    if (dotCount <= 1) {
                                        amountText = filtered
                                        onClearMessages()
                                    }
                                },
                                enabled = !isSubmitting && availableCash > 0.0,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                label = { Text("জমার পরিমাণ (€)", fontSize = 12.sp) },
                                placeholder = { Text("উদাহরণ: 100.00", fontSize = 12.sp) },
                                leadingIcon = {
                                    Icon(Icons.Default.Euro, contentDescription = null, tint = CashGold)
                                },
                                isError = exceedsCashInHand || (amountText.isNotBlank() && !isAmountPositive),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_cash_deposit_amount")
                            )

                            if (exceedsCashInHand) {
                                Text(
                                    text = "পরিমাণ আপনার ক্যাশ ইন হ্যান্ড (€${String.format(Locale.US, "%.2f", availableCash)})-এর চেয়ে বেশি হতে পারবে না।",
                                    fontSize = 11.sp,
                                    color = Color(0xFFFF8A80)
                                )
                            } else if (amountText.isNotBlank() && !isAmountPositive) {
                                Text(
                                    text = "জমার পরিমাণ অবশ্যই €0.00-এর বেশি হতে হবে।",
                                    fontSize = 11.sp,
                                    color = Color(0xFFFF8A80)
                                )
                            }

                            if (availableCash > 0.0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val halfCash = ((availableCash * 0.5) * 100.0).toInt() / 100.0
                                    OutlinedButton(
                                        onClick = {
                                            amountText = String.format(Locale.US, "%.2f", availableCash)
                                            onClearMessages()
                                        },
                                        enabled = !isSubmitting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.6f))
                                    ) {
                                        Text(
                                            text = "সব €${String.format(Locale.US, "%.2f", availableCash)}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = OrangeSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            amountText = String.format(Locale.US, "%.2f", halfCash)
                                            onClearMessages()
                                        },
                                        enabled = !isSubmitting && halfCash > 0.0,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.5f))
                                    ) {
                                        Text(
                                            text = "৫০% (€${String.format(Locale.US, "%.2f", halfCash)})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = BlueAccent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SuccessGreen.copy(alpha = 0.12f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "আপনার ক্যাশ ইন হ্যান্ড বর্তমানে €0.00। নতুন COD অর্ডার ডেলিভারির পর ক্যাশ জমা দিতে পারবেন।",
                                        fontSize = 11.sp,
                                        color = SuccessGreen,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            HorizontalDivider(color = Color.DarkGray.copy(alpha = 0.4f))

                            Text(
                                text = "পেমেন্ট স্লিপ ছবি অথবা রেফারেন্স নোট",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )

                            if (selectedSlipUri != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DarkSurface)
                                        .testTag("cash_slip_preview_box")
                                ) {
                                    AsyncImage(
                                        model = selectedSlipUri,
                                        contentDescription = "পেমেন্ট স্লিপ প্রিভিউ",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = SuccessGreen.copy(alpha = 0.85f),
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(8.dp)
                                    ) {
                                        Text(
                                            text = "স্লিপ যুক্ত হয়েছে",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { if (!isSubmitting) selectedSlipUri = null },
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(38.dp)
                                            .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                                            .testTag("btn_remove_cash_slip")
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "স্লিপ সরান", tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val hasCam = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (hasCam) {
                                                launchCameraForSlip()
                                            } else {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        },
                                        enabled = !isSubmitting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("btn_cash_slip_camera"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.7f))
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(17.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("ক্যামেরা স্লিপ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            slipGalleryPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        enabled = !isSubmitting,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("btn_cash_slip_gallery"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.7f))
                                    ) {
                                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = BlueAccent, modifier = Modifier.size(17.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("গ্যালারি", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = referenceNote,
                                onValueChange = {
                                    referenceNote = it
                                    onClearMessages()
                                },
                                enabled = !isSubmitting,
                                label = { Text("পেমেন্ট / ব্যাংক / রিসিট রেফারেন্স নোট", fontSize = 12.sp) },
                                placeholder = { Text("যেমন: Bonifico CRO 12345 / Postepay / Contanti", fontSize = 11.sp) },
                                maxLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_cash_deposit_note")
                            )

                            if (!hasSlipOrNote && availableCash > 0.0) {
                                Text(
                                    text = "* অনুগ্রহ করে পেমেন্ট স্লিপের ছবি আপলোড করুন অথবা ব্যাংক/রিসিট রেফারেন্স নোট লিখুন।",
                                    fontSize = 10.sp,
                                    color = OrangeSecondary
                                )
                            }

                            Button(
                                onClick = {
                                    val amt = parsedAmount ?: 0.0
                                    onSubmitDeposit(amt, selectedSlipUri?.toString(), referenceNote)
                                },
                                enabled = canSubmit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("btn_submit_cash_deposit"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OrangePrimary,
                                    disabledContainerColor = Color.DarkGray.copy(alpha = 0.55f)
                                )
                            ) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.2.dp,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "স্লিপ আপলোড ও জমা হচ্ছে...",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                } else {
                                    Icon(Icons.Default.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "অ্যাডমিনকে ক্যাশ পাঠান (Submit)",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }

                    // Pending & Deposit Request History Section
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ডিপোজিট রিকোয়েস্ট স্ট্যাটাস ও হিস্ট্রি",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = DarkCard
                        ) {
                            Text(
                                text = "${depositRequests.size} টি",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = OrangeSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (depositRequests.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = DarkCard,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("empty_cash_deposit_history")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ReceiptLong,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "এখনো কোনো ক্যাশ ডিপোজিট রিকোয়েস্ট নেই",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = "উপরের ফর্ম থেকে স্লিপ বা নোট দিয়ে ক্যাশ জমা পাঠালে তার পেন্ডিং ও অনুমোদন স্ট্যাটাস এখানে দেখা যাবে।",
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    } else {
                        depositRequests.forEach { req ->
                            CashDepositHistoryItemCard(
                                request = req,
                                onViewSlip = { src -> fullScreenSlipSource = src }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun CashDepositHistoryItemCard(
    request: CashDepositRequest,
    onViewSlip: (String) -> Unit
) {
    val (statusLabel, statusColor) = when {
        request.isApprovedOrCollected -> "সংগৃহীত / অনুমোদিত" to SuccessGreen
        request.isRejected -> "প্রত্যাখ্যাত / বাতিল" to ErrorRed
        else -> "পেন্ডিং (Admin Approval)" to PendingYellow
    }
    val dateLabel = remember(request.createdAtMillis) {
        if (request.createdAtMillis > 0L) {
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(request.createdAtMillis))
        } else {
            "সদ্য পাঠানো"
        }
    }
    val slipSource = request.displaySlipSource

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = DarkCard,
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cash_deposit_history_item_${request.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "€${String.format(Locale.US, "%.2f", request.amount)}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = statusLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Text(
                    text = dateLabel,
                    fontSize = 10.sp,
                    color = TextSecondary
                )
            }

            if (request.note.isNotBlank()) {
                Text(
                    text = "নোট: ${request.note}",
                    fontSize = 12.sp,
                    color = Color.LightGray
                )
            }

            if (request.adminNote.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "অ্যাডমিন নোট: ${request.adminNote}",
                        fontSize = 11.sp,
                        color = statusColor,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            if (slipSource.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DarkSurface)
                        .clickable { onViewSlip(slipSource) }
                        .padding(8.dp)
                ) {
                    SlipImageRenderer(
                        source = slipSource,
                        contentDescription = "ডিপোজিট স্লিপ",
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.3f))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "পেমেন্ট স্লিপ সংযুক্ত আছে",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BlueAccent
                        )
                        Text(
                            text = "বড় করে দেখতে ট্যাপ করুন",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                    Icon(Icons.Default.ZoomIn, contentDescription = "প্রিভিউ", tint = BlueAccent, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun SlipImageRenderer(
    source: String,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    if (source.startsWith("data:image", ignoreCase = true)) {
        val bitmap = remember(source) {
            runCatching {
                val base64Part = source.substringAfter(",", "")
                val decoded = Base64.decode(base64Part, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
            }.getOrNull()
        }
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        } else {
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Receipt, contentDescription = contentDescription, tint = TextSecondary)
            }
        }
    } else {
        AsyncImage(
            model = source,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

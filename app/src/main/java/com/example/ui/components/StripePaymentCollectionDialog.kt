package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.StripeCollectionMethod
import com.example.data.StripeCollectionPhase
import com.example.data.StripePaymentSessionState
import com.example.data.StripePublicConfig
import com.example.data.StripeTerminalBridge
import com.example.ui.theme.*
import com.example.util.QrCodeGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StripePaymentCollectionDialog(
    session: StripePaymentSessionState,
    stripeConfig: StripePublicConfig,
    onSelectMethod: (StripeCollectionMethod) -> Unit,
    onRegenerateQrLink: () -> Unit,
    onRetryTerminal: (Boolean) -> Unit,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var qrBitmap by remember(session.paymentUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }

    LaunchedEffect(session.paymentUrl) {
        qrBitmap = if (session.paymentUrl.startsWith("https://", ignoreCase = true)) {
            withContext(Dispatchers.Default) {
                QrCodeGenerator.generateQrBitmap(session.paymentUrl, sizePx = 560)
            }
        } else {
            null
        }
    }

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        onRefreshCapabilities()
        if (grants.values.all { it }) {
            onRetryTerminal(true)
        } else {
            Toast.makeText(
                context,
                "ব্লুটুথ স্মার্ট রিডারের জন্য ব্লুটুথ পারমিশন প্রয়োজন।",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 540.dp)
                .testTag("stripe_payment_collection_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkSurface,
            border = BorderStroke(
                1.dp,
                if (session.isPaid) SuccessGreen.copy(alpha = 0.7f) else BlueAccent.copy(alpha = 0.5f)
            )
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header (strictly Rider-safe — no Stripe dashboard/payout/refund controls)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(
                                (if (session.isPaid) SuccessGreen else BlueAccent).copy(alpha = 0.2f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (session.isPaid) Icons.Default.Verified else Icons.Default.CreditCard,
                            contentDescription = "Stripe পেমেন্ট সংগ্রহ",
                            tint = if (session.isPaid) SuccessGreen else BlueAccent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (session.isPaid) "Stripe পেমেন্ট সম্পন্ন" else "Stripe ডিজিটাল পেমেন্ট নিন",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${session.orderNumber.ifBlank { session.orderId }} • €${String.format(Locale.US, "%.2f", session.amountEuro)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (session.isPaid) SuccessGreen else OrangeSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_stripe_dialog")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "বন্ধ করুন",
                            tint = Color.LightGray,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Live Webhook Sync Status Pill
                val statusAccent = when {
                    session.isPaid -> SuccessGreen
                    session.phase == StripeCollectionPhase.ERROR -> ErrorRed
                    else -> BlueAccent
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusAccent.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stripe_live_status_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                session.isPaid -> Icons.Default.CheckCircle
                                session.phase == StripeCollectionPhase.ERROR -> Icons.Default.WarningAmber
                                else -> Icons.Default.Sync
                            },
                            contentDescription = "লাইভ ওয়েবহুক স্ট্যাটাস",
                            tint = statusAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        val isTerminalRunning = !session.isPaid && (
                            session.phase == StripeCollectionPhase.CHECKING_HARDWARE ||
                                session.phase == StripeCollectionPhase.DISCOVERING_READER ||
                                session.phase == StripeCollectionPhase.WAITING_FOR_TAP ||
                                session.phase == StripeCollectionPhase.PROCESSING_TERMINAL
                            )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = when {
                                    session.isPaid -> "অর্ডার স্ট্যাটাস: Paid (রিয়েল-টাইম সিঙ্ক সম্পন্ন)"
                                    session.phase == StripeCollectionPhase.ERROR -> "সংযোগ বা হার্ডওয়্যার নির্দেশনা"
                                    isTerminalRunning && session.statusMessage.isNotBlank() -> session.statusMessage
                                    else -> "রিয়েল-টাইম ওয়েবহুক সিঙ্ক সক্রিয় (অপেক্ষমাণ)"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = statusAccent
                            )
                            val detailText = when {
                                !session.errorMessage.isNullOrBlank() -> session.errorMessage
                                isTerminalRunning -> "রিয়েল-টাইম ওয়েবহুক সিঙ্ক সক্রিয়"
                                else -> session.statusMessage
                            }
                            if (detailText.isNotBlank()) {
                                Text(
                                    text = detailText,
                                    fontSize = 11.sp,
                                    color = if (session.phase == StripeCollectionPhase.ERROR) Color.White else Color.LightGray,
                                    lineHeight = 15.sp
                                )
                            }
                            if (isTerminalRunning) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = statusAccent,
                                    trackColor = statusAccent.copy(alpha = 0.2f)
                                )
                            }
                        }
                    }
                }

                if (session.isPaid) {
                    // Paid Success State
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = SuccessGreen.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stripe_paid_confirmation_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Verified,
                                contentDescription = "Stripe Paid",
                                tint = SuccessGreen,
                                modifier = Modifier.size(54.dp)
                            )
                            Text(
                                text = "€${String.format(Locale.US, "%.2f", session.amountEuro)} পেমেন্ট সফল!",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                            Text(
                                text = "Customer, Restaurant এবং Admin ড্যাশবোর্ডে 'Paid' হিসেবে আপডেট ও একাউন্টিং রেকর্ড হয়েছে।",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = DarkCard
                            ) {
                                Text(
                                    text = "চ্যানেল: ${session.paidChannel.ifBlank { "STRIPE" }} • ক্যাশ সংগ্রহ: €0.00",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                            val refId = session.paymentIntentId.ifBlank { session.sessionId }
                            if (refId.isNotBlank()) {
                                Text(
                                    text = "রেফারেন্স: ${refId.take(24)}",
                                    fontSize = 10.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_stripe_paid_done"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("ঠিক আছে — ডেলিভারিতে ফিরুন", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                } else {
                    // Collection Method Selector Tabs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isQrSelected = session.activeMethod == StripeCollectionMethod.PAYMENT_LINK_QR
                        val isTerminalSelected = !isQrSelected

                        FilledTonalButton(
                            onClick = { onSelectMethod(StripeCollectionMethod.PAYMENT_LINK_QR) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("tab_stripe_qr"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isQrSelected) BlueAccent else DarkCard,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "QR ও লিংক",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (stripeConfig.tapToPayEnabled || stripeConfig.bluetoothReaderEnabled) {
                            FilledTonalButton(
                                onClick = {
                                    onSelectMethod(
                                        if (stripeConfig.tapToPayEnabled) StripeCollectionMethod.TAP_TO_PAY
                                        else StripeCollectionMethod.BLUETOOTH_READER
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("tab_stripe_terminal"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (isTerminalSelected) OrangePrimary else DarkCard,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Default.Contactless, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Tap to Pay",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (session.activeMethod == StripeCollectionMethod.PAYMENT_LINK_QR) {
                        // Dynamic Payment Link & Scannable QR Section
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
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PaymentMethodChip("Card (Visa/MC)")
                                    PaymentMethodChip("Apple Pay")
                                    PaymentMethodChip("Google Pay")
                                }

                                if (session.phase == StripeCollectionPhase.GENERATING_LINK) {
                                    Box(
                                        modifier = Modifier
                                            .size(200.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color.White.copy(alpha = 0.08f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(color = BlueAccent)
                                    }
                                    Text(
                                        text = "Stripe পেমেন্ট লিংক তৈরি হচ্ছে...",
                                        fontSize = 12.sp,
                                        color = TextSecondary
                                    )
                                } else if (qrBitmap != null && session.paymentUrl.startsWith("https://", ignoreCase = true)) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.White,
                                        modifier = Modifier
                                            .padding(4.dp)
                                            .testTag("stripe_qr_bitmap_container")
                                    ) {
                                        Image(
                                            bitmap = qrBitmap!!.asImageBitmap(),
                                            contentDescription = "Stripe Payment QR Code",
                                            modifier = Modifier
                                                .size(216.dp)
                                                .padding(10.dp)
                                        )
                                    }
                                    Text(
                                        text = "গ্রাহককে ফোনের ক্যামেরা দিয়ে QR কোড স্ক্যান করতে বলুন",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        text = session.paymentUrl,
                                        fontSize = 10.sp,
                                        color = BlueAccent,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(
                                                            Intent.EXTRA_TEXT,
                                                            "Order ${session.orderNumber} Payment (€${String.format(Locale.US, "%.2f", session.amountEuro)}): ${session.paymentUrl}"
                                                        )
                                                    }
                                                    context.startActivity(Intent.createChooser(sendIntent, "পেমেন্ট লিংক শেয়ার"))
                                                }.onFailure {
                                                    Toast.makeText(context, "লিংক শেয়ার করা যায়নি", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("btn_share_stripe_link"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.7f))
                                        ) {
                                            Icon(Icons.Default.Share, contentDescription = null, tint = BlueAccent, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("শেয়ার", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        }

                                        OutlinedButton(
                                            onClick = onRegenerateQrLink,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("btn_refresh_stripe_qr"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.7f))
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("রিফ্রেশ", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(DarkSurface)
                                            .padding(16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.QrCodeScanner,
                                                contentDescription = "Stripe Link Pending",
                                                tint = OrangeSecondary,
                                                modifier = Modifier.size(44.dp)
                                            )
                                            Text(
                                                text = "অর্ডার পেমেন্ট রিকোয়েস্ট ফায়ারস্টোরে পাঠানো হয়েছে",
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                textAlign = TextAlign.Center
                                            )
                                            Text(
                                                text = "অ্যাডমিন Stripe Payment Link এন্ডপয়েন্ট / Cloud Function থেকে চেকআউট লিংক যুক্ত হলেই স্ক্যানেবল QR কোড এখানে স্বয়ংক্রিয়ভাবে প্রদর্শিত হবে।",
                                                fontSize = 11.sp,
                                                color = TextSecondary,
                                                textAlign = TextAlign.Center,
                                                lineHeight = 16.sp
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = onRegenerateQrLink,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("btn_retry_stripe_qr"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = BlueAccent)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("পুনরায় পেমেন্ট লিংক অনুরোধ করুন", fontWeight = FontWeight.Bold, color = Color.White)
                                    }
                                }
                            }
                        }
                    } else {
                        // Tap to Pay (NFC) & Bluetooth Smart Reader Section
                        val caps = session.terminalCapabilities
                        val isBluetoothMode = session.activeMethod == StripeCollectionMethod.BLUETOOTH_READER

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
                                // Sub-selector: Tap to Pay NFC vs Bluetooth Reader
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (stripeConfig.tapToPayEnabled) {
                                        OutlinedButton(
                                            onClick = { onSelectMethod(StripeCollectionMethod.TAP_TO_PAY) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("btn_mode_tap_to_pay"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (!isBluetoothMode) OrangePrimary else Color.DarkGray
                                            ),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = if (!isBluetoothMode) OrangePrimary.copy(alpha = 0.16f) else Color.Transparent
                                            )
                                        ) {
                                            Text("NFC Tap to Pay", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }
                                    if (stripeConfig.bluetoothReaderEnabled) {
                                        OutlinedButton(
                                            onClick = {
                                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !caps.hasBluetoothPermissions) {
                                                    bluetoothPermissionLauncher.launch(
                                                        arrayOf(
                                                            Manifest.permission.BLUETOOTH_CONNECT,
                                                            Manifest.permission.BLUETOOTH_SCAN
                                                        )
                                                    )
                                                } else {
                                                    onSelectMethod(StripeCollectionMethod.BLUETOOTH_READER)
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("btn_mode_bt_reader"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(
                                                1.dp,
                                                if (isBluetoothMode) BlueAccent else Color.DarkGray
                                            ),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                containerColor = if (isBluetoothMode) BlueAccent.copy(alpha = 0.16f) else Color.Transparent
                                            )
                                        ) {
                                            Text("Bluetooth রিডার", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                                        }
                                    }
                                }

                                // Real Hardware Readiness Rows
                                HardwareReadinessRow(
                                    label = "NFC হার্ডওয়্যার",
                                    ready = caps.hasNfcHardware,
                                    statusText = if (caps.hasNfcHardware) "উপলব্ধ" else "নেই"
                                )
                                if (caps.hasNfcHardware) {
                                    HardwareReadinessRow(
                                        label = "NFC স্ট্যাটাস",
                                        ready = caps.isNfcEnabled,
                                        statusText = if (caps.isNfcEnabled) "চালু (ON)" else "বন্ধ (OFF)"
                                    )
                                }
                                HardwareReadinessRow(
                                    label = "Bluetooth LE রিডার সাপোর্ট",
                                    ready = caps.isBluetoothReaderHardwareReady,
                                    statusText = when {
                                        !caps.hasBluetoothLe -> "নেই"
                                        !caps.isBluetoothEnabled -> "Bluetooth বন্ধ"
                                        else -> "প্রস্তুত"
                                    }
                                )
                                HardwareReadinessRow(
                                    label = "Stripe Terminal SDK / এন্ডপয়েন্ট",
                                    ready = caps.isTerminalSdkLinked || stripeConfig.hasTerminalEndpoints,
                                    statusText = when {
                                        caps.isTerminalSdkLinked && stripeConfig.hasTerminalEndpoints -> "সংযুক্ত"
                                        stripeConfig.hasTerminalEndpoints -> "সার্ভার এন্ডপয়েন্ট প্রস্তুত"
                                        else -> "অ্যাডমিন এন্ডপয়েন্ট অপেক্ষমাণ"
                                    }
                                )

                                if (caps.hasNfcHardware && !caps.isNfcEnabled) {
                                    OutlinedButton(
                                        onClick = { StripeTerminalBridge.openNfcSettings(context) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("btn_open_nfc_settings"),
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, OrangePrimary)
                                    ) {
                                        Icon(Icons.Default.Nfc, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("ফোনের NFC চালু করুন", fontWeight = FontWeight.Bold, color = OrangePrimary)
                                    }
                                }

                                Button(
                                    onClick = {
                                        android.util.Log.i(
                                            "StripePaymentDialog",
                                            "Terminal action button clicked: isBluetoothMode=$isBluetoothMode activeMethod=${session.activeMethod}"
                                        )
                                        onRetryTerminal(isBluetoothMode)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("btn_start_terminal_collect"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary)
                                ) {
                                    Icon(Icons.Default.Contactless, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isBluetoothMode) "রিডার দিয়ে কন্টাক্টলেস নিন" else "NFC ট্যাপ পেমেন্ট শুরু করুন",
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }

                                OutlinedButton(
                                    onClick = { onSelectMethod(StripeCollectionMethod.PAYMENT_LINK_QR) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("btn_fallback_to_stripe_qr"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.7f))
                                ) {
                                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = BlueAccent, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("QR ও পেমেন্ট লিংক-এ যান", fontWeight = FontWeight.Bold, color = Color.White)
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
private fun PaymentMethodChip(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = BlueAccent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.4f))
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun HardwareReadinessRow(
    label: String,
    ready: Boolean,
    statusText: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (ready) Icons.Default.CheckCircle else Icons.Default.Info,
                contentDescription = label,
                tint = if (ready) SuccessGreen else PendingYellow,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = 12.sp,
                color = Color.LightGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = statusText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (ready) SuccessGreen else PendingYellow
        )
    }
}

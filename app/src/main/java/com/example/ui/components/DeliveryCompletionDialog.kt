package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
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
import com.example.data.DeliveryOrder
import com.example.ui.theme.*
import java.io.File
import java.util.Locale

@Composable
fun DeliveryCompletionDialog(
    order: DeliveryOrder,
    requirePhotoProof: Boolean,
    requireDeliveryPin: Boolean = false,
    showDeliveryManTips: Boolean = true,
    enableStripeCollection: Boolean = false,
    isUploading: Boolean,
    onOpenStripePayment: () -> Unit = {},
    onConfirmComplete: (photoUriString: String?, deliveryNote: String, verifiedDeliveryPin: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedPhotoUri by remember(order.id) { mutableStateOf<Uri?>(null) }
    var pendingCameraUri by remember(order.id) { mutableStateOf<Uri?>(null) }
    var deliveryNote by remember(order.id) { mutableStateOf("") }
    var enteredDeliveryPin by remember(order.id) { mutableStateOf("") }
    var showOptionalProofSection by remember(order.id, requirePhotoProof) {
        mutableStateOf(requirePhotoProof)
    }

    LaunchedEffect(requirePhotoProof) {
        if (requirePhotoProof) {
            showOptionalProofSection = true
        }
    }

    LaunchedEffect(requireDeliveryPin) {
        if (!requireDeliveryPin) {
            enteredDeliveryPin = ""
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            selectedPhotoUri = uri
        }
        pendingCameraUri = null
    }

    fun launchCameraCapture() {
        try {
            val file = File(context.cacheDir, "pod_${order.id}_${System.currentTimeMillis()}.jpg")
            val uri = createFileProviderUri(context, file)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(context, "ক্যামেরা খোলা যায়নি: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            Toast.makeText(context, "ডেলিভারি প্রুফ ছবির জন্য ক্যামেরা পারমিশন প্রয়োজন।", Toast.LENGTH_SHORT).show()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedPhotoUri = uri
        }
    }

    val isCod = order.isCodUnpaid
    val isStripePaid = order.isStripePaid
    val expectedDeliveryPin = order.deliveryPin.filter { it.isDigit() }.take(4)
    val isPinFourDigits = enteredDeliveryPin.length == 4
    val isDeliveryPinVerified = !requireDeliveryPin || (
        isPinFourDigits && (expectedDeliveryPin.length != 4 || enteredDeliveryPin == expectedDeliveryPin)
        )
    val isPinMismatchError = requireDeliveryPin && isPinFourDigits &&
        expectedDeliveryPin.length == 4 && enteredDeliveryPin != expectedDeliveryPin
    val isMissingRequiredPhoto = requirePhotoProof && selectedPhotoUri == null

    Dialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .testTag("delivery_completion_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkSurface,
            border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(SuccessGreen.copy(alpha = 0.2f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (requirePhotoProof) Icons.Default.AddAPhoto else Icons.Default.CheckCircle,
                            contentDescription = if (requirePhotoProof) "ডেলিভারি ফটো প্রুফ" else "ডেলিভারি সম্পন্ন",
                            tint = SuccessGreen,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (requirePhotoProof) "ডেলিভারি সম্পন্ন ও ফটো প্রুফ" else "ডেলিভারি সম্পন্ন করুন",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "${order.orderNumber} • ${order.customerName}",
                            fontSize = 12.sp,
                            color = OrangeSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isUploading,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_pod_dialog")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.LightGray)
                    }
                }

                // Payment & PIN reminder card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isCod) Color(0xFF4A3410) else DarkCard,
                    border = BorderStroke(1.dp, if (isCod) CashGold.copy(alpha = 0.5f) else Color.DarkGray.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "আপনার আয় (Your Payout): €${String.format(Locale.US, "%.2f", order.riderEarningsEuro)}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = OrangePrimary
                        )
                        if (showDeliveryManTips && order.platformTipsEuro > 0.0) {
                            Text(
                                text = "কাস্টমার টিপস (Tip): €${String.format(Locale.US, "%.2f", order.platformTipsEuro)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = CashGold,
                                modifier = Modifier.testTag("completion_dialog_tip_line")
                            )
                        }
                        Text(
                            text = when {
                                isStripePaid ->
                                    "✅ Stripe পেইড: €${String.format(Locale.US, "%.2f", order.effectiveOrderTotalEuro)} সম্পন্ন (ক্যাশ সংগ্রহ নেই)"
                                isCod ->
                                    "ক্যাশ অন ডেলিভারি: €${String.format(Locale.US, "%.2f", order.totalBillEuro)} সংগ্রহ নিশ্চিত করুন"
                                else ->
                                    "অনলাইন পেইড অর্ডার (ক্যাশ সংগ্রহ নেই)"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isCod) CashGold else SuccessGreen
                        )
                        if (isCod && enableStripeCollection) {
                            Spacer(modifier = Modifier.height(6.dp))
                            OutlinedButton(
                                onClick = {
                                    onDismiss()
                                    onOpenStripePayment()
                                },
                                enabled = !isUploading,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("btn_completion_collect_stripe"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.8f))
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, tint = BlueAccent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "ক্যাশের বদলে Stripe (QR / Tap to Pay) নিন",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                        if (requireDeliveryPin) {
                            Text(
                                text = if (order.deliveryPin.isNotBlank()) {
                                    "ডেলিভারি পিন (${order.deliveryPin.take(4)}): গ্রাহকের কাছ থেকে ৪-ডিজিটের পিন যাচাই করুন"
                                } else {
                                    "ডেলিভারি পিন যাচাই আবশ্যক: গ্রাহকের কাছ থেকে ৪-ডিজিটের পিন নিন"
                                },
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = OrangeSecondary
                            )
                        }
                        if (order.customerAddress.isNotBlank()) {
                            Text(
                                text = order.customerAddress,
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 4-Digit Customer Delivery PIN Verification Input (synced with Admin requireDeliveryPin)
                if (requireDeliveryPin) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = DarkCard,
                        border = BorderStroke(
                            1.dp,
                            when {
                                isDeliveryPinVerified -> SuccessGreen.copy(alpha = 0.7f)
                                isPinMismatchError -> ErrorRed.copy(alpha = 0.8f)
                                else -> OrangePrimary.copy(alpha = 0.55f)
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VerifiedUser,
                                    contentDescription = "Customer Delivery PIN",
                                    tint = if (isDeliveryPinVerified) SuccessGreen else OrangePrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "কাস্টমার ৪-ডিজিট ডেলিভারি পিন যাচাই (আবশ্যক)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }

                            OutlinedTextField(
                                value = enteredDeliveryPin,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(4)
                                    enteredDeliveryPin = digits
                                },
                                enabled = !isUploading,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                label = { Text("৪-ডিজিট ডেলিভারি পিন লিখুন", fontSize = 12.sp) },
                                placeholder = { Text("উদাহরণ: 1234", fontSize = 12.sp) },
                                isError = isPinMismatchError,
                                trailingIcon = {
                                    if (isDeliveryPinVerified) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = "পিন মিলেছে", tint = SuccessGreen)
                                    } else if (isPinMismatchError) {
                                        Icon(Icons.Default.Error, contentDescription = "ভুল পিন", tint = ErrorRed)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("input_delivery_pin")
                            )

                            if (isPinMismatchError) {
                                Text(
                                    text = "ভুল পিন! গ্রাহকের কাছ থেকে সঠিক ৪-ডিজিটের ডেলিভারি পিন জেনে লিখুন।",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFF8A80)
                                )
                            } else if (isDeliveryPinVerified) {
                                Text(
                                    text = "✓ ডেলিভারি পিন যাচাই সম্পন্ন হয়েছে",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen
                                )
                            }
                        }
                    }
                }

                if (!requirePhotoProof && !showOptionalProofSection && selectedPhotoUri == null) {
                    OutlinedButton(
                        onClick = { showOptionalProofSection = true },
                        enabled = !isUploading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_expand_optional_pod"),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.7f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddAPhoto,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "ঐচ্ছিক ফটো প্রুফ / নোট যোগ করুন (প্রয়োজনে)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                    }
                }

                if (requirePhotoProof || showOptionalProofSection || selectedPhotoUri != null) {
                    if (requirePhotoProof && selectedPhotoUri == null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ErrorRed.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("banner_photo_proof_required")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = null,
                                    tint = ErrorRed,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "ফটো প্রুফ আবশ্যক: অ্যাডমিন সেটিংস অনুযায়ী ডেলিভারি সম্পন্ন করতে ছবি যোগ করুন।",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFFF8A80)
                                )
                            }
                        }
                    }

                    // Photo Proof of Delivery Picker/Capture
                    Text(
                        text = if (requirePhotoProof) {
                            "ফটো প্রুফ অফ ডেলিভারি (বাধ্যতামূলক)"
                        } else {
                            "ফটো প্রুফ অফ ডেলিভারি (ঐচ্ছিক)"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )

                    if (selectedPhotoUri != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(DarkCard)
                        ) {
                            AsyncImage(
                                model = selectedPhotoUri,
                                contentDescription = "ডেলিভারি প্রুফ ছবি",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            IconButton(
                                onClick = { if (!isUploading) selectedPhotoUri = null },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(8.dp)
                                    .size(36.dp)
                                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                                    .testTag("btn_remove_pod_photo")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "ছবি মুছুন",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val hasCam = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasCam) {
                                        launchCameraCapture()
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                enabled = !isUploading,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_pod_camera"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, OrangePrimary.copy(alpha = 0.7f))
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ছবি তুলুন", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }

                            OutlinedButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isUploading,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_pod_gallery"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.7f))
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = BlueAccent, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("গ্যালারি", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            }
                        }
                    }

                    // Quick Contactless Delivery Presets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val quickNotes = listOf(
                            "Lasciato davanti alla porta",
                            "Consegnato al cliente",
                            "Lasciato al portiere"
                        )
                        quickNotes.forEach { preset ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (deliveryNote == preset) OrangePrimary.copy(alpha = 0.25f) else DarkCard,
                                border = BorderStroke(
                                    1.dp,
                                    if (deliveryNote == preset) OrangePrimary else Color.DarkGray.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isUploading) {
                                        deliveryNote = if (deliveryNote == preset) "" else preset
                                    }
                            ) {
                                Text(
                                    text = preset,
                                    fontSize = 10.sp,
                                    color = if (deliveryNote == preset) OrangeSecondary else TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = deliveryNote,
                        onValueChange = { deliveryNote = it },
                        enabled = !isUploading,
                        label = { Text("ডেলিভারি নোট (ঐচ্ছিক)", fontSize = 12.sp) },
                        placeholder = { Text("যেমন: দরজার সামনে রাখা হয়েছে", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Final Confirm Button
                val canConfirm = !isUploading && !isMissingRequiredPhoto && isDeliveryPinVerified
                Button(
                    onClick = {
                        onConfirmComplete(
                            selectedPhotoUri?.toString(),
                            deliveryNote.trim(),
                            enteredDeliveryPin
                        )
                    },
                    enabled = canConfirm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_confirm_complete_with_pod"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SuccessGreen,
                        disabledContainerColor = Color.DarkGray.copy(alpha = 0.55f)
                    )
                ) {
                    if (isUploading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("ছবি আপলোড হচ্ছে...", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                    } else if (!isDeliveryPinVerified) {
                        Icon(Icons.Default.Pin, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "আগে ৪-ডিজিট ডেলিভারি পিন যাচাই করুন",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.LightGray
                        )
                    } else if (isMissingRequiredPhoto) {
                        Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "আগে ডেলিভারির ছবি যোগ করুন (Required)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.LightGray
                        )
                    } else {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color.White)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (selectedPhotoUri != null)
                                "ছবিসহ ডেলিভারি সম্পন্ন করুন"
                            else
                                "ডেলিভারি সম্পন্ন করুন",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

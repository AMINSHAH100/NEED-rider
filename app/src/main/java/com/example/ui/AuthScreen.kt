package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.AuthMode
import com.example.ui.components.DocumentPhotoUploadBox
import com.example.ui.components.FlexibleDocumentUploadBox
import com.example.ui.components.LiveSelfieCaptureDialog
import com.example.ui.components.LiveSelfieVerificationBox
import com.example.ui.components.SimDocumentUploadBox
import com.example.ui.components.createTempImageUri
import com.example.ui.theme.*
import need.rider.R

private enum class DocPickerTarget {
    SELFIE_CAMERA_FALLBACK,
    CARTA_FRONT,
    CARTA_BACK,
    PERMESSO_FRONT,
    PERMESSO_BACK,
    SIM_DOC,
    PATENTE_FRONT,
    PATENTE_BACK,
    WORK_CONTRACT_DOC,
    INSURANCE_DOC
}

private class FrontCameraTakePicture : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent {
        return super.createIntent(context, input).apply {
            putExtra("android.intent.extras.CAMERA_FACING", 1)
            putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
            putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
            putExtra(MediaStore.EXTRA_OUTPUT, input)
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        } ?: uri.lastPathSegment ?: "document"
    } catch (_: Exception) {
        uri.lastPathSegment ?: "document"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    viewModel: RiderViewModel
) {
    val context = LocalContext.current

    val authMode by viewModel.authMode.collectAsState()
    val isSubmitting by viewModel.isSubmitting.collectAsState()
    val uploadProgressText by viewModel.uploadProgressText.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val resetPasswordSuccess by viewModel.resetPasswordSuccess.collectAsState()

    val loginIdentifier by viewModel.loginIdentifier.collectAsState()
    val loginPassword by viewModel.loginPassword.collectAsState()
    val regForm by viewModel.registrationForm.collectAsState()
    val onboardingSettings by viewModel.onboardingSettings.collectAsState()
    val isLoadingOnboardingSettings by viewModel.isLoadingOnboardingSettings.collectAsState()
    val onboardingSettingsError by viewModel.onboardingSettingsError.collectAsState()
    val riderControlSettings by viewModel.riderControlSettings.collectAsState()
    val allowSelfRegistration = riderControlSettings.riderAppSelfRegistration
    val restaurants by viewModel.restaurants.collectAsState()

    LaunchedEffect(Unit) {
        // Execute Firestore listener + server fetch immediately on AuthScreen open
        // even when FirebaseAuth.getInstance().currentUser == null
        viewModel.startOnboardingSettingsSync(forceRefresh = true)
    }

    LaunchedEffect(authMode) {
        if (authMode == AuthMode.REGISTER) {
            viewModel.ensureOnboardingSettingsListening()
        }
    }

    var restaurantExpanded by remember { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }
    var showForgotPasswordDialog by remember { mutableStateOf(false) }
    var forgotPasswordEmail by remember { mutableStateOf("") }

    var showSelfieCameraDialog by remember { mutableStateOf(false) }
    var activeTarget by remember { mutableStateOf<DocPickerTarget?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var simIsPdf by remember { mutableStateOf(false) }
    var workContractIsPdf by remember { mutableStateOf(false) }
    var insuranceIsPdf by remember { mutableStateOf(false) }

    val vehicleOptions = listOf(
        Triple("Motorcycle", "মোটরবাইক", Icons.Default.TwoWheeler),
        Triple("Bicycle", "বাইসাইকেল", Icons.Default.DirectionsBike),
        Triple("Scooter", "ই-স্কুটার", Icons.Default.ElectricScooter),
        Triple("Car", "কার / প্রাইভেট কার", Icons.Default.DirectionsCar)
    )
    var vehicleExpanded by remember { mutableStateOf(false) }

    val cityOptions = listOf(
        "Collesalvetti / Livorno (Italy)",
        "Toscana / Pisa Hub (Italy)",
        "Firenze Centro Hub (Italy)",
        "Lucca / Viareggio (Italy)",
        "Rosignano Marittimo (Italy)"
    )
    var cityExpanded by remember { mutableStateOf(false) }

    fun assignCapturedUri(target: DocPickerTarget?, uriString: String, fileName: String = "", isPdfDoc: Boolean = false) {
        when (target) {
            DocPickerTarget.SELFIE_CAMERA_FALLBACK -> viewModel.updateDocumentUri(selfieUri = uriString)
            DocPickerTarget.CARTA_FRONT -> viewModel.updateDocumentUri(cartaIdentitaFrontUri = uriString)
            DocPickerTarget.CARTA_BACK -> viewModel.updateDocumentUri(cartaIdentitaBackUri = uriString)
            DocPickerTarget.PERMESSO_FRONT -> viewModel.updateDocumentUri(permessoFrontUri = uriString)
            DocPickerTarget.PERMESSO_BACK -> viewModel.updateDocumentUri(permessoBackUri = uriString)
            DocPickerTarget.SIM_DOC -> {
                simIsPdf = isPdfDoc
                viewModel.updateDocumentUri(simOwnershipUri = uriString, simOwnershipName = fileName)
            }
            DocPickerTarget.PATENTE_FRONT -> viewModel.updateDocumentUri(patenteFrontUri = uriString)
            DocPickerTarget.PATENTE_BACK -> viewModel.updateDocumentUri(patenteBackUri = uriString)
            DocPickerTarget.WORK_CONTRACT_DOC -> {
                workContractIsPdf = isPdfDoc
                viewModel.updateDocumentUri(workContractUri = uriString, workContractName = fileName)
            }
            DocPickerTarget.INSURANCE_DOC -> {
                insuranceIsPdf = isPdfDoc
                viewModel.updateDocumentUri(insuranceUri = uriString, insuranceName = fileName)
            }
            null -> Unit
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            val defaultName = when (activeTarget) {
                DocPickerTarget.WORK_CONTRACT_DOC -> "Work_Contract.jpg"
                DocPickerTarget.INSURANCE_DOC -> "Insurance_Doc.jpg"
                else -> "SIM_Photo.jpg"
            }
            assignCapturedUri(
                target = activeTarget,
                uriString = uri.toString(),
                fileName = defaultName,
                isPdfDoc = false
            )
        }
        pendingCameraUri = null
    }

    val takeFrontPictureFallbackLauncher = rememberLauncherForActivityResult(
        contract = FrontCameraTakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            viewModel.updateDocumentUri(selfieUri = uri.toString())
        }
        pendingCameraUri = null
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val fileName = queryDisplayName(context, uri)
            assignCapturedUri(
                target = activeTarget,
                uriString = uri.toString(),
                fileName = fileName,
                isPdfDoc = false
            )
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            val mime = context.contentResolver.getType(uri).orEmpty()
            val fileName = queryDisplayName(context, uri)
            val isPdf = mime.contains("pdf", ignoreCase = true) ||
                fileName.endsWith(".pdf", ignoreCase = true)
            assignCapturedUri(
                target = activeTarget ?: DocPickerTarget.SIM_DOC,
                uriString = uri.toString(),
                fileName = fileName,
                isPdfDoc = isPdf
            )
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            pendingCameraAction?.invoke()
        } else {
            Toast.makeText(
                context,
                "লাইভ সেলফি ও ডকুমেন্টের ছবি তুলতে ক্যামেরা অনুমতি (Camera Permission) প্রয়োজন",
                Toast.LENGTH_LONG
            ).show()
        }
        pendingCameraAction = null
    }

    fun runWithCameraPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingCameraAction = action
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchDocumentCamera(target: DocPickerTarget, prefix: String) {
        activeTarget = target
        runWithCameraPermission {
            val uri = createTempImageUri(context, prefix)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }
    }

    fun launchDocumentGallery(target: DocPickerTarget) {
        activeTarget = target
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun launchLiveSelfieCamera() {
        runWithCameraPermission {
            showSelfieCameraDialog = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = DarkBackground
        ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // App Brand Header with Authentic Rider Icon
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .border(2.dp, OrangePrimary, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_rider_logo),
                    contentDescription = "Food Rider Logo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Food Rider Italy",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Text(
                text = "ডেলিভারি রাইডার পোর্টাল (লাইভ সিস্টেম)",
                fontSize = 13.sp,
                color = OrangeSecondary
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Tab Switcher: Login / Register (Respects Admin riderAppSelfRegistration)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (authMode == AuthMode.LOGIN || !allowSelfRegistration) OrangePrimary else Color.Transparent)
                            .clickable { viewModel.setAuthMode(AuthMode.LOGIN) }
                            .testTag("tab_login"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "লগইন (Login)",
                            fontWeight = if (authMode == AuthMode.LOGIN || !allowSelfRegistration) FontWeight.Bold else FontWeight.Medium,
                            color = if (authMode == AuthMode.LOGIN || !allowSelfRegistration) Color.White else TextSecondary,
                            fontSize = 14.sp
                        )
                    }

                    if (allowSelfRegistration) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (authMode == AuthMode.REGISTER) OrangePrimary else Color.Transparent)
                                .clickable { viewModel.setAuthMode(AuthMode.REGISTER) }
                                .testTag("tab_register"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "নতুন রেজিস্ট্রেশন",
                                fontWeight = if (authMode == AuthMode.REGISTER) FontWeight.Bold else FontWeight.Medium,
                                color = if (authMode == AuthMode.REGISTER) Color.White else TextSecondary,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            if (!allowSelfRegistration) {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF261E16))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = OrangeSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "নতুন রাইডার সেল্ফ-রেজিস্ট্রেশন অ্যাডমিন প্যানেল থেকে বন্ধ রাখা হয়েছে।",
                            color = OrangeSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Error Banner
            if (errorMessage != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.15f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Error, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = errorMessage ?: "",
                            color = Color(0xFFFF8A80),
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }

            // Success Banner for Password Reset
            if (resetPasswordSuccess != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.15f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = resetPasswordSuccess ?: "",
                            color = Color(0xFFA7F3D0),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { viewModel.clearResetSuccess() }) {
                            Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.LightGray, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // MODE 1: LOGIN FORM
            if (authMode == AuthMode.LOGIN || !allowSelfRegistration) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCard)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "রাইডার লগইন (Email Login)",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "আপনার রেজিস্টার্ড ইমেইল ও পাসওয়ার্ড দিয়ে লগইন করুন",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        // Email Field
                        OutlinedTextField(
                            value = loginIdentifier,
                            onValueChange = { viewModel.updateLoginFields(identifier = it) },
                            label = { Text("ইমেইল ঠিকানা (Email)") },
                            placeholder = { Text("rider@example.com") },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null, tint = OrangePrimary) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("login_identifier_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        // Password Field
                        OutlinedTextField(
                            value = loginPassword,
                            onValueChange = { viewModel.updateLoginFields(password = it) },
                            label = { Text("পাসওয়ার্ড (Password)") },
                            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = OrangePrimary) },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                        contentDescription = "পাসওয়ার্ড দেখুন বা লুকান",
                                        tint = Color.Gray
                                    )
                                }
                            },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("login_password_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Forgot Password Link
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Text(
                                text = "পাসওয়ার্ড ভুলে গেছেন? (Forgot Password?)",
                                color = OrangeSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable {
                                        forgotPasswordEmail = loginIdentifier.ifBlank { "" }
                                        showForgotPasswordDialog = true
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp)
                                    .testTag("btn_forgot_password")
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Button(
                            onClick = { viewModel.login() },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("btn_login_submit"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary)
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("যাচাই করা হচ্ছে...", color = Color.White)
                            } else {
                                Icon(Icons.Default.Login, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("লগইন করুন", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }

                if (allowSelfRegistration) {
                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("নতুন রাইডার হিসেবে যোগ দিতে চান? ", color = TextSecondary, fontSize = 13.sp)
                        Text(
                            text = "রেজিস্ট্রেশন করুন",
                            color = OrangeSecondary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .clickable { viewModel.setAuthMode(AuthMode.REGISTER) }
                                .padding(6.dp)
                        )
                    }
                }

            } else {
                // MODE 2: REGISTRATION FORM WITH ITALIAN LEGAL DOCUMENTS & LIVE SELFIE
                val isBicycle = regForm.vehicleType.equals("Bicycle", ignoreCase = true)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCard)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        Text(
                            text = "রাইডার রেজিস্ট্রেশন আবেদন",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = "আপনার রাইডার ক্যাটাগরি নির্বাচন করুন এবং আসল তথ্য দিয়ে আবেদন জমা দিন",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Visible Firestore Permission / Read Error Banner for settings/rider_onboarding
                        if (onboardingSettingsError != null) {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 14.dp)
                                    .testTag("onboarding_settings_error_banner"),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = ErrorRed.copy(alpha = 0.16f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = ErrorRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Admin Settings Sync Error",
                                            color = Color(0xFFFF8A80),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = onboardingSettingsError.orEmpty(),
                                        color = Color(0xFFFFB4AB),
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { viewModel.startOnboardingSettingsSync(forceRefresh = true) },
                                        modifier = Modifier.height(36.dp),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("পুনরায় লোড করুন (Retry)", fontSize = 11.sp, color = Color.White)
                                    }
                                }
                            }
                        }

                        // 1. Dual-Category Rider Registration Selector
                        Text(
                            text = "রাইডার ক্যাটাগরি (Rider Category)*",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = OrangeSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val platformSelected = regForm.isPlatformRider
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(
                                        width = if (platformSelected) 1.5.dp else 1.dp,
                                        color = if (platformSelected) OrangePrimary else Color.DarkGray,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        viewModel.updateFormField(isPlatformRider = true)
                                    }
                                    .testTag("category_platform_rider"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (platformSelected) OrangePrimary.copy(alpha = 0.14f) else DarkSurface
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = platformSelected,
                                        onClick = { viewModel.updateFormField(isPlatformRider = true) },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = OrangePrimary,
                                            unselectedColor = TextSecondary
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Platform Rider (All Restaurants)",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "সকল রেস্টুরেন্টের অর্ডার রিসিভ করবেন (অ্যাডমিন প্যানেলে অনুমোদন হবে)",
                                            fontSize = 11.sp,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }

                            val privateSelected = !regForm.isPlatformRider
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(
                                        width = if (privateSelected) 1.5.dp else 1.dp,
                                        color = if (privateSelected) OrangePrimary else Color.DarkGray,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable {
                                        viewModel.updateFormField(isPlatformRider = false)
                                    }
                                    .testTag("category_private_rider"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (privateSelected) OrangePrimary.copy(alpha = 0.14f) else DarkSurface
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 52.dp)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = privateSelected,
                                        onClick = { viewModel.updateFormField(isPlatformRider = false) },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = OrangePrimary,
                                            unselectedColor = TextSecondary
                                        )
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Restaurant Private Rider",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "নির্দিষ্ট একটি রেস্টুরেন্টের নিজস্ব রাইডার হিসেবে কাজ করবেন",
                                            fontSize = 11.sp,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }
                        }

                        // Restaurant Selector / ID Input when "Restaurant Private Rider" is chosen
                        AnimatedVisibility(visible = !regForm.isPlatformRider) {
                            Column {
                                Spacer(modifier = Modifier.height(12.dp))

                                if (restaurants.isNotEmpty()) {
                                    val selectedRestaurantLabel = restaurants.firstOrNull {
                                        it.id == regForm.restaurantId
                                    }?.let { r ->
                                        if (r.code.isNotBlank()) "${r.name} (${r.code})" else r.name
                                    }.orEmpty()

                                    ExposedDropdownMenuBox(
                                        expanded = restaurantExpanded,
                                        onExpandedChange = { restaurantExpanded = it }
                                    ) {
                                        OutlinedTextField(
                                            value = selectedRestaurantLabel,
                                            onValueChange = {},
                                            readOnly = true,
                                            label = { Text("রেস্টুরেন্ট তালিকা থেকে নির্বাচন করুন") },
                                            placeholder = { Text("একটি রেস্টুরেন্ট বাছাই করুন...") },
                                            leadingIcon = { Icon(Icons.Default.Storefront, contentDescription = null, tint = OrangePrimary) },
                                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = restaurantExpanded) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .menuAnchor()
                                                .testTag("reg_restaurant_dropdown"),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = OrangePrimary,
                                                unfocusedBorderColor = Color.DarkGray,
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White
                                            )
                                        )
                                        ExposedDropdownMenu(
                                            expanded = restaurantExpanded,
                                            onDismissRequest = { restaurantExpanded = false },
                                            modifier = Modifier.background(DarkSurface)
                                        ) {
                                            restaurants.forEach { restaurant ->
                                                DropdownMenuItem(
                                                    text = {
                                                        Column {
                                                            Text(restaurant.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                                            val sub = listOfNotNull(
                                                                restaurant.code.takeIf { it.isNotBlank() }?.let { "Code: $it" },
                                                                "ID: ${restaurant.id}"
                                                            ).joinToString(" • ")
                                                            Text(sub, color = TextSecondary, fontSize = 11.sp)
                                                        }
                                                    },
                                                    onClick = {
                                                        viewModel.updateFormField(
                                                            isPlatformRider = false,
                                                            restaurantId = restaurant.id
                                                        )
                                                        restaurantExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(10.dp))
                                }

                                OutlinedTextField(
                                    value = regForm.restaurantId.orEmpty(),
                                    onValueChange = {
                                        viewModel.updateFormField(
                                            isPlatformRider = false,
                                            restaurantId = it
                                        )
                                    },
                                    label = { Text("Restaurant ID বা রেস্টুরেন্ট কোড*") },
                                    placeholder = { Text("যেমন: rest_12345 বা রেস্টুরেন্ট কোড") },
                                    leadingIcon = { Icon(Icons.Default.QrCode, contentDescription = null, tint = OrangePrimary) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reg_restaurant_id_input"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = OrangePrimary,
                                        unfocusedBorderColor = Color.DarkGray,
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    )
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                // কাজের কন্ট্রাক্ট পেপার (Work Contract Paper - Image or PDF)
                                FlexibleDocumentUploadBox(
                                    title = "কাজের কন্ট্রাক্ট পেপার (Work Contract / Contratto di Lavoro)",
                                    subtitle = "রেস্টুরেন্টের সাথে কাজের কন্ট্রাক্ট পেপারের ছবি বা PDF যুক্ত করুন",
                                    selectedUri = regForm.workContractUri,
                                    selectedName = regForm.workContractName,
                                    isPdf = workContractIsPdf,
                                    isRequired = false,
                                    defaultPdfName = "Work_Contract.pdf",
                                    testTagPrefix = "work_contract",
                                    onCameraClick = { launchDocumentCamera(DocPickerTarget.WORK_CONTRACT_DOC, "work_contract") },
                                    onGalleryClick = { launchDocumentGallery(DocPickerTarget.WORK_CONTRACT_DOC) },
                                    onPdfClick = {
                                        activeTarget = DocPickerTarget.WORK_CONTRACT_DOC
                                        openDocumentLauncher.launch(arrayOf("application/pdf", "image/*"))
                                    },
                                    onClear = {
                                        workContractIsPdf = false
                                        viewModel.updateDocumentUri(workContractUri = "", workContractName = "")
                                    }
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                // বিমা ডকুমেন্ট (Insurance Document - Image or PDF)
                                FlexibleDocumentUploadBox(
                                    title = "বিমা ডকুমেন্ট (Insurance / Assicurazione)",
                                    subtitle = "রাইডার বা যানবাহনের বিমা কাগজপত্রের ছবি বা PDF যুক্ত করুন",
                                    selectedUri = regForm.insuranceUri,
                                    selectedName = regForm.insuranceName,
                                    isPdf = insuranceIsPdf,
                                    isRequired = false,
                                    defaultPdfName = "Insurance.pdf",
                                    testTagPrefix = "insurance_doc",
                                    onCameraClick = { launchDocumentCamera(DocPickerTarget.INSURANCE_DOC, "insurance_doc") },
                                    onGalleryClick = { launchDocumentGallery(DocPickerTarget.INSURANCE_DOC) },
                                    onPdfClick = {
                                        activeTarget = DocPickerTarget.INSURANCE_DOC
                                        openDocumentLauncher.launch(arrayOf("application/pdf", "image/*"))
                                    },
                                    onClear = {
                                        insuranceIsPdf = false
                                        viewModel.updateDocumentUri(insuranceUri = "", insuranceName = "")
                                    }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Full Name
                        OutlinedTextField(
                            value = regForm.fullName,
                            onValueChange = { viewModel.updateFormField(fullName = it) },
                            label = { Text("পূর্ণ নাম (Full Name)*") },
                            placeholder = { Text("আপনার আসল নাম লিখুন") },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = OrangePrimary) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reg_name_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Mobile Number
                        OutlinedTextField(
                            value = regForm.phoneNumber,
                            onValueChange = { viewModel.updateFormField(phoneNumber = it) },
                            label = { Text("মোবাইল নম্বর (Phone Number)*") },
                            placeholder = { Text("+39 351 ...") },
                            leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null, tint = OrangePrimary) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reg_phone_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Email
                        OutlinedTextField(
                            value = regForm.email,
                            onValueChange = { viewModel.updateFormField(email = it) },
                            label = { Text("ইমেইল ঠিকানা (Email)*") },
                            placeholder = { Text("rider@example.com") },
                            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null, tint = OrangePrimary) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reg_email_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Password (Firebase Auth requires min 6 chars, never stored in Firestore)
                        OutlinedTextField(
                            value = regForm.password,
                            onValueChange = { viewModel.updateFormField(password = it) },
                            label = { Text("লগইন পাসওয়ার্ড (কমপক্ষে ৬ অক্ষর)*") },
                            placeholder = { Text("কমপক্ষে ৬ অক্ষর বা সংখ্যা") },
                            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = OrangePrimary) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reg_password_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Vehicle Type Selection
                        ExposedDropdownMenuBox(
                            expanded = vehicleExpanded,
                            onExpandedChange = { vehicleExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = regForm.vehicleType,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("যানবাহনের ধরন (Vehicle Type)*") },
                                leadingIcon = { Icon(Icons.Default.TwoWheeler, contentDescription = null, tint = OrangePrimary) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = vehicleExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor()
                                    .testTag("reg_vehicle_dropdown"),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrangePrimary,
                                    unfocusedBorderColor = Color.DarkGray,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            ExposedDropdownMenu(
                                expanded = vehicleExpanded,
                                onDismissRequest = { vehicleExpanded = false },
                                modifier = Modifier.background(DarkSurface)
                            ) {
                                vehicleOptions.forEach { (typeKey, labelBn, icon) ->
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(icon, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text("$labelBn ($typeKey)", color = Color.White)
                                            }
                                        },
                                        onClick = {
                                            viewModel.updateFormField(vehicleType = typeKey)
                                            vehicleExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // Conditional Patente (Driving License) & Plate Number
                        // Hidden instantly when "Bicycle" is selected, while server settings load, OR when Admin sets requirePatente = false
                        if (!isLoadingOnboardingSettings && !isBicycle && onboardingSettings.requirePatente) {
                            Column {
                                Spacer(modifier = Modifier.height(12.dp))

                                OutlinedTextField(
                                    value = regForm.vehicleNumber,
                                    onValueChange = { viewModel.updateFormField(vehicleNumber = it) },
                                    label = { Text("গাড়ির প্লেট নম্বর (Plate Number)*") },
                                    placeholder = { Text("যেমন: LI 482 AA") },
                                    leadingIcon = { Icon(Icons.Default.Pin, contentDescription = null, tint = OrangePrimary) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reg_plate_input"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = OrangePrimary,
                                        unfocusedBorderColor = Color.DarkGray,
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    )
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                OutlinedTextField(
                                    value = regForm.licenseNumber,
                                    onValueChange = { viewModel.updateFormField(licenseNumber = it) },
                                    label = { Text("Patente / ড্রাইভিং লাইসেন্স নম্বর*") },
                                    placeholder = { Text("Patente No (যেমন: U1A234567X)") },
                                    leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null, tint = OrangePrimary) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reg_license_input"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = OrangePrimary,
                                        unfocusedBorderColor = Color.DarkGray,
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White
                                    )
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                DocumentPhotoUploadBox(
                                    title = "Patente / ড্রাইভিং লাইসেন্স (সামনে - Front)",
                                    subtitle = "বৈধ ইতালীয় বা ইইউ Patente-এর সামনের অংশ",
                                    selectedUri = regForm.patenteFrontUri,
                                    isRequired = true,
                                    testTagPrefix = "patente_front",
                                    onCameraClick = { launchDocumentCamera(DocPickerTarget.PATENTE_FRONT, "patente_front") },
                                    onGalleryClick = { launchDocumentGallery(DocPickerTarget.PATENTE_FRONT) },
                                    onClear = { viewModel.updateDocumentUri(patenteFrontUri = "") }
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                DocumentPhotoUploadBox(
                                    title = "Patente / ড্রাইভিং লাইসেন্স (পিছনে - Back)",
                                    subtitle = "বৈধ ইতালীয় বা ইইউ Patente-এর পিছনের অংশ",
                                    selectedUri = regForm.patenteBackUri,
                                    isRequired = true,
                                    testTagPrefix = "patente_back",
                                    onCameraClick = { launchDocumentCamera(DocPickerTarget.PATENTE_BACK, "patente_back") },
                                    onGalleryClick = { launchDocumentGallery(DocPickerTarget.PATENTE_BACK) },
                                    onClear = { viewModel.updateDocumentUri(patenteBackUri = "") }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // City / Zone Selection (Strictly Italy Zones)
                        ExposedDropdownMenuBox(
                            expanded = cityExpanded,
                            onExpandedChange = { cityExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = regForm.city,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("কাজের এরিয়া ও জোন (Work Area)") },
                                leadingIcon = { Icon(Icons.Default.LocationOn, contentDescription = null, tint = OrangePrimary) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = cityExpanded) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor()
                                    .testTag("reg_city_dropdown"),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = OrangePrimary,
                                    unfocusedBorderColor = Color.DarkGray,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            ExposedDropdownMenu(
                                expanded = cityExpanded,
                                onDismissRequest = { cityExpanded = false },
                                modifier = Modifier.background(DarkSurface)
                            ) {
                                cityOptions.forEach { city ->
                                    DropdownMenuItem(
                                        text = { Text(city, color = Color.White) },
                                        onClick = {
                                            viewModel.updateFormField(city = city)
                                            cityExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Emergency Contact
                        OutlinedTextField(
                            value = regForm.emergencyContact,
                            onValueChange = { viewModel.updateFormField(emergencyContact = it) },
                            label = { Text("জরুরি যোগাযোগ নম্বর (Emergency Contact)") },
                            placeholder = { Text("জরুরি যোগাযোগের ফোন নম্বর") },
                            leadingIcon = { Icon(Icons.Default.ContactPhone, contentDescription = null, tint = OrangePrimary) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reg_emergency_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OrangePrimary,
                                unfocusedBorderColor = Color.DarkGray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )

                        if (isLoadingOnboardingSettings) {
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(DarkSurface)
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                                    .testTag("onboarding_settings_loading"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = OrangePrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "অ্যাডমিন সেটিংস সার্ভার থেকে লোড হচ্ছে...",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        } else {
                            // 2. Dynamic Show/Hide of Each Verification & Document Section from Admin Settings
                            val hasAnyBottomDoc = onboardingSettings.requireCartaIdentita ||
                                onboardingSettings.requirePermesso ||
                                onboardingSettings.requireSimProof

                            if (onboardingSettings.requireAnyBottomVerificationOrDocument) {
                                Column {
                                    Spacer(modifier = Modifier.height(22.dp))
                                    HorizontalDivider(color = Color(0xFF333333))
                                    Spacer(modifier = Modifier.height(18.dp))

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = OrangePrimary, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column {
                                            Text(
                                                text = when {
                                                    onboardingSettings.requireLiveSelfieVerification && hasAnyBottomDoc ->
                                                        "ইতালীয় আইনি ডকুমেন্ট ও লাইভ সেলফি"
                                                    onboardingSettings.requireLiveSelfieVerification ->
                                                        "লাইভ সেলফি ভেরিফিকেশন"
                                                    else ->
                                                        "ইতালীয় আইনি ডকুমেন্ট"
                                                },
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                            Text(
                                                text = "Admin-Configured Identity & Document Verification",
                                                fontSize = 11.sp,
                                                color = OrangeSecondary
                                            )
                                        }
                                    }
                                }
                            }

                            // Live Selfie Verification Section (Hidden instantly when requireLiveSelfieVerification == false)
                            if (onboardingSettings.requireLiveSelfieVerification) {
                                Column {
                                    Spacer(modifier = Modifier.height(14.dp))
                                    LiveSelfieVerificationBox(
                                        selfieUri = regForm.selfieUri,
                                        onTakeLiveSelfieClick = { launchLiveSelfieCamera() },
                                        onClear = { viewModel.updateDocumentUri(selfieUri = "") }
                                    )
                                }
                            }

                            // Carta d'Identità (Front & Back) - Hidden instantly when requireCartaIdentita == false
                            if (onboardingSettings.requireCartaIdentita) {
                                Column {
                                    Spacer(modifier = Modifier.height(14.dp))

                                    DocumentPhotoUploadBox(
                                        title = "Carta d'Identità (সামনের দিক - Front)",
                                        subtitle = "ইতালীয় পরিচয়পত্রের সামনের অংশের স্পষ্ট ছবি",
                                        selectedUri = regForm.cartaIdentitaFrontUri,
                                        isRequired = true,
                                        testTagPrefix = "carta_front",
                                        onCameraClick = { launchDocumentCamera(DocPickerTarget.CARTA_FRONT, "carta_front") },
                                        onGalleryClick = { launchDocumentGallery(DocPickerTarget.CARTA_FRONT) },
                                        onClear = { viewModel.updateDocumentUri(cartaIdentitaFrontUri = "") }
                                    )

                                    Spacer(modifier = Modifier.height(10.dp))

                                    DocumentPhotoUploadBox(
                                        title = "Carta d'Identità (পিছনের দিক - Back)",
                                        subtitle = "ইতালীয় পরিচয়পত্রের পিছনের অংশের স্পষ্ট ছবি",
                                        selectedUri = regForm.cartaIdentitaBackUri,
                                        isRequired = true,
                                        testTagPrefix = "carta_back",
                                        onCameraClick = { launchDocumentCamera(DocPickerTarget.CARTA_BACK, "carta_back") },
                                        onGalleryClick = { launchDocumentGallery(DocPickerTarget.CARTA_BACK) },
                                        onClear = { viewModel.updateDocumentUri(cartaIdentitaBackUri = "") }
                                    )
                                }
                            }

                            // Permesso di Soggiorno (Front & Back) - Hidden instantly when requirePermesso == false
                            if (onboardingSettings.requirePermesso) {
                                Column {
                                    Spacer(modifier = Modifier.height(12.dp))

                                    // Optional Checkbox: "Italian/EU Citizen" (Hides Permesso di Soggiorno when checked)
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                viewModel.updateFormField(isEuCitizen = !regForm.isEuCitizen)
                                            }
                                            .testTag("row_eu_citizen"),
                                        shape = RoundedCornerShape(12.dp),
                                        color = DarkSurface
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 48.dp)
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = regForm.isEuCitizen,
                                                onCheckedChange = { checked ->
                                                    viewModel.updateFormField(isEuCitizen = checked)
                                                },
                                                modifier = Modifier.testTag("checkbox_eu_citizen"),
                                                colors = CheckboxDefaults.colors(
                                                    checkedColor = OrangePrimary,
                                                    uncheckedColor = TextSecondary,
                                                    checkmarkColor = Color.White
                                                )
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Italian/EU Citizen",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = Color.White
                                                )
                                                Text(
                                                    text = "ইতালীয় বা ইউরোপীয় নাগরিক হলে টিক দিন (Permesso প্রয়োজন হবে না)",
                                                    fontSize = 11.sp,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                    }

                                    // Permesso di Soggiorno (Front & Back) - Mandatory if NOT Italian/EU Citizen
                                    if (!regForm.isEuCitizen) {
                                        Column {
                                            Spacer(modifier = Modifier.height(10.dp))

                                            DocumentPhotoUploadBox(
                                                title = "Permesso di Soggiorno (সামনে - Front)",
                                                subtitle = "বৈধ ইতালীয় রেসিডেন্স পারমিটের সামনের ছবি",
                                                selectedUri = regForm.permessoFrontUri,
                                                isRequired = true,
                                                testTagPrefix = "permesso_front",
                                                onCameraClick = { launchDocumentCamera(DocPickerTarget.PERMESSO_FRONT, "permesso_front") },
                                                onGalleryClick = { launchDocumentGallery(DocPickerTarget.PERMESSO_FRONT) },
                                                onClear = { viewModel.updateDocumentUri(permessoFrontUri = "") }
                                            )

                                            Spacer(modifier = Modifier.height(10.dp))

                                            DocumentPhotoUploadBox(
                                                title = "Permesso di Soggiorno (পিছনে - Back)",
                                                subtitle = "বৈধ ইতালীয় রেসিডেন্স পারমিটের পিছনের ছবি",
                                                selectedUri = regForm.permessoBackUri,
                                                isRequired = true,
                                                testTagPrefix = "permesso_back",
                                                onCameraClick = { launchDocumentCamera(DocPickerTarget.PERMESSO_BACK, "permesso_back") },
                                                onGalleryClick = { launchDocumentGallery(DocPickerTarget.PERMESSO_BACK) },
                                                onClear = { viewModel.updateDocumentUri(permessoBackUri = "") }
                                            )
                                        }
                                    }
                                }
                            }

                            // SIM Ownership Document / Contratto SIM (Image or PDF) - Hidden instantly when requireSimProof == false
                            if (onboardingSettings.requireSimProof) {
                                Column {
                                    Spacer(modifier = Modifier.height(12.dp))

                                    SimDocumentUploadBox(
                                        selectedUri = regForm.simOwnershipUri,
                                        selectedName = regForm.simOwnershipName,
                                        isPdf = simIsPdf,
                                        onCameraClick = { launchDocumentCamera(DocPickerTarget.SIM_DOC, "sim_doc") },
                                        onGalleryClick = { launchDocumentGallery(DocPickerTarget.SIM_DOC) },
                                        onPdfClick = {
                                            activeTarget = DocPickerTarget.SIM_DOC
                                            openDocumentLauncher.launch(arrayOf("application/pdf", "image/*"))
                                        },
                                        onClear = {
                                            simIsPdf = false
                                            viewModel.updateDocumentUri(simOwnershipUri = "", simOwnershipName = "")
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        val hasAnyVisibleVerificationOrDoc = !isLoadingOnboardingSettings && (
                            onboardingSettings.requireAnyBottomVerificationOrDocument ||
                                (!isBicycle && onboardingSettings.requirePatente)
                            )

                        // Submit Button
                        Button(
                            onClick = { viewModel.submitRegistration() },
                            enabled = !isSubmitting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("btn_registration_submit"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary)
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = uploadProgressText ?: "রেজিস্ট্রেশন প্রক্রিয়াধীন...",
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                            } else {
                                Icon(Icons.Default.ArrowForward, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (hasAnyVisibleVerificationOrDoc) {
                                        "ডকুমেন্ট জমা ও ভেরিফিকেশন শুরু করুন"
                                    } else {
                                        "রেজিস্ট্রেশন ও ভেরিফিকেশন শুরু করুন"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ইতিমধ্যে অ্যাকাউন্ট আছে? ", color = TextSecondary, fontSize = 13.sp)
                    Text(
                        text = "লগইন করুন",
                        color = OrangeSecondary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clickable { viewModel.setAuthMode(AuthMode.LOGIN) }
                            .padding(6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }

        // Live Selfie Front-Camera Overlay (Gallery disabled)
        if (showSelfieCameraDialog) {
            LiveSelfieCaptureDialog(
                onSelfieCaptured = { uri ->
                    viewModel.updateDocumentUri(selfieUri = uri.toString())
                    showSelfieCameraDialog = false
                },
                onDismiss = { showSelfieCameraDialog = false },
                onFallbackSystemCamera = {
                    activeTarget = DocPickerTarget.SELFIE_CAMERA_FALLBACK
                    runWithCameraPermission {
                        val uri = createTempImageUri(context, "live_selfie")
                        pendingCameraUri = uri
                        takeFrontPictureFallbackLauncher.launch(uri)
                    }
                }
            )
        }
    }

    // Forgot Password Dialog
    if (showForgotPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showForgotPasswordDialog = false },
            title = {
                Text(
                    text = "পাসওয়ার্ড রিসেট (Reset Password)",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Column {
                    Text(
                        text = "আপনার রেজিস্টার্ড ইমেইল ঠিকানা দিন। একটি পাসওয়ার্ড রিসেট করার লিংক পাঠানো হবে।",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = forgotPasswordEmail,
                        onValueChange = { forgotPasswordEmail = it },
                        label = { Text("ইমেইল ঠিকানা (Email)") },
                        placeholder = { Text("rider@example.com") },
                        leadingIcon = { Icon(Icons.Default.Email, contentDescription = null, tint = OrangePrimary) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_password_email_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OrangePrimary,
                            unfocusedBorderColor = Color.DarkGray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.sendPasswordReset(forgotPasswordEmail)
                        showForgotPasswordDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("btn_confirm_send_reset")
                ) {
                    Text("রিসেট লিংক পাঠান", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showForgotPasswordDialog = false },
                    modifier = Modifier.testTag("btn_cancel_forgot_password")
                ) {
                    Text("বাতিল", color = Color.LightGray)
                }
            },
            containerColor = DarkSurface,
            shape = RoundedCornerShape(16.dp)
        )
    }
}


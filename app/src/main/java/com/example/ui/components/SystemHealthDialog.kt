package com.example.ui.components

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.data.SystemHealthReport
import com.example.ui.theme.*

@Composable
fun SystemHealthDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var report by remember { mutableStateOf(inspectSystemHealth(context)) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        report = inspectSystemHealth(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        report = inspectSystemHealth(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                report = inspectSystemHealth(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val allReady = report.isLocationReady && report.isBackgroundReady && report.isNotificationSoundReady

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.86f)
                .widthIn(max = 540.dp)
                .testTag("system_health_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = DarkSurface,
            border = BorderStroke(1.dp, Color.DarkGray.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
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
                            .background(
                                (if (allReady) SuccessGreen else OrangePrimary).copy(alpha = 0.18f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.HealthAndSafety,
                            contentDescription = "সিস্টেম চেক",
                            tint = if (allReady) SuccessGreen else OrangePrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ব্যাকগ্রাউন্ড ও ব্যাটারি হেলথ চেক",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = if (allReady)
                                "সব সিস্টেম সঠিকভাবে প্রস্তুত আছে"
                            else
                                "অর্ডার অ্যালার্ট পেতে নিচের সেটিংস যাচাই করুন",
                            fontSize = 11.sp,
                            color = if (allReady) SuccessGreen else OrangeSecondary
                        )
                    }
                    IconButton(
                        onClick = { report = inspectSystemHealth(context) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_refresh_system_health")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "রিফ্রেশ", tint = BlueAccent)
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("btn_close_system_health")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.LightGray)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Location & GPS Check
                    DiagnosticCard(
                        icon = Icons.Default.LocationOn,
                        title = "১. লোকেশন পারমিশন ও GPS",
                        isHealthy = report.isLocationReady,
                        rows = listOf(
                            "Fine Location (সঠিক GPS)" to (if (report.hasFineLocation) "অনুমোদিত" else "অনুমতি নেই"),
                            "Coarse Location" to (if (report.hasCoarseLocation) "অনুমোদিত" else "অনুমতি নেই"),
                            "ব্যাকগ্রাউন্ড লোকেশন (OS)" to (if (report.hasBackgroundLocation) "চালু / অনুমোদিত" else "শুধুমাত্র অ্যাপ চালু থাকলে"),
                            "GPS ও নেটওয়ার্ক সেন্সর" to when {
                                report.isGpsProviderEnabled -> "GPS চালু আছে"
                                report.isNetworkProviderEnabled -> "শুধু Network চালু"
                                else -> "লোকেশন বন্ধ আছে"
                            }
                        ),
                        primaryActionLabel = if (!report.hasFineLocation) "লোকেশন অনুমতি দিন" else "GPS সেটিংস খুলুন",
                        onPrimaryAction = {
                            if (!report.hasFineLocation) {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            } else {
                                openSafeSettings(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                            }
                        },
                        secondaryActionLabel = "অ্যাপ সেটিংস",
                        onSecondaryAction = {
                            openAppDetailsSettings(context)
                        }
                    )

                    // 2. Battery Optimization & Background Execution Check
                    DiagnosticCard(
                        icon = Icons.Default.BatteryChargingFull,
                        title = "২. ব্যাটারি অপ্টিমাইজেশন ও ব্যাকগ্রাউন্ড",
                        isHealthy = report.isBackgroundReady,
                        rows = listOf(
                            "Battery Optimization" to if (report.isIgnoringBatteryOptimizations)
                                "Unrestricted (অব্যাহতি প্রাপ্ত)"
                            else
                                "Restricted / Optimized (অর্ডার মিস হতে পারে)",
                            "Background Restriction" to if (!report.isBackgroundRestricted)
                                "স্বাভাবিক (চলমান থাকতে পারবে)"
                            else
                                "সীমাবদ্ধ (OS দ্বারা বন্ধ হতে পারে)"
                        ),
                        primaryActionLabel = "ব্যাটারি সেটিংস খুলুন",
                        onPrimaryAction = {
                            val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            if (!openSafeSettings(context, batteryIntent)) {
                                openAppDetailsSettings(context)
                            }
                        },
                        secondaryActionLabel = "অ্যাপ ব্যাটারি তথ্য",
                        onSecondaryAction = {
                            openAppDetailsSettings(context)
                        }
                    )

                    // 3. Notification & Sound Readiness Check
                    DiagnosticCard(
                        icon = Icons.Default.NotificationsActive,
                        title = "৩. নোটিফিকেশন ও সাউন্ড প্রস্তুতি",
                        isHealthy = report.isNotificationSoundReady,
                        rows = listOf(
                            "Notification Permission" to if (report.hasNotificationPermission) "অনুমোদিত" else "অনুমতি প্রয়োজন",
                            "App Notifications" to if (report.areNotificationsEnabled) "চালু আছে" else "বন্ধ আছে",
                            "Ringer Mode" to report.ringerModeLabel,
                            "অ্যালার্ট সাউন্ড ভলিউম" to "${report.alertVolumePercent}%"
                        ),
                        primaryActionLabel = if (!report.hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            "নোটিফিকেশন অনুমতি দিন"
                        } else {
                            "নোটিফিকেশন সেটিংস"
                        },
                        onPrimaryAction = {
                            if (!report.hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                if (!openSafeSettings(context, notifIntent)) {
                                    openAppDetailsSettings(context)
                                }
                            }
                        },
                        secondaryActionLabel = "সাউন্ড ও ভাইব্রেশন টেস্ট",
                        onSecondaryAction = {
                            playTestAlertSoundAndVibration(context)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCard(
    icon: ImageVector,
    title: String,
    isHealthy: Boolean,
    rows: List<Pair<String, String>>,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (isHealthy) SuccessGreen.copy(alpha = 0.45f) else OrangePrimary.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isHealthy) SuccessGreen else OrangePrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = (if (isHealthy) SuccessGreen else PendingYellow).copy(alpha = 0.18f)
                ) {
                    Text(
                        text = if (isHealthy) "প্রস্তুত" else "চেক করুন",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isHealthy) SuccessGreen else PendingYellow,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            HorizontalDivider(color = Color.DarkGray.copy(alpha = 0.4f))

            rows.forEach { (label, status) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = status,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isHealthy) DarkSurface else OrangePrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = primaryActionLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    OutlinedButton(
                        onClick = onSecondaryAction,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 44.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        border = BorderStroke(1.dp, BlueAccent.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = secondaryActionLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = BlueAccent
                        )
                    }
                }
            }
        }
    }
}

fun inspectSystemHealth(context: Context): SystemHealthReport {
    val fineGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarseGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val bgLocationGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val locMgr = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    val gpsOn = runCatching { locMgr?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true }.getOrDefault(false)
    val netOn = runCatching { locMgr?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true }.getOrDefault(false)

    val powerMgr = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val ignoringBatteryOpt = runCatching {
        powerMgr?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    val activityMgr = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val bgRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        runCatching { activityMgr?.isBackgroundRestricted == true }.getOrDefault(false)
    } else {
        false
    }

    val notifPermGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    val notificationsEnabled = runCatching {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }.getOrDefault(true)

    val audioMgr = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val ringerMode = audioMgr?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
    val ringerLabel = when (ringerMode) {
        AudioManager.RINGER_MODE_NORMAL -> "Normal (সাউন্ড চালু)"
        AudioManager.RINGER_MODE_VIBRATE -> "Vibrate Only (সাউন্ড বন্ধ)"
        AudioManager.RINGER_MODE_SILENT -> "Silent (নিঃশব্দ)"
        else -> "Normal"
    }
    val maxVol = audioMgr?.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)?.coerceAtLeast(1) ?: 1
    val curVol = audioMgr?.getStreamVolume(AudioManager.STREAM_NOTIFICATION) ?: maxVol
    val volPct = ((curVol.toFloat() / maxVol.toFloat()) * 100f).toInt().coerceIn(0, 100)

    return SystemHealthReport(
        hasFineLocation = fineGranted,
        hasCoarseLocation = coarseGranted,
        hasBackgroundLocation = bgLocationGranted,
        isGpsProviderEnabled = gpsOn,
        isNetworkProviderEnabled = netOn,
        isIgnoringBatteryOptimizations = ignoringBatteryOpt,
        isBackgroundRestricted = bgRestricted,
        hasNotificationPermission = notifPermGranted,
        areNotificationsEnabled = notificationsEnabled,
        ringerModeLabel = ringerLabel,
        isRingerNormal = ringerMode == AudioManager.RINGER_MODE_NORMAL,
        alertVolumePercent = volPct
    )
}

private fun openSafeSettings(context: Context, intent: Intent): Boolean {
    return try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (!openSafeSettings(context, intent)) {
        Toast.makeText(context, "অ্যাপ সেটিংস খোলা যায়নি", Toast.LENGTH_SHORT).show()
    }
}

@Suppress("DEPRECATION")
private fun playTestAlertSoundAndVibration(context: Context) {
    try {
        val ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        RingtoneManager.getRingtone(context, ringUri)?.play()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator?.vibrate(VibrationEffect.createOneShot(250L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v?.vibrate(VibrationEffect.createOneShot(250L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v?.vibrate(250L)
            }
        }
        Toast.makeText(context, "অ্যালার্ট সাউন্ড ও ভাইব্রেশন টেস্ট চালু হয়েছে", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "টেস্ট সাউন্ড চালানো যায়নি: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.ScreenState
import com.example.ui.AuthScreen
import com.example.ui.PendingApprovalScreen
import com.example.ui.RiderDashboardScreen
import com.example.ui.RiderViewModel
import com.example.ui.VerificationScreen
import com.example.ui.theme.DarkBackground
import com.example.ui.theme.DarkCard
import com.example.ui.theme.FoodRiderTheme
import com.example.ui.theme.OrangePrimary
import com.example.ui.theme.TextSecondary
import com.google.firebase.FirebaseApp

open class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Initialize Firebase
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
        } catch (e: Throwable) {
            Log.e("MainActivity", "Firebase init error: ${e.message}", e)
        }

        setContent {
            FoodRiderTheme {
                val viewModel: RiderViewModel = viewModel()
                val screenState by viewModel.screenState.collectAsState()
                val riderControlSettings by viewModel.riderControlSettings.collectAsState()

                // Request location permissions for live GPS tracking in Italy
                val locationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { permissions ->
                    val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
                    val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
                    if ((fineGranted || coarseGranted) &&
                        screenState == ScreenState.DASHBOARD &&
                        !riderControlSettings.riderAppMaintenanceMode &&
                        riderControlSettings.backgroundLiveGpsTracking
                    ) {
                        Log.i("MainActivity", "Location permission granted on DASHBOARD. Starting live tracking.")
                        viewModel.locationStreamingManager.startLocationUpdates()
                    }
                }

                LaunchedEffect(screenState, riderControlSettings.riderAppMaintenanceMode, riderControlSettings.backgroundLiveGpsTracking) {
                    if (screenState == ScreenState.DASHBOARD &&
                        !riderControlSettings.riderAppMaintenanceMode &&
                        riderControlSettings.backgroundLiveGpsTracking
                    ) {
                        val hasFine = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED

                        if (!hasFine) {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        } else {
                            viewModel.locationStreamingManager.startLocationUpdates()
                        }
                    } else {
                        viewModel.locationStreamingManager.stopLocationUpdates()
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = DarkBackground
                ) {
                    if (riderControlSettings.riderAppMaintenanceMode) {
                        MaintenanceLockScreen(
                            customMessage = riderControlSettings.maintenanceMessage,
                            showLogout = screenState == ScreenState.DASHBOARD || screenState == ScreenState.PENDING_APPROVAL,
                            onRecheck = { viewModel.recheckMaintenanceStatus() },
                            onLogout = { viewModel.logout() }
                        )
                    } else {
                        when (screenState) {
                            ScreenState.AUTH -> AuthScreen(viewModel)
                            ScreenState.VERIFICATION -> VerificationScreen(viewModel)
                            ScreenState.PENDING_APPROVAL -> PendingApprovalScreen(viewModel)
                            ScreenState.DASHBOARD -> RiderDashboardScreen(viewModel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaintenanceLockScreen(
    customMessage: String,
    showLogout: Boolean,
    onRecheck: () -> Unit,
    onLogout: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
            .padding(24.dp)
            .testTag("maintenance_lock_screen"),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(OrangePrimary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = "মেইনটেনেন্স মোড",
                        tint = OrangePrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "রাইডার অ্যাপ মেইনটেনেন্স মোডে আছে",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "App Temporarily Under Maintenance",
                    color = OrangePrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = customMessage.ifBlank {
                        "অ্যাডমিন প্যানেল থেকে সিস্টেম আপডেট বা রক্ষণাবেক্ষণের জন্য রাইডার অ্যাপ সাময়িকভাবে লক করা হয়েছে। অনুগ্রহ করে কিছুক্ষণ পর পুনরায় চেষ্টা করুন।"
                    },
                    color = TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onRecheck,
                    colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("btn_maintenance_recheck")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("পুনরায় যাচাই করুন", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }

                if (showLogout) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onLogout,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_maintenance_logout")
                    ) {
                        Icon(Icons.Default.Logout, contentDescription = null, tint = Color.LightGray)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("লগআউট করুন", color = Color.LightGray, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}


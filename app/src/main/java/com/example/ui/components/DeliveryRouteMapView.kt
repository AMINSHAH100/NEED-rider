package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DeliveryOrder
import com.example.ui.theme.*
import java.util.Locale

@Composable
fun DeliveryRouteMapView(
    order: DeliveryOrder,
    riderLat: Double = 43.5933,
    riderLng: Double = 10.4735,
    isNavigationToCustomer: Boolean = false,
    showExternalNavButton: Boolean = true,
    animatePulse: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Single lightweight radar pulse for live GPS beacon (pauses when dialogs/drawer are open)
    val pulseProgress by if (animatePulse) {
        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulseProgress"
        )
    } else {
        remember { mutableStateOf(0.35f) }
    }
    val pulseRadius = 14f + 22f * pulseProgress
    val pulseAlpha = 0.7f * (1f - pulseProgress)

    // Pre-allocate Canvas objects once across frames to avoid GC & UI thread jank
    val routePath = remember { Path() }
    val gridDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f) }
    val routeDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(20f, 12f), 0f) }
    val routeGlowStroke = remember { Stroke(width = 22f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val routeBorderStroke = remember { Stroke(width = 12f, cap = StrokeCap.Round, join = StrokeJoin.Round) }
    val routeDashStroke = remember(routeDashEffect) {
        Stroke(
            width = 8f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
            pathEffect = routeDashEffect
        )
    }
    val parkCorner = remember { androidx.compose.ui.geometry.CornerRadius(12f, 12f) }

    // Function to launch real Turn-by-Turn GPS Navigation (Google Maps)
    val startNavigation = {
        val targetLat = if (isNavigationToCustomer) order.customerLat else order.restaurantLat
        val targetLng = if (isNavigationToCustomer) order.customerLng else order.restaurantLng
        val label = if (isNavigationToCustomer) order.customerName else order.restaurantName

        openGoogleMapsNavigation(context, targetLat, targetLng, label)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0F172A))
            .border(1.dp, Color(0xFF334155), RoundedCornerShape(18.dp))
    ) {
        // 1. Interactive Canvas Map Layer: Real coordinates interpolated onto visual road grid
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height

            // Background road map grid in Italy
            drawRect(
                color = Color(0xFF1E293B),
                size = Size(canvasW, canvasH)
            )

            // Parks and Green areas in Tuscany/Collesalvetti
            drawRoundRect(
                color = Color(0xFF14532D).copy(alpha = 0.6f),
                topLeft = Offset(canvasW * 0.06f, canvasH * 0.10f),
                size = Size(canvasW * 0.26f, canvasH * 0.24f),
                cornerRadius = parkCorner
            )
            drawRoundRect(
                color = Color(0xFF14532D).copy(alpha = 0.5f),
                topLeft = Offset(canvasW * 0.64f, canvasH * 0.56f),
                size = Size(canvasW * 0.30f, canvasH * 0.32f),
                cornerRadius = parkCorner
            )

            // Main A12 / SS206 highway corridors
            val h1 = canvasH * 0.32f
            val h2 = canvasH * 0.72f
            for (i in 0..1) {
                val y = if (i == 0) h1 else h2
                drawLine(
                    color = Color(0xFF475569),
                    start = Offset(0f, y),
                    end = Offset(canvasW, y),
                    strokeWidth = 20f
                )
                drawLine(
                    color = Color(0xFF334155),
                    start = Offset(0f, y),
                    end = Offset(canvasW, y),
                    strokeWidth = 16f
                )
                drawLine(
                    color = Color(0xFFE2E8F0).copy(alpha = 0.6f),
                    start = Offset(0f, y),
                    end = Offset(canvasW, y),
                    strokeWidth = 2f,
                    pathEffect = gridDashEffect
                )
            }

            val v1 = canvasW * 0.25f
            val v2 = canvasW * 0.75f
            for (i in 0..1) {
                val x = if (i == 0) v1 else v2
                drawLine(
                    color = Color(0xFF475569),
                    start = Offset(x, 0f),
                    end = Offset(x, canvasH),
                    strokeWidth = 20f
                )
                drawLine(
                    color = Color(0xFF334155),
                    start = Offset(x, 0f),
                    end = Offset(x, canvasH),
                    strokeWidth = 16f
                )
                drawLine(
                    color = Color(0xFFE2E8F0).copy(alpha = 0.6f),
                    start = Offset(x, 0f),
                    end = Offset(x, canvasH),
                    strokeWidth = 2f,
                    pathEffect = gridDashEffect
                )
            }

            // Key Route Points:
            val pRider = Offset(v1, canvasH * 0.85f)
            val pRestaurant = Offset(v1, h1)
            val pCorner = Offset(v2, h1)
            val pCustomer = Offset(v2, h2)

            routePath.reset()
            routePath.moveTo(pRestaurant.x, pRestaurant.y)
            routePath.lineTo(pCorner.x, pCorner.y)
            routePath.lineTo(pCustomer.x, pCustomer.y)

            // Outer route glow
            drawPath(
                path = routePath,
                color = OrangePrimary.copy(alpha = 0.35f),
                style = routeGlowStroke
            )
            // Route white border
            drawPath(
                path = routePath,
                color = Color.White,
                style = routeBorderStroke
            )
            // Route dash line
            drawPath(
                path = routePath,
                color = OrangePrimary,
                style = routeDashStroke
            )

            // 1. Restaurant Pin (Pickup)
            drawCircle(color = Color.Black.copy(alpha = 0.5f), radius = 22f, center = pRestaurant.copy(y = pRestaurant.y + 4f))
            drawCircle(color = OrangePrimary, radius = 20f, center = pRestaurant)
            drawCircle(color = Color.White, radius = 8f, center = pRestaurant)

            // 2. Customer Pin (Drop-off)
            drawCircle(color = Color.Black.copy(alpha = 0.5f), radius = 22f, center = pCustomer.copy(y = pCustomer.y + 4f))
            drawCircle(color = SuccessGreen, radius = 20f, center = pCustomer)
            drawCircle(color = Color.White, radius = 8f, center = pCustomer)

            // 3. Live Rider Beacon (Position)
            drawCircle(color = BlueAccent.copy(alpha = pulseAlpha), radius = pulseRadius * 1.5f, center = pRider)
            drawCircle(color = Color.White, radius = 16f, center = pRider)
            drawCircle(color = BlueAccent, radius = 11f, center = pRider)
            drawCircle(color = Color.White, radius = 4f, center = pRider)
        }

        // Overlay UI kept minimal so the map stays focused on route & distance preview
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Compact Route & Distance Bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = DarkSurface.copy(alpha = 0.90f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF334155))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(OrangePrimary.copy(alpha = 0.2f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Route,
                                contentDescription = "রুট দূরত্ব",
                                tint = OrangePrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${String.format(Locale.US, "%.1f", order.distanceKm)} কি.মি. • ~${order.estimatedMinutes} মি.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // Subtle pin legend (Orange = Pickup, Green = Drop-off)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(OrangePrimary, CircleShape)
                        )
                        Text(
                            text = "পিকআপ",
                            fontSize = 10.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "➔",
                            fontSize = 10.sp,
                            color = Color.Gray,
                            maxLines = 1,
                            softWrap = false
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(SuccessGreen, CircleShape)
                        )
                        Text(
                            text = "ডেলিভারি",
                            fontSize = 10.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Bottom GPS Status & External Navigation Bar
            if (showExternalNavButton) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = DarkSurface.copy(alpha = 0.90f),
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(SuccessGreen, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "লাইভ জিপিএস",
                                fontSize = 10.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    Button(
                        onClick = { startNavigation() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("btn_launch_google_maps_nav")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Navigation,
                            contentDescription = "ম্যাপ নেভিগেশন",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isNavigationToCustomer) "কাস্টমারে নেভিগেশন" else "রেস্তোরাঁয় নেভিগেশন",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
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

/**
 * Launch external Turn-by-turn Navigation in Google Maps or default map app
 */
fun openGoogleMapsNavigation(context: Context, destLat: Double, destLng: Double, label: String) {
    try {
        // Preferred: Turn-by-turn navigation in Google Maps app
        val gmmIntentUri = Uri.parse("google.navigation:q=$destLat,$destLng&mode=d")
        val mapIntent = Intent(Intent.ACTION_VIEW, gmmIntentUri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(mapIntent)
    } catch (_: Exception) {
        try {
            // Fallback 1: Generic geo URI
            val geoUri = Uri.parse("geo:$destLat,$destLng?q=$destLat,$destLng(${Uri.encode(label)})")
            val mapIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(mapIntent)
        } catch (_: Exception) {
            try {
                // Fallback 2: Google Maps Web directions
                val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$destLat,$destLng")
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (e: Exception) {
                Toast.makeText(context, "ম্যাপ খুলতে সমস্যা হয়েছে: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

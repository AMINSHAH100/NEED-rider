package com.example.ui.components

import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.rememberAsyncImagePainter
import com.example.ui.theme.*
import java.io.File

@Composable
fun LiveSelfieCaptureDialog(
    onSelfieCaptured: (Uri) -> Unit,
    onDismiss: () -> Unit,
    onFallbackSystemCamera: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var capturedUri by remember { mutableStateOf<Uri?>(null) }
    var isCapturing by remember { mutableStateOf(false) }
    var isCameraReady by remember { mutableStateOf(false) }
    var isFrontCamera by remember { mutableStateOf(true) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    BackHandler(enabled = true) {
        onDismiss()
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        color = Color.Black
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top / Main Camera Viewport (Always leaves room for bottom capture bar)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color.Black)
            ) {
                if (capturedUri == null) {
                    // Live Front Camera Preview
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val previewView = PreviewView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            }

                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                try {
                                    val cameraProvider = cameraProviderFuture.get()
                                    cameraProviderRef = cameraProvider

                                    val preview = Preview.Builder().build().also {
                                        it.surfaceProvider = previewView.surfaceProvider
                                    }
                                    val capture = ImageCapture.Builder()
                                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                        .build()
                                    imageCapture = capture

                                    val hasFront = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                                    isFrontCamera = hasFront
                                    val selector = if (hasFront) {
                                        CameraSelector.DEFAULT_FRONT_CAMERA
                                    } else {
                                        CameraSelector.DEFAULT_BACK_CAMERA
                                    }

                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        preview,
                                        capture
                                    )
                                    isCameraReady = true
                                    cameraError = null
                                } catch (e: Exception) {
                                    Log.e("LiveSelfieCapture", "CameraX bind error: ${e.message}", e)
                                    isCameraReady = false
                                    cameraError = "ফ্রন্ট ক্যামেরা চালু করা যায়নি: ${e.localizedMessage}"
                                }
                            }, ContextCompat.getMainExecutor(ctx))

                            previewView
                        }
                    )

                    // Face oval guide overlay
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val ovalWidth = minOf(size.width * 0.65f, size.height * 0.48f)
                        val ovalHeight = ovalWidth * 1.28f
                        val left = (size.width - ovalWidth) / 2f
                        val top = (size.height - ovalHeight) / 2f

                        drawOval(
                            color = OrangePrimary.copy(alpha = 0.85f),
                            topLeft = Offset(left, top),
                            size = Size(ovalWidth, ovalHeight),
                            style = Stroke(
                                width = 4.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(22f, 14f), 0f)
                            )
                        )
                    }
                } else {
                    // Captured Selfie Preview
                    Image(
                        painter = rememberAsyncImagePainter(model = capturedUri),
                        contentDescription = "Captured Live Selfie",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                // Top Header Bar inside viewport
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "লাইভ সেলফি ভেরিফিকেশন",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Take Live Selfie (Front Camera Only)",
                            color = OrangeSecondary,
                            fontSize = 11.sp
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                            .testTag("btn_close_selfie_camera")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "বন্ধ করুন", tint = Color.White)
                    }
                }
            }

            // Dedicated Bottom Control Panel (Always visible above system navigation bar)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF141414))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (cameraError != null) {
                    Text(
                        text = cameraError ?: "",
                        color = Color(0xFFFF8A80),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    if (onFallbackSystemCamera != null) {
                        Button(
                            onClick = {
                                onDismiss()
                                onFallbackSystemCamera()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("btn_fallback_system_camera")
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("ডিভাইস ক্যামেরা চালু করুন", fontWeight = FontWeight.Bold)
                        }
                    }
                } else if (capturedUri == null) {
                    Text(
                        text = "আপনার মুখটি ফ্রেমের মাঝখানে রাখুন ও স্পষ্ট আলোতে ছবি তুলুন",
                        color = Color.White,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val capture = imageCapture
                            if (capture == null || !isCameraReady) {
                                cameraError = "ক্যামেরা প্রস্তুত হয়নি। আবার চেষ্টা করুন।"
                                return@Button
                            }
                            isCapturing = true
                            val photoFile = File(
                                context.cacheDir,
                                "live_selfie_${System.currentTimeMillis()}.jpg"
                            )
                            val metadata = ImageCapture.Metadata().apply {
                                isReversedHorizontal = isFrontCamera
                            }
                            val outputOptions = ImageCapture.OutputFileOptions.Builder(photoFile)
                                .setMetadata(metadata)
                                .build()

                            capture.takePicture(
                                outputOptions,
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        isCapturing = false
                                        if (photoFile.exists() && photoFile.length() > 0L) {
                                            capturedUri = createFileProviderUri(context, photoFile)
                                        } else if (outputFileResults.savedUri != null) {
                                            capturedUri = outputFileResults.savedUri
                                        } else {
                                            cameraError = "ছবি সংরক্ষণ করা যায়নি, অনুগ্রহ করে আবার তুলুন।"
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        isCapturing = false
                                        Log.e("LiveSelfieCapture", "takePicture error: ${exception.message}", exception)
                                        cameraError = "সেলফি ক্যাপচার ব্যর্থ হয়েছে: ${exception.localizedMessage}"
                                    }
                                }
                            )
                        },
                        enabled = !isCapturing && isCameraReady,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = OrangePrimary),
                        modifier = Modifier
                            .height(56.dp)
                            .fillMaxWidth()
                            .testTag("btn_capture_live_selfie")
                    ) {
                        if (isCapturing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("ক্যাপচার হচ্ছে...", color = Color.White, fontWeight = FontWeight.Bold)
                        } else if (!isCameraReady) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("ফ্রন্ট ক্যামেরা চালু হচ্ছে...", color = Color.White)
                        } else {
                            Icon(Icons.Default.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("সেলফি তুলুন (Capture Selfie)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }

                    if (onFallbackSystemCamera != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                onDismiss()
                                onFallbackSystemCamera()
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("btn_use_device_front_camera")
                        ) {
                            Text(
                                text = "সমস্যা হলে ডিভাইস ফ্রন্ট ক্যামেরা দিয়ে তুলুন",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    Text(
                        text = "সেলফিটি কি স্পষ্ট দেখা যাচ্ছে?",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { capturedUri = null },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("btn_retake_selfie"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("আবার তুলুন")
                        }
                        Button(
                            onClick = {
                                capturedUri?.let { onSelfieCaptured(it) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("btn_confirm_selfie"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("নিশ্চিত করুন", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {
            }
        }
    }
}

fun createTempImageUri(context: Context, prefix: String): Uri {
    val file = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.jpg")
    return createFileProviderUri(context, file)
}

fun createFileProviderUri(context: Context, file: File): Uri {
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}

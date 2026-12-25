package com.jarvis.agent.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.ui.theme.JarvisColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class ScanCallout(val key: String, val value: String)

/**
 * Full-screen Stark Lab "Diagnostic Scan" HUD using CameraX Preview + in-memory ImageCapture.
 * Frames are compressed to JPEG (max 1080px wide), sent to Gemini Vision, and immediately
 * recycled/discarded — never saved to disk.
 */
@Composable
fun DiagnosticScanScreen(
    matrix: AiMatrix,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onAnalyzeFrame: suspend (jpegBase64: String) -> Result<String>,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var callouts by remember { mutableStateOf<List<ScanCallout>>(emptyList()) }
    var reticleTick by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isScanning) {
        while (true) {
            reticleTick += if (isScanning) 0.14f else 0.04f
            delay(33L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasCameraPermission) {
            val previewView = remember {
                PreviewView(context).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            }

            DisposableEffect(lifecycleOwner) {
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                val executor = ContextCompat.getMainExecutor(context)
                var providerRef: ProcessCameraProvider? = null
                cameraProviderFuture.addListener({
                    try {
                        val provider = cameraProviderFuture.get()
                        providerRef = provider
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val capture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .build()
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            capture
                        )
                        imageCapture = capture
                    } catch (e: Exception) {
                        errorMessage = "Camera initialization failed: ${e.message ?: "unknown"}"
                    }
                }, executor)

                onDispose {
                    runCatching { providerRef?.unbindAll() }
                    imageCapture = null
                }
            }

            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Stark Lab Viewfinder Overlay (brackets + rotating dotted orbital rings)
        StarkReticleOverlay(
            accent = matrix.primaryColor,
            secondary = matrix.secondaryColor,
            tick = reticleTick,
            isScanning = isScanning,
            modifier = Modifier.fillMaxSize()
        )

        // Top Telemetry Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xCC060B12),
                border = BorderStroke(1.dp, matrix.primaryColor.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(
                        text = "DIAGNOSTIC SCAN // ${matrix.displayName}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = matrix.primaryColor
                    )
                    Text(
                        text = if (isScanning) "OPTICS: ANALYZING FRAME…" else "OPTICS: LOCKED · IN-MEMORY ONLY",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        color = JarvisColors.TextPrimary.copy(alpha = 0.85f)
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xCC060B12),
                border = BorderStroke(1.dp, matrix.primaryColor.copy(alpha = 0.45f))
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close scanner",
                        tint = JarvisColors.TextPrimary
                    )
                }
            }
        }

        // Floating Callout Cards & Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!hasCameraPermission) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xDD080E16),
                    border = BorderStroke(1.dp, matrix.primaryColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Camera permission is required for Diagnostic Scan.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = JarvisColors.TextPrimary
                        )
                        Button(
                            onClick = onRequestCameraPermission,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = matrix.primaryColor,
                                contentColor = matrix.backgroundColor
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Grant Camera Permission", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                if (errorMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xDD2A1215),
                        border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = JarvisColors.ErrorRed,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (callouts.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xD9070D15),
                        border = BorderStroke(1.dp, matrix.primaryColor.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            callouts.forEach { item ->
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = "${item.key}: ",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = matrix.primaryColor
                                    )
                                    Text(
                                        text = item.value,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = JarvisColors.TextPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val cap = imageCapture ?: return@Button
                        if (isScanning) return@Button
                        isScanning = true
                        errorMessage = null
                        val executor = ContextCompat.getMainExecutor(context)
                        cap.takePicture(
                            executor,
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    scope.launch {
                                        val base64 = withContext(Dispatchers.Default) {
                                            try {
                                                encodeImageProxyToJpegBase64(image, maxWidth = 1080, quality = 78)
                                            } finally {
                                                image.close()
                                            }
                                        }
                                        if (base64.isNullOrBlank()) {
                                            errorMessage = "Unable to encode camera frame."
                                            isScanning = false
                                            return@launch
                                        }
                                        val result = onAnalyzeFrame(base64)
                                        result.onSuccess { text ->
                                            callouts = parseCallouts(text)
                                        }.onFailure { err ->
                                            errorMessage = err.message ?: "Vision scan failed."
                                        }
                                        isScanning = false
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    errorMessage = "Capture failed: ${exception.message ?: "error"}"
                                    isScanning = false
                                }
                            }
                        )
                    },
                    enabled = !isScanning && imageCapture != null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = matrix.primaryColor,
                        contentColor = matrix.backgroundColor
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            color = matrix.backgroundColor,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scanning Target…", fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusStrong,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan Target", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StarkReticleOverlay(
    accent: Color,
    secondary: Color,
    tick: Float,
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height * 0.44f
        val minDim = min(size.width, size.height)
        val rOuter = minDim * 0.30f
        val rInner = minDim * 0.21f
        val bracket = minDim * 0.085f
        val padX = size.width * 0.09f
        val topY = size.height * 0.16f
        val botY = size.height * 0.72f
        val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Square)

        // Chamfered corner brackets
        val corners = listOf(
            Path().apply {
                moveTo(padX, topY + bracket); lineTo(padX, topY + 14f); lineTo(padX + 14f, topY); lineTo(padX + bracket, topY)
            },
            Path().apply {
                moveTo(size.width - padX - bracket, topY); lineTo(size.width - padX - 14f, topY); lineTo(size.width - padX, topY + 14f); lineTo(size.width - padX, topY + bracket)
            },
            Path().apply {
                moveTo(padX, botY - bracket); lineTo(padX, botY - 14f); lineTo(padX + 14f, botY); lineTo(padX + bracket, botY)
            },
            Path().apply {
                moveTo(size.width - padX - bracket, botY); lineTo(size.width - padX - 14f, botY); lineTo(size.width - padX, botY - 14f); lineTo(size.width - padX, botY - bracket)
            }
        )
        corners.forEach { drawPath(it, color = accent.copy(alpha = if (isScanning) 0.95f else 0.72f), style = stroke) }

        // Rotating dotted orbital rings
        val outerDots = 36
        for (i in 0 until outerDots) {
            val rad = Math.toRadians((tick * 18f + i * (360f / outerDots)).toDouble())
            val major = i % 3 == 0
            drawCircle(
                color = accent.copy(alpha = if (major) 0.85f else 0.35f),
                radius = (if (major) 2.2f else 1.2f).dp.toPx(),
                center = Offset(cx + cos(rad).toFloat() * rOuter, cy + sin(rad).toFloat() * rOuter)
            )
        }

        val innerDots = 20
        for (i in 0 until innerDots) {
            val rad = Math.toRadians((-tick * 28f + i * (360f / innerDots)).toDouble())
            drawCircle(
                color = secondary.copy(alpha = if (isScanning) 0.9f else 0.55f),
                radius = 1.6.dp.toPx(),
                center = Offset(cx + cos(rad).toFloat() * rInner, cy + sin(rad).toFloat() * rInner)
            )
        }

        // Crisp center crosshair ticks
        val cross = 12.dp.toPx()
        drawLine(accent.copy(alpha = 0.8f), Offset(cx - cross, cy), Offset(cx - 4.dp.toPx(), cy), 1.5.dp.toPx())
        drawLine(accent.copy(alpha = 0.8f), Offset(cx + 4.dp.toPx(), cy), Offset(cx + cross, cy), 1.5.dp.toPx())
        drawLine(accent.copy(alpha = 0.8f), Offset(cx, cy - cross), Offset(cx, cy - 4.dp.toPx()), 1.5.dp.toPx())
        drawLine(accent.copy(alpha = 0.8f), Offset(cx, cy + 4.dp.toPx()), Offset(cx, cy + cross), 1.5.dp.toPx())
    }
}

private fun parseCallouts(rawText: String): List<ScanCallout> {
    val parsed = rawText.lines()
        .map { it.trim().removePrefix("-").removePrefix("•").trim() }
        .filter { it.contains(":") }
        .map { line ->
            val key = line.substringBefore(":").trim().uppercase().take(16)
            val value = line.substringAfter(":").trim()
            ScanCallout(key, value)
        }
        .filter { it.key.isNotBlank() && it.value.isNotBlank() }
        .take(6)

    return if (parsed.isNotEmpty()) parsed else listOf(ScanCallout("SCAN", rawText.trim().take(280)))
}

private fun encodeImageProxyToJpegBase64(image: ImageProxy, maxWidth: Int, quality: Int): String? {
    var decoded: Bitmap? = null
    var rotated: Bitmap? = null
    var scaled: Bitmap? = null
    return try {
        val rawBytes = if (image.format == ImageFormat.JPEG) {
            val buf = image.planes[0].buffer
            ByteArray(buf.remaining()).also { buf.get(it) }
        } else {
            yuvToJpegBytes(image) ?: return null
        }

        decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val degrees = image.imageInfo.rotationDegrees.toFloat()
        val upright = if (degrees != 0f) {
            val m = Matrix().apply { postRotate(degrees) }
            rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
            rotated
        } else {
            decoded
        }

        val finalBmp = if (upright.width > maxWidth) {
            val ratio = maxWidth.toFloat() / upright.width.toFloat()
            val targetH = (upright.height * ratio).toInt().coerceAtLeast(1)
            scaled = Bitmap.createScaledBitmap(upright, maxWidth, targetH, true)
            scaled
        } else {
            upright
        }

        val out = ByteArrayOutputStream()
        if (!finalBmp.compress(Bitmap.CompressFormat.JPEG, quality, out)) return null
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    } catch (_: Exception) {
        null
    } finally {
        scaled?.let { if (!it.isRecycled) it.recycle() }
        rotated?.let { if (!it.isRecycled) it.recycle() }
        decoded?.let { if (!it.isRecycled) it.recycle() }
    }
}

private fun yuvToJpegBytes(image: ImageProxy): ByteArray? {
    return try {
        val yBuffer = image.planes[0].buffer
        val uBuffer = image.planes[1].buffer
        val vBuffer = image.planes[2].buffer
        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()
        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)
        val yuv = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
        val out = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, image.width, image.height), 82, out)
        out.toByteArray()
    } catch (_: Exception) {
        null
    }
}

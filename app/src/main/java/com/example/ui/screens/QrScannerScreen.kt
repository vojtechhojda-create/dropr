package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.core.pairing.DroprTicketRouter
import com.example.core.pairing.QrBarcodeDecoder
import com.example.ui.theme.StatusError
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen offline QR scanner powered by CameraX + ZXing core.
 * Parses `dropr://pair?...` and `dropr://hs?...` tickets locally without network calls or logging.
 */
@Composable
fun QrScannerScreen(
    onTicketScanned: (String) -> Unit,
    onManualFallback: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraError by remember { mutableStateOf(false) }
    var invalidCodeVisible by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var zoomedIn by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    val handlingScan = remember { AtomicBoolean(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(invalidCodeVisible) {
        if (invalidCodeVisible) {
            delay(1_800L)
            invalidCodeVisible = false
            handlingScan.set(false)
        }
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(750L)
            focusPoint = null
        }
    }

    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (hasCameraPermission && !cameraError) {
            val previewView = remember {
                PreviewView(context).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            }
            val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
            val decoder = remember { QrBarcodeDecoder() }

            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(activeCamera) {
                        detectTapGestures { offset ->
                            focusPoint = offset
                            val cam = activeCamera ?: return@detectTapGestures
                            runCatching {
                                val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                                val action = FocusMeteringAction.Builder(point).build()
                                cam.cameraControl.startFocusAndMetering(action)
                            }
                        }
                    },
            )

            DisposableEffect(lifecycleOwner, previewView) {
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                val mainExecutor = ContextCompat.getMainExecutor(context)

                cameraProviderFuture.addListener(
                    {
                        runCatching {
                            val provider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                try {
                                    if (!handlingScan.get()) {
                                        val plane = imageProxy.planes.firstOrNull()
                                        if (plane != null) {
                                            val buffer = plane.buffer
                                            val bytes = ByteArray(buffer.remaining())
                                            buffer.get(bytes)
                                            val decoded = decoder.decodeYuvPlane(
                                                yBytes = bytes,
                                                width = imageProxy.width,
                                                height = imageProxy.height,
                                                rowStride = plane.rowStride,
                                            )
                                            if (decoded != null && handlingScan.compareAndSet(false, true)) {
                                                val parsed = DroprTicketRouter.parse(decoded)
                                                mainExecutor.execute {
                                                    if (parsed != null) {
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        onTicketScanned(decoded)
                                                    } else {
                                                        invalidCodeVisible = true
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } finally {
                                    imageProxy.close()
                                }
                            }

                            provider.unbindAll()
                            val camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                            activeCamera = camera
                            hasFlash = camera.cameraInfo.hasFlashUnit()
                        }.onFailure {
                            cameraError = true
                        }
                    },
                    mainExecutor,
                )

                onDispose {
                    runCatching {
                        if (cameraProviderFuture.isDone) {
                            cameraProviderFuture.get().unbindAll()
                        }
                    }
                    activeCamera = null
                    analyzerExecutor.shutdown()
                }
            }

            ScannerViewfinderOverlay(
                accentColor = MaterialTheme.colorScheme.primary,
                errorActive = invalidCodeVisible,
            )

            focusPoint?.let { point ->
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f),
                        radius = 28.dp.toPx(),
                        center = point,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
        } else {
            ScannerPermissionOrErrorState(
                isError = cameraError,
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onManualFallback = onManualFallback,
            )
        }

        // Top overlay bar with Close, Title, and Torch toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("qr_scanner_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White,
                    )
                }
            }
            Text(
                text = stringResource(R.string.qr_scanner_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasCameraPermission && !cameraError) {
                    Surface(
                        shape = CircleShape,
                        color = if (zoomedIn) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                        } else {
                            Color.Black.copy(alpha = 0.45f)
                        },
                    ) {
                        IconButton(
                            onClick = {
                                val next = !zoomedIn
                                zoomedIn = next
                                runCatching {
                                    activeCamera?.cameraControl?.setZoomRatio(if (next) 2.0f else 1.0f)
                                }
                            },
                            modifier = Modifier.testTag("qr_scanner_zoom_button"),
                        ) {
                            Text(
                                text = stringResource(
                                    if (zoomedIn) R.string.qr_scanner_zoom_2x else R.string.qr_scanner_zoom_1x
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (zoomedIn) MaterialTheme.colorScheme.onPrimary else Color.White,
                            )
                        }
                    }
                }
                if (hasCameraPermission && !cameraError && hasFlash) {
                    Surface(
                        shape = CircleShape,
                        color = if (torchEnabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                        } else {
                            Color.Black.copy(alpha = 0.45f)
                        },
                    ) {
                        IconButton(
                            onClick = {
                                val next = !torchEnabled
                                torchEnabled = next
                                runCatching { activeCamera?.cameraControl?.enableTorch(next) }
                            },
                            modifier = Modifier.testTag("qr_scanner_torch_button"),
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                                contentDescription = stringResource(R.string.qr_scanner_torch),
                                tint = if (torchEnabled) MaterialTheme.colorScheme.onPrimary else Color.White,
                            )
                        }
                    }
                }
            }
        }

        // Bottom hint & invalid-code banner when camera is active
        if (hasCameraPermission && !cameraError) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp)
                    .align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedVisibility(
                    visible = invalidCodeVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StatusError.copy(alpha = 0.92f),
                    ) {
                        Text(
                            text = stringResource(R.string.qr_scanner_invalid),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.58f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCodeScanner,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.qr_scanner_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.92f),
                            textAlign = TextAlign.Start,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onManualFallback,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("qr_scanner_manual_button"),
                ) {
                    Text(
                        text = stringResource(R.string.pair_tab_manual),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerViewfinderOverlay(
    accentColor: Color,
    errorActive: Boolean,
) {
    val infinite = rememberInfiniteTransition(label = "qr_scan_beam")
    val beamFraction by infinite.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "beam_y",
    )
    val frameColor = if (errorActive) StatusError else accentColor

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val boxSide = minOf(size.width, size.height) * 0.66f
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) * 0.44f
        val cornerRadius = 26.dp.toPx()

        // Dimmed backdrop
        drawRect(color = Color.Black.copy(alpha = 0.56f))

        // Clear viewfinder cutout
        val cutout = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top, left + boxSide, top + boxSide),
                    cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                )
            )
        }
        drawPath(path = cutout, color = Color.Transparent, blendMode = BlendMode.Clear)

        // Subtle outer border
        drawRoundRect(
            color = Color.White.copy(alpha = 0.25f),
            topLeft = Offset(left, top),
            size = Size(boxSide, boxSide),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius),
            style = Stroke(width = 1.5.dp.toPx()),
        )

        // Corner brackets
        val strokePx = 4.dp.toPx()
        val bracketLen = 30.dp.toPx()
        val cStyle = Stroke(width = strokePx, cap = StrokeCap.Round)
        val r = cornerRadius

        // Top-left
        drawPath(
            Path().apply {
                moveTo(left, top + bracketLen)
                lineTo(left, top + r)
                quadraticTo(left, top, left + r, top)
                lineTo(left + bracketLen, top)
            },
            color = frameColor,
            style = cStyle,
        )
        // Top-right
        drawPath(
            Path().apply {
                moveTo(left + boxSide - bracketLen, top)
                lineTo(left + boxSide - r, top)
                quadraticTo(left + boxSide, top, left + boxSide, top + r)
                lineTo(left + boxSide, top + bracketLen)
            },
            color = frameColor,
            style = cStyle,
        )
        // Bottom-left
        drawPath(
            Path().apply {
                moveTo(left, top + boxSide - bracketLen)
                lineTo(left, top + boxSide - r)
                quadraticTo(left, top + boxSide, left + r, top + boxSide)
                lineTo(left + bracketLen, top + boxSide)
            },
            color = frameColor,
            style = cStyle,
        )
        // Bottom-right
        drawPath(
            Path().apply {
                moveTo(left + boxSide - bracketLen, top + boxSide)
                lineTo(left + boxSide - r, top + boxSide)
                quadraticTo(left + boxSide, top + boxSide, left + boxSide, top + boxSide - r)
                lineTo(left + boxSide, top + boxSide - bracketLen)
            },
            color = frameColor,
            style = cStyle,
        )

        // Animated scan beam
        val beamY = top + boxSide * beamFraction
        drawLine(
            color = frameColor.copy(alpha = 0.85f),
            start = Offset(left + 16.dp.toPx(), beamY),
            end = Offset(left + boxSide - 16.dp.toPx(), beamY),
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun ScannerPermissionOrErrorState(
    isError: Boolean,
    onRequestPermission: () -> Unit,
    onManualFallback: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(68.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Text(
                text = stringResource(
                    if (isError) R.string.qr_scanner_error_title else R.string.qr_scanner_permission_title
                ),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(
                    if (isError) R.string.qr_scanner_error_body else R.string.qr_scanner_permission_body
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            if (!isError) {
                Button(
                    onClick = onRequestPermission,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("qr_scanner_grant_camera_button"),
                ) {
                    Text(stringResource(R.string.banner_grant))
                }
            }
            OutlinedButton(
                onClick = onManualFallback,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.pair_tab_manual))
            }
        }
    }
}

package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HdrPlus
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Queue
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.isp.BackgroundIspJob
import com.example.isp.QueueJobStatus
import com.example.ui.AppTab
import com.example.ui.CaptureMode
import com.example.ui.NightExposurePreset
import com.example.ui.ProCamUiState
import com.example.ui.ProCamViewModel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import com.example.ui.components.CompactToggleChip
import com.example.ui.components.FocusReticle3D
import com.example.ui.components.MiniHistogramOverlay
import com.example.ui.components.ProSliderControl
import com.example.ui.components.ProcessingGyroOrb3D
import com.example.ui.components.ShutterIris3DRing
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.entrance3D
import com.example.ui.components.pressTilt3D
import com.example.ui.components.shimmerSweep
import com.example.ui.theme.HdrEmerald
import com.example.ui.theme.OneUiBlue
import com.example.ui.theme.OneUiOutline
import com.example.ui.theme.OneUiSurface
import com.example.ui.theme.OneUiSurfaceElevated
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    state: ProCamUiState,
    viewModel: ProCamViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var showProDrawer by remember { mutableStateOf(false) }
    var flipSpinTurns by remember { mutableStateOf(0f) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        hasCameraPermission = perms[Manifest.permission.CAMERA] == true
    }

    val autoGalleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.enqueuePhotoFromPickerAuto(uri)
    }

    var activeSurfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var viewfinderSize by remember { mutableStateOf(IntSize.Zero) }
    val currentZoom by rememberUpdatedStateZoom(state.zoomRatio)

    // Real hardware accelerometer horizon level
    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var lastEmitMs = 0L
        var lastReportedDeg = 999f
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = System.currentTimeMillis()
                if (now - lastEmitMs < 60L) return
                lastEmitMs = now
                val ax = event.values[0]
                val ay = event.values[1]
                val angleDeg = (atan2(ax.toDouble(), ay.toDouble()) * 180.0 / PI).toFloat()
                if (abs(angleDeg - lastReportedDeg) >= 0.4f) {
                    lastReportedDeg = angleDeg
                    viewModel.updateHorizonRoll(angleDeg.coerceIn(-45f, 45f))
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (sensorManager != null && accel != null) {
            sensorManager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            sensorManager?.unregisterListener(listener)
        }
    }

    DisposableEffect(hasCameraPermission, state.selectedLensId, activeSurfaceTexture, state.manualSettings.rawDngEnabled) {
        val st = activeSurfaceTexture
        val lensId = state.selectedLensId
        if (hasCameraPermission && st != null && lensId != null) {
            viewModel.cameraController.openCamera(lensId, st, state.manualSettings)
        }
        onDispose {
            viewModel.cameraController.closeCamera()
        }
    }

    val activeJobsCount = state.queueJobs.count {
        it.status == QueueJobStatus.QUEUED || it.status == QueueJobStatus.PROCESSING
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Top One UI Quick Bar: Upscale selector + Queue Status + Grid + Pro Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Instant 2x / 4x / 8x Upscale Switcher with 3D press bounce + shimmer
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(2, 4, 8).forEach { factor ->
                    val selected = state.autoUpscaleFactor == factor
                    val inter = remember { MutableInteractionSource() }
                    val bg by animateColorAsState(if (selected) ProAmber else OneUiSurfaceElevated, tween(220), label = "up_bg")
                    val fg by animateColorAsState(if (selected) Color.Black else TextSecondary, tween(220), label = "up_fg")
                    val popScale by animateFloatAsState(
                        targetValue = if (selected) 1.06f else 0.96f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                        label = "up_scale"
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = bg,
                        border = BorderStroke(1.dp, if (selected) ProAmber else OneUiOutline),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .graphicsLayer {
                                scaleX = popScale
                                scaleY = popScale
                            }
                            .pressTilt3D(inter, tiltDegrees = 7f, pressedScale = 0.90f)
                            .shimmerSweep(enabled = selected, accent = Color.White, durationMs = 2400, alpha = 0.25f)
                            .clickable(interactionSource = inter, indication = null) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.setAutoUpscaleFactor(factor)
                            }
                            .testTag("camera_upscale_${factor}x")
                    ) {
                        Text(
                            text = "${factor}x",
                            color = fg,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Live Background Processing Queue button with 3D gyroscope orb
                val qInter = remember { MutableInteractionSource() }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (activeJobsCount > 0) HdrEmerald.copy(alpha = 0.22f) else OneUiSurfaceElevated,
                    border = BorderStroke(1.dp, if (activeJobsCount > 0) HdrEmerald else OneUiOutline),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .pressTilt3D(qInter, tiltDegrees = 6f, pressedScale = 0.92f)
                        .shimmerSweep(enabled = activeJobsCount > 0, accent = HdrEmerald, durationMs = 1500, alpha = 0.22f)
                        .clickable(interactionSource = qInter, indication = null) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setQueueSheetVisible(true)
                        }
                        .testTag("open_queue_btn")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        if (activeJobsCount > 0) {
                            ProcessingGyroOrb3D(
                                accent = HdrEmerald,
                                secondary = ProAmber,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("$activeJobsCount AUTO", color = HdrEmerald, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.Queue, contentDescription = "Background queue", tint = OneUiBlue, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (state.queueJobs.isNotEmpty()) "${state.queueJobs.size} DONE" else "AUTO Q",
                                color = TextPrimary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.toggleGrid()
                    },
                    modifier = Modifier.testTag("toggle_grid_btn")
                ) {
                    val gridRot by animateFloatAsState(if (state.showGrid) 0f else 15f, spring(0.5f), label = "grid_rot")
                    Icon(
                        Icons.Rounded.GridOn,
                        contentDescription = "Toggle grid",
                        tint = if (state.showGrid) ProAmber else TextSecondary,
                        modifier = Modifier.graphicsLayer { rotationZ = gridRot }
                    )
                }
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showProDrawer = !showProDrawer
                    },
                    modifier = Modifier.testTag("toggle_pro_controls_btn")
                ) {
                    val tuneRot by animateFloatAsState(if (showProDrawer) 90f else 0f, spring(0.55f), label = "tune_rot")
                    Icon(
                        Icons.Rounded.Tune,
                        contentDescription = "Manual Pro controls",
                        tint = if (showProDrawer) ProAmber else TextSecondary,
                        modifier = Modifier.graphicsLayer { rotationZ = tuneRot }
                    )
                }
            }
        }

        // Viewfinder Frame with 3D lens flip + live mode border aura
        val activeModeAccent by animateColorAsState(
            targetValue = when {
                state.isRecording || state.captureMode.isVideo -> RecRed
                state.captureMode == CaptureMode.NIGHT -> OneUiBlue
                state.captureMode == CaptureMode.HDR10 || state.captureMode == CaptureMode.AUTO_DSLR -> HdrEmerald
                else -> ProAmber
            },
            animationSpec = tween(320),
            label = "vf_mode_accent"
        )
        val lensVeilAlpha by animateFloatAsState(
            targetValue = if (state.isSwitchingLens) 0.62f else 0f,
            animationSpec = tween(durationMillis = 180),
            label = "lens_switch_veil"
        )
        val lensFlipRotY by animateFloatAsState(
            targetValue = if (state.isSwitchingLens) 16f else 0f,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            label = "lens_flip_roty"
        )
        val lensFlipScale by animateFloatAsState(
            targetValue = if (state.isSwitchingLens) 0.94f else 1f,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            label = "lens_flip_scale"
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .graphicsLayer {
                    rotationY = lensFlipRotY
                    scaleX = lensFlipScale
                    scaleY = lensFlipScale
                    cameraDistance = 16f * density
                }
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF0B0C10))
                .border(
                    width = if (state.isRecording) 2.dp else 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            activeModeAccent.copy(alpha = if (state.isRecording) 0.85f else 0.35f),
                            OneUiOutline.copy(alpha = 0.7f)
                        )
                    ),
                    shape = RoundedCornerShape(28.dp)
                )
                .onSizeChanged { viewfinderSize = it }
                .pointerInput(hasCameraPermission) {
                    if (!hasCameraPermission) return@pointerInput
                    detectTapGestures { offset ->
                        val w = viewfinderSize.width.coerceAtLeast(1)
                        val h = viewfinderSize.height.coerceAtLeast(1)
                        viewModel.triggerFocusAt(offset.x / w, offset.y / h)
                    }
                }
                .pointerInput(hasCameraPermission) {
                    if (!hasCameraPermission) return@pointerInput
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (abs(zoomChange - 1f) > 0.008f) {
                            viewModel.setZoomRatio(currentZoom * zoomChange)
                        }
                    }
                }
        ) {
            if (hasCameraPermission) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    activeSurfaceTexture = st
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    activeSurfaceTexture = null
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFF10131C), Color(0xFF06070A))))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ProAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ProAmber.copy(alpha = 0.45f)),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = ProAmber, modifier = Modifier.size(32.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("A52s Max-Power Auto Camera", style = MaterialTheme.typography.headlineMedium, color = TextPrimary, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Every capture auto-runs in the background at 100% CPU: Scene Analysis → MFNR → HDR10+ → Color Match → DSLR Bokeh → ${state.autoUpscaleFactor}x Upscale → Gallery Save.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = {
                            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.testTag("grant_camera_permission_btn")
                    ) {
                        Text("Enable Hardware Camera", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { viewModel.runAutoBackgroundSampleShot() },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, HdrEmerald.copy(alpha = 0.6f)),
                        modifier = Modifier.testTag("auto_run_sample_btn")
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = HdrEmerald, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test ${state.autoUpscaleFactor}x Auto Queue Now", color = HdrEmerald)
                    }
                }
            }

            // Rule of thirds + live horizon level indicator
            if (state.showGrid && hasCameraPermission) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val lineCol = Color.White.copy(alpha = 0.16f)
                    drawLine(lineCol, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), 1f)
                    drawLine(lineCol, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), 1f)
                    drawLine(lineCol, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), 1f)
                    drawLine(lineCol, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), 1f)

                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val isLevel = abs(state.horizonRollDeg) <= 1.5f
                    val levelColor = if (isLevel) HdrEmerald else ProAmber.copy(alpha = 0.85f)
                    val rad = (state.horizonRollDeg * PI / 180.0).toFloat()
                    val halfLen = 42f
                    val dx = kotlin.math.cos(rad) * halfLen
                    val dy = kotlin.math.sin(rad) * halfLen
                    // Fixed reference ticks
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(cx - 64f, cy), Offset(cx - 48f, cy), 2f)
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(cx + 48f, cy), Offset(cx + 64f, cy), 2f)
                    // Dynamic live horizon line
                    drawLine(levelColor, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), if (isLevel) 3.5f else 2.2f, cap = StrokeCap.Round)
                }
            }

            // Tactile 3D autofocus lock reticle
            val fp = state.focusPointNorm
            if (fp != null && hasCameraPermission) {
                FocusReticle3D(
                    normX = fp.first,
                    normY = fp.second,
                    accent = ProAmber,
                    lockColor = HdrEmerald
                )
            }

            // Smooth cross-fade veil while switching physical lenses
            if (lensVeilAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = lensVeilAlpha))
                )
            }

            // Top-left minimal status badges
            Row(
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPillBadge(state.captureMode.label, if (state.captureMode.isVideo) RecRed else ProAmber)
                if (state.isRecording) {
                    StatusPillBadge("REC ●", RecRed)
                } else if (state.captureMode == CaptureMode.NIGHT) {
                    StatusPillBadge("${state.nightPreset.label} • ${state.nightPreset.frames}F", OneUiBlue)
                }
            }

            if (state.showHistogram) {
                MiniHistogramOverlay(modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
            }

            // Night Exposure Preset Pills (ONLY visible in NIGHT mode for zero clutter)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.captureMode == CaptureMode.NIGHT,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(140)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 68.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .border(1.dp, OneUiBlue.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NightExposurePreset.entries.forEach { preset ->
                        val active = state.nightPreset == preset
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(if (active) OneUiBlue else Color.Transparent)
                                .clickable { viewModel.setNightPreset(preset) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("night_preset_${preset.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = preset.label,
                                color = if (active) Color.Black else TextPrimary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Panorama Stitch Button when frames are captured
            if (state.captureMode == CaptureMode.PANORAMA && state.panoramaBufferCount > 0) {
                Button(
                    onClick = { viewModel.finishPanoramaAndStitch() },
                    colors = ButtonDefaults.buttonColors(containerColor = HdrEmerald, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 68.dp)
                ) {
                    Text("Stitch ${state.panoramaBufferCount} Frames → Gallery", fontWeight = FontWeight.Bold)
                }
            }

            // Unified One UI Zoom Pill Bar (works smoothly for BOTH Photo & Video with auto lens switch)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val zoomStops = listOf(0.5f to ".5", 1.0f to "1x", 2.0f to "2x", 4.0f to "4x", 10.0f to "10x")
                zoomStops.forEachIndexed { idx, (value, label) ->
                    val nextVal = zoomStops.getOrNull(idx + 1)?.first ?: 99f
                    val prevVal = zoomStops.getOrNull(idx - 1)?.first ?: 0f
                    val active = when (idx) {
                        0 -> state.zoomRatio < 0.85f
                        zoomStops.lastIndex -> state.zoomRatio >= 7.0f
                        else -> state.zoomRatio >= (prevVal + value) * 0.5f && state.zoomRatio < (value + nextVal) * 0.5f
                    }
                    val displayText = if (active) {
                        if (state.zoomRatio < 1f) String.format("%.1f", state.zoomRatio).removePrefix("0") + "x"
                        else String.format("%.1fx", state.zoomRatio).replace(".0x", "x")
                    } else label

                    val zoomPopScale by animateFloatAsState(
                        targetValue = if (active) 1.10f else 0.94f,
                        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
                        label = "zoom_stop_scale"
                    )
                    val zoomBg by animateColorAsState(
                        targetValue = if (active) ProAmber else Color.Transparent,
                        animationSpec = tween(180),
                        label = "zoom_stop_bg"
                    )
                    val zoomInter = remember { MutableInteractionSource() }

                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .graphicsLayer {
                                scaleX = zoomPopScale
                                scaleY = zoomPopScale
                            }
                            .pressTilt3D(zoomInter, tiltDegrees = 8f, pressedScale = 0.88f)
                            .clip(CircleShape)
                            .background(zoomBg)
                            .clickable(interactionSource = zoomInter, indication = null) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.setZoomRatio(value)
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("zoom_stop_${label.replace(".", "p")}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = displayText,
                            color = if (active) Color.Black else TextPrimary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Pro / Auto Controls Drawer with crisp 3D unfold
        AnimatedVisibility(
            visible = showProDrawer || state.captureMode == CaptureMode.PRO || state.captureMode == CaptureMode.PRO_VIDEO,
            enter = expandVertically(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220)) + scaleIn(initialScale = 0.96f),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(22.dp),
                color = OneUiSurface,
                border = BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), OneUiOutline)))
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CompactToggleChip(
                            label = "DSLR BOKEH",
                            active = state.autoDslrBokeh,
                            accent = OneUiBlue,
                            onClick = { viewModel.toggleAutoDslrBokeh() }
                        )
                        CompactToggleChip(
                            label = if (state.manualSettings.isoAuto) "ISO AUTO" else "ISO ${state.manualSettings.iso}",
                            active = !state.manualSettings.isoAuto,
                            onClick = { viewModel.updateManualSettings { it.copy(isoAuto = !it.isoAuto) } }
                        )
                        CompactToggleChip(
                            label = if (state.manualSettings.wbAuto) "AWB" else "${state.manualSettings.wbKelvin}K",
                            active = !state.manualSettings.wbAuto,
                            onClick = { viewModel.updateManualSettings { it.copy(wbAuto = !it.wbAuto) } }
                        )
                        CompactToggleChip(
                            label = "RAW DNG",
                            active = state.manualSettings.rawDngEnabled,
                            accent = HdrEmerald,
                            onClick = { viewModel.updateManualSettings { it.copy(rawDngEnabled = !it.rawDngEnabled) } }
                        )
                        CompactToggleChip(
                            label = "PEAK",
                            active = state.showFocusPeaking,
                            accent = OneUiBlue,
                            onClick = { viewModel.toggleFocusPeaking() }
                        )
                        CompactToggleChip(
                            label = "ZEBRA",
                            active = state.showZebras,
                            accent = RecRed,
                            onClick = { viewModel.toggleZebras() }
                        )
                    }
                    if (!state.manualSettings.isoAuto) {
                        ProSliderControl("Manual ISO", state.manualSettings.iso.toFloat(), 50f..3200f, "ISO ${state.manualSettings.iso}") { v ->
                            viewModel.updateManualSettings { it.copy(iso = v.toInt()) }
                        }
                    }
                    if (!state.manualSettings.wbAuto) {
                        ProSliderControl("White Balance", state.manualSettings.wbKelvin.toFloat(), 2300f..7500f, "${state.manualSettings.wbKelvin}K") { v ->
                            viewModel.updateManualSettings { it.copy(wbKelvin = v.toInt()) }
                        }
                    }
                }
            }
        }

        // Complete 11-Mode Carousel (Photo + Video)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CaptureMode.entries.forEach { mode ->
                val active = state.captureMode == mode
                val activeColor = if (mode.isVideo) RecRed else ProAmber
                val modeScale by animateFloatAsState(
                    targetValue = if (active) 1.09f else 0.94f,
                    animationSpec = spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium),
                    label = "mode_scale"
                )
                val dotWidth by animateDpAsState(
                    targetValue = if (active) 18.dp else 0.dp,
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
                    label = "mode_dot_w"
                )
                val modeTextColor by animateColorAsState(
                    targetValue = if (active) activeColor else TextSecondary,
                    animationSpec = tween(200),
                    label = "mode_text_col"
                )
                val modeInter = remember { MutableInteractionSource() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .graphicsLayer {
                            scaleX = modeScale
                            scaleY = modeScale
                        }
                        .pressTilt3D(modeInter, tiltDegrees = 5f, pressedScale = 0.90f)
                        .clickable(interactionSource = modeInter, indication = null) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.selectMode(mode)
                        }
                        .testTag("mode_${mode.name.lowercase()}")
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = modeTextColor,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(dotWidth)
                            .height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(activeColor)
                    )
                }
            }
        }

        // Shutter Bar with 3D rotating iris ring, spring morph, and 3D camera flip icon
        val shutterScale by animateFloatAsState(
            targetValue = if (state.isCapturing) 0.90f else 1f,
            animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
            label = "shutter_scale"
        )
        val shutterCoreRadius by animateDpAsState(
            targetValue = if (state.isRecording) 14.dp else 36.dp,
            animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
            label = "shutter_core_radius"
        )
        val shutterAccent by animateColorAsState(
            targetValue = when {
                state.captureMode.isVideo -> RecRed
                state.captureMode == CaptureMode.HDR10 || state.captureMode == CaptureMode.AUTO_DSLR -> HdrEmerald
                state.captureMode == CaptureMode.NIGHT -> OneUiBlue
                else -> Color.White
            },
            animationSpec = tween(260),
            label = "shutter_accent"
        )
        val shutterInter = remember { MutableInteractionSource() }
        val labInter = remember { MutableInteractionSource() }
        val flipInter = remember { MutableInteractionSource() }
        val flipRotY by animateFloatAsState(
            targetValue = flipSpinTurns,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            label = "flip_icon_roty"
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OneUiSurfaceElevated,
                border = BorderStroke(1.dp, Brush.verticalGradient(listOf(HdrEmerald.copy(alpha = 0.45f), OneUiOutline))),
                modifier = Modifier
                    .size(52.dp)
                    .pressTilt3D(labInter, tiltDegrees = 10f, pressedScale = 0.88f)
                    .shimmerSweep(enabled = true, accent = HdrEmerald, durationMs = 3600, alpha = 0.14f)
                    .clickable(interactionSource = labInter, indication = null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.selectTab(AppTab.ISP_LAB)
                    }
                    .testTag("open_isp_lab_btn")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.HdrPlus, contentDescription = "Open ISP Lab", tint = HdrEmerald, modifier = Modifier.size(26.dp))
                }
            }

            Box(
                modifier = Modifier
                    .size(92.dp)
                    .scale(shutterScale)
                    .pressTilt3D(shutterInter, tiltDegrees = 8f, pressedScale = 0.91f)
                    .clickable(interactionSource = shutterInter, indication = null) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.triggerShutter()
                    }
                    .testTag("shutter_button"),
                contentAlignment = Alignment.Center
            ) {
                // Multi-layered 3D rotating camera iris + Night progress sweep ring
                ShutterIris3DRing(
                    accent = shutterAccent,
                    isRecording = state.isRecording,
                    isCapturing = state.isCapturing,
                    nightProgress = if (state.isCapturing && state.captureMode == CaptureMode.NIGHT) state.nightCaptureProgress else 0f,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .border(3.dp, if (state.captureMode.isVideo) RecRed else Color.White.copy(alpha = 0.92f), CircleShape)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(shutterCoreRadius))
                        .background(shutterAccent),
                    contentAlignment = Alignment.Center
                ) {
                    if (state.isCapturing) {
                        if (state.captureMode == CaptureMode.NIGHT && state.nightCaptureProgress > 0f) {
                            Text(
                                text = "${(state.nightCaptureProgress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.Black
                            )
                        } else {
                            ProcessingGyroOrb3D(
                                accent = Color.Black,
                                secondary = Color.Black.copy(alpha = 0.55f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            val frontLens = state.lenses.firstOrNull { it.isFront }
            val rearLens = state.lenses.firstOrNull { !it.isFront }
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .pressTilt3D(flipInter, tiltDegrees = 10f, pressedScale = 0.88f)
                    .clip(CircleShape)
                    .background(OneUiSurfaceElevated)
                    .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), OneUiOutline)), CircleShape)
                    .clickable(interactionSource = flipInter, indication = null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        flipSpinTurns += 180f
                        val isCurrentlyFront = state.lenses.firstOrNull { it.cameraId == state.selectedLensId }?.isFront == true
                        val target = if (isCurrentlyFront) rearLens else frontLens
                        if (target != null) viewModel.selectLens(target.cameraId)
                    }
                    .testTag("flip_camera_btn"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.FlipCameraAndroid,
                    contentDescription = "Switch lens",
                    tint = TextPrimary,
                    modifier = Modifier.graphicsLayer {
                        rotationY = flipRotY
                        cameraDistance = 10f * density
                    }
                )
            }
        }
    }

    // Background Auto-Processing Queue Modal Bottom Sheet
    if (state.showQueueSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.setQueueSheetVisible(false) },
            sheetState = sheetState,
            containerColor = OneUiSurface,
            contentColor = TextPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Auto Background Pipeline", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        Text("100% CPU • Analyze → Edit → Bokeh → ${state.autoUpscaleFactor}x → Gallery", style = MaterialTheme.typography.labelSmall, color = HdrEmerald)
                    }
                    if (state.queueJobs.any { it.status == QueueJobStatus.COMPLETED }) {
                        TextButton(onClick = { viewModel.clearCompletedQueueJobs() }) {
                            Text("Clear", color = ProAmber)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { viewModel.runAutoBackgroundSampleShot() },
                        colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Auto-Run Sample", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            autoGalleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, OneUiOutline),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Queue Photo", color = TextPrimary)
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (state.queueJobs.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Click Shutter or pick a photo — everything processes & saves to Gallery automatically.", color = TextSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.queueJobs, key = { it.id }) { job ->
                            QueueJobCard(job)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueJobCard(job: BackgroundIspJob) {
    val animatedProgress by animateFloatAsState(
        targetValue = job.progress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "queue_job_prog"
    )
    Surface(
        modifier = Modifier.entrance3D(index = 0, initialPitchDeg = 8f),
        shape = RoundedCornerShape(18.dp),
        color = OneUiSurfaceElevated,
        border = BorderStroke(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.12f), OneUiOutline)))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val preview = job.processedPreview ?: job.thumbnail
            if (preview != null) {
                Image(
                    bitmap = preview.asImageBitmap(),
                    contentDescription = job.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${job.label} (${job.requestedUpscale}x)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    when (job.status) {
                        QueueJobStatus.COMPLETED -> Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = HdrEmerald, modifier = Modifier.size(18.dp))
                        QueueJobStatus.FAILED -> Icon(Icons.Rounded.ErrorOutline, contentDescription = "Failed", tint = RecRed, modifier = Modifier.size(18.dp))
                        else -> ProcessingGyroOrb3D(accent = ProAmber, secondary = HdrEmerald, modifier = Modifier.size(18.dp))
                    }
                }
                if (job.sceneSummary != null) {
                    Text(job.sceneSummary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                if (job.status == QueueJobStatus.COMPLETED) {
                    Text(
                        "Saved ${job.outputDims ?: ""} • ${job.totalMs?.toInt() ?: 0} ms • +${String.format("%.1f", job.snrGainDb ?: 0f)} dB",
                        style = MaterialTheme.typography.labelSmall,
                        color = HdrEmerald
                    )
                } else if (job.status == QueueJobStatus.FAILED) {
                    Text(job.errorMessage ?: "Processing error", style = MaterialTheme.typography.labelSmall, color = RecRed)
                } else {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                        color = ProAmber,
                        trackColor = Color.Black
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(job.stage.title, style = MaterialTheme.typography.labelSmall, color = ProAmber)
                }
            }
        }
    }
}

@Composable
private fun rememberUpdatedStateZoom(value: Float) =
    androidx.compose.runtime.rememberUpdatedState(value)

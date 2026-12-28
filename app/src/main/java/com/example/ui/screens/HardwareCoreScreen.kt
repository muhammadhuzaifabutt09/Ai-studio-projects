package com.example.ui.screens

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.hardware.CameraSensorReport
import com.example.ui.ProCamUiState
import com.example.ui.ProCamViewModel
import com.example.ui.components.OneUiCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.entrance3D
import com.example.ui.components.gyroTilt3D
import com.example.ui.components.shimmerSweep
import com.example.ui.theme.HdrEmerald
import com.example.ui.theme.OneUiBlue
import com.example.ui.theme.OneUiOutline
import com.example.ui.theme.OneUiSurfaceElevated
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.widget.A52sCameraWidgetProvider

@Composable
fun HardwareCoreScreen(
    state: ProCamUiState,
    viewModel: ProCamViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val report = state.hardwareReport
    var refreshTurns by remember { mutableFloatStateOf(0f) }
    val refreshRot by animateFloatAsState(
        targetValue = refreshTurns,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessLow),
        label = "hw_refresh_spin"
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("A52s Core Engine", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    Text("Snapdragon 778G • Camera2 Level 3", style = MaterialTheme.typography.labelSmall, color = ProAmber)
                }
                IconButton(
                    onClick = {
                        refreshTurns += 360f
                        viewModel.refreshHardwareReport()
                    },
                    modifier = Modifier.testTag("refresh_hw_btn")
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "Re-scan hardware",
                        tint = ProAmber,
                        modifier = Modifier.graphicsLayer { rotationZ = refreshRot }
                    )
                }
            }
        }

        // Optics Hero Banner with live 3D gyro parallax tilt & specular sweep
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance3D(index = 0, initialPitchDeg = 12f)
                    .gyroTilt3D(rollDeg = state.horizonRollDeg, maxTilt = 7f)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xFF090A0D))
                    .shimmerSweep(enabled = true, accent = Color.White, durationMs = 3400, alpha = 0.12f)
            ) {
                val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_a52s_optics_banner) else null
                AsyncImage(
                    model = R.drawable.img_a52s_optics_banner,
                    contentDescription = "Quad-lens optical array",
                    placeholder = previewPainter,
                    error = previewPainter,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                )
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPillBadge(
                            text = if (report?.isSamsungA52sMatch == true) "GALAXY A52s VERIFIED" else "ADAPTIVE HAL3 MODE",
                            accent = if (report?.isSamsungA52sMatch == true) HdrEmerald else ProAmber
                        )
                        StatusPillBadge(
                            text = if (report?.nativeCppActive == true) "C++17 NEON" else "JVM + GLES3",
                            accent = OneUiBlue
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        report?.socHardware ?: "Scanning SoC...",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary
                    )
                }
            }
        }

        // Zero Network Lock + Compute Engine Card
        item {
            OneUiCard(entranceIndex = 1) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = HdrEmerald, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("100% Offline Verified", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "INTERNET permission is omitted from AndroidManifest.xml. All HDR10+ fusion, MFNR, CIELAB matching, tone mapping, upscaling, and video muxing run strictly on-device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                if (report != null) {
                    Spacer(Modifier.height(12.dp))
                    SpecRow("Model", report.model)
                    SpecRow("Device / ROM", "${report.deviceCode} • ${report.romDisplayId.take(22)}")
                    SpecRow("Android OS", report.androidVersion)
                    SpecRow("Root Binary Check", if (report.rootBinaryDetected) "Detected (Read-Only Probe)" else "Not Detected", if (report.rootBinaryDetected) HdrEmerald else TextSecondary)
                    SpecRow("CPU / RAM", "${report.cpuCores} Threads • ${report.totalRamGb}")
                    SpecRow("GPU Pipeline", "${report.openGlEsVersion}${if (report.supportsGles31Compute) " (Compute Ready)" else ""}", OneUiBlue)
                    SpecRow("ISP Engine", report.ispEngineSummary, ProAmber)
                }
            }
        }

        // Pin One UI Home Screen Widget Card
        item {
            OneUiCard(entranceIndex = 2) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Widgets, contentDescription = null, tint = ProAmber, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("One UI Quick Launch Widget", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                Spacer(Modifier.height(8.dp))
                // Mini visual preview of the actual widget
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF0E0F14))
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WidgetPreviewChip("PRO", ProAmber, Color.Black, Modifier.weight(1f))
                    WidgetPreviewChip("HDR10+", OneUiSurfaceElevated, HdrEmerald, Modifier.weight(1f))
                    WidgetPreviewChip("4K60", OneUiSurfaceElevated, Color(0xFFFF6B6B), Modifier.weight(1f))
                    WidgetPreviewChip("ISP", OneUiSurfaceElevated, OneUiBlue, Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val awm = context.getSystemService(AppWidgetManager::class.java)
                            val provider = ComponentName(context, A52sCameraWidgetProvider::class.java)
                            if (awm != null && awm.isRequestPinAppWidgetSupported) {
                                awm.requestPinAppWidget(provider, null, null)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().testTag("pin_widget_btn")
                ) {
                    Text("Pin Widget to Home Screen", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Camera2 API Level 3 Sensor Matrix
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Icon(Icons.Rounded.Memory, contentDescription = null, tint = OneUiBlue, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Camera2 Sensor Matrix (${report?.sensors?.size ?: 0})", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }
        }

        val sensors = report?.sensors.orEmpty()
        if (sensors.isEmpty()) {
            item {
                OneUiCard {
                    Text("No Camera2 sensors exposed on this runtime.", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    Text("On Samsung Galaxy A52s (SM-A528B), this card reports all 4 rear + 1 front HAL3 sensors, RAW10/16 DNG support, OIS, and 4K60 FPS caps.", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(sensors, key = { it.cameraId }) { sensor ->
                SensorMatrixCard(sensor)
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

@Composable
private fun SensorMatrixCard(sensor: CameraSensorReport) {
    OneUiCard(entranceIndex = 3) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "ID ${sensor.cameraId} • ${sensor.lensFacing} (${String.format("%.1f", sensor.focalLengthMm)}mm f/${String.format("%.1f", sensor.aperture)})",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
            StatusPillBadge(
                text = sensor.hardwareLevel,
                accent = if (sensor.isLevel3) HdrEmerald else ProAmber
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sensor.supportsRawDng) StatusPillBadge("RAW DNG", ProAmber)
            if (sensor.supportsHdr10Plus) StatusPillBadge("HDR10+", HdrEmerald)
            if (sensor.supports4k60) StatusPillBadge("4K60", Color(0xFFFF6B6B))
            if (sensor.supportsOis) StatusPillBadge("OIS", OneUiBlue)
        }
        Spacer(Modifier.height(8.dp))
        SpecRow("Max Still Resolution", sensor.maxStillSize)
        SpecRow("ISO Range", sensor.isoRange)
        SpecRow("Max FPS Target", "${sensor.maxFpsRange} fps")
    }
}

@Composable
private fun SpecRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Text(value, style = MaterialTheme.typography.labelMedium, color = valueColor)
    }
}

@Composable
private fun WidgetPreviewChip(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.height(38.dp),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, OneUiOutline)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, color = fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
    }
}

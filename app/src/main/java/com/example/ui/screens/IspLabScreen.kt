package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.isp.ColorScienceProfile
import com.example.isp.IspPipelineConfig
import com.example.isp.NativeIspBridge
import com.example.ui.ProCamUiState
import com.example.ui.ProCamViewModel
import com.example.ui.components.BeforeAfterSplitView
import com.example.ui.components.CompactToggleChip
import com.example.ui.components.MetricTimingBar
import com.example.ui.components.OneUiCard
import com.example.ui.components.PipelineToggleRow
import com.example.ui.components.ProSliderControl
import com.example.ui.components.ProcessingGyroOrb3D
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.entrance3D
import com.example.ui.components.shimmerSweep
import com.example.ui.theme.HdrEmerald
import com.example.ui.theme.OneUiBlue
import com.example.ui.theme.OneUiOutline
import com.example.ui.theme.OneUiSurfaceElevated
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun IspLabScreen(
    state: ProCamUiState,
    viewModel: ProCamViewModel,
    modifier: Modifier = Modifier
) {
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.loadPhotoIntoIspLab(uri)
    }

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
                    Text("Offline ISP Lab", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    Text(NativeIspBridge.activeBackendLabel, style = MaterialTheme.typography.labelSmall, color = OneUiBlue)
                }
                StatusPillBadge(text = "0 CLOUD", accent = HdrEmerald)
            }
        }

        item {
            BeforeAfterSplitView(
                original = state.ispOriginalBitmap,
                processed = state.ispProcessedBitmap,
                splitPosition = state.splitPosition,
                onSplitChange = { viewModel.updateSplitPosition(it) },
                modifier = Modifier
                    .aspectRatio(4f / 3f)
                    .entrance3D(index = 0)
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().entrance3D(index = 1),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, OneUiOutline),
                    modifier = Modifier.weight(1f).testTag("pick_photo_btn")
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp), tint = TextPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Photo", color = TextPrimary)
                }

                Button(
                    onClick = { viewModel.runIspPipeline() },
                    enabled = !state.isProcessingIsp && state.ispOriginalBitmap != null,
                    colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1.25f)
                        .shimmerSweep(enabled = !state.isProcessingIsp, accent = Color.White, durationMs = 2600, alpha = 0.22f)
                        .testTag("run_isp_btn")
                ) {
                    if (state.isProcessingIsp) {
                        ProcessingGyroOrb3D(accent = Color.Black, secondary = Color.Black.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(state.ispStage.title.take(14), fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run Pipeline", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Max Out & Save row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.autoAnalyzeAndTuneIspLab() },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, HdrEmerald.copy(alpha = 0.65f)),
                    modifier = Modifier.weight(1f).testTag("auto_tune_isp_btn")
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = HdrEmerald, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Auto-Tune & Run", color = HdrEmerald)
                }
                if (state.ispProcessedBitmap != null) {
                    Button(
                        onClick = { viewModel.saveIspResult() },
                        colors = ButtonDefaults.buttonColors(containerColor = OneUiBlue, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).testTag("save_isp_btn")
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save JPEG", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Benchmark Telemetry Card
        val bench = state.lastBenchmark
        if (bench != null) {
            item {
                OneUiCard(entranceIndex = 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = ProAmber, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pipeline Telemetry", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                        }
                        StatusPillBadge(text = String.format("%.0f ms", bench.totalMs), accent = ProAmber)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = OneUiSurfaceElevated
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("OUTPUT", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text("${bench.outputWidth}×${bench.outputHeight}", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = OneUiSurfaceElevated
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("HDR10+ CLL", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text("${bench.hdrMeta.maxCllNits.toInt()} nits", style = MaterialTheme.typography.labelMedium, color = HdrEmerald)
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = OneUiSurfaceElevated
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("SNR GAIN", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                Text(String.format("+%.1f dB", bench.estimatedSnrGainDb), style = MaterialTheme.typography.labelMedium, color = OneUiBlue)
                            }
                        }
                    }
                    val scene = bench.sceneAnalysis
                    if (scene != null) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = OneUiSurfaceElevated
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text("AUTO SCENE: ${scene.sceneType.label.uppercase()} • ${String.format("%.1f", scene.dynamicRangeStops)} EV DR", style = MaterialTheme.typography.labelSmall, color = ProAmber)
                                Text(scene.autoSummary, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val maxStage = maxOf(bench.nightEnhanceMs, bench.hdrMs, bench.mfnrMs, bench.colorMs, bench.ltmMs, bench.bokehMs, bench.gpuShaderMs, bench.upscaleMs, 1.0)
                    MetricTimingBar("Hot-Pixel Kill & Dehaze", bench.nightEnhanceMs, maxStage, Color(0xFF818CF8))
                    MetricTimingBar("MFNR Denoise (Spatial Bilateral)", bench.mfnrMs, maxStage, OneUiBlue)
                    MetricTimingBar("HDR10+ Exposure Fusion", bench.hdrMs, maxStage, HdrEmerald)
                    MetricTimingBar("CIELAB Color Match + WB", bench.colorMs, maxStage, ProAmber)
                    MetricTimingBar("Local Tone Mapping (ACES)", bench.ltmMs, maxStage, Color(0xFFFF8F40))
                    MetricTimingBar("DSLR Optical Bokeh (f/1.4 DOF)", bench.bokehMs, maxStage, Color(0xFFFB7185))
                    MetricTimingBar("OpenGL ES 3.x Shader Pass", bench.gpuShaderMs, maxStage, Color(0xFFC084FC))
                    MetricTimingBar("Cascaded Upscale / CAS", bench.upscaleMs, maxStage, Color(0xFF38BDF8))
                }
            }
        }

        // DSLR Color Matching Profiles
        item {
            OneUiCard(entranceIndex = 2) {
                Text("Automated Color Matching", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text("Shades-of-Gray WB + CIELAB Reinhard Transfer", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColorScienceProfile.entries.forEach { profile ->
                        val selected = state.ispConfig.colorProfile == profile
                        CompactToggleChip(
                            label = profile.label,
                            active = selected,
                            accent = ProAmber,
                            onClick = {
                                viewModel.updateIspConfig {
                                    it.copy(
                                        colorProfile = profile,
                                        saturation = profile.defaultSat,
                                        temperatureShift = profile.defaultTemp
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // Native Stage Toggles & Strengths
        item {
            val cfg = state.ispConfig
            OneUiCard(entranceIndex = 3) {
                Text("Snapdragon 778G Max-Power Stages", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                PipelineToggleRow(
                    title = "HDR10+ Multi-Exposure Fusion",
                    subtitle = "Mertens pyramids + ST 2094-40 MaxCLL curve",
                    checked = cfg.enableHdr10Merge,
                    accent = HdrEmerald,
                    testTag = "toggle_hdr10"
                ) { on -> viewModel.updateIspConfig { it.copy(enableHdr10Merge = on) } }

                PipelineToggleRow(
                    title = "Night & Dehaze Boost",
                    subtitle = "Hot-pixel killer, dark-channel dehaze & deep shadow recovery",
                    checked = cfg.enableNightEnhancer,
                    accent = Color(0xFF818CF8),
                    testTag = "toggle_night_enhancer"
                ) { on -> viewModel.updateIspConfig { it.copy(enableNightEnhancer = on) } }

                if (cfg.enableNightEnhancer) {
                    ProSliderControl("Dehaze Clarity", cfg.dehazeStrength, 0f..1f, "${(cfg.dehazeStrength * 100).toInt()}%", Color(0xFF818CF8)) { v ->
                        viewModel.updateIspConfig { it.copy(dehazeStrength = v) }
                    }
                    ProSliderControl("Night Shadow Boost", cfg.nightBoost, 0f..1f, "${(cfg.nightBoost * 100).toInt()}%", OneUiBlue) { v ->
                        viewModel.updateIspConfig { it.copy(nightBoost = v) }
                    }
                }

                PipelineToggleRow(
                    title = "MFNR Bilateral Denoise",
                    subtitle = "Separate luma/chroma edge-preserving filter",
                    checked = cfg.enableMfnr,
                    accent = OneUiBlue,
                    testTag = "toggle_mfnr"
                ) { on -> viewModel.updateIspConfig { it.copy(enableMfnr = on) } }

                PipelineToggleRow(
                    title = "Automated Color Matching",
                    subtitle = "Per-scene illuminant WB + optical CIELAB",
                    checked = cfg.enableColorMatch,
                    accent = ProAmber,
                    testTag = "toggle_color"
                ) { on -> viewModel.updateIspConfig { it.copy(enableColorMatch = on) } }

                PipelineToggleRow(
                    title = "Local Tone Mapping",
                    subtitle = "Shadow lift, highlight recovery & ACES Filmic",
                    checked = cfg.enableLocalToneMap,
                    accent = Color(0xFFFF8F40),
                    testTag = "toggle_ltm"
                ) { on -> viewModel.updateIspConfig { it.copy(enableLocalToneMap = on) } }

                PipelineToggleRow(
                    title = "DSLR Optical Bokeh Effect",
                    subtitle = "Shallow f/1.4 background blur with subject pop",
                    checked = cfg.enableDslrBokeh,
                    accent = Color(0xFFFB7185),
                    testTag = "toggle_bokeh"
                ) { on -> viewModel.updateIspConfig { it.copy(enableDslrBokeh = on) } }

                PipelineToggleRow(
                    title = "OpenGL ES 3.x GPU Shader",
                    subtitle = "Adreno 642L CAS sharpen, split-tone & vignette",
                    checked = cfg.enableGpuShaderPass,
                    accent = Color(0xFFC084FC),
                    testTag = "toggle_gpu"
                ) { on -> viewModel.updateIspConfig { it.copy(enableGpuShaderPass = on) } }

                PipelineToggleRow(
                    title = "Cascaded Super-Res Upscaler",
                    subtitle = "2x / 4x / 8x Catmull-Rom anti-ringing pyramid",
                    checked = cfg.enableUpscale,
                    accent = Color(0xFF38BDF8),
                    testTag = "toggle_upscale"
                ) { on -> viewModel.updateIspConfig { it.copy(enableUpscale = on) } }

                if (cfg.enableUpscale) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(2, 4, 8).forEach { factor ->
                            Box(modifier = Modifier.minimumInteractiveComponentSize()) {
                                CompactToggleChip(
                                    label = "${factor}x RES",
                                    active = cfg.upscaleFactor == factor,
                                    accent = Color(0xFF38BDF8),
                                    onClick = { viewModel.setAutoUpscaleFactor(factor) }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                ProSliderControl("HDR10+ Strength", cfg.hdrStrength, 0f..1f, "${(cfg.hdrStrength * 100).toInt()}%", HdrEmerald) { v ->
                    viewModel.updateIspConfig { it.copy(hdrStrength = v) }
                }
                ProSliderControl("MFNR Denoise Strength", cfg.mfnrStrength, 0f..1f, "${(cfg.mfnrStrength * 100).toInt()}%", OneUiBlue) { v ->
                    viewModel.updateIspConfig { it.copy(mfnrStrength = v) }
                }
                ProSliderControl("Shadow Lift", cfg.shadowLift, 0f..1f, "${(cfg.shadowLift * 100).toInt()}%", ProAmber) { v ->
                    viewModel.updateIspConfig { it.copy(shadowLift = v) }
                }
                ProSliderControl("Highlight Recovery", cfg.highlightRecovery, 0f..1f, "${(cfg.highlightRecovery * 100).toInt()}%", ProAmber) { v ->
                    viewModel.updateIspConfig { it.copy(highlightRecovery = v) }
                }
                ProSliderControl("Micro-Contrast Clarity", cfg.microContrast, 0f..1f, "${(cfg.microContrast * 100).toInt()}%", Color(0xFFFF8F40)) { v ->
                    viewModel.updateIspConfig { it.copy(microContrast = v) }
                }
                ProSliderControl("Adaptive Sharpening", cfg.sharpenStrength, 0f..1f, "${(cfg.sharpenStrength * 100).toInt()}%", Color(0xFF38BDF8)) { v ->
                    viewModel.updateIspConfig { it.copy(sharpenStrength = v) }
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

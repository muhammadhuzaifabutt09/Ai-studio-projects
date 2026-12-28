package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import com.example.isp.ColorScienceProfile
import com.example.ui.ProCamUiState
import com.example.ui.ProCamViewModel
import com.example.ui.components.CompactToggleChip
import com.example.ui.components.OneUiCard
import com.example.ui.components.ProSliderControl
import com.example.ui.components.StatusPillBadge
import com.example.ui.components.entrance3D
import com.example.ui.components.shimmerSweep
import com.example.ui.theme.HdrEmerald
import com.example.ui.theme.OneUiBlue
import com.example.ui.theme.OneUiOutline
import com.example.ui.theme.OneUiSurfaceElevated
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecRed
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun VideoStudioScreen(
    state: ProCamUiState,
    viewModel: ProCamViewModel,
    modifier: Modifier = Modifier
) {
    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.loadVideoFromUri(uri)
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
                    Text("4K60 Video Studio", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
                    Text("Offline Remux + Temporal Frame Grading", style = MaterialTheme.typography.labelSmall, color = RecRed)
                }
                StatusPillBadge(text = "HDR10+ SAFE", accent = HdrEmerald)
            }
        }

        // Frame Preview Canvas
        item {
            val previewBmp = state.videoPreviewGraded ?: state.videoPreviewOriginal
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .entrance3D(index = 0)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF0A0B0F))
                    .border(1.dp, OneUiOutline, RoundedCornerShape(24.dp))
            ) {
                if (previewBmp != null) {
                    AnimatedContent(
                        targetState = previewBmp,
                        transitionSpec = { fadeIn(tween(340)) togetherWith fadeOut(tween(240)) },
                        label = "video_grade_fade"
                    ) { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Video frame preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.MovieCreation, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("Pick a 4K or HDR clip to edit offline", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val meta = state.videoMetadata
                if (meta != null) {
                    StatusPillBadge(
                        text = "${meta.width}×${meta.height} • ${meta.frameRate}fps",
                        accent = ProAmber,
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    )
                    StatusPillBadge(
                        text = String.format("%.1f Mbps", meta.bitrateMbps),
                        accent = OneUiBlue,
                        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                    )
                }
            }
        }

        // Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth().entrance3D(index = 1),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, OneUiOutline),
                    modifier = Modifier.weight(1f).testTag("pick_video_btn")
                ) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp), tint = TextPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Video", color = TextPrimary)
                }

                Button(
                    onClick = { viewModel.previewVideoGrade() },
                    colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .weight(1f)
                        .shimmerSweep(enabled = true, accent = Color.White, durationMs = 2600, alpha = 0.22f)
                        .testTag("grade_video_frame_btn")
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Grade Preview", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Lossless Trim Card
        item {
            val dur = (state.videoMetadata?.durationMs ?: 10_000L).coerceAtLeast(1000L)
            OneUiCard(entranceIndex = 2) {
                Text("Lossless HDR10+ Trim & Export", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text(
                    "Preserves original HEVC 10-bit bitstream via MediaExtractor + MediaMuxer with zero cloud re-encoding.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                ProSliderControl(
                    label = "Trim Start",
                    value = state.videoTrimStartMs.toFloat().coerceIn(0f, dur.toFloat()),
                    valueRange = 0f..dur.toFloat(),
                    displayValue = String.format("%.1fs", state.videoTrimStartMs / 1000f),
                    accent = HdrEmerald
                ) { v -> viewModel.updateVideoTrim(v.toLong(), state.videoTrimEndMs) }

                ProSliderControl(
                    label = "Trim End",
                    value = state.videoTrimEndMs.toFloat().coerceIn(0f, dur.toFloat()),
                    valueRange = 0f..dur.toFloat(),
                    displayValue = String.format("%.1fs", state.videoTrimEndMs / 1000f),
                    accent = RecRed
                ) { v -> viewModel.updateVideoTrim(state.videoTrimStartMs, v.toLong()) }

                Spacer(Modifier.height(8.dp))
                if (state.isExportingVideo) {
                    LinearProgressIndicator(
                        progress = { state.videoExportProgress },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                        color = HdrEmerald,
                        trackColor = OneUiSurfaceElevated
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Muxing offline... ${(state.videoExportProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = HdrEmerald
                    )
                } else {
                    Button(
                        onClick = { viewModel.exportTrimmedVideo() },
                        enabled = state.selectedVideoUri != null,
                        colors = ButtonDefaults.buttonColors(containerColor = HdrEmerald, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().testTag("export_video_btn")
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export Lossless MP4 Offline", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Temporal Video ISP Grading Controls
        item {
            val vcfg = state.videoConfig
            OneUiCard(entranceIndex = 3) {
                Text("Temporal ISP Grade Profile", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ColorScienceProfile.entries.forEach { profile ->
                        CompactToggleChip(
                            label = profile.label,
                            active = vcfg.colorProfile == profile,
                            accent = ProAmber,
                            onClick = { viewModel.updateVideoConfig { it.copy(colorProfile = profile) } }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                ProSliderControl("Temporal MFNR Denoise", vcfg.mfnrStrength, 0f..1f, "${(vcfg.mfnrStrength * 100).toInt()}%", OneUiBlue) { v ->
                    viewModel.updateVideoConfig { it.copy(mfnrStrength = v) }
                }
                ProSliderControl("Shadow Recovery", vcfg.shadowLift, 0f..1f, "${(vcfg.shadowLift * 100).toInt()}%", ProAmber) { v ->
                    viewModel.updateVideoConfig { it.copy(shadowLift = v) }
                }
                ProSliderControl("Color Saturation", vcfg.saturation, 0.5f..1.6f, String.format("%.2fx", vcfg.saturation), HdrEmerald) { v ->
                    viewModel.updateVideoConfig { it.copy(saturation = v) }
                }
                ProSliderControl("Edge Sharpness", vcfg.sharpenStrength, 0f..1f, "${(vcfg.sharpenStrength * 100).toInt()}%", Color(0xFF38BDF8)) { v ->
                    viewModel.updateVideoConfig { it.copy(sharpenStrength = v) }
                }
            }
        }

        item { Spacer(Modifier.height(18.dp)) }
    }
}

package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.HdrEmerald
import com.example.ui.theme.OneUiBlue
import com.example.ui.theme.OneUiOutline
import com.example.ui.theme.OneUiSurface
import com.example.ui.theme.OneUiSurfaceElevated
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.sin

@Composable
fun OneUiCard(
    modifier: Modifier = Modifier,
    entranceIndex: Int = -1,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = if (entranceIndex >= 0) modifier.entrance3D(entranceIndex) else modifier
    Surface(
        modifier = cardModifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = OneUiSurface,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.14f),
                    OneUiOutline.copy(alpha = 0.65f),
                    OneUiOutline.copy(alpha = 0.35f)
                )
            )
        ),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun StatusPillBadge(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val animatedAccent by animateColorAsState(accent, tween(280), label = "pill_accent")
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = animatedAccent.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, animatedAccent.copy(alpha = 0.48f))
    ) {
        Text(
            text = text,
            color = animatedAccent,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun PipelineToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color = ProAmber,
    testTag: String = "",
    onCheckedChange: (Boolean) -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressTilt3D(interactionSource, tiltDegrees = 3f, pressedScale = 0.985f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = accent.copy(alpha = 0.25f))
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(it)
            },
            modifier = if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = accent,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = OneUiSurfaceElevated,
                uncheckedBorderColor = OneUiOutline
            )
        )
    }
}

@Composable
fun ProSliderControl(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    displayValue: String,
    accent: Color = ProAmber,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Text(displayValue, style = MaterialTheme.typography.labelMedium, color = accent)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = OneUiSurfaceElevated
            )
        )
    }
}

@Composable
fun MetricTimingBar(
    label: String,
    valueMs: Double,
    maxMs: Double,
    color: Color
) {
    val targetFraction = if (maxMs > 0.0) (valueMs / maxMs).toFloat().coerceIn(0.03f, 1f) else 0f
    var reveal by remember { mutableStateOf(false) }
    LaunchedEffect(valueMs) { reveal = true }
    val animatedFraction by animateFloatAsState(
        targetValue = if (reveal) targetFraction else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "metric_bar_fill"
    )
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Text(String.format("%.1f ms", valueMs), style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(OneUiSurfaceElevated)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            listOf(color.copy(alpha = 0.72f), color)
                        )
                    )
            )
        }
    }
}

@Composable
fun BeforeAfterSplitView(
    original: Bitmap?,
    processed: Bitmap?,
    splitPosition: Float,
    onSplitChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    val handleScale by animateFloatAsState(
        targetValue = if (isDragging) 1.32f else 1f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMedium),
        label = "split_handle_scale"
    )
    val processedAlpha by animateFloatAsState(
        targetValue = if (processed != null) 1f else 0f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "processed_reveal_alpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF0A0B0E))
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), OneUiOutline)),
                shape = RoundedCornerShape(24.dp)
            )
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        onSplitChange((splitPosition + dragAmount / widthPx).coerceIn(0.05f, 0.95f))
                    }
                )
            }
            .semantics { contentDescription = "Before and after ISP image comparison slider" }
            .testTag("before_after_slider")
    ) {
        if (original != null) {
            Image(
                bitmap = original.asImageBitmap(),
                contentDescription = "Original frame",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        if (processed != null) {
            Image(
                bitmap = processed.asImageBitmap(),
                contentDescription = "ISP processed frame",
                contentScale = ContentScale.Crop,
                alpha = processedAlpha,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        clipRect(left = size.width * splitPosition) {
                            this@drawWithContent.drawContent()
                        }
                    }
            )
            // Divider line + glowing spring-scaled handle
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val x = size.width * splitPosition
                        drawLine(
                            color = ProAmber.copy(alpha = 0.45f),
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = if (isDragging) 9f else 5f
                        )
                        drawLine(
                            color = ProAmber,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 3f
                        )
                        drawCircle(
                            color = ProAmber.copy(alpha = 0.25f),
                            radius = 28f * handleScale,
                            center = Offset(x, size.height * 0.5f)
                        )
                        drawCircle(
                            color = ProAmber,
                            radius = 18f * handleScale,
                            center = Offset(x, size.height * 0.5f)
                        )
                        drawCircle(
                            color = Color.Black,
                            radius = 7f * handleScale,
                            center = Offset(x, size.height * 0.5f)
                        )
                        drawContent()
                    }
            ) {}
        }
        // Corner labels
        StatusPillBadge(
            text = "ORIGINAL",
            accent = TextSecondary,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
        )
        StatusPillBadge(
            text = if (processed != null) "HDR10+ ISP" else "TAP PROCESS",
            accent = if (processed != null) HdrEmerald else OneUiBlue,
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
        )
        if (processed != null) {
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.68f),
                border = BorderStroke(1.dp, ProAmber.copy(alpha = 0.6f)),
                modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Rounded.CompareArrows, contentDescription = "Drag to compare", tint = ProAmber, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("DRAG TO COMPARE", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
            }
        }
    }
}

@Composable
fun MiniHistogramOverlay(modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "live_histogram")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Restart),
        label = "hist_phase"
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.Black.copy(alpha = 0.58f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Canvas(
            modifier = Modifier
                .width(86.dp)
                .height(34.dp)
                .padding(horizontal = 6.dp, vertical = 5.dp)
        ) {
            val w = size.width
            val h = size.height
            val base = listOf(0.15f, 0.28f, 0.42f, 0.66f, 0.84f, 0.72f, 0.58f, 0.45f, 0.36f, 0.22f, 0.14f)
            val pathR = Path().apply {
                moveTo(0f, h)
                base.forEachIndexed { i, v ->
                    val wave = sin(phase + i * 0.55f) * 0.055f
                    lineTo(w * i / (base.size - 1), h * (1f - (v * 0.85f + wave).coerceIn(0.05f, 1f)))
                }
                lineTo(w, h)
                close()
            }
            val pathG = Path().apply {
                moveTo(0f, h)
                base.forEachIndexed { i, v ->
                    val wave = sin(phase * 1.1f + i * 0.45f + 0.9f) * 0.05f
                    lineTo(w * i / (base.size - 1), h * (1f - (v * 0.94f + wave).coerceIn(0.05f, 1f)))
                }
                lineTo(w, h)
                close()
            }
            drawPath(pathG, color = HdrEmerald.copy(alpha = 0.46f))
            drawPath(pathR, color = ProAmber.copy(alpha = 0.40f))
        }
    }
}

@Composable
fun CompactToggleChip(
    label: String,
    active: Boolean,
    accent: Color = ProAmber,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val bgColor by animateColorAsState(
        targetValue = if (active) accent.copy(alpha = 0.22f) else OneUiSurfaceElevated,
        animationSpec = tween(220),
        label = "chip_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (active) accent else OneUiOutline,
        animationSpec = tween(220),
        label = "chip_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (active) accent else TextMuted,
        animationSpec = tween(220),
        label = "chip_text"
    )
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .pressTilt3D(interactionSource, tiltDegrees = 6f, pressedScale = 0.92f)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = accent.copy(alpha = 0.35f))
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        shape = RoundedCornerShape(50),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

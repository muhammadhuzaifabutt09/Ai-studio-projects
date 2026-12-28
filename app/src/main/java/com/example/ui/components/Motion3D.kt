package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tactile 3D spring press depth for buttons, chips, and squircle cards.
 * Applies GPU-only scale + subtle X-axis perspective tilt with zero layout cost.
 */
fun Modifier.pressTilt3D(
    interactionSource: MutableInteractionSource,
    tiltDegrees: Float = 6f,
    pressedScale: Float = 0.94f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val density = LocalDensity.current.density
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "press3d_scale"
    )
    val rotX by animateFloatAsState(
        targetValue = if (pressed) tiltDegrees else 0f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "press3d_rotx"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        rotationX = rotX
        cameraDistance = 12f * density
    }
}

/**
 * Staggered 3D spatial entrance for cards and rows.
 * Slides gently up while rotating flat from a slight perspective pitch.
 */
fun Modifier.entrance3D(
    index: Int = 0,
    delayStepMs: Int = 55,
    initialPitchDeg: Float = 10f
): Modifier = composed {
    val density = LocalDensity.current.density
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (index > 0) delay((index.coerceAtMost(8) * delayStepMs).toLong())
        appeared = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "ent3d_alpha"
    )
    val transY by animateFloatAsState(
        targetValue = if (appeared) 0f else 42f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "ent3d_y"
    )
    val rotX by animateFloatAsState(
        targetValue = if (appeared) 0f else initialPitchDeg,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow),
        label = "ent3d_rx"
    )
    val scale by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow),
        label = "ent3d_scale"
    )
    this.graphicsLayer {
        this.alpha = alpha
        this.translationY = transY
        this.rotationX = rotX
        this.scaleX = scale
        this.scaleY = scale
        this.cameraDistance = 14f * density
    }
}

/**
 * Subtle hardware-driven 3D parallax tilt for hero optics & premium cards.
 */
fun Modifier.gyroTilt3D(
    rollDeg: Float,
    maxTilt: Float = 6f
): Modifier = composed {
    val density = LocalDensity.current.density
    val smoothRoll by animateFloatAsState(
        targetValue = (rollDeg / 45f).coerceIn(-1f, 1f) * maxTilt,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
        label = "gyro3d_roll"
    )
    this.graphicsLayer {
        rotationY = smoothRoll
        rotationX = -kotlin.math.abs(smoothRoll) * 0.25f
        cameraDistance = 16f * density
    }
}

/**
 * Liquid specular glass shimmer sweep across premium dark surfaces & active buttons.
 */
fun Modifier.shimmerSweep(
    enabled: Boolean = true,
    accent: Color = Color.White,
    durationMs: Int = 2800,
    alpha: Float = 0.14f
): Modifier = composed {
    if (!enabled) return@composed this
    val transition = rememberInfiniteTransition(label = "shimmer_sweep")
    val progress by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_pos"
    )
    this.drawWithContent {
        drawContent()
        val startX = size.width * progress
        val band = size.width * 0.42f
        val brush = Brush.linearGradient(
            colors = listOf(Color.Transparent, accent.copy(alpha = alpha), Color.Transparent),
            start = Offset(startX - band, 0f),
            end = Offset(startX + band, size.height)
        )
        drawRect(brush = brush)
    }
}

/**
 * Subtle breathing ambient halo painted behind controls to reflect active camera mode.
 */
@Composable
fun AmbientModeAura(
    accent: Color,
    intensity: Float = 0.22f,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "ambient_aura")
    val pulse by infinite.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aura_pulse"
    )
    val animatedColor by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(380),
        label = "aura_color"
    )
    Canvas(modifier = modifier) {
        val radius = size.minDimension * 0.62f * pulse
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    animatedColor.copy(alpha = intensity),
                    animatedColor.copy(alpha = intensity * 0.35f),
                    Color.Transparent
                ),
                center = center,
                radius = radius.coerceAtLeast(1f)
            ),
            radius = radius.coerceAtLeast(1f),
            center = center
        )
    }
}

/**
 * Multi-layered 3D rotating camera iris/aperture ring around the shutter button.
 * Smoothly accelerates when capturing/recording and shifts color with the active mode.
 */
@Composable
fun ShutterIris3DRing(
    accent: Color,
    isRecording: Boolean,
    isCapturing: Boolean,
    nightProgress: Float,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "iris_ring")
    val slowSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isCapturing || isRecording) 2600 else 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "iris_spin"
    )
    val counterSpin by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isCapturing || isRecording) 1900 else 9500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "iris_counter"
    )
    val pulse by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isRecording) 700 else 2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "iris_pulse"
    )
    val ringColor by animateColorAsState(accent, tween(300), label = "iris_color")

    Canvas(modifier = modifier.fillMaxSize()) {
        val c = center
        val outerR = size.minDimension * 0.5f

        // Outer ambient breathing glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    ringColor.copy(alpha = if (isRecording) 0.42f else 0.18f),
                    Color.Transparent
                ),
                center = c,
                radius = outerR * pulse * 1.18f
            ),
            radius = outerR * pulse * 1.18f,
            center = c
        )

        // Rotating segmented aperture ticks
        rotate(slowSpin, pivot = c) {
            val tickCount = 12
            for (i in 0 until tickCount) {
                val angleRad = (i * (360f / tickCount)) * (PI / 180.0)
                val r1 = outerR * 0.90f
                val r2 = outerR * 0.98f
                val start = Offset(c.x + (cos(angleRad) * r1).toFloat(), c.y + (sin(angleRad) * r1).toFloat())
                val end = Offset(c.x + (cos(angleRad) * r2).toFloat(), c.y + (sin(angleRad) * r2).toFloat())
                drawLine(
                    color = ringColor.copy(alpha = if (i % 3 == 0) 0.78f else 0.30f),
                    start = start,
                    end = end,
                    strokeWidth = if (i % 3 == 0) 3.2f else 1.8f,
                    cap = StrokeCap.Round
                )
            }
        }

        // Counter-rotating 3D orbital arc
        if (isCapturing || isRecording || nightProgress > 0.01f) {
            rotate(counterSpin, pivot = c) {
                val arcSize = Size(outerR * 1.92f, outerR * 1.92f)
                val tl = Offset(c.x - arcSize.width / 2f, c.y - arcSize.height / 2f)
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(Color.Transparent, ringColor.copy(alpha = 0.25f), ringColor)
                    ),
                    startAngle = 0f,
                    sweepAngle = 210f,
                    useCenter = false,
                    topLeft = tl,
                    size = arcSize,
                    style = Stroke(width = 5f, cap = StrokeCap.Round)
                )
            }
        }

        // Precise Night long-exposure sweep progress ring
        if (nightProgress > 0.01f) {
            val arcSize = Size(outerR * 1.96f, outerR * 1.96f)
            val tl = Offset(c.x - arcSize.width / 2f, c.y - arcSize.height / 2f)
            drawArc(
                color = ringColor.copy(alpha = 0.22f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = tl,
                size = arcSize,
                style = Stroke(width = 7f, cap = StrokeCap.Round)
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = nightProgress.coerceIn(0.02f, 1f) * 360f,
                useCenter = false,
                topLeft = tl,
                size = arcSize,
                style = Stroke(width = 7f, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Tactile 3D autofocus lock reticle that scales down from expanded 45-degree brackets
 * and snaps cleanly onto the subject when tapped.
 */
@Composable
fun FocusReticle3D(
    normX: Float,
    normY: Float,
    accent: Color,
    lockColor: Color,
    modifier: Modifier = Modifier
) {
    var locked by remember(normX, normY) { mutableStateOf(false) }
    LaunchedEffect(normX, normY) {
        locked = false
        delay(45)
        locked = true
    }
    val scale by animateFloatAsState(
        targetValue = if (locked) 1f else 1.75f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = Spring.StiffnessMedium),
        label = "focus_scale"
    )
    val rot by animateFloatAsState(
        targetValue = if (locked) 0f else 45f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "focus_rot"
    )
    val color by animateColorAsState(
        targetValue = if (locked) lockColor else accent,
        animationSpec = tween(260),
        label = "focus_color"
    )
    val alpha by animateFloatAsState(
        targetValue = if (locked) 0.92f else 0.5f,
        animationSpec = tween(180),
        label = "focus_alpha"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val fx = normX * size.width
        val fy = normY * size.height
        val baseHalf = 36f * scale
        val c = Offset(fx, fy)
        rotate(rot, pivot = c) {
            // Soft outer halo
            drawRoundRect(
                color = color.copy(alpha = alpha * 0.22f),
                topLeft = Offset(fx - baseHalf - 4f, fy - baseHalf - 4f),
                size = Size((baseHalf + 4f) * 2f, (baseHalf + 4f) * 2f),
                cornerRadius = CornerRadius(14f, 14f),
                style = Stroke(width = 4f)
            )
            // Precision inner rounded reticle
            drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(fx - baseHalf, fy - baseHalf),
                size = Size(baseHalf * 2f, baseHalf * 2f),
                cornerRadius = CornerRadius(12f, 12f),
                style = Stroke(width = 2.6f)
            )
            // Crosshair ticks
            val tick = 9f
            drawLine(color.copy(alpha = alpha), Offset(fx - baseHalf, fy), Offset(fx - baseHalf + tick, fy), 2.5f)
            drawLine(color.copy(alpha = alpha), Offset(fx + baseHalf - tick, fy), Offset(fx + baseHalf, fy), 2.5f)
            drawLine(color.copy(alpha = alpha), Offset(fx, fy - baseHalf), Offset(fx, fy - baseHalf + tick), 2.5f)
            drawLine(color.copy(alpha = alpha), Offset(fx, fy + baseHalf - tick), Offset(fx, fy + baseHalf), 2.5f)
            // Center optical lock dot
            drawCircle(color = color.copy(alpha = alpha), radius = 3.8f, center = c)
        }
    }
}

/**
 * Dual-ring 3D gyroscope orb indicator for active background ISP processing.
 */
@Composable
fun ProcessingGyroOrb3D(
    accent: Color,
    secondary: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "gyro_orb")
    val spinA by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "gyro_a"
    )
    val spinB by infinite.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing)),
        label = "gyro_b"
    )
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outer = size.minDimension * 0.92f
            val inner = size.minDimension * 0.58f
            rotate(spinA, pivot = center) {
                drawArc(
                    color = accent,
                    startAngle = 0f,
                    sweepAngle = 210f,
                    useCenter = false,
                    topLeft = Offset(center.x - outer / 2f, center.y - outer / 2f),
                    size = Size(outer, outer),
                    style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                )
            }
            rotate(spinB, pivot = center) {
                drawArc(
                    color = secondary,
                    startAngle = 90f,
                    sweepAngle = 165f,
                    useCenter = false,
                    topLeft = Offset(center.x - inner / 2f, center.y - inner / 2f),
                    size = Size(inner, inner),
                    style = Stroke(width = 2.6f, cap = StrokeCap.Round)
                )
            }
            drawCircle(color = accent.copy(alpha = 0.85f), radius = size.minDimension * 0.12f, center = center)
        }
    }
}

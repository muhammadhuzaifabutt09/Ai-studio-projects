package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AppTab
import com.example.ui.ProCamViewModel
import com.example.ui.screens.CameraScreen
import com.example.ui.screens.HardwareCoreScreen
import com.example.ui.screens.IspLabScreen
import com.example.ui.screens.VideoStudioScreen
import com.example.ui.theme.A52sProCamTheme
import com.example.ui.theme.OneUiBlack
import com.example.ui.theme.OneUiOutline
import com.example.ui.theme.OneUiSurface
import com.example.ui.theme.ProAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.widget.A52sCameraWidgetProvider

class MainActivity : ComponentActivity() {
    private val viewModel: ProCamViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )
        viewModel.applyLaunchMode(intent?.getStringExtra(A52sCameraWidgetProvider.EXTRA_LAUNCH_MODE))

        setContent {
            A52sProCamTheme {
                A52sProCamApp(viewModel)
            }
        }
    }
}

@Composable
private fun A52sProCamApp(viewModel: ProCamViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density

    LaunchedEffect(state.statusBanner) {
        val msg = state.statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    if (state.activeTab != AppTab.CAMERA) {
        BackHandler { viewModel.selectTab(AppTab.CAMERA) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().background(OneUiBlack),
        containerColor = OneUiBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = OneUiSurface,
                    contentColor = TextPrimary,
                    shape = RoundedCornerShape(18.dp)
                )
            }
        },
        bottomBar = {
            Surface(
                color = OneUiSurface,
                tonalElevation = 2.dp,
                border = BorderStroke(0.5.dp, OneUiOutline.copy(alpha = 0.6f))
            ) {
                NavigationBar(
                    containerColor = Color.Transparent,
                    windowInsets = WindowInsets.navigationBars
                ) {
                    AppTab.entries.forEach { tab ->
                        val selected = state.activeTab == tab
                        val icon = when (tab) {
                            AppTab.CAMERA -> if (selected) Icons.Rounded.CameraAlt else Icons.Outlined.CameraAlt
                            AppTab.ISP_LAB -> if (selected) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
                            AppTab.VIDEO -> if (selected) Icons.Rounded.Videocam else Icons.Outlined.Videocam
                            AppTab.CORE -> if (selected) Icons.Rounded.Memory else Icons.Outlined.Memory
                        }
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.18f else 0.96f,
                            animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMedium),
                            label = "nav_icon_scale"
                        )
                        val iconTilt by animateFloatAsState(
                            targetValue = if (selected) 0f else -10f,
                            animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
                            label = "nav_icon_tilt"
                        )
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.selectTab(tab)
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                        rotationY = iconTilt
                                        cameraDistance = 12f * density
                                    }
                                )
                            },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.Black,
                                selectedTextColor = ProAmber,
                                indicatorColor = ProAmber,
                                unselectedIconColor = TextSecondary,
                                unselectedTextColor = TextSecondary
                            ),
                            modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(modifier = Modifier.fillMaxSize().widthIn(max = 680.dp)) {
                AnimatedContent(
                    targetState = state.activeTab,
                    transitionSpec = {
                        val forward = targetState.ordinal >= initialState.ordinal
                        val enter = slideInHorizontally(
                            animationSpec = spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow)
                        ) { fullW -> if (forward) fullW / 4 else -fullW / 4 } +
                            fadeIn(tween(240)) +
                            scaleIn(
                                initialScale = 0.93f,
                                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                            )
                        val exit = slideOutHorizontally(
                            animationSpec = tween(220)
                        ) { fullW -> if (forward) -fullW / 5 else fullW / 5 } +
                            fadeOut(tween(180)) +
                            scaleOut(targetScale = 0.94f, animationSpec = tween(200))
                        enter togetherWith exit
                    },
                    label = "tab_3d_transition"
                ) { targetTab ->
                    val tabRotY by transition.animateFloat(
                        transitionSpec = { spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow) },
                        label = "tab_rot_y"
                    ) { enterExitState ->
                        when (enterExitState) {
                            androidx.compose.animation.EnterExitState.PreEnter -> 14f
                            androidx.compose.animation.EnterExitState.Visible -> 0f
                            androidx.compose.animation.EnterExitState.PostExit -> -14f
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationY = tabRotY
                                cameraDistance = 16f * density
                            }
                    ) {
                        when (targetTab) {
                            AppTab.CAMERA -> CameraScreen(state = state, viewModel = viewModel)
                            AppTab.ISP_LAB -> IspLabScreen(state = state, viewModel = viewModel)
                            AppTab.VIDEO -> VideoStudioScreen(state = state, viewModel = viewModel)
                            AppTab.CORE -> HardwareCoreScreen(state = state, viewModel = viewModel)
                        }
                    }
                }
            }
        }
    }
}

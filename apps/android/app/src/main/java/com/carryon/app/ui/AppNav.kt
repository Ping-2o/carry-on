/*
 * AppNav.kt — root navigation for Carry-On ("The Relay Studio").
 *
 * Onboarding gate (2-step one-way door) + 4 focused consumer tabs:
 *   1. Studio  (default landing screen — live drawing & one-tap handoff)
 *   2. Receive (incoming file relay — opens directly in installed apps)
 *   3. Devices (nearby Macs, trusted devices, QR pairing)
 *   4. History (timeline of completed relays)
 * Plus the pushed "pairing" flow (CameraX QR scanner + 6-digit code).
 *
 * Manual DI (no Hilt) via [AppGraph].
 */
package com.carryon.app.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.carryon.app.demo.DemoRunner
import com.carryon.app.discovery.NsdDiscovery
import com.carryon.app.handoff.ReceiveRunner
import com.carryon.app.kiwix.KiwixRunner
import com.carryon.app.studio.StudioRunner
import com.carryon.app.ui.screens.DetailScaffold
import com.carryon.app.ui.screens.DevicesRoute
import com.carryon.app.ui.screens.HistoryRoute
import com.carryon.app.ui.screens.OnboardingScreen
import com.carryon.app.ui.screens.PairingScreen
import com.carryon.app.ui.screens.ReceiveRoute
import com.carryon.app.ui.screens.StudioRoute
import com.carryon.app.ui.theme.LocalRelayColors
import kotlinx.coroutines.launch

/** True when the OS animator duration scale is 0 (Reduce Motion equivalent). */
fun isReducedMotion(context: Context): Boolean =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f

val LocalReducedMotion = compositionLocalOf { false }

/** Manual dependency graph (no Hilt). One instance per process. */
object AppGraph {
    @Volatile private var inited = false

    lateinit var demoRunner: DemoRunner
        private set
    lateinit var receiveRunner: ReceiveRunner
        private set
    lateinit var kiwixRunner: KiwixRunner
        private set
    lateinit var studioRunner: StudioRunner
        private set
    lateinit var discovery: NsdDiscovery
        private set
    lateinit var topology: TopologyStore
        private set

    fun init(context: Context) {
        if (inited) return
        synchronized(this) {
            if (inited) return
            val appContext = context.applicationContext
            demoRunner = DemoRunner(
                scope = kotlinx.coroutines.MainScope(),
                baseDir = appContext.cacheDir,
            )
            topology = TopologyStore(appContext)
            discovery = NsdDiscovery(appContext)
            receiveRunner = ReceiveRunner(
                scope = kotlinx.coroutines.MainScope(),
                context = appContext,
                baseDir = appContext.cacheDir,
                topology = topology,
            )
            kiwixRunner = KiwixRunner(
                scope = kotlinx.coroutines.MainScope(),
                context = appContext,
                baseDir = appContext.cacheDir,
                topology = topology,
            )
            studioRunner = StudioRunner(
                scope = kotlinx.coroutines.MainScope(),
                baseDir = appContext.cacheDir,
                topology = topology,
                discovery = discovery,
                stateDir = appContext.filesDir,
            )
            // Warm up durable Keystore identity + paired trust + Studio state on
            // cold start so Studio (default tab) immediately sees paired Macs and
            // the user's last canvas without having to visit Devices first.
            kotlinx.coroutines.MainScope().launch {
                runCatching { topology.ensureLoaded() }
            }
            studioRunner.restorePersistedState()
            inited = true
        }
    }
}

/** The four consumer top-level destinations. Studio is the default landing tab. */
enum class TopDest(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Studio("studio", "Studio", Icons.Outlined.Brush, Icons.Filled.Brush),
    Receive("receive", "Receive", Icons.Outlined.Download, Icons.Filled.Download),
    Devices("devices", "Devices", Icons.Outlined.Devices, Icons.Filled.Devices),
    History("history", "History", Icons.Outlined.History, Icons.Filled.History),
}

fun topDestFor(route: String?): TopDest? = when (route) {
    null, "onboarding", "pairing" -> null
    else -> TopDest.entries.firstOrNull { it.route == route } ?: TopDest.Studio
}

/**
 * Clean Cupertino app shell shared by the live app and Roborazzi screenshot tests.
 * Uses a translucent warm tab bar with a crisp 0.5.dp top hairline separator and
 * Vermilion active tint — zero emoji, zero heavy M3 indicator pills.
 */
@Composable
fun AppShell(
    current: TopDest?,
    onSelect: (TopDest) -> Unit,
    content: @Composable () -> Unit,
) {
    val relay = LocalRelayColors.current
    Scaffold(
        containerColor = relay.surround,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (current != null) {
                CupertinoTabBar(current = current, onSelect = onSelect)
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(relay.surround)
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            content()
        }
    }
}

@Composable
private fun CupertinoTabBar(
    current: TopDest,
    onSelect: (TopDest) -> Unit,
) {
    val relay = LocalRelayColors.current
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(relay.frostedTabBar),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = relay.hairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopDest.entries.forEach { dest ->
                val isSelected = dest == current
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (pressed) 0.92f else 1f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = 700f),
                    label = "tabScale",
                )
                val tint by animateColorAsState(
                    targetValue = if (isSelected) relay.accent else relay.inkSecondary,
                    label = "tabTint",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .scale(scale)
                        .semantics { selected = isSelected }
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            role = Role.Tab,
                            onClick = {
                                if (!isSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelect(dest)
                            },
                        )
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (isSelected) dest.selectedIcon else dest.icon,
                        contentDescription = dest.label,
                        tint = tint,
                        modifier = Modifier.size(23.dp),
                    )
                    Text(
                        text = dest.label,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = tint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun CarryOnApp() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    remember { AppGraph.init(appContext); true }
    LaunchedEffect(Unit) { runCatching { AppGraph.topology.ensureLoaded() } }
    val reducedMotion = isReducedMotion(context)
    val prefs = remember(appContext) {
        appContext.getSharedPreferences("carryon", Context.MODE_PRIVATE)
    }
    val onboardingDone = remember(prefs) {
        prefs.getBoolean("onboarding.done", false)
    }
    val navController = rememberNavController()

    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        val backStack by navController.currentBackStackEntryAsState()
        val route = backStack?.destination?.route
        val current = if (route == null && onboardingDone) TopDest.Studio else topDestFor(route)
        val open: (String) -> Unit = { r -> navController.navigate(r) { launchSingleTop = true } }
        val back: () -> Unit = { navController.popBackStack() }

        AppShell(current = current, onSelect = { navController.navigateTab(it.route) }) {
            NavHost(
                navController = navController,
                startDestination = if (onboardingDone) TopDest.Studio.route else "onboarding",
            ) {
                composable("onboarding") {
                    OnboardingScreen(
                        onDone = {
                            prefs.edit().putBoolean("onboarding.done", true).apply()
                            navController.navigate(TopDest.Studio.route) {
                                popUpTo("onboarding") { inclusive = true }
                            }
                        },
                    )
                }
                composable(TopDest.Studio.route) {
                    StudioRoute(onPair = { open("pairing") })
                }
                composable(TopDest.Receive.route) {
                    ReceiveRoute(onPair = { open("pairing") })
                }
                composable(TopDest.Devices.route) {
                    DevicesRoute(onPair = { open("pairing") })
                }
                composable(TopDest.History.route) {
                    HistoryRoute(onOpenStudio = { navController.navigateTab(TopDest.Studio.route) })
                }
                composable("pairing") {
                    DetailScaffold(title = "Pair a Device", onBack = back) {
                        PairingScreen()
                    }
                }
            }
        }
    }
}

/** Tab navigation: single-top, per-tab state saved and restored. */
private fun NavHostController.navigateTab(route: String) {
    navigate(route) {
        popUpTo(TopDest.Studio.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

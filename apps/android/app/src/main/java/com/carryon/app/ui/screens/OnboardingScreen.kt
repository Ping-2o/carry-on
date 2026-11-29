/*
 * OnboardingScreen.kt — 2 joyful, tactile Cupertino steps (one-way door).
 *
 *  Step 1: Animated archival drafting sheet lifting from phone to Mac +
 *          "Pick up right where you left off."
 *  Step 2: 3 crisp promise rows (Direct over Wi-Fi, Encrypted once paired,
 *          One writer at a time) + Vermilion capsule "Start in Studio".
 *
 * Reduced motion (OS animator scale == 0) renders the hero cleanly static.
 * Zero JNI imports.
 */
package com.carryon.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.carryon.app.ui.LocalReducedMotion
import com.carryon.app.ui.design.IconBadge
import com.carryon.app.ui.design.RelayHairlineDivider
import com.carryon.app.ui.design.RelayInsetGroup
import com.carryon.app.ui.design.RelayPillButton
import com.carryon.app.ui.design.Space
import com.carryon.app.ui.model.Tone
import com.carryon.app.ui.theme.LocalRelayColors
import com.carryon.app.ui.theme.RelayColors

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val relay = LocalRelayColors.current
    val reducedMotion = LocalReducedMotion.current
    var step by remember { mutableIntStateOf(1) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(relay.surround)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Subtle brand wordmark
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(relay.accent, CircleShape),
            )
            Text(
                text = "Carry-On",
                style = MaterialTheme.typography.titleMedium,
                color = relay.inkPrimary,
            )
        }

        Spacer(Modifier.weight(1f))

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(1)) togetherWith fadeOut(tween(1))
                } else {
                    (fadeIn(tween(260)) + slideInHorizontally(tween(260)) { it / 6 }) togetherWith
                        (fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { -it / 6 })
                }
            },
            label = "onboardingStep",
            modifier = Modifier.fillMaxWidth(),
        ) { currentStep ->
            if (currentStep == 1) {
                OnboardingStepOne(relay = relay, reducedMotion = reducedMotion)
            } else {
                OnboardingStepTwo(relay = relay)
            }
        }

        Spacer(Modifier.weight(1f))

        // Crisp 2-step pill indicator
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(bottom = 18.dp),
        ) {
            for (i in 1..2) {
                val active = i == step
                Box(
                    modifier = Modifier
                        .height(6.dp)
                        .width(if (active) 22.dp else 6.dp)
                        .background(
                            color = if (active) relay.accent else relay.tintedPill,
                            shape = CircleShape,
                        ),
                )
            }
        }

        if (step == 1) {
            RelayPillButton(
                text = "Continue",
                onClick = { step = 2 },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            RelayPillButton(
                text = "Start in Studio",
                onClick = onDone,
                icon = Icons.Outlined.Brush,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun OnboardingStepOne(
    relay: RelayColors,
    reducedMotion: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        DraftingSheetHero(relay = relay, reducedMotion = reducedMotion)

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Pick up right where you left off.",
                style = MaterialTheme.typography.headlineMedium,
                color = relay.inkPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Start a sketch or receive a file on your phone, then pass it straight to your Mac in a single tap.",
                style = MaterialTheme.typography.bodyLarge,
                color = relay.inkSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DraftingSheetHero(
    relay: RelayColors,
    reducedMotion: Boolean,
) {
    val liftProgress = if (reducedMotion) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "sheetLift")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "liftFloat",
        )
        value
    }

    val sheetOffsetY = (-6f - liftProgress * 10f).dp
    val sheetOffsetX = (-4f + liftProgress * 10f).dp
    val sheetTilt = -3f + liftProgress * 5f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Dashed relay arc connecting phone (bottom-left) to Mac (top-right)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val arcPath = Path().apply {
                moveTo(size.width * 0.22f, size.height * 0.72f)
                quadraticTo(
                    size.width * 0.48f,
                    size.height * 0.14f,
                    size.width * 0.78f,
                    size.height * 0.30f,
                )
            }
            drawPath(
                path = arcPath,
                color = relay.accent.copy(alpha = 0.32f),
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f)),
                ),
            )
        }

        // Phone anchor badge (bottom-left)
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 18.dp, bottom = 14.dp)
                .size(56.dp),
            shape = RoundedCornerShape(16.dp),
            color = relay.elevatedSheet,
            border = BorderStroke(0.5.dp, relay.hairline),
            shadowElevation = if (relay.isDark) 0.dp else 3.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.PhoneAndroid,
                    contentDescription = null,
                    tint = relay.inkSecondary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Mac anchor badge (top-right)
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 18.dp, top = 14.dp)
                .size(56.dp),
            shape = RoundedCornerShape(16.dp),
            color = relay.elevatedSheet,
            border = BorderStroke(0.5.dp, relay.hairline),
            shadowElevation = if (relay.isDark) 0.dp else 3.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Laptop,
                    contentDescription = null,
                    tint = relay.inkPrimary,
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        // Floating archival paper drafting sheet lifting across the relay arc
        Surface(
            modifier = Modifier
                .offset(x = sheetOffsetX, y = sheetOffsetY)
                .rotate(sheetTilt)
                .width(172.dp)
                .height(128.dp),
            shape = RoundedCornerShape(20.dp),
            color = relay.paperBackground,
            border = BorderStroke(0.5.dp, relay.hairline),
            shadowElevation = if (relay.isDark) 4.dp else 10.dp,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Archival dot grid
                val step = 16.dp.toPx()
                var y = step
                while (y < size.height) {
                    var x = step
                    while (x < size.width) {
                        drawCircle(
                            color = relay.paperDotGrid,
                            radius = 1.dp.toPx(),
                            center = Offset(x, y),
                        )
                        x += step
                    }
                    y += step
                }

                // Charcoal structural stroke
                val inkPath = Path().apply {
                    moveTo(size.width * 0.16f, size.height * 0.66f)
                    quadraticTo(size.width * 0.36f, size.height * 0.24f, size.width * 0.56f, size.height * 0.52f)
                    quadraticTo(size.width * 0.70f, size.height * 0.70f, size.width * 0.84f, size.height * 0.34f)
                }
                drawPath(
                    path = inkPath,
                    color = Color(0xFF141413),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )

                // Signature International Relay Vermilion accent stroke
                val accentPath = Path().apply {
                    moveTo(size.width * 0.22f, size.height * 0.76f)
                    quadraticTo(size.width * 0.54f, size.height * 0.72f, size.width * 0.80f, size.height * 0.56f)
                }
                drawPath(
                    path = accentPath,
                    color = relay.accent,
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
private fun OnboardingStepTwo(relay: RelayColors) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Built for calm handoffs.",
                style = MaterialTheme.typography.headlineMedium,
                color = relay.inkPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "No accounts, no cloud uploads, and no conflicting copies.",
                style = MaterialTheme.typography.bodyLarge,
                color = relay.inkSecondary,
                textAlign = TextAlign.Center,
            )
        }

        RelayInsetGroup {
            PromiseRow(
                icon = Icons.Outlined.Wifi,
                tone = Tone.Info,
                title = "Direct over Wi-Fi — no cloud",
                subtitle = "Canvases and files move straight between your phone and Mac on the same network.",
                relay = relay,
            )
            RelayHairlineDivider(startIndent = 68.dp)
            PromiseRow(
                icon = Icons.Outlined.Security,
                tone = Tone.Success,
                title = "Encrypted once paired",
                subtitle = "A quick QR scan establishes mutual trust that stays strictly on your devices.",
                relay = relay,
            )
            RelayHairlineDivider(startIndent = 68.dp)
            PromiseRow(
                icon = Icons.Outlined.TouchApp,
                tone = Tone.Warning,
                title = "One writer at a time",
                subtitle = "Passing control locks the previous device so your edits never collide.",
                relay = relay,
            )
        }
    }
}

@Composable
private fun PromiseRow(
    icon: ImageVector,
    tone: Tone,
    title: String,
    subtitle: String,
    relay: RelayColors,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.l, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        IconBadge(icon = icon, tone = tone, size = 40.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = relay.inkPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = relay.inkSecondary,
            )
        }
    }
}

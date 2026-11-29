/*
 * Components.kt — "The Relay Studio" Cupertino / Apple HIG component library.
 *
 * Built strictly on the Relay Studio token ladder:
 *  - Warm Alabaster / Deep Charcoal surround with crisp Elevated Sheets (14.dp / 24.dp)
 *  - 0.5.dp hairline dividers & borders
 *  - Capsule actions in International Relay Vermilion (#FF4F17 / #FF6433)
 *  - Spring press feedback on every interactive surface & button
 *  - Tactile haptics on primary actions
 *  - Zero JNI imports — 100% safe for previews and Robolectric screenshot tests.
 */
package com.carryon.app.ui.design

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carryon.app.ui.model.ActivityUi
import com.carryon.app.ui.model.DeviceUi
import com.carryon.app.ui.model.Tone
import com.carryon.app.ui.theme.ConsoleTextStyle
import com.carryon.app.ui.theme.LocalRelayColors
import com.carryon.app.ui.theme.LocalStatusColors

/** Spacing tokens (4-pt grid). */
object Space {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

val ScreenPadding = PaddingValues(horizontal = Space.l, vertical = Space.s)

@Composable
fun Tone.containerColor(): Color {
    val relay = LocalRelayColors.current
    return when (this) {
        Tone.Neutral -> relay.tintedPill
        Tone.Info -> relay.accent.copy(alpha = if (relay.isDark) 0.18f else 0.12f)
        Tone.Success -> LocalStatusColors.current.successContainer
        Tone.Warning -> LocalStatusColors.current.warningContainer
        Tone.Danger -> MaterialTheme.colorScheme.errorContainer
    }
}

@Composable
fun Tone.contentColor(): Color {
    val relay = LocalRelayColors.current
    return when (this) {
        Tone.Neutral -> relay.inkSecondary
        Tone.Info -> relay.accent
        Tone.Success -> LocalStatusColors.current.onSuccessContainer
        Tone.Warning -> LocalStatusColors.current.onWarningContainer
        Tone.Danger -> relay.crimson
    }
}

/**
 * Cupertino inset grouped section: quiet uppercase header above an elevated
 * 14.dp rounded card with a crisp 0.5.dp hairline border.
 */
@Composable
fun RelayInsetGroup(
    modifier: Modifier = Modifier,
    header: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    contentPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val relay = LocalRelayColors.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.s)) {
        if (header != null || headerAction != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Space.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (header != null) {
                    Text(
                        text = header.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 0.7.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = relay.inkSecondary,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                headerAction?.invoke()
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = relay.elevatedSheet,
            border = BorderStroke(0.5.dp, relay.hairline),
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content,
            )
        }
    }
}

/** Elevated 24.dp hero card on the warm surround with crisp 0.5.dp hairline. */
@Composable
fun RelayHeroCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = Space.xl,
    content: @Composable ColumnScope.() -> Unit,
) {
    val relay = LocalRelayColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = relay.elevatedSheet,
        border = BorderStroke(0.5.dp, relay.hairline),
        shadowElevation = if (relay.isDark) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(Space.m),
            content = content,
        )
    }
}

/** Primary International Relay Vermilion capsule CTA with spring press scale + haptics. */
@Composable
fun RelayPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    haptic: Boolean = true,
    height: Dp = 50.dp,
) {
    val relay = LocalRelayColors.current
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled && !loading) 0.97f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
        label = "pillScale",
    )

    val container = if (enabled) relay.accent else relay.tintedPill
    val content = if (enabled) Color.White else relay.inkSecondary

    Surface(
        modifier = modifier
            .height(height)
            .scale(pressScale)
            .clip(CircleShape)
            .clickable(
                enabled = enabled && !loading,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    if (haptic) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            ),
        shape = CircleShape,
        color = container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 22.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = content,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
            } else if (icon != null) {
                Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.s))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Secondary warm-tinted capsule button with spring press scale. */
@Composable
fun RelayTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 46.dp,
) {
    val relay = LocalRelayColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1.0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 600f),
        label = "tonalScale",
    )

    Surface(
        modifier = modifier
            .height(height)
            .scale(pressScale)
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = CircleShape,
        color = relay.tintedPill,
        border = BorderStroke(0.5.dp, relay.hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = relay.inkPrimary, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(Space.s))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) relay.inkPrimary else relay.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Crisp 0.5.dp Cupertino hairline divider. */
@Composable
fun RelayHairlineDivider(startIndent: Dp = 66.dp) {
    val relay = LocalRelayColors.current
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 0.5.dp,
        color = relay.hairline,
    )
}

/** Small tonal capsule pill for statuses (with optional live indicator dot or icon). */
@Composable
fun StatusChip(
    text: String,
    tone: Tone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    showDot: Boolean = false,
) {
    val contentCol = tone.contentColor()
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = tone.containerColor(),
        contentColor = contentCol,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (showDot) {
                Box(Modifier.size(6.dp).background(contentCol, CircleShape))
            } else if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(13.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** A tinted circular glyph for list rows and heroes. */
@Composable
fun IconBadge(icon: ImageVector, tone: Tone = Tone.Info, size: Dp = 38.dp) {
    Box(
        Modifier
            .size(size)
            .background(tone.containerColor(), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tone.contentColor(), modifier = Modifier.size(size * 0.5f))
    }
}

/** A compact metric tile on the warm inset ladder. */
@Composable
fun MetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Neutral,
) {
    val relay = LocalRelayColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = relay.elevatedSheet,
        border = BorderStroke(0.5.dp, relay.hairline),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Space.m, vertical = Space.m),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tone.contentColor(),
                modifier = Modifier.size(17.dp),
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = relay.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = relay.inkSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun MetricRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
        content = content,
    )
}

/** Inset Cupertino device row with spring press feedback when clickable. */
@Composable
fun DeviceListItem(
    device: DeviceUi,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = { StatusChip(device.status.label, device.status.tone) },
) {
    val relay = LocalRelayColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val rowScale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 700f),
        label = "deviceRowScale",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .scale(rowScale)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = Space.l, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        IconBadge(device.kind.icon, device.status.tone, size = 38.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = device.name,
                style = MaterialTheme.typography.titleSmall,
                color = relay.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = device.detail,
                style = MaterialTheme.typography.bodySmall,
                color = relay.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing?.invoke()
    }
}

/** Inset Cupertino history / handoff row. */
@Composable
fun ActivityListItem(
    item: ActivityUi,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    val relay = LocalRelayColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Space.l, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        IconBadge(icon, item.tone, size = 38.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                color = relay.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                item.subtitle.takeIf { it.isNotBlank() },
                item.whenLabel.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = relay.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        StatusChip(item.stateLabel, item.tone)
    }
}

/** Warm, composed empty state: layered emblem + human title + 1-line tip + optional Vermilion CTA. */
@Composable
fun RelayEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null,
) {
    val relay = LocalRelayColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = Space.xl, horizontal = Space.l),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        // Composed concentric Cupertino emblem
        Box(
            modifier = Modifier
                .size(68.dp)
                .background(relay.secondarySurface, CircleShape)
                .border(0.5.dp, relay.hairline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(relay.accent.copy(alpha = if (relay.isDark) 0.16f else 0.10f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = relay.accent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.height(Space.xs))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = relay.inkPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = relay.inkSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Space.s))
            RelayPillButton(
                text = actionLabel,
                onClick = onAction,
                icon = actionIcon,
                height = 44.dp,
            )
        }
    }
}

/** Clean inset key-value row separated by hairlines inside a RelayInsetGroup. */
@Composable
fun KeyValueRow(
    label: String,
    value: String,
    mono: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val relay = LocalRelayColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.l, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.m),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = relay.inkSecondary,
            modifier = Modifier.weight(0.42f),
        )
        Text(
            text = value,
            style = if (mono) ConsoleTextStyle else MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = relay.inkPrimary,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.58f),
        )
        trailing?.invoke()
    }
}

/** Legacy helper preserved for compatibility. */
@Composable
fun ListDivider() = RelayHairlineDivider(startIndent = 66.dp)

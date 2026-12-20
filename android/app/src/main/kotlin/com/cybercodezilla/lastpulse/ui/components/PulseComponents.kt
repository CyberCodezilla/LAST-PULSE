package com.cybercodezilla.lastpulse.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cybercodezilla.lastpulse.ui.theme.AmberPending
import com.cybercodezilla.lastpulse.ui.theme.GlacialTeal
import com.cybercodezilla.lastpulse.ui.theme.GreenVerified
import com.cybercodezilla.lastpulse.ui.theme.HairlineIce
import com.cybercodezilla.lastpulse.ui.theme.IceBlue
import com.cybercodezilla.lastpulse.ui.theme.IceFrost
import com.cybercodezilla.lastpulse.ui.theme.MutedSlate
import com.cybercodezilla.lastpulse.ui.theme.NavyCard
import com.cybercodezilla.lastpulse.ui.theme.NavyCardElevated
import com.cybercodezilla.lastpulse.ui.theme.NavyDeep
import com.cybercodezilla.lastpulse.ui.theme.NavyMid
import com.cybercodezilla.lastpulse.ui.theme.RedAlert
import kotlinx.coroutines.delay

/**
 * Full-screen deep alpine canvas with delicate drifting topographic contour arcs.
 * Respects reduceMotion by keeping contours serene and static.
 */
@Composable
fun AlpineBackdrop(
    reduceMotion: Boolean,
    highContrast: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val drift = if (reduceMotion || highContrast) {
        0f
    } else {
        val inf = rememberInfiniteTransition(label = "backdrop_drift")
        val v by inf.animateFloat(
            initialValue = -14f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "contour_y"
        )
        v
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (highContrast) {
                    Brush.verticalGradient(listOf(Color.Black, Color(0xFF040A12)))
                } else {
                    Brush.verticalGradient(
                        listOf(Color(0xFF071321), NavyDeep, Color(0xFF081624))
                    )
                }
            )
    ) {
        if (!highContrast) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                // Soft glacial radial glow near top
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x1E2DD4BF), Color.Transparent),
                        center = Offset(w * 0.85f, h * 0.08f + drift),
                        radius = w * 0.72f
                    ),
                    center = Offset(w * 0.85f, h * 0.08f + drift),
                    radius = w * 0.72f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x147DD3FC), Color.Transparent),
                        center = Offset(w * 0.12f, h * 0.88f - drift),
                        radius = w * 0.68f
                    ),
                    center = Offset(w * 0.12f, h * 0.88f - drift),
                    radius = w * 0.68f
                )
                // Delicate topographic contour lines
                val lineColor = Color(0x107DD3FC)
                for (i in 0..4) {
                    val baseY = h * (0.14f + i * 0.19f) + drift * (0.4f + i * 0.15f)
                    val path = Path().apply {
                        moveTo(-20f, baseY)
                        cubicTo(
                            w * 0.28f, baseY - 46f,
                            w * 0.62f, baseY + 52f,
                            w + 20f, baseY - 18f
                        )
                    }
                    drawPath(path, color = lineColor, style = Stroke(width = 1.4f))
                }
            }
        }
        content()
    }
}

/**
 * Animated LASTPULSE mountain-ridge emblem with gentle breathing pulse rings.
 */
@Composable
fun PulseBeaconLogo(
    size: Dp = 54.dp,
    reduceMotion: Boolean = false,
    accent: Color = GlacialTeal,
    modifier: Modifier = Modifier
) {
    val pulse = if (reduceMotion) {
        0.35f
    } else {
        val inf = rememberInfiniteTransition(label = "logo_pulse")
        val p by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing)),
            label = "ring"
        )
        p
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val maxR = this.size.minDimension / 2f
            drawCircle(
                color = accent.copy(alpha = (1f - pulse) * 0.34f),
                radius = maxR * (0.58f + pulse * 0.42f),
                center = c,
                style = Stroke(width = 2.2f)
            )
            // Outer glass disc
            drawCircle(
                brush = Brush.linearGradient(
                    listOf(Color(0xFF17364F), Color(0xFF0C1E30))
                ),
                radius = maxR * 0.72f,
                center = c
            )
            drawCircle(
                color = accent.copy(alpha = 0.55f),
                radius = maxR * 0.72f,
                center = c,
                style = Stroke(width = 1.8f)
            )
            // Crisp twin alpine ridge + heartbeat pulse dot
            val r = maxR * 0.42f
            val ridge = Path().apply {
                moveTo(c.x - r * 0.92f, c.y + r * 0.46f)
                lineTo(c.x - r * 0.25f, c.y - r * 0.48f)
                lineTo(c.x + r * 0.14f, c.y + r * 0.08f)
                lineTo(c.x + r * 0.46f, c.y - r * 0.30f)
                lineTo(c.x + r * 0.92f, c.y + r * 0.46f)
            }
            drawPath(
                path = ridge,
                color = IceFrost,
                style = Stroke(width = 2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawCircle(
                color = accent,
                radius = maxR * 0.095f,
                center = Offset(c.x - r * 0.25f, c.y - r * 0.48f)
            )
        }
    }
}

/**
 * Staggered fade + gentle upward entrance animation for cards and sections.
 */
@Composable
fun AnimatedEntry(
    index: Int = 0,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit
) {
    if (reduceMotion) {
        content()
        return
    }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index.coerceAtMost(8) * 42L))
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(340, easing = FastOutSlowInEasing)) +
            slideInVertically(tween(360, easing = FastOutSlowInEasing)) { it / 6 }
    ) {
        content()
    }
}

/**
 * Layered frosted-metal slate card with hairline ice border and optional accent tint.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    tintFill: Boolean = false,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val borderColor = accentColor?.copy(alpha = 0.48f) ?: HairlineIce
    val bgBrush = when {
        tintFill && accentColor != null -> Brush.verticalGradient(
            listOf(accentColor.copy(alpha = 0.16f), NavyCard.copy(alpha = 0.94f))
        )
        else -> Brush.verticalGradient(
            listOf(NavyCardElevated.copy(alpha = 0.92f), NavyCard.copy(alpha = 0.95f))
        )
    }
    val shape = RoundedCornerShape(18.dp)
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgBrush)
            .border(BorderStroke(1.dp, borderColor), shape)
            .then(clickMod)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

/**
 * Compact rounded status badge with optional pulsing live indicator dot.
 */
@Composable
fun StatusPill(
    label: String,
    color: Color,
    icon: ImageVector? = null,
    pulsing: Boolean = false,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val dotAlpha = if (pulsing && !reduceMotion) {
        val inf = rememberInfiniteTransition(label = "pill_pulse")
        val a by inf.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "alpha"
        )
        a
    } else 1f

    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.15f),
        shape = RoundedCornerShape(99.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(color)
                )
            }
            Text(
                text = label,
                color = color,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Glove-friendly gradient primary CTA with snappy press-scale spring feedback.
 */
@Composable
fun GradientPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    accentStart: Color = GlacialTeal,
    accentEnd: Color = IceBlue,
    textColor: Color = Color(0xFF041A19),
    minHeight: Dp = 54.dp
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "btn_scale"
    )
    val shape = RoundedCornerShape(15.dp)
    val brush = if (enabled) {
        Brush.horizontalGradient(listOf(accentStart, accentEnd))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF23384D), Color(0xFF23384D)))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .defaultMinSize(minHeight = minHeight)
            .clip(shape)
            .background(brush)
            .border(
                width = 1.dp,
                color = if (enabled) Color.White.copy(alpha = 0.22f) else HairlineIce,
                shape = shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) textColor else MutedSlate,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = text,
                color = if (enabled) textColor else MutedSlate,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

/**
 * Tactile translucent secondary button with subtle press scale and hairline border.
 */
@Composable
fun SecondaryGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    accentColor: Color = IceBlue,
    minHeight: Dp = 50.dp
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "sec_btn_scale"
    )
    val shape = RoundedCornerShape(14.dp)
    val fg = if (enabled) accentColor else MutedSlate.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .defaultMinSize(minHeight = minHeight)
            .clip(shape)
            .background(if (enabled) accentColor.copy(alpha = 0.08f) else NavyCard.copy(alpha = 0.45f))
            .border(
                width = 1.dp,
                color = if (enabled) accentColor.copy(alpha = 0.36f) else HairlineIce,
                shape = shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            }
            Text(
                text = text,
                color = if (enabled) IceFrost else MutedSlate.copy(alpha = 0.6f),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Modern card-wrapped toggle switch replacing bare Material checkboxes.
 */
@Composable
fun SwitchOptionCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = GlacialTeal,
    modifier: Modifier = Modifier
) {
    val border by animateColorAsState(
        targetValue = if (checked) accentColor.copy(alpha = 0.62f) else HairlineIce,
        label = "sw_border"
    )
    val fill by animateColorAsState(
        targetValue = if (checked) accentColor.copy(alpha = 0.11f) else NavyCard.copy(alpha = 0.85f),
        label = "sw_fill"
    )
    val shape = RoundedCornerShape(15.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .border(1.dp, border, shape)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (checked) accentColor.copy(alpha = 0.22f) else NavyMid),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (checked) accentColor else MutedSlate,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = IceFrost,
                fontWeight = FontWeight.SemiBold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = NavyDeep,
                checkedTrackColor = accentColor,
                uncheckedThumbColor = MutedSlate,
                uncheckedTrackColor = NavyMid
            )
        )
    }
}

/**
 * Crisp screen header bar with pill back button and optional status badge.
 */
@Composable
fun TopNavBar(
    title: String,
    onBack: () -> Unit,
    backLabel: String = "Back",
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = NavyCardElevated,
                border = BorderStroke(1.dp, HairlineIce),
                modifier = Modifier.defaultMinSize(minWidth = 42.dp, minHeight = 42.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = backLabel,
                        tint = IceFrost,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = IceFrost,
                modifier = Modifier.semantics { heading() }
            )
        }
        trailing?.invoke()
    }
}

/**
 * Animated sonar/radar beacon for Nearby hosting & discovery — clearly shows background radio activity.
 */
@Composable
fun RadarBeacon(
    isActive: Boolean,
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color = GlacialTeal,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val inf = rememberInfiniteTransition(label = "radar")
    val p1 = if (isActive && !reduceMotion) {
        val v by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2100, easing = LinearEasing)), label = "p1")
        v
    } else 0f
    val p2 = if (isActive && !reduceMotion) (p1 + 0.33f) % 1f else 0f
    val p3 = if (isActive && !reduceMotion) (p1 + 0.66f) % 1f else 0f
    val sweep = if (isActive && !reduceMotion) {
        val s by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(2800, easing = LinearEasing)), label = "sw")
        s
    } else 0f

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.size(156.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension / 2f - 4f

                // Static faint range circles
                drawCircle(accentColor.copy(alpha = 0.14f), maxR * 0.96f, c, style = Stroke(1.2f))
                drawCircle(accentColor.copy(alpha = 0.18f), maxR * 0.66f, c, style = Stroke(1.2f))

                if (isActive && !reduceMotion) {
                    listOf(p1, p2, p3).forEach { pr ->
                        drawCircle(
                            color = accentColor.copy(alpha = (1f - pr) * 0.55f),
                            radius = maxR * (0.28f + pr * 0.72f),
                            center = c,
                            style = Stroke(width = 2.6f)
                        )
                    }
                    // Subtle rotating sweep arc
                    rotate(degrees = sweep, pivot = c) {
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(Color.Transparent, accentColor.copy(alpha = 0.32f), Color.Transparent)
                            ),
                            startAngle = -55f,
                            sweepAngle = 55f,
                            useCenter = true,
                            topLeft = Offset(c.x - maxR * 0.96f, c.y - maxR * 0.96f),
                            size = Size(maxR * 1.92f, maxR * 1.92f)
                        )
                    }
                }
                // Center glowing puck
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            if (isActive) accentColor.copy(alpha = 0.35f) else NavyCardElevated,
                            Color(0xFF0E1F32)
                        ),
                        center = c,
                        radius = maxR * 0.42f
                    ),
                    radius = maxR * 0.38f,
                    center = c
                )
                drawCircle(
                    color = if (isActive) accentColor else MutedSlate.copy(alpha = 0.45f),
                    radius = maxR * 0.38f,
                    center = c,
                    style = Stroke(width = 2.2f)
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isActive) accentColor else MutedSlate,
                modifier = Modifier.size(30.dp)
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (isActive) IceFrost else MutedSlate
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MutedSlate
        )
    }
}

/**
 * Live hardware radio readiness pill (Bluetooth, Wi-Fi, Location).
 */
@Composable
fun RadioStatusChip(
    label: String,
    isOn: Boolean,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    reduceMotion: Boolean = false
) {
    val col = if (isOn) GreenVerified else AmberPending
    val warnAlpha = if (!isOn && !reduceMotion) {
        val inf = rememberInfiniteTransition(label = "radio_warn")
        val a by inf.animateFloat(0.55f, 1f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "a")
        a
    } else 1f

    Surface(
        modifier = modifier.alpha(warnAlpha),
        shape = RoundedCornerShape(12.dp),
        color = col.copy(alpha = if (isOn) 0.14f else 0.18f),
        border = BorderStroke(1.dp, col.copy(alpha = if (isOn) 0.45f else 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = col, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
            Text(
                text = "$label ${if (isOn) "ON" else "OFF"}",
                color = col,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Slim animated indicator bar for ongoing background operations (Nearby sync, outbox flush, AWS upload).
 */
@Composable
fun LiveActivityStrip(
    label: String,
    accentColor: Color = GlacialTeal,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val shimmerX = if (reduceMotion) {
        0.5f
    } else {
        val inf = rememberInfiniteTransition(label = "live_strip")
        val x by inf.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing)),
            label = "sx"
        )
        x
    }

    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accentColor.copy(alpha = 0.12f))
            .border(1.dp, accentColor.copy(alpha = 0.35f), shape)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = label,
                color = IceFrost,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        // Flowing progress track
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
        ) {
            drawRect(color = accentColor.copy(alpha = 0.16f))
            val segW = size.width * 0.34f
            val left = (size.width * shimmerX) - segW / 2f
            drawRect(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, accentColor, Color.Transparent),
                    startX = left,
                    endX = left + segW
                ),
                topLeft = Offset(left, 0f),
                size = Size(segW, size.height)
            )
        }
    }
}

/**
 * Animated 240-degree brushed weather-gauge arc for the Cold-Stress Index (CSI 0–100).
 */
@Composable
fun ColdStressGaugeArc(
    score: Int?,
    stateLabel: String,
    tempLabel: String,
    chargeLabel: String,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val targetFrac = ((score ?: 0).coerceIn(0, 100)) / 100f
    val animFrac by animateFloatAsState(
        targetValue = targetFrac,
        animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = 0.72f, stiffness = 90f),
        label = "csi_arc"
    )
    val accent = when {
        score == null -> MutedSlate
        score >= 60 -> AmberPending
        score >= 30 -> IceBlue
        else -> GreenVerified
    }

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(modifier = Modifier.size(188.dp, 152.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 14.dp.toPx()
                val arcSize = Size(size.width - stroke * 2f, size.width - stroke * 2f)
                val topLeft = Offset(stroke, stroke)
                // Background track
                drawArc(
                    color = Color(0xFF1D334A),
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                // Value sweep
                if (score != null) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to GreenVerified,
                            0.45f to IceBlue,
                            0.75f to AmberPending,
                            1.0f to RedAlert
                        ),
                        startAngle = 150f,
                        sweepAngle = (240f * animFrac).coerceAtLeast(8f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 18.dp)
            ) {
                Text(
                    text = score?.toString() ?: "—",
                    fontSize = 40.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    color = IceFrost
                )
                Text(
                    text = "$stateLabel · /100",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "$tempLabel  •  $chargeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedSlate
                )
            }
        }
    }
}

/**
 * Numbered step circle for the 3-step optional AWS Cloud Backup flow.
 */
@Composable
fun StepBadge(
    number: Int,
    done: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = when {
        done -> GreenVerified
        active -> GlacialTeal
        else -> NavyMid
    }
    val fg = if (done || active) Color(0xFF041A19) else MutedSlate
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, if (done || active) bg else HairlineIce, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (done) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        } else {
            Text(
                text = number.toString(),
                color = fg,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

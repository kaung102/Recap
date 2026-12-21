package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.sin

/**
 * Animated liquid-fill wave progress card modeled after the Episode Maker / Combine Clips flow.
 */
@Composable
fun LiquidWaveProgressCard(
    progressPercent: Int,
    etaText: String,
    modifier: Modifier = Modifier,
) {
    val clampedTarget = (progressPercent.coerceIn(0, 100)) / 100f
    val animatedFill by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        label = "liquid_fill_level",
    )
    val infinite = rememberInfiniteTransition(label = "liquid_wave_phase")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave_phase",
    )

    val shape = RoundedCornerShape(36.dp)
    Surface(
        modifier = modifier.size(216.dp),
        shape = shape,
        color = CardSurface,
        border = BorderStroke(1.5.dp, SubtleBorder),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val fillY = h * (1f - animatedFill)
                val amp = if (animatedFill in 0.02f..0.98f) h * 0.032f else 0f

                // Subtle back wave
                val backPath = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    val step = w / 28f
                    while (x <= w + step) {
                        val y = fillY + sin((x / w) * 2f * PI + phase + 1.4).toFloat() * amp * 0.85f
                        lineTo(x, y.coerceIn(0f, h))
                        x += step
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(
                    path = backPath,
                    color = EmberRed.copy(alpha = 0.28f),
                )

                // Primary ember wave
                val frontPath = Path().apply {
                    moveTo(0f, h)
                    var x = 0f
                    val step = w / 28f
                    while (x <= w + step) {
                        val y = fillY + sin((x / w) * 2f * PI + phase).toFloat() * amp
                        lineTo(x, y.coerceIn(0f, h))
                        x += step
                    }
                    lineTo(w, h)
                    close()
                }
                drawPath(
                    path = frontPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFF7A18), EmberRed, EmberDeep),
                        startY = fillY.coerceAtLeast(0f),
                        endY = h,
                    ),
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${progressPercent.coerceIn(0, 100)}%",
                    fontSize = 48.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = TextPrimary,
                )
                if (etaText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = etaText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary.copy(alpha = 0.90f),
                    )
                }
            }
        }
    }
}

@Composable
fun StatTileCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ActiveMediaProgressCard(
    thumbnail: ImageBitmap?,
    title: String,
    subtitle: String,
    itemProgressFraction: Float,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, SubtleBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CardSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                if (thumbnail != null) {
                    Image(
                        bitmap = thumbnail,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { itemProgressFraction.coerceIn(0f, 1f) },
                    color = EmberRed,
                    trackColor = CardSurfaceElevated,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            }
        }
    }
}

@Composable
fun NumberedStepIndicatorRow(
    totalCount: Int,
    activeIndexZeroBased: Int,
    modifier: Modifier = Modifier,
) {
    val cappedCount = totalCount.coerceAtMost(12)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until cappedCount) {
            val done = i < activeIndexZeroBased
            val active = i == activeIndexZeroBased
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            done -> SuccessGreen.copy(alpha = 0.2f)
                            active -> EmberRed
                            else -> CardSurfaceElevated
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (done) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = SuccessGreen,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = "${i + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) TextPrimary else TextMuted,
                    )
                }
            }
        }
        if (totalCount > cappedCount) {
            Text(
                text = "+${totalCount - cappedCount}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
fun PhasePillsRow(
    firstLabel: String,
    secondLabel: String,
    firstActive: Boolean,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = if (firstActive) EmberRed.copy(alpha = 0.16f) else CardSurface,
            border = BorderStroke(1.dp, if (firstActive) EmberRed else SubtleBorder),
        ) {
            Text(
                text = firstLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (firstActive) Color(0xFFFF8A4C) else TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = if (!firstActive) EmberRed.copy(alpha = 0.16f) else CardSurface,
            border = BorderStroke(1.dp, if (!firstActive) EmberRed else SubtleBorder),
        ) {
            Text(
                text = secondLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (!firstActive) Color(0xFFFF8A4C) else TextSecondary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
fun FullWidthDarkActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showStopIcon: Boolean = false,
    testTag: String? = null,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .let { m -> if (testTag != null) m.testTag(testTag) else m },
        shape = RoundedCornerShape(16.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(1.dp, SubtleBorder),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (showStopIcon) {
                Icon(
                    imageVector = Icons.Rounded.Stop,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

fun formatSpeedMbPerSec(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "—"
    val mbps = bytesPerSec / (1024.0 * 1024.0)
    return if (mbps >= 10.0) {
        String.format(java.util.Locale.US, "%.0f MB/s", mbps)
    } else {
        String.format(java.util.Locale.US, "%.1f MB/s", mbps)
    }
}

fun formatElapsedClock(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val m = sec / 60L
    val s = sec % 60L
    return String.format(java.util.Locale.US, "%d:%02d", m, s)
}

@Composable
fun formatEtaLabel(etaSec: Long): String {
    if (etaSec < 0L) return tr("စတင်နေသည်...", "Starting...")
    return if (etaSec < 60L) {
        tr("$etaSec စက္ကန့် ကျန်", "$etaSec s left")
    } else {
        val m = etaSec / 60L
        val s = etaSec % 60L
        tr("$m မိနစ် $s စက္ကန့် ကျန်", "${m}m ${s}s left")
    }
}

@Composable
fun StatusDotHeader(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(EmberRed),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
        )
    }
}

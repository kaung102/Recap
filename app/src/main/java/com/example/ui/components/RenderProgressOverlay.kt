package com.example.ui.components

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.os.BatteryManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.RenderProgress
import com.example.media.RenderStage
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File
import java.util.Locale

@Composable
fun RenderProgressOverlay(
    thumbnailPath: String,
    progress: RenderProgress,
    onBack: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val thumbBitmap = remember(thumbnailPath) {
        if (thumbnailPath.isNotBlank() && File(thumbnailPath).exists()) {
            runCatching { BitmapFactory.decodeFile(thumbnailPath) }.getOrNull()
        } else null
    }

    var batteryTempC by remember { mutableFloatStateOf(32.0f) }
    DisposableEffect(context) {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320) ?: 320
                batteryTempC = tenths / 10f
            }
        }
        val sticky = context.registerReceiver(receiver, filter)
        sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320)?.let {
            batteryTempC = it / 10f
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    val (heatLabel, heatColor) = when {
        batteryTempC >= 43f -> "Hot" to Color(0xFFFF5252)
        batteryTempC >= 37f -> "Warm" to Color(0xFFFFB74D)
        else -> "Cool" to SuccessGreen
    }
    val heatFraction = ((batteryTempC - 25f) / 25f).coerceIn(0.05f, 1f)

    Box(modifier = Modifier.fillMaxSize().background(ObsidianBg)) {
        // Blurred movie cover background matching reference video
        if (thumbBitmap != null) {
            Image(
                bitmap = thumbBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(26.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.72f),
                                Color.Black.copy(alpha = 0.80f),
                                ObsidianBg.copy(alpha = 0.94f),
                            )
                        )
                    )
            )
        }

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopStudioBar(title = "Step 5 · Render", onBack = onBack)
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 460.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Portrait thumbnail card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardSurface,
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.size(width = 112.dp, height = 152.dp),
                    ) {
                        if (thumbBitmap != null) {
                            Image(
                                bitmap = thumbBitmap.asImageBitmap(),
                                contentDescription = "Rendering video thumbnail",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = EmberRed,
                                    modifier = Modifier.size(42.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    // Big percentage readout
                    Text(
                        text = "${progress.percentage}%",
                        fontSize = 68.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        modifier = Modifier.testTag("render_progress_percent"),
                    )

                    Text(
                        text = if (progress.isPaused) "Paused" else progress.stageLabel.ifBlank { progress.stage.label },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )

                    Spacer(Modifier.height(18.dp))

                    // 3-Step dot indicator: AUDIO — VIDEO — SAVE
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        StageDot("AUDIO", active = progress.stage == RenderStage.AUDIO, done = progress.stage.ordinal > 0)
                        Box(Modifier.width(26.dp).height(2.dp).background(SubtleBorder))
                        StageDot("VIDEO", active = progress.stage == RenderStage.VIDEO, done = progress.stage.ordinal > 1)
                        Box(Modifier.width(26.dp).height(2.dp).background(SubtleBorder))
                        StageDot("SAVE", active = progress.stage == RenderStage.SAVE, done = progress.percentage >= 100)
                    }

                    Spacer(Modifier.height(14.dp))

                    if (progress.totalParts > 0) {
                        Text(
                            text = "Part ${progress.currentPart} of ${progress.totalParts}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }

                    val elapsedStr = formatShortClock(progress.elapsedSec)
                    val etaStr = progress.etaSec?.let { " • About ${formatShortClock(it)} left" }.orEmpty()
                    Text(
                        text = "Elapsed $elapsedStr$etaStr",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )

                    Spacer(Modifier.height(26.dp))

                    // Pause / Resume button
                    EmberGradientButton(
                        text = if (progress.isPaused) "Resume" else "Pause",
                        icon = if (progress.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        onClick = onTogglePause,
                        testTag = "pause_resume_render_button",
                    )

                    Spacer(Modifier.height(12.dp))

                    // Stop button
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF1A1A1E),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onStop)
                            .testTag("cancel_render_button"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Stop", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    // Battery Heat monitor card (real device temperature)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF16161B).copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, SubtleBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = heatColor, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Battery heat", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Text(heatLabel, style = MaterialTheme.typography.labelMedium, color = heatColor)
                                }
                                Text(
                                    text = String.format(Locale.US, "• %.1f °C", batteryTempC),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = heatColor,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(
                                                Color(0xFF4CAF50),
                                                Color(0xFFFFD54F),
                                                Color(0xFFFF9800),
                                                Color(0xFFFF5252),
                                            )
                                        )
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(heatFraction)
                                        .align(Alignment.CenterStart)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .align(Alignment.CenterEnd)
                                            .clip(CircleShape)
                                            .background(Color.White)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "You can lock the screen or switch apps — rendering continues in the background.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun StageDot(label: String, active: Boolean, done: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(
                    when {
                        active -> EmberRed
                        done -> SuccessGreen
                        else -> CardSurfaceElevated
                    }
                )
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) EmberRed else if (done) SuccessGreen else TextMuted,
        )
    }
}

private fun formatShortClock(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    return if (safe < 60L) {
        "${safe}s"
    } else {
        val m = safe / 60L
        val s = safe % 60L
        String.format(Locale.US, "%d:%02d", m, s)
    }
}

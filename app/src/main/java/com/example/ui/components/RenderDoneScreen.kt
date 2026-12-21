package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.media.VideoMetadataHelper
import com.example.ui.i18n.LocalIsBurmese
import com.example.ui.i18n.tr
import com.example.ui.i18n.trText
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@Composable
fun RenderDoneScreen(
    exportedFile: File,
    aspectRatioLabel: String,
    durationMs: Long,
    peakBatteryTempC: Float?,
    savedToGallery: Boolean,
    srtSaved: Boolean,
    onBack: () -> Unit,
    onEditAgain: () -> Unit,
    onSaveToGallery: () -> Unit,
) {
    val context = LocalContext.current
    val isBurmese = LocalIsBurmese.current
    var isPlaying by remember { mutableStateOf(true) }
    var isExpanded by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var totalMs by remember(durationMs) { mutableLongStateOf(durationMs.coerceAtLeast(1000L)) }

    val player = remember(exportedFile.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(exportedFile)))
            repeatMode = Player.REPEAT_MODE_ALL
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && player.duration > 0L) {
                    totalMs = player.duration
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, isPlaying) {
        while (true) {
            positionMs = player.currentPosition.coerceAtLeast(0L)
            if (player.duration > 0L) totalMs = player.duration
            delay(250L)
        }
    }

    val safeDurationMs = totalMs.coerceAtLeast(1000L)
    val durationText = VideoMetadataHelper.formatDuration(safeDurationMs)
    val elapsedText = if (positionMs < 60_000L) {
        "${positionMs / 1000L}s"
    } else {
        VideoMetadataHelper.formatDuration(positionMs)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF141114),
                        Color(0xFF191216),
                        ObsidianBg,
                    )
                )
            )
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopStudioBar(
                    title = tr("ပြီးဆုံးပါပြီ", "Done"),
                    onBack = onBack,
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .widthIn(max = 600.dp)
                    .align(Alignment.TopCenter)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Battery peak temperature pill matching 00:00 of the reference video
                if (peakBatteryTempC != null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFF282018),
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Thermostat,
                                contentDescription = null,
                                tint = WarningAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = tr(
                                    String.format(Locale.US, "ဘက်ထရီအပူချိန် %.1f °C", peakBatteryTempC),
                                    String.format(Locale.US, "Peak battery %.1f °C", peakBatteryTempC),
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFFFD8A6),
                            )
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                } else {
                    Spacer(Modifier.height(12.dp))
                }

                // Glowing orange checkmark badge
                Box(
                    modifier = Modifier
                        .size(126.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    EmberRed.copy(alpha = 0.35f),
                                    EmberRed.copy(alpha = 0.12f),
                                    Color.Transparent,
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(EmberRed, EmberDeep))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = tr("ထုတ်လုပ်ပြီးပါပြီ", "Render complete"),
                            tint = TextPrimary,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = tr("ဗီဒီယို အဆင်သင့် ဖြစ်ပါပြီ", "Your video is ready"),
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))

                // Video preview player with fullscreen toggle
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (isExpanded) 1.0f else 16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .clickable {
                            if (player.isPlaying) player.pause() else player.play()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = false
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (!isPlaying) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play",
                                tint = TextPrimary,
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.30f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Pause,
                                contentDescription = "Pause",
                                tint = TextPrimary.copy(alpha = 0.85f),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { isExpanded = !isExpanded },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .testTag("done_toggle_fullscreen"),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f),
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                                    contentDescription = "Toggle preview size",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Scrubber + timestamps
                Slider(
                    value = (positionMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        val target = (frac * safeDurationMs).toLong()
                        positionMs = target
                        player.seekTo(target)
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = EmberRed,
                        activeTrackColor = EmberRed,
                        inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(elapsedText, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Text(durationText, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = buildString {
                        append(aspectRatioLabel)
                        append(" · ")
                        append(durationText)
                        if (savedToGallery) append(trText(isBurmese, " · Gallery ထဲ သိမ်းပြီး", " · Saved to Gallery"))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
                if (srtSaved) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = tr(
                            "SRT စာတန်းဖိုင်ကို Downloads ထဲ သိမ်းပြီးပါပြီ",
                            "SRT subtitle file saved to Downloads",
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(Modifier.height(22.dp))

                // Full-width Share button
                EmberGradientButton(
                    text = tr("မျှဝေရန် (Share)", "Share"),
                    onClick = {
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            exportedFile,
                        )
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(
                            Intent.createChooser(intent, trText(isBurmese, "ဗီဒီယို မျှဝေရန်", "Share Video"))
                        )
                    },
                    testTag = "done_share_button",
                )

                Spacer(Modifier.height(12.dp))

                // Edit again + Open gallery
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onEditAgain,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("done_edit_again_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CardSurface,
                            contentColor = TextPrimary,
                        ),
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("ပြန်ပြင်မည်", "Edit again"), fontWeight = FontWeight.Medium)
                    }

                    OutlinedButton(
                        onClick = {
                            if (!savedToGallery) onSaveToGallery()
                            val galleryIntent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/*")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(galleryIntent) }
                                .onFailure {
                                    onSaveToGallery()
                                }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("done_open_gallery_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, SubtleBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CardSurfaceElevated,
                            contentColor = TextPrimary,
                        ),
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Gallery ဖွင့်ရန်", "Open gallery"), fontWeight = FontWeight.Medium)
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

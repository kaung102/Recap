package com.example.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.media.AspectRatioPreset
import com.example.media.FrameFillMode
import com.example.media.LookFilterPreset
import com.example.media.MirrorMode
import com.example.media.RenderPipelineMath
import com.example.media.RenderStudioConfig
import com.example.media.VideoMetadataHelper
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt
import kotlin.random.Random

@OptIn(UnstableApi::class)
@Composable
fun RenderPreviewPlayer(
    videoPath: String,
    thumbnailPath: String,
    sourceWidth: Int,
    sourceHeight: Int,
    durationMs: Long,
    config: RenderStudioConfig,
    burnSubtitles: Boolean,
    subtitleFontSizePx: Float,
    subtitleShowBackdrop: Boolean,
    previewSubtitleText: String,
    selectedPhotoId: String?,
    selectedTextId: String?,
    onSelectPhoto: (String?) -> Unit,
    onSelectText: (String?) -> Unit,
    onMovePhoto: (String, Float, Float) -> Unit,
    onMoveText: (String, Float, Float) -> Unit,
    onUpdateBlurBox: (Float, Float, Float, Float) -> Unit,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    val aspectRatioPreset = AspectRatioPreset.byId(config.aspectRatioId)
    val fillMode = FrameFillMode.byId(config.fillModeId)
    val mirrorMode = MirrorMode.byId(config.mirrorModeId)
    val filterPreset = LookFilterPreset.byId(config.filterPresetId)

    val player = remember(videoPath) {
        ExoPlayer.Builder(context).build().apply {
            val file = File(videoPath)
            if (file.exists()) {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
            }
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(durationMs.coerceAtLeast(1000L)) }
    var animTimeSec by remember { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && player.duration > 0L) {
                    totalDurationMs = player.duration
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(isPlaying, config.watermark.textEnabled, config.grain) {
        while (true) {
            if (isPlaying) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
            if (config.watermark.textEnabled || isPlaying || config.grain > 0) {
                animTimeSec += 0.08f
            }
            delay(80L)
        }
    }

    val thumbBitmap = remember(thumbnailPath) {
        if (thumbnailPath.isNotBlank() && File(thumbnailPath).exists()) {
            runCatching { BitmapFactory.decodeFile(thumbnailPath) }.getOrNull()
        } else null
    }

    val srcRatio = if (sourceWidth > 0 && sourceHeight > 0) {
        sourceWidth.toFloat() / sourceHeight.toFloat()
    } else {
        16f / 9f
    }
    val outRatio = aspectRatioPreset.floatRatio ?: srcRatio
    val combinedScale = (config.zoom * config.videoSize).coerceIn(0.5f, 3.0f)
    val isFlipped = mirrorMode == MirrorMode.FULL
    val colorMatrix = remember(config.hueDegrees, filterPreset) {
        buildLookColorMatrix(config.hueDegrees, filterPreset)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Preview Canvas Container
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.Black,
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isExpanded) 340.dp else 210.dp),
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                val availW = maxWidth
                val availH = maxHeight
                val frameW = if (availW / availH > outRatio) availH * outRatio else availW
                val frameH = if (availW / availH > outRatio) availH else availW / outRatio

                val frameWPx = with(density) { frameW.toPx() }.coerceAtLeast(1f)
                val frameHPx = with(density) { frameH.toPx() }.coerceAtLeast(1f)

                Box(
                    modifier = Modifier
                        .size(frameW, frameH)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black)
                        .clipToBounds(),
                ) {
                    // Blurred background fill layer (for Blur Fill mode)
                    if (fillMode == FrameFillMode.BLUR && thumbBitmap != null) {
                        Image(
                            bitmap = thumbBitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            colorFilter = ColorFilter.colorMatrix(colorMatrix),
                            modifier = Modifier
                                .fillMaxSize()
                                .blur((config.backgroundBlur * 22f).coerceAtLeast(2f).dp)
                                .alpha(0.62f),
                        )
                    }

                    // Active video foreground layer
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                layoutParams = FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                player.setVideoTextureView(this)
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = (if (isFlipped) -1f else 1f) * combinedScale
                                scaleY = combinedScale
                                translationX = (config.panX / 100f) * frameWPx * 0.45f
                                translationY = (config.panY / 100f) * frameHPx * 0.45f
                            },
                    )

                    // Subtle filter/hue tint overlay when video is playing (TextureView preview approximation)
                    if (filterPreset != LookFilterPreset.NONE || kotlin.math.abs(config.hueDegrees) > 1f) {
                        val tintOverlayColor = when (filterPreset) {
                            LookFilterPreset.WARM -> Color(0x28FFB74D)
                            LookFilterPreset.COOL -> Color(0x284FC3F7)
                            LookFilterPreset.VIVID -> Color(0x18FF7043)
                            LookFilterPreset.FILM -> Color(0x24D7CCC8)
                            LookFilterPreset.SOFT -> Color(0x22FFFFFF)
                            LookFilterPreset.MOODY -> Color(0x30101824)
                            LookFilterPreset.BW -> Color(0x70555555)
                            LookFilterPreset.RICH_COLOR -> Color(0x22E53935)
                            LookFilterPreset.MOONSHINE -> Color(0x2A3F51B5)
                            LookFilterPreset.CLEAR -> Color(0x14E0F7FA)
                            LookFilterPreset.NONE -> Color.Transparent
                        }
                        if (tintOverlayColor != Color.Transparent) {
                            Box(modifier = Modifier.fillMaxSize().background(tintOverlayColor))
                        }
                        if (kotlin.math.abs(config.hueDegrees) > 1f) {
                            val hueNorm = ((config.hueDegrees + 180f) % 360f) / 360f
                            val hueColor = Color.hsv(hueNorm * 360f, 0.55f, 0.9f).copy(alpha = 0.22f)
                            Box(modifier = Modifier.fillMaxSize().background(hueColor))
                        }
                    }

                    // Subtle animated Film Grain overlay
                    if (config.grain > 0) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val seed = (animTimeSec * 12f).toInt()
                            val rng = Random(seed)
                            val count = (config.grain * 2.5f).toInt().coerceIn(20, 260)
                            val dotAlpha = (config.grain / 100f) * 0.28f
                            for (i in 0 until count) {
                                val x = rng.nextFloat() * size.width
                                val y = rng.nextFloat() * size.height
                                drawCircle(
                                    color = if (i % 2 == 0) Color.White.copy(dotAlpha) else Color.Black.copy(dotAlpha),
                                    radius = 1.6f,
                                    center = Offset(x, y),
                                )
                            }
                        }
                    }

                    // Draggable & Resizable Blur Box
                    if (config.blurBox.enabled) {
                        val bb = config.blurBox
                        val leftPx = (bb.safeLeft * frameWPx).roundToInt()
                        val topPx = (bb.safeTop * frameHPx).roundToInt()
                        val widthDp = frameW * bb.safeWidth
                        val heightDp = frameH * bb.safeHeight

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(leftPx, topPx) }
                                .size(widthDp, heightDp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    Color(0xFFD8DCDF).copy(
                                        alpha = (0.30f + bb.normalizedShaderStrength * 0.42f).coerceIn(0.30f, 0.72f)
                                    )
                                )
                                .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                                .then(
                                    if (!config.lockOverlays) {
                                        Modifier.pointerInput(bb) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val newL = (bb.safeLeft + dragAmount.x / frameWPx).coerceIn(0f, 1f - bb.safeWidth)
                                                val newT = (bb.safeTop + dragAmount.y / frameHPx).coerceIn(0f, 1f - bb.safeHeight)
                                                onUpdateBlurBox(newL, newT, bb.safeWidth, bb.safeHeight)
                                            }
                                        }
                                    } else Modifier
                                ),
                        ) {
                            if (!config.lockOverlays) {
                                // Corner resize handle
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .align(Alignment.BottomEnd)
                                        .background(Color.White, RoundedCornerShape(topStart = 4.dp))
                                        .pointerInput(bb) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val newW = (bb.safeWidth + dragAmount.x / frameWPx).coerceIn(0.10f, 1f - bb.safeLeft)
                                                val newH = (bb.safeHeight + dragAmount.y / frameHPx).coerceIn(0.06f, 1f - bb.safeTop)
                                                onUpdateBlurBox(bb.safeLeft, bb.safeTop, newW, newH)
                                            }
                                        }
                                )
                            }
                        }
                    }

                    // Draggable Photo Overlays
                    config.visiblePhotoOverlays.forEach { photo ->
                        val bmp = remember(photo.path) {
                            if (photo.path.isNotBlank() && File(photo.path).exists()) {
                                runCatching { BitmapFactory.decodeFile(photo.path) }.getOrNull()
                            } else null
                        }
                        if (bmp != null) {
                            val isSelected = photo.id == selectedPhotoId
                            var isDragging by remember(photo.id) { mutableStateOf(false) }
                            var dragCenterX by remember(photo.id) { mutableFloatStateOf(photo.centerX) }
                            var dragCenterY by remember(photo.id) { mutableFloatStateOf(photo.centerY) }
                            LaunchedEffect(photo.centerX, photo.centerY, isDragging) {
                                if (!isDragging) {
                                    dragCenterX = photo.centerX
                                    dragCenterY = photo.centerY
                                }
                            }
                            val effectiveX = if (isDragging) dragCenterX else photo.centerX
                            val effectiveY = if (isDragging) dragCenterY else photo.centerY
                            val drawW = frameW * photo.sizeFraction.coerceIn(0.08f, 0.65f)
                            val drawH = drawW * (bmp.height.toFloat() / bmp.width.coerceAtLeast(1))
                            val drawWPx = with(density) { drawW.toPx() }
                            val drawHPx = with(density) { drawH.toPx() }
                            val offsetX = (effectiveX * frameWPx - drawWPx / 2f).roundToInt()
                            val offsetY = (effectiveY * frameHPx - drawHPx / 2f).roundToInt()

                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(offsetX, offsetY) }
                                    .size(drawW, drawH)
                                    .border(
                                        width = if (isSelected || isDragging) 1.5.dp else 0.dp,
                                        color = if (isSelected || isDragging) EmberRed else Color.Transparent,
                                    )
                                    .clickable {
                                        onSelectText(null)
                                        onSelectPhoto(photo.id)
                                    }
                                    .then(
                                        if (!config.lockOverlays) {
                                            Modifier.pointerInput(photo.id, frameWPx, frameHPx) {
                                                detectDragGestures(
                                                    onDragStart = {
                                                        isDragging = true
                                                        onSelectText(null)
                                                        onSelectPhoto(photo.id)
                                                    },
                                                    onDragEnd = {
                                                        onMovePhoto(photo.id, dragCenterX, dragCenterY)
                                                        isDragging = false
                                                    },
                                                    onDragCancel = {
                                                        isDragging = false
                                                    },
                                                    onDrag = { change, drag ->
                                                        change.consume()
                                                        dragCenterX = (dragCenterX + drag.x / frameWPx.coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                                                        dragCenterY = (dragCenterY + drag.y / frameHPx.coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                                                    },
                                                )
                                            }
                                        } else Modifier
                                    ),
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = photo.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().alpha(photo.opacity.coerceIn(0f, 1f)),
                                )
                            }
                        }
                    }

                    // Draggable Text Overlays
                    config.textOverlays.forEach { t ->
                        val isSelected = t.id == selectedTextId
                        var isDragging by remember(t.id) { mutableStateOf(false) }
                        var dragCenterX by remember(t.id) { mutableFloatStateOf(t.centerX) }
                        var dragCenterY by remember(t.id) { mutableFloatStateOf(t.centerY) }
                        LaunchedEffect(t.centerX, t.centerY, isDragging) {
                            if (!isDragging) {
                                dragCenterX = t.centerX
                                dragCenterY = t.centerY
                            }
                        }
                        val effectiveX = if (isDragging) dragCenterX else t.centerX
                        val effectiveY = if (isDragging) dragCenterY else t.centerY
                        val textSp = (14f * (t.sizeFraction / 0.07f)).coerceIn(9f, 30f).sp
                        val offX = (effectiveX * frameWPx - 60f).roundToInt()
                        val offY = (effectiveY * frameHPx - 18f).roundToInt()

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(offX, offY) }
                                .border(
                                    width = if (isSelected || isDragging) 1.5.dp else 0.dp,
                                    color = if (isSelected || isDragging) EmberRed else Color.Transparent,
                                )
                                .clickable {
                                    onSelectPhoto(null)
                                    onSelectText(t.id)
                                }
                                .then(
                                    if (!config.lockOverlays) {
                                        Modifier.pointerInput(t.id, frameWPx, frameHPx) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    isDragging = true
                                                    onSelectPhoto(null)
                                                    onSelectText(t.id)
                                                },
                                                onDragEnd = {
                                                    onMoveText(t.id, dragCenterX, dragCenterY)
                                                    isDragging = false
                                                },
                                                onDragCancel = {
                                                    isDragging = false
                                                },
                                                onDrag = { change, drag ->
                                                    change.consume()
                                                    dragCenterX = (dragCenterX + drag.x / frameWPx.coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                                                    dragCenterY = (dragCenterY + drag.y / frameHPx.coerceAtLeast(1f)).coerceIn(0.05f, 0.95f)
                                                },
                                            )
                                        }
                                    } else Modifier
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = t.text,
                                fontSize = textSp,
                                fontWeight = FontWeight.Bold,
                                color = Color(t.colorArgb).copy(alpha = t.opacity.coerceIn(0f, 1f)),
                            )
                        }
                    }

                    // Animated Moving Watermark preview
                    if (config.watermark.textEnabled && config.watermark.text.isNotBlank()) {
                        val (cx, cy) = RenderPipelineMath.computeMovingWatermarkCenter(animTimeSec, config.watermark.speed)
                        val wx = (cx * frameWPx - 45f).roundToInt()
                        val wy = (cy * frameHPx - 12f).roundToInt()
                        Text(
                            text = config.watermark.text,
                            fontSize = (11f * config.watermark.textSizeScale).coerceIn(8f, 20f).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = config.watermark.textOpacity.coerceIn(0.15f, 1f)),
                            modifier = Modifier.offset { IntOffset(wx, wy) },
                        )
                    }

                    // Safe Burmese subtitle preview anchored cleanly above bottom edge
                    if (burnSubtitles && previewSubtitleText.isNotBlank()) {
                        val subFontSp = (subtitleFontSizePx / 3.8f).coerceIn(8f, 18f).sp
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = (frameH * 0.06f).coerceAtLeast(6.dp), start = 10.dp, end = 10.dp),
                        ) {
                            val (previewTop, previewBottom) = remember(previewSubtitleText) {
                                com.example.media.DualSubtitleHelper.split(previewSubtitleText)
                            }
                            val previewChunks = remember(previewBottom, config.subtitleShortChunks) {
                                com.example.media.SubtitleChunker.buildTimedChunks(
                                    text = previewBottom.ifBlank { previewSubtitleText },
                                    totalDurationUs = 4_000_000L,
                                    shortChunks = config.subtitleShortChunks,
                                )
                            }
                            val displaySub = if (previewChunks.isNotEmpty()) {
                                if (config.subtitleShortChunks && previewChunks.size > 1) {
                                    val cycleUs = ((animTimeSec * 1_000_000f).toLong() % 4_000_000L).coerceAtLeast(0L)
                                    previewChunks.firstOrNull { cycleUs >= it.startUs && cycleUs < it.endUs }?.text
                                        ?: previewChunks.first().text
                                } else {
                                    previewChunks.first().text
                                }
                            } else {
                                previewBottom.ifBlank { previewSubtitleText }
                            }
                            androidx.compose.foundation.layout.Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (subtitleShowBackdrop) Color.Black.copy(alpha = 0.72f) else Color.Transparent)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                if (previewTop != null) {
                                    Text(
                                        text = previewTop,
                                        fontSize = (subFontSp.value * 0.70f).coerceAtLeast(7f).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFF8ECBA),
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                    )
                                }
                                Text(
                                    text = displaySub,
                                    fontSize = if (config.subtitleShortChunks) subFontSp else (subFontSp.value * 0.9f).coerceAtLeast(8f).sp,
                                    color = Color(config.subtitleColorArgb),
                                    textAlign = TextAlign.Center,
                                    maxLines = if (config.subtitleShortChunks) 2 else 6,
                                )
                            }
                        }
                    }

                    // Center Play/Pause overlay icon
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .align(Alignment.Center)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = if (isPlaying) 0.15f else 0.55f))
                            .clickable {
                                if (player.isPlaying) player.pause() else player.play()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!isPlaying) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play preview", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // Scrubber Row matching video
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = VideoMetadataHelper.formatDuration(positionMs),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            Slider(
                value = if (totalDurationMs > 0) positionMs.toFloat() / totalDurationMs.toFloat() else 0f,
                onValueChange = { frac ->
                    val target = (frac * totalDurationMs).toLong()
                    positionMs = target
                    player.seekTo(target)
                },
                colors = SliderDefaults.colors(
                    thumbColor = EmberRed,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(
                text = VideoMetadataHelper.formatDuration(totalDurationMs),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
            IconButton(
                onClick = { if (player.isPlaying) player.pause() else player.play() },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                    tint = TextPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = "Toggle preview size",
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

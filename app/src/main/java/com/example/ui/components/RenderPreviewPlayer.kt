package com.example.ui.components

import android.graphics.Bitmap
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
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
    onMoveSubtitle: (Float, Float) -> Unit = { _, _ -> },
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

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(durationMs.coerceAtLeast(1000L)) }
    var animTimeSec by remember { mutableFloatStateOf(0f) }
    var isScrubbingTick by remember { mutableLongStateOf(0L) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && player.duration > 0L) {
                    totalDurationMs = player.duration
                    isScrubbingTick++
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    val shouldAnimate = isPlaying ||
        config.motionEffect ||
        mirrorMode == MirrorMode.RANDOM ||
        config.watermark.textEnabled ||
        (config.watermark.logoEnabled && config.watermark.logoMoving && config.watermarkLogos.isNotEmpty()) ||
        (burnSubtitles && config.subtitleShortChunks) ||
        config.grain > 0

    LaunchedEffect(shouldAnimate, isPlaying) {
        while (true) {
            if (isPlaying) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
            }
            if (shouldAnimate) {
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

    // Live frame snapshot for accurate Blur Box preview across all Android API levels
    var liveBlurSourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var liveBlurSourceFromTexture by remember { mutableStateOf(false) }
    var blurredPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(config.blurBox.enabled, isPlaying, positionMs / 250L, isScrubbingTick, thumbBitmap) {
        if (!config.blurBox.enabled) return@LaunchedEffect
        // Small delay after seek so ExoPlayer draws the new frame to TextureView
        if (!isPlaying && isScrubbingTick > 0L) delay(90L)
        val tv = textureViewRef
        val texBmp = if (tv != null && tv.isAvailable && tv.width > 16 && tv.height > 16) {
            val targetW = 240
            val targetH = ((targetW.toFloat() * tv.height) / tv.width).roundToInt().coerceIn(32, 360)
            runCatching { tv.getBitmap(targetW, targetH) }.getOrNull()
        } else null
        if (texBmp != null) {
            liveBlurSourceBitmap = texBmp
            liveBlurSourceFromTexture = true
        } else if (thumbBitmap != null) {
            liveBlurSourceBitmap = thumbBitmap
            liveBlurSourceFromTexture = false
        }
    }

    LaunchedEffect(config.blurBox.enabled, config.blurBox.safeBlur, liveBlurSourceBitmap) {
        if (!config.blurBox.enabled) {
            blurredPreviewBitmap = null
            return@LaunchedEffect
        }
        val src = liveBlurSourceBitmap ?: thumbBitmap ?: return@LaunchedEffect
        val strength = config.blurBox.safeBlur
        val result = withContext(Dispatchers.Default) {
            buildBlurredPreviewBitmap(src, strength)
        }
        blurredPreviewBitmap = result
    }

    val srcRatio = if (sourceWidth > 0 && sourceHeight > 0) {
        sourceWidth.toFloat() / sourceHeight.toFloat()
    } else {
        16f / 9f
    }
    val outRatio = aspectRatioPreset.floatRatio ?: srcRatio
    val motionZoom = if (config.motionEffect) {
        1.0f + 0.075f * (0.5f + 0.5f * kotlin.math.sin(animTimeSec * 0.9f).toFloat())
    } else {
        1.0f
    }
    val motionMaxPan = ((motionZoom - 1f) / motionZoom) * 0.40f
    val motionPanNormX = if (config.motionEffect) {
        kotlin.math.sin(animTimeSec * 0.55f).toFloat() * motionMaxPan
    } else 0f
    val motionPanNormY = if (config.motionEffect) {
        kotlin.math.cos(animTimeSec * 0.42f).toFloat() * motionMaxPan * 0.65f
    } else 0f
    val combinedScale = (config.zoom * config.videoSize * motionZoom).coerceIn(0.5f, 3.0f)
    val isFlipped = when (mirrorMode) {
        MirrorMode.OFF -> false
        MirrorMode.FULL -> true
        MirrorMode.RANDOM -> ((animTimeSec / 3.5f).toInt() % 2) == 1
    }
    val colorMatrix = remember(config.hueDegrees, filterPreset) {
        buildLookColorMatrix(config.hueDegrees, filterPreset)
    }

    // Local smooth drag/resize state for Blur Box so gestures never drop or stutter
    val latestOnUpdateBlurBox by rememberUpdatedState(onUpdateBlurBox)
    var isDraggingBlur by remember { mutableStateOf(false) }
    var dragBlurLeft by remember { mutableFloatStateOf(config.blurBox.safeLeft) }
    var dragBlurTop by remember { mutableFloatStateOf(config.blurBox.safeTop) }
    var dragBlurWidth by remember { mutableFloatStateOf(config.blurBox.safeWidth) }
    var dragBlurHeight by remember { mutableFloatStateOf(config.blurBox.safeHeight) }

    LaunchedEffect(
        config.blurBox.safeLeft,
        config.blurBox.safeTop,
        config.blurBox.safeWidth,
        config.blurBox.safeHeight,
        isDraggingBlur,
    ) {
        if (!isDraggingBlur) {
            dragBlurLeft = config.blurBox.safeLeft
            dragBlurTop = config.blurBox.safeTop
            dragBlurWidth = config.blurBox.safeWidth
            dragBlurHeight = config.blurBox.safeHeight
        }
    }

    val latestOnMoveSubtitle by rememberUpdatedState(onMoveSubtitle)
    var isDraggingSub by remember { mutableStateOf(false) }
    var dragSubX by remember { mutableFloatStateOf(config.subtitleCenterX) }
    var dragSubY by remember { mutableFloatStateOf(config.subtitleCenterY) }
    LaunchedEffect(config.subtitleCenterX, config.subtitleCenterY, isDraggingSub) {
        if (!isDraggingSub) {
            dragSubX = config.subtitleCenterX.coerceIn(0.08f, 0.92f)
            dragSubY = config.subtitleCenterY.coerceIn(0.06f, 0.94f)
        }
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
                                textureViewRef = this
                                player.setVideoTextureView(this)
                            }
                        },
                        update = { view ->
                            textureViewRef = view
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = (if (isFlipped) -1f else 1f) * combinedScale
                                scaleY = combinedScale
                                translationX = (config.panX / 100f) * frameWPx * 0.45f + motionPanNormX * frameWPx
                                translationY = (config.panY / 100f) * frameHPx * 0.45f + motionPanNormY * frameHPx
                            },
                    )

                    // Real Live Blur Box preview clipped identically over the video layer
                    if (config.blurBox.enabled) {
                        val bW = dragBlurWidth.coerceIn(0.08f, 1f)
                        val bH = dragBlurHeight.coerceIn(0.05f, 1f)
                        val bL = dragBlurLeft.coerceIn(0f, (1f - bW).coerceAtLeast(0f))
                        val bT = dragBlurTop.coerceIn(0f, (1f - bH).coerceAtLeast(0f))

                        val clipShape = remember(bL, bT, bW, bH) {
                            GenericShape { size, _ ->
                                val x0 = bL * size.width
                                val y0 = bT * size.height
                                val x1 = (bL + bW) * size.width
                                val y1 = (bT + bH) * size.height
                                addRect(Rect(x0, y0, x1, y1))
                            }
                        }

                        val activeBlurBmp = blurredPreviewBitmap
                        if (activeBlurBmp != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(clipShape),
                            ) {
                                Image(
                                    bitmap = activeBlurBmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = if (liveBlurSourceFromTexture) ContentScale.FillBounds else ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = (if (isFlipped) -1f else 1f) * combinedScale
                                            scaleY = combinedScale
                                            translationX = (config.panX / 100f) * frameWPx * 0.45f
                                            translationY = (config.panY / 100f) * frameHPx * 0.45f
                                        },
                                )
                            }
                        }
                    }

                    // Subtle filter/hue tint overlay when video is playing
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

                    // Fast Draggable & Resizable Blur Box Border + 48dp Corner Handles
                    if (config.blurBox.enabled) {
                        val bW = dragBlurWidth.coerceIn(0.08f, 1f)
                        val bH = dragBlurHeight.coerceIn(0.05f, 1f)
                        val bL = dragBlurLeft.coerceIn(0f, (1f - bW).coerceAtLeast(0f))
                        val bT = dragBlurTop.coerceIn(0f, (1f - bH).coerceAtLeast(0f))

                        val leftPx = (bL * frameWPx).roundToInt()
                        val topPx = (bT * frameHPx).roundToInt()
                        val rightPx = ((bL + bW) * frameWPx).roundToInt()
                        val bottomPx = ((bT + bH) * frameHPx).roundToInt()
                        val widthDp = frameW * bW
                        val heightDp = frameH * bH
                        val borderColor = if (isDraggingBlur) EmberRed else Color.White.copy(alpha = 0.90f)
                        val handleSizePx = with(density) { 48.dp.toPx() }
                        val halfHandlePx = handleSizePx / 2f

                        // Box body (move gesture)
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(leftPx, topPx) }
                                .size(widthDp, heightDp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    Color.White.copy(
                                        alpha = if (blurredPreviewBitmap != null) 0.04f else (0.28f + config.blurBox.normalizedShaderStrength * 0.36f)
                                    )
                                )
                                .border(if (isDraggingBlur) 2.dp else 1.5.dp, borderColor, RoundedCornerShape(4.dp))
                                .then(
                                    if (!config.lockOverlays) {
                                        Modifier.pointerInput(config.lockOverlays, frameWPx, frameHPx) {
                                            detectDragGestures(
                                                onDragStart = { isDraggingBlur = true },
                                                onDragEnd = {
                                                    latestOnUpdateBlurBox(dragBlurLeft, dragBlurTop, dragBlurWidth, dragBlurHeight)
                                                    isDraggingBlur = false
                                                },
                                                onDragCancel = { isDraggingBlur = false },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val maxL = (1f - dragBlurWidth).coerceAtLeast(0f)
                                                    val maxT = (1f - dragBlurHeight).coerceAtLeast(0f)
                                                    dragBlurLeft = (dragBlurLeft + dragAmount.x / frameWPx).coerceIn(0f, maxL)
                                                    dragBlurTop = (dragBlurTop + dragAmount.y / frameHPx).coerceIn(0f, maxT)
                                                },
                                            )
                                        }
                                    } else Modifier
                                ),
                        ) {
                            // Subtle live blur strength badge
                            Surface(
                                color = Color.Black.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(3.dp),
                            ) {
                                Text(
                                    text = "Blur ${config.blurBox.safeBlur}",
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }

                        if (!config.lockOverlays) {
                            // Helper to place large 48dp corner resize handles cleanly clamped inside frame bounds
                            fun clampHandleX(anchorX: Float): Int =
                                (anchorX - halfHandlePx).coerceIn(0f, (frameWPx - handleSizePx).coerceAtLeast(0f)).roundToInt()

                            fun clampHandleY(anchorY: Float): Int =
                                (anchorY - halfHandlePx).coerceIn(0f, (frameHPx - handleSizePx).coerceAtLeast(0f)).roundToInt()

                            // Top-Left handle
                            BlurResizeHandle(
                                offset = IntOffset(clampHandleX(leftPx.toFloat()), clampHandleY(topPx.toFloat())),
                                isActive = isDraggingBlur,
                                lockKey = frameWPx to frameHPx,
                                onStart = { isDraggingBlur = true },
                                onEnd = {
                                    latestOnUpdateBlurBox(dragBlurLeft, dragBlurTop, dragBlurWidth, dragBlurHeight)
                                    isDraggingBlur = false
                                },
                                onCancel = { isDraggingBlur = false },
                                onDelta = { dx, dy ->
                                    val dL = dx / frameWPx
                                    val dT = dy / frameHPx
                                    val curR = dragBlurLeft + dragBlurWidth
                                    val curB = dragBlurTop + dragBlurHeight
                                    val newL = (dragBlurLeft + dL).coerceIn(0f, (curR - 0.08f).coerceAtLeast(0f))
                                    val newT = (dragBlurTop + dT).coerceIn(0f, (curB - 0.05f).coerceAtLeast(0f))
                                    dragBlurLeft = newL
                                    dragBlurTop = newT
                                    dragBlurWidth = (curR - newL).coerceIn(0.08f, 1f - newL)
                                    dragBlurHeight = (curB - newT).coerceIn(0.05f, 1f - newT)
                                },
                            )

                            // Bottom-Right handle
                            BlurResizeHandle(
                                offset = IntOffset(clampHandleX(rightPx.toFloat()), clampHandleY(bottomPx.toFloat())),
                                isActive = isDraggingBlur,
                                lockKey = frameWPx to frameHPx,
                                onStart = { isDraggingBlur = true },
                                onEnd = {
                                    latestOnUpdateBlurBox(dragBlurLeft, dragBlurTop, dragBlurWidth, dragBlurHeight)
                                    isDraggingBlur = false
                                },
                                onCancel = { isDraggingBlur = false },
                                onDelta = { dx, dy ->
                                    dragBlurWidth = (dragBlurWidth + dx / frameWPx).coerceIn(0.08f, 1f - dragBlurLeft)
                                    dragBlurHeight = (dragBlurHeight + dy / frameHPx).coerceIn(0.05f, 1f - dragBlurTop)
                                },
                            )

                            // Top-Right handle
                            BlurResizeHandle(
                                offset = IntOffset(clampHandleX(rightPx.toFloat()), clampHandleY(topPx.toFloat())),
                                isActive = isDraggingBlur,
                                lockKey = frameWPx to frameHPx,
                                onStart = { isDraggingBlur = true },
                                onEnd = {
                                    latestOnUpdateBlurBox(dragBlurLeft, dragBlurTop, dragBlurWidth, dragBlurHeight)
                                    isDraggingBlur = false
                                },
                                onCancel = { isDraggingBlur = false },
                                onDelta = { dx, dy ->
                                    val curB = dragBlurTop + dragBlurHeight
                                    val newT = (dragBlurTop + dy / frameHPx).coerceIn(0f, (curB - 0.05f).coerceAtLeast(0f))
                                    dragBlurTop = newT
                                    dragBlurHeight = (curB - newT).coerceIn(0.05f, 1f - newT)
                                    dragBlurWidth = (dragBlurWidth + dx / frameWPx).coerceIn(0.08f, 1f - dragBlurLeft)
                                },
                            )

                            // Bottom-Left handle
                            BlurResizeHandle(
                                offset = IntOffset(clampHandleX(leftPx.toFloat()), clampHandleY(bottomPx.toFloat())),
                                isActive = isDraggingBlur,
                                lockKey = frameWPx to frameHPx,
                                onStart = { isDraggingBlur = true },
                                onEnd = {
                                    latestOnUpdateBlurBox(dragBlurLeft, dragBlurTop, dragBlurWidth, dragBlurHeight)
                                    isDraggingBlur = false
                                },
                                onCancel = { isDraggingBlur = false },
                                onDelta = { dx, dy ->
                                    val curR = dragBlurLeft + dragBlurWidth
                                    val newL = (dragBlurLeft + dx / frameWPx).coerceIn(0f, (curR - 0.08f).coerceAtLeast(0f))
                                    dragBlurLeft = newL
                                    dragBlurWidth = (curR - newL).coerceIn(0.08f, 1f - newL)
                                    dragBlurHeight = (dragBlurHeight + dy / frameHPx).coerceIn(0.05f, 1f - dragBlurTop)
                                },
                            )
                        }
                    }

                    // Draggable or Moving Logo / Photo Overlays
                    val wm = config.watermark
                    config.visiblePhotoOverlays.forEachIndexed { idx, photo ->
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
                            val isLogoWm = photo.isWatermarkLogo
                            val shouldDrift = isLogoWm && wm.logoMoving
                            val (effectiveX, effectiveY) = if (shouldDrift) {
                                RenderPipelineMath.computeMovingWatermarkCenter(
                                    timeSec = animTimeSec + 1.7f + idx * 0.9f,
                                    speed = wm.logoSpeed,
                                )
                            } else if (isDragging) {
                                dragCenterX to dragCenterY
                            } else {
                                photo.centerX to photo.centerY
                            }
                            val effectiveWidthFraction = if (isLogoWm) {
                                (photo.sizeFraction * wm.logoSizeScale.coerceIn(0.4f, 2.0f)).coerceIn(0.06f, 0.70f)
                            } else {
                                photo.sizeFraction.coerceIn(0.06f, 0.85f)
                            }
                            val effectiveOpacity = if (isLogoWm) {
                                (photo.opacity * wm.logoOpacity.coerceIn(0.15f, 1.0f)).coerceIn(0.0f, 1.0f)
                            } else {
                                photo.opacity.coerceIn(0.0f, 1.0f)
                            }
                            val drawW = frameW * effectiveWidthFraction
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
                                        width = if (!shouldDrift && (isSelected || isDragging)) 1.5.dp else 0.dp,
                                        color = if (!shouldDrift && (isSelected || isDragging)) EmberRed else Color.Transparent,
                                    )
                                    .then(
                                        if (!shouldDrift) {
                                            Modifier.clickable {
                                                onSelectText(null)
                                                onSelectPhoto(photo.id)
                                            }
                                        } else Modifier
                                    )
                                    .then(
                                        if (!config.lockOverlays && !shouldDrift) {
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
                                    modifier = Modifier.fillMaxSize().alpha(effectiveOpacity),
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
                                .then(
                                    if (t.showBackdrop) {
                                        Modifier.background(
                                            color = Color.Black.copy(alpha = (t.backdropOpacity * t.opacity).coerceIn(0f, 1f)),
                                            shape = RoundedCornerShape(6.dp),
                                        )
                                    } else Modifier
                                )
                                .padding(
                                    horizontal = if (t.showBackdrop) 8.dp else 4.dp,
                                    vertical = if (t.showBackdrop) 4.dp else 2.dp,
                                ),
                        ) {
                            Text(
                                text = t.text,
                                fontSize = textSp,
                                fontWeight = FontWeight.Bold,
                                color = Color(t.colorArgb).copy(alpha = t.opacity.coerceIn(0f, 1f)),
                                style = if (!t.showBackdrop) {
                                    TextStyle(
                                        shadow = Shadow(
                                            color = Color.Black.copy(alpha = 0.85f * t.opacity.coerceIn(0f, 1f)),
                                            offset = Offset(0f, 1.5f),
                                            blurRadius = 4f,
                                        ),
                                    )
                                } else TextStyle.Default,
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

                    // Draggable Burmese subtitle preview positioned freely anywhere inside frame
                    if (burnSubtitles && previewSubtitleText.isNotBlank()) {
                        val subFontSp = (subtitleFontSizePx / 3.8f).coerceIn(8f, 18f).sp
                        val effSubX = if (isDraggingSub) dragSubX else config.subtitleCenterX.coerceIn(0.08f, 0.92f)
                        val effSubY = if (isDraggingSub) dragSubY else config.subtitleCenterY.coerceIn(0.06f, 0.94f)
                        var subBoxW by remember { mutableFloatStateOf(frameWPx * 0.5f) }
                        var subBoxH by remember { mutableFloatStateOf(36f) }
                        val subOffX = (effSubX * frameWPx - subBoxW / 2f)
                            .coerceIn(4f, (frameWPx - subBoxW - 4f).coerceAtLeast(4f))
                            .roundToInt()
                        val subOffY = (effSubY * frameHPx - subBoxH / 2f)
                            .coerceIn(4f, (frameHPx - subBoxH - 4f).coerceAtLeast(4f))
                            .roundToInt()

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(subOffX, subOffY) }
                                .onSizeChanged { sz ->
                                    if (sz.width > 0) subBoxW = sz.width.toFloat()
                                    if (sz.height > 0) subBoxH = sz.height.toFloat()
                                }
                                .border(
                                    width = if (isDraggingSub) 1.5.dp else 0.dp,
                                    color = if (isDraggingSub) EmberRed else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .then(
                                    if (!config.lockOverlays) {
                                        Modifier.pointerInput(config.lockOverlays, frameWPx, frameHPx) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    isDraggingSub = true
                                                    onSelectPhoto(null)
                                                    onSelectText(null)
                                                },
                                                onDragEnd = {
                                                    latestOnMoveSubtitle(dragSubX, dragSubY)
                                                    isDraggingSub = false
                                                },
                                                onDragCancel = { isDraggingSub = false },
                                                onDrag = { change, drag ->
                                                    change.consume()
                                                    dragSubX = (dragSubX + drag.x / frameWPx.coerceAtLeast(1f)).coerceIn(0.08f, 0.92f)
                                                    dragSubY = (dragSubY + drag.y / frameHPx.coerceAtLeast(1f)).coerceIn(0.06f, 0.94f)
                                                },
                                            )
                                        }
                                    } else Modifier
                                )
                                .padding(horizontal = 4.dp, vertical = 2.dp),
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
                            val activeChunkIdx = if (config.subtitleShortChunks && previewChunks.size > 1) {
                                val cycleUs = ((animTimeSec * 1_000_000f).toLong() % 4_000_000L).coerceAtLeast(0L)
                                val found = previewChunks.indexOfFirst { cycleUs >= it.startUs && cycleUs < it.endUs }
                                if (found >= 0) found else 0
                            } else {
                                0
                            }
                            val displaySub = previewChunks.getOrNull(activeChunkIdx)?.text
                                ?: previewBottom.ifBlank { previewSubtitleText }
                            val previewEnglishChunks = remember(previewTop, previewChunks.size, config.subtitleShortChunks) {
                                if (previewTop != null && config.subtitleShortChunks) {
                                    com.example.media.SubtitleChunker.splitEnglishToMatchCount(previewTop, previewChunks.size)
                                } else {
                                    emptyList()
                                }
                            }
                            val displayTop = when {
                                previewTop == null -> null
                                config.subtitleShortChunks && previewEnglishChunks.isNotEmpty() ->
                                    previewEnglishChunks.getOrNull(activeChunkIdx) ?: previewEnglishChunks.last()
                                else -> previewTop
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (subtitleShowBackdrop) Color.Black.copy(alpha = 0.72f) else Color.Transparent)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                if (!displayTop.isNullOrBlank()) {
                                    Text(
                                        text = displayTop,
                                        fontSize = (subFontSp.value * 0.70f).coerceAtLeast(7f).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFF8ECBA),
                                        textAlign = TextAlign.Center,
                                        maxLines = if (config.subtitleShortChunks) 1 else 4,
                                        overflow = TextOverflow.Ellipsis,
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
                    isScrubbingTick++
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

@Composable
private fun BlurResizeHandle(
    offset: IntOffset,
    isActive: Boolean,
    lockKey: Pair<Float, Float>,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    onDelta: (Float, Float) -> Unit,
) {
    val latestOnStart by rememberUpdatedState(onStart)
    val latestOnEnd by rememberUpdatedState(onEnd)
    val latestOnCancel by rememberUpdatedState(onCancel)
    val latestOnDelta by rememberUpdatedState(onDelta)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .offset { offset }
            .size(48.dp)
            .pointerInput(lockKey) {
                detectDragGestures(
                    onDragStart = { latestOnStart() },
                    onDragEnd = { latestOnEnd() },
                    onDragCancel = { latestOnCancel() },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        latestOnDelta(dragAmount.x, dragAmount.y)
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(if (isActive) EmberRed else Color.White)
                .border(2.dp, Color.Black.copy(alpha = 0.65f), CircleShape),
        )
    }
}

private fun buildBlurredPreviewBitmap(src: Bitmap, blurStrength: Int): Bitmap? {
    val strength = blurStrength.coerceIn(0, 40)
    val maxW = 240
    val scale = if (src.width > maxW) maxW.toFloat() / src.width.toFloat() else 1f
    val smallW = (src.width * scale).toInt().coerceAtLeast(16)
    val smallH = (src.height * scale).toInt().coerceAtLeast(16)
    val base = runCatching {
        val scaled = Bitmap.createScaledBitmap(src, smallW, smallH, true)
        if (scaled.config != Bitmap.Config.ARGB_8888) {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, true)
            if (scaled !== src) scaled.recycle()
            copy
        } else {
            scaled
        }
    }.getOrNull() ?: return null
    if (strength <= 0) return base

    val extraScale = when {
        strength >= 30 -> 0.28f
        strength >= 20 -> 0.38f
        strength >= 12 -> 0.52f
        strength >= 6 -> 0.72f
        else -> 0.90f
    }
    val workW = (smallW * extraScale).toInt().coerceAtLeast(12)
    val workH = (smallH * extraScale).toInt().coerceAtLeast(12)
    val work = if (workW != smallW || workH != smallH) {
        val scaled = Bitmap.createScaledBitmap(base, workW, workH, true)
        if (base !== src && scaled !== base) base.recycle()
        scaled
    } else {
        base
    }

    val radius = when {
        strength >= 30 -> 6
        strength >= 20 -> 5
        strength >= 12 -> 4
        strength >= 6 -> 3
        else -> 1
    }
    val passes = when {
        strength >= 25 -> 3
        strength >= 10 -> 2
        else -> 1
    }

    val pixels = IntArray(workW * workH)
    val temp = IntArray(workW * workH)
    work.getPixels(pixels, 0, workW, 0, 0, workW, workH)
    repeat(passes) {
        boxBlurHorizontal(pixels, temp, workW, workH, radius)
        boxBlurVertical(temp, pixels, workW, workH, radius)
    }
    val out = Bitmap.createBitmap(workW, workH, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, workW, 0, 0, workW, workH)
    if (work !== src && work !== out) work.recycle()
    return out
}

private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (y in 0 until h) {
        val rowOffset = y * w
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (i in -radius..radius) {
            val px = src[rowOffset + i.coerceIn(0, w - 1)]
            sumA += (px ushr 24) and 0xFF
            sumR += (px ushr 16) and 0xFF
            sumG += (px ushr 8) and 0xFF
            sumB += px and 0xFF
        }
        for (x in 0 until w) {
            dst[rowOffset + x] =
                ((sumA / window) shl 24) or
                    ((sumR / window) shl 16) or
                    ((sumG / window) shl 8) or
                    (sumB / window)
            val removeIdx = (x - radius).coerceIn(0, w - 1)
            val addIdx = (x + radius + 1).coerceIn(0, w - 1)
            val pOut = src[rowOffset + removeIdx]
            val pIn = src[rowOffset + addIdx]
            sumA += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
            sumR += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
            sumG += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
            sumB += (pIn and 0xFF) - (pOut and 0xFF)
        }
    }
}

private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (x in 0 until w) {
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (i in -radius..radius) {
            val px = src[i.coerceIn(0, h - 1) * w + x]
            sumA += (px ushr 24) and 0xFF
            sumR += (px ushr 16) and 0xFF
            sumG += (px ushr 8) and 0xFF
            sumB += px and 0xFF
        }
        for (y in 0 until h) {
            dst[y * w + x] =
                ((sumA / window) shl 24) or
                    ((sumR / window) shl 16) or
                    ((sumG / window) shl 8) or
                    (sumB / window)
            val removeIdx = (y - radius).coerceIn(0, h - 1)
            val addIdx = (y + radius + 1).coerceIn(0, h - 1)
            val pOut = src[removeIdx * w + x]
            val pIn = src[addIdx * w + x]
            sumA += ((pIn ushr 24) and 0xFF) - ((pOut ushr 24) and 0xFF)
            sumR += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
            sumG += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
            sumB += (pIn and 0xFF) - (pOut and 0xFF)
        }
    }
}

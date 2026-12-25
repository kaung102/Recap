package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import com.example.data.remote.ThumbnailTextPosition
import com.example.ui.theme.MyanmarSubtitleFont
import kotlin.math.abs
import kotlin.math.sin

enum class ThumbnailPosterStyle(
    val id: String,
    val label: String,
) {
    DONGHUA_SYSTEM("donghua_system", "Donghua System"),
    EPIC_DONGHUA("epic_donghua", "Epic Donghua"),
    CLASSIC("classic", "Classic Clean");

    companion object {
        fun byId(id: String): ThumbnailPosterStyle =
            entries.firstOrNull { it.id == id } ?: EPIC_DONGHUA
    }
}

object ThumbnailPosterRenderer {

    private const val OUT_W = 1280
    private const val OUT_H = 720
    const val SYSTEM_OUT_W = 1536
    const val SYSTEM_OUT_H = 864

    fun render(
        context: Context,
        source: Bitmap,
        headline: String,
        bottomHookText: String = "",
        badgeText: String = "",
        channelName: String = "",
        accentColorArgb: Int = Color.parseColor("#FFFF4D29"),
        showScrim: Boolean = true,
        sizeTier: Int = 1,
        position: ThumbnailTextPosition = ThumbnailTextPosition.TOP_LEFT,
        fontId: String = MyanmarSubtitleFont.NOTO_SANS.id,
        style: ThumbnailPosterStyle = ThumbnailPosterStyle.EPIC_DONGHUA,
        cropBottomFraction: Float = 0.06f,
        statusPanelLines: List<String> = emptyList(),
        rewardPanelLines: List<String> = emptyList(),
        showSystemPanels: Boolean = true,
        showSystemHudRing: Boolean = false,
    ): Bitmap {
        val outW = if (style == ThumbnailPosterStyle.DONGHUA_SYSTEM) SYSTEM_OUT_W else OUT_W
        val outH = if (style == ThumbnailPosterStyle.DONGHUA_SYSTEM) SYSTEM_OUT_H else OUT_H
        val effectiveCropBottom = if (style == ThumbnailPosterStyle.DONGHUA_SYSTEM) {
            cropBottomFraction.coerceAtMost(0.02f)
        } else {
            cropBottomFraction
        }
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        drawCenterCropped(canvas, source, outW, outH, effectiveCropBottom)

        val myanmarTypeface = runCatching {
            MyanmarSubtitleFont.byId(fontId).resolveTypeface(context)
        }.getOrDefault(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))

        when (style) {
            ThumbnailPosterStyle.DONGHUA_SYSTEM -> drawDonghuaSystemPoster(
                canvas = canvas,
                outW = outW,
                outH = outH,
                headline = headline,
                bottomHookText = bottomHookText,
                badgeText = badgeText,
                channelName = channelName,
                showScrim = showScrim,
                sizeTier = sizeTier,
                position = position,
                myanmarTypeface = myanmarTypeface,
                statusPanelLines = statusPanelLines,
                rewardPanelLines = rewardPanelLines,
                showSystemPanels = showSystemPanels,
                showSystemHudRing = showSystemHudRing,
            )
            ThumbnailPosterStyle.EPIC_DONGHUA -> drawEpicDonghuaPoster(
                canvas = canvas,
                headline = headline,
                bottomHookText = bottomHookText,
                badgeText = badgeText,
                channelName = channelName,
                showScrim = showScrim,
                sizeTier = sizeTier,
                position = position,
                myanmarTypeface = myanmarTypeface,
            )
            ThumbnailPosterStyle.CLASSIC -> drawClassicPoster(
                canvas = canvas,
                headline = headline,
                badgeText = badgeText,
                accentColorArgb = accentColorArgb,
                showScrim = showScrim,
                sizeTier = sizeTier,
                position = position,
                myanmarTypeface = myanmarTypeface,
            )
        }
        return output
    }

    private fun drawCenterCropped(
        canvas: Canvas,
        source: Bitmap,
        outW: Int = OUT_W,
        outH: Int = OUT_H,
        cropBottomFraction: Float = 0f,
    ) {
        val safeCropBottom = cropBottomFraction.coerceIn(0f, 0.14f)
        val effSrcH = (source.height * (1f - safeCropBottom)).toInt().coerceAtLeast(1)
        val srcRect = android.graphics.Rect(0, 0, source.width, effSrcH)

        val srcRatio = source.width.toFloat() / effSrcH.toFloat()
        val dstRatio = outW.toFloat() / outH.toFloat()
        val dstRect = RectF(0f, 0f, outW.toFloat(), outH.toFloat())
        if (srcRatio > dstRatio) {
            val scaledW = outH * srcRatio
            val left = (outW - scaledW) / 2f
            dstRect.set(left, 0f, left + scaledW, outH.toFloat())
        } else {
            val scaledH = outW / srcRatio
            val top = (outH - scaledH) / 2f
            dstRect.set(0f, top, outW.toFloat(), top + scaledH)
        }
        canvas.drawBitmap(source, srcRect, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawDonghuaSystemPoster(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        headline: String,
        bottomHookText: String,
        badgeText: String,
        channelName: String,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        myanmarTypeface: Typeface,
        statusPanelLines: List<String>,
        rewardPanelLines: List<String>,
        showSystemPanels: Boolean,
        showSystemHudRing: Boolean,
    ) {
        // Optional subtle blue circular holographic system interface ring
        if (showSystemHudRing) {
            drawGlowingSystemRing(canvas, outW, outH)
        }

        // Subtle cinematic vignette at bottom/top edges for readability without hiding the hero
        if (showScrim) {
            val bottomScrim = Paint().apply {
                shader = LinearGradient(
                    0f,
                    outH * 0.60f,
                    0f,
                    outH.toFloat(),
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb(125, 2, 10, 26),
                        Color.argb(215, 2, 6, 16),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, outH * 0.60f, outW.toFloat(), outH.toFloat(), bottomScrim)

            val topGlow = Paint().apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    outH * 0.20f,
                    intArrayOf(Color.argb(105, 0, 24, 52), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, outW.toFloat(), outH * 0.20f, topGlow)
        }

        // Subtle glowing cyan/gold corner edge frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            shader = LinearGradient(
                0f, 0f, outW.toFloat(), outH.toFloat(),
                intArrayOf(
                    Color.argb(150, 0, 232, 255),
                    Color.argb(40, 0, 140, 255),
                    Color.argb(150, 255, 208, 46),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(RectF(14f, 14f, outW - 14f, outH - 14f), 20f, 20f, framePaint)

        // Shift side holographic panels clear of the Burmese headline band so text stays razor-sharp
        val hasHeadlineText = headline.trim().isNotEmpty()
        val panelTopFrac = when {
            hasHeadlineText && (position == ThumbnailTextPosition.TOP_LEFT || position == ThumbnailTextPosition.TOP_RIGHT) -> 0.41f
            hasHeadlineText && position == ThumbnailTextPosition.CENTER -> 0.14f
            else -> 0.18f
        }
        val panelBottomFrac = (panelTopFrac + 0.36f).coerceAtMost(0.80f)

        // Left: Character Status holographic panel
        if (showSystemPanels && statusPanelLines.isNotEmpty()) {
            drawHolographicPanel(
                canvas = canvas,
                rect = RectF(34f, outH * panelTopFrac, 342f, outH * panelBottomFrac),
                headerTitle = "STATUS",
                lines = statusPanelLines.take(4),
                accentColor = Color.parseColor("#FF00E5FF"),
                bgTopColor = Color.argb(185, 6, 26, 56),
                bgBottomColor = Color.argb(165, 2, 12, 28),
                myanmarTypeface = myanmarTypeface,
            )
        }

        // Right: System Rewards holographic panel
        if (showSystemPanels && rewardPanelLines.isNotEmpty()) {
            drawHolographicPanel(
                canvas = canvas,
                rect = RectF(outW - 342f, outH * panelTopFrac, outW - 34f, outH * panelBottomFrac),
                headerTitle = "REWARDS",
                lines = rewardPanelLines.take(4),
                accentColor = Color.parseColor("#FFFFD53D"),
                bgTopColor = Color.argb(185, 36, 22, 6),
                bgBottomColor = Color.argb(165, 16, 10, 4),
                myanmarTypeface = myanmarTypeface,
            )
        }

        // Optional Top-Left channel badge & Top-Right season badge
        val cleanChannel = channelName.trim()
        if (cleanChannel.isNotEmpty()) {
            canvas.save()
            val scale = outW / OUT_W.toFloat()
            canvas.scale(scale, scale)
            drawChannelBadge(canvas, cleanChannel)
            canvas.restore()
        }
        val cleanBadge = badgeText.trim()
        if (cleanBadge.isNotEmpty()) {
            canvas.save()
            val scale = outW / OUT_W.toFloat()
            canvas.scale(scale, scale)
            drawTiltedSeasonBrushBadge(canvas, cleanBadge)
            canvas.restore()
        }

        // Main Burmese Unicode headline in large cyan and golden-yellow typography
        // with strong black outlines and glowing shadows
        val cleanHeadline = headline.trim()
        if (cleanHeadline.isNotEmpty()) {
            val lines = splitIntoHeadlineLines(cleanHeadline).take(2)
            val baseSize = when (sizeTier) {
                0 -> 78f
                1 -> 94f
                else -> 110f
            }
            val maxW = outW * 0.90f
            val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = myanmarTypeface
                isFakeBoldText = true
                style = Paint.Style.FILL
            }
            val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = myanmarTypeface
                isFakeBoldText = true
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
            val glowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = myanmarTypeface
                isFakeBoldText = true
                style = Paint.Style.FILL
            }

            var fontSize = baseSize
            fillPaint.textSize = fontSize
            val widest = lines.maxOfOrNull { fillPaint.measureText(it) } ?: 1f
            if (widest > maxW) {
                fontSize = (fontSize * (maxW / widest)).coerceAtLeast(44f)
            }
            fillPaint.textSize = fontSize
            strokePaint.textSize = fontSize
            strokePaint.strokeWidth = (fontSize * 0.24f).coerceIn(11f, 22f)
            glowPaint.textSize = fontSize

            val lineHeight = fontSize * 1.32f
            val totalH = lines.size * lineHeight
            val hasHook = bottomHookText.trim().isNotEmpty()
            val bottomAnchor = if (hasHook) outH - 96f else outH - 42f
            val startY = when (position) {
                ThumbnailTextPosition.TOP_LEFT, ThumbnailTextPosition.TOP_RIGHT -> 90f
                ThumbnailTextPosition.CENTER -> ((bottomAnchor - totalH) / 2f).coerceAtLeast(90f)
                else -> (bottomAnchor - totalH).coerceAtLeast(90f)
            }

            lines.forEachIndexed { idx, line ->
                val measuredW = fillPaint.measureText(line)
                val x = (outW - measuredW) / 2f
                val fm = fillPaint.fontMetrics
                val topY = startY + idx * lineHeight
                val baselineY = topY + (lineHeight - (fm.descent - fm.ascent)) / 2f - fm.ascent

                val isGoldLine = idx == 0
                val topColor = if (isGoldLine) Color.parseColor("#FFFFF04A") else Color.parseColor("#FF7CF8FF")
                val botColor = if (isGoldLine) Color.parseColor("#FFFFA800") else Color.parseColor("#FF00B8FF")
                val glowColor = if (isGoldLine) Color.argb(210, 255, 175, 0) else Color.argb(210, 0, 210, 255)

                // Soft glowing outer aura
                glowPaint.color = glowColor
                glowPaint.setShadowLayer(28f, 0f, 0f, glowColor)
                canvas.drawText(line, x, baselineY, glowPaint)

                // Strong black outline
                canvas.drawText(line, x, baselineY, strokePaint)

                // Vibrant vertical gradient fill (gold or cyan)
                fillPaint.shader = LinearGradient(
                    x, baselineY + fm.ascent, x, baselineY + fm.descent,
                    intArrayOf(topColor, botColor),
                    floatArrayOf(0.15f, 0.90f),
                    Shader.TileMode.CLAMP,
                )
                fillPaint.setShadowLayer(12f, 0f, 5f, Color.argb(230, 0, 0, 0))
                canvas.drawText(line, x, baselineY, fillPaint)
            }
        }

        // Secondary bottom hook pill (subtle dark-navy glass strip with glowing cyan/gold text)
        val cleanHook = bottomHookText.trim()
        if (cleanHook.isNotEmpty()) {
            val hookPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = myanmarTypeface
                isFakeBoldText = true
                textSize = 40f
                color = Color.parseColor("#FFE8FAFF")
            }
            val maxHookW = outW * 0.86f
            val measured = hookPaint.measureText(cleanHook).coerceAtLeast(1f)
            if (measured > maxHookW) {
                hookPaint.textSize = (40f * (maxHookW / measured)).coerceAtLeast(24f)
            }
            val finalW = hookPaint.measureText(cleanHook)
            val fm = hookPaint.fontMetrics
            val boxH = (fm.descent - fm.ascent) + 22f
            val boxBottom = outH - 22f
            val boxTop = boxBottom - boxH
            val boxRect = RectF(
                (outW / 2f - finalW / 2f - 36f).coerceAtLeast(36f),
                boxTop,
                (outW / 2f + finalW / 2f + 36f).coerceAtMost(outW - 36f),
                boxBottom,
            )
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    boxRect.left, boxRect.top, boxRect.right, boxRect.bottom,
                    intArrayOf(Color.argb(210, 4, 24, 52), Color.argb(210, 12, 18, 42)),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            val pillBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                color = Color.argb(210, 0, 224, 255)
            }
            canvas.drawRoundRect(boxRect, 18f, 18f, pillBg)
            canvas.drawRoundRect(boxRect, 18f, 18f, pillBorder)
            val hookStroke = TextPaint(hookPaint).apply {
                style = Paint.Style.STROKE
                strokeWidth = 8f
                color = Color.BLACK
                strokeJoin = Paint.Join.ROUND
            }
            val baseY = boxTop + (boxH - (fm.descent - fm.ascent)) / 2f - fm.ascent
            val xDraw = outW / 2f - finalW / 2f
            canvas.drawText(cleanHook, xDraw, baseY, hookStroke)
            canvas.drawText(cleanHook, xDraw, baseY, hookPaint)
        }
    }

    private fun drawGlowingSystemRing(canvas: Canvas, outW: Int, outH: Int) {
        val cx = outW / 2f
        val cy = outH * 0.44f
        val rOuter = outH * 0.41f
        val rInner = outH * 0.34f

        val outerGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f
            color = Color.argb(120, 0, 225, 255)
            setShadowLayer(24f, 0f, 0f, Color.argb(180, 0, 200, 255))
        }
        canvas.drawArc(
            RectF(cx - rOuter, cy - rOuter, cx + rOuter, cy + rOuter),
            -60f, 115f, false, outerGlow,
        )
        canvas.drawArc(
            RectF(cx - rOuter, cy - rOuter, cx + rOuter, cy + rOuter),
            125f, 115f, false, outerGlow,
        )

        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(145, 130, 245, 255)
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(22f, 14f), 0f)
        }
        canvas.drawCircle(cx, cy, rInner, dashPaint)

        val goldArc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            color = Color.argb(135, 255, 214, 70)
        }
        canvas.drawArc(
            RectF(cx - rOuter * 1.05f, cy - rOuter * 1.05f, cx + rOuter * 1.05f, cy + rOuter * 1.05f),
            195f, 45f, false, goldArc,
        )
        canvas.drawArc(
            RectF(cx - rOuter * 1.05f, cy - rOuter * 1.05f, cx + rOuter * 1.05f, cy + rOuter * 1.05f),
            -45f, 45f, false, goldArc,
        )
    }

    private fun drawHolographicPanel(
        canvas: Canvas,
        rect: RectF,
        headerTitle: String,
        lines: List<String>,
        accentColor: Int,
        bgTopColor: Int,
        bgBottomColor: Int,
        myanmarTypeface: Typeface,
    ) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(bgTopColor, bgBottomColor),
                null,
                Shader.TileMode.CLAMP,
            )
            setShadowLayer(18f, 0f, 0f, Color.argb(130, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
        }
        canvas.drawRoundRect(rect, 16f, 16f, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = Color.argb(215, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        }
        canvas.drawRoundRect(rect, 16f, 16f, borderPaint)

        // Header bar
        val headerH = 44f
        val headerRect = RectF(rect.left + 2f, rect.top + 2f, rect.right - 2f, rect.top + headerH)
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        }
        canvas.drawRoundRect(headerRect, 14f, 14f, headerBg)

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            strokeWidth = 2f
        }
        canvas.drawLine(rect.left + 12f, rect.top + headerH, rect.right - 12f, rect.top + headerH, dividerPaint)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText(headerTitle, rect.left + 18f, rect.top + 30f, headerPaint)

        // Corner accent ticks
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            strokeWidth = 4.5f
            strokeCap = Paint.Cap.ROUND
        }
        val tickLen = 22f
        canvas.drawLine(rect.left, rect.top + tickLen, rect.left, rect.top, tickPaint)
        canvas.drawLine(rect.left, rect.top, rect.left + tickLen, rect.top, tickPaint)
        canvas.drawLine(rect.right - tickLen, rect.bottom, rect.right, rect.bottom, tickPaint)
        canvas.drawLine(rect.right, rect.bottom - tickLen, rect.right, rect.bottom, tickPaint)

        // Item lines rendered with StaticLayout so Burmese Unicode & English mix crisply
        val contentW = (rect.width() - 32f).toInt().coerceAtLeast(80)
        val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFF0FAFF")
            typeface = myanmarTypeface
            textSize = 21f
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
        }
        var cursorY = rect.top + headerH + 14f
        val maxY = rect.bottom - 12f
        for (rawLine in lines) {
            val clean = rawLine.trim()
            if (clean.isEmpty()) continue
            val bullet = "▸ $clean"
            val layout = StaticLayout.Builder
                .obtain(bullet, 0, bullet.length, itemPaint, contentW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.04f)
                .setMaxLines(2)
                .build()
            if (cursorY + layout.height > maxY) break
            canvas.save()
            canvas.translate(rect.left + 16f, cursorY)
            layout.draw(canvas)
            canvas.restore()
            cursorY += layout.height + 10f
        }
    }

    private fun drawEpicDonghuaPoster(
        canvas: Canvas,
        headline: String,
        bottomHookText: String,
        badgeText: String,
        channelName: String,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        myanmarTypeface: Typeface,
    ) {
        if (showScrim) {
            // Very light edge-only readability lift so bright sunlit sky & colors stay vivid!
            val bottomScrim = Paint().apply {
                shader = LinearGradient(
                    0f,
                    OUT_H * 0.72f,
                    0f,
                    OUT_H.toFloat(),
                    intArrayOf(Color.TRANSPARENT, Color.argb(120, 0, 0, 0)),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, OUT_H * 0.72f, OUT_W.toFloat(), OUT_H.toFloat(), bottomScrim)
        }

        // 1. Optional Top-Left Channel Branding Badge (only drawn if user sets channel name)
        val cleanChannel = channelName.trim()
        if (cleanChannel.isNotEmpty()) {
            drawChannelBadge(canvas, cleanChannel)
        }

        // 2. Top-Right Tilted Red Brush Season / Part Badge
        val cleanBadge = badgeText.trim()
        if (cleanBadge.isNotEmpty()) {
            drawTiltedSeasonBrushBadge(canvas, cleanBadge)
        }

        // 3. Huge Centered Full-Width Golden-Yellow Headline on Jagged Crimson Brush Stroke (AZM Style)
        val cleanHeadline = headline.trim()
        if (cleanHeadline.isNotEmpty()) {
            val lines = if (cleanHeadline.length <= 26) {
                listOf(cleanHeadline)
            } else {
                splitIntoHeadlineLines(cleanHeadline)
            }
            val baseFontSize = when (sizeTier) {
                0 -> 72f
                1 -> 88f
                else -> 100f
            }
            val maxHeadlineWidth = OUT_W * 0.90f

            val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = myanmarTypeface
                isFakeBoldText = true
                style = Paint.Style.FILL
                setShadowLayer(12f, 0f, 5f, Color.argb(230, 0, 0, 0))
            }
            val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = myanmarTypeface
                isFakeBoldText = true
                style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }

            // Pick a crisp unified font size so every line fits comfortably within 90% width
            var fontSize = baseFontSize
            fillPaint.textSize = fontSize
            val widestRaw = lines.maxOfOrNull { fillPaint.measureText(it) } ?: 1f
            if (widestRaw > maxHeadlineWidth) {
                fontSize = (fontSize * (maxHeadlineWidth / widestRaw)).coerceAtLeast(42f)
            }
            fillPaint.textSize = fontSize
            strokePaint.textSize = fontSize
            strokePaint.strokeWidth = (fontSize * 0.21f).coerceIn(10f, 19f)

            val lineHeight = fontSize * 1.38f
            val totalHeight = lines.size * lineHeight
            val hasBottomBanner = bottomHookText.trim().isNotEmpty()
            val safeBottom = if (hasBottomBanner) OUT_H - 168f else OUT_H - 48f

            val startY = when (position) {
                ThumbnailTextPosition.TOP_LEFT, ThumbnailTextPosition.TOP_RIGHT -> 96f
                ThumbnailTextPosition.CENTER -> ((safeBottom - totalHeight) / 2f).coerceAtLeast(88f)
                ThumbnailTextPosition.BOTTOM_LEFT, ThumbnailTextPosition.BOTTOM_CENTER ->
                    (safeBottom - totalHeight).coerceAtLeast(88f)
            }

            lines.forEachIndexed { idx, line ->
                val measuredW = fillPaint.measureText(line)
                val lineCenterX = OUT_W / 2f
                val topY = startY + idx * lineHeight
                val fm = fillPaint.fontMetrics
                val baselineY = topY + (lineHeight - (fm.descent - fm.ascent)) / 2f - fm.ascent

                val brushRect = RectF(
                    (lineCenterX - measuredW / 2f - 64f).coerceAtLeast(18f),
                    topY + lineHeight * 0.04f,
                    (lineCenterX + measuredW / 2f + 64f).coerceAtMost(OUT_W - 18f),
                    topY + lineHeight * 0.96f,
                )
                drawRedPaintBrushSlash(
                    canvas = canvas,
                    rect = brushRect,
                    seed = idx * 19 + 7,
                    tiltDeg = if (idx % 2 == 0) -0.9f else -0.4f,
                )

                val xDraw = lineCenterX - measuredW / 2f
                fillPaint.color = if (idx == 0) Color.parseColor("#FFFFE814") else Color.WHITE

                canvas.drawText(line, xDraw, baselineY, strokePaint)
                canvas.drawText(line, xDraw, baselineY, fillPaint)
            }
        }

        // 4. Bottom 2-Tier Punchy Hook (Line 1: Red Brush + White/Gold, Line 2: Auto-Scaled Full-Width Cyan)
        val cleanHook = bottomHookText.trim()
        if (cleanHook.isNotEmpty()) {
            drawVibrantTwoTierBottomHook(canvas, cleanHook, myanmarTypeface)
        }
    }

    private fun drawChannelBadge(canvas: Canvas, channelName: String) {
        val parts = channelName.split(Regex("\\s+"), limit = 2)
        val topLabel = parts[0]
        val subLabel = parts.getOrNull(1).orEmpty()

        canvas.save()
        canvas.translate(40f, 34f)
        canvas.rotate(-3f)

        val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFE24A")
            textSize = 46f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
            setShadowLayer(8f, 0f, 3f, Color.BLACK)
        }
        val strokeTop = Paint(topPaint).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 10f
            strokeJoin = Paint.Join.ROUND
        }
        val topWidth = topPaint.measureText(topLabel)
        val badgeW = topWidth.coerceAtLeast(
            if (subLabel.isNotEmpty()) subLabel.length * 16f else 120f
        ) + 28f

        // Subtle red glow bar under logo
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(200, 235, 38, 22)
            setShadowLayer(12f, 0f, 0f, Color.RED)
        }
        canvas.drawRoundRect(RectF(0f, if (subLabel.isNotEmpty()) 94f else 56f, badgeW, if (subLabel.isNotEmpty()) 99f else 61f), 4f, 4f, glowPaint)

        canvas.drawText(topLabel, 10f, 44f, strokeTop)
        canvas.drawText(topLabel, 10f, 44f, topPaint)

        if (subLabel.isNotEmpty()) {
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 30f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                setShadowLayer(6f, 0f, 2f, Color.BLACK)
            }
            val subStroke = Paint(subPaint).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 8f
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawText(subLabel, 12f, 84f, subStroke)
            canvas.drawText(subLabel, 12f, 84f, subPaint)
        }
        canvas.restore()
    }

    private fun drawTiltedSeasonBrushBadge(canvas: Canvas, badgeText: String) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFE814")
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
        }
        val strokePaint = Paint(textPaint).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 9f
            strokeJoin = Paint.Join.ROUND
        }
        val tw = textPaint.measureText(badgeText)
        val cx = OUT_W - tw / 2f - 56f
        val cy = 62f

        canvas.save()
        canvas.rotate(-6f, cx, cy)
        val brushRect = RectF(cx - tw / 2f - 34f, cy - 32f, cx + tw / 2f + 34f, cy + 28f)
        drawRedPaintBrushSlash(canvas, brushRect, seed = 43, tiltDeg = 0f)
        canvas.drawText(badgeText, cx - tw / 2f, cy + 12f, strokePaint)
        canvas.drawText(badgeText, cx - tw / 2f, cy + 12f, textPaint)
        canvas.restore()
    }

    private fun drawRedPaintBrushSlash(
        canvas: Canvas,
        rect: RectF,
        seed: Int,
        tiltDeg: Float,
    ) {
        canvas.save()
        if (tiltDeg != 0f) {
            canvas.rotate(tiltDeg, rect.centerX(), rect.centerY())
        }
        val path = buildJaggedBrushPath(rect, seed)

        // Outer soft dark shadow for contrast
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 0, 0, 0)
            style = Paint.Style.FILL
            setShadowLayer(18f, 0f, 6f, Color.argb(215, 0, 0, 0))
        }
        canvas.drawPath(path, shadowPaint)

        // Rich crimson brush gradient
        val brushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                rect.left,
                rect.top,
                rect.right,
                rect.bottom,
                intArrayOf(
                    Color.parseColor("#FFC40707"),
                    Color.parseColor("#FFEB1616"),
                    Color.parseColor("#FFA80404"),
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(path, brushPaint)

        // Subtle bright highlight bristle stroke through center
        val bristlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 255, 110, 80)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawLine(
            rect.left + 26f,
            rect.top + rect.height() * 0.28f,
            rect.right - 34f,
            rect.top + rect.height() * 0.24f,
            bristlePaint,
        )
        canvas.restore()
    }

    private fun buildJaggedBrushPath(rect: RectF, seed: Int): Path {
        val p = Path()
        val l = rect.left
        val r = rect.right
        val t = rect.top
        val b = rect.bottom
        val h = rect.height()
        val w = rect.width()

        fun jitter(idx: Int, amp: Float): Float =
            (sin((idx * 12.9898 + seed * 78.233)) * 43758.5453).let { raw ->
                val frac = raw - Math.floor(raw)
                ((frac * 2.0) - 1.0).toFloat() * amp
            }

        val steps = 16
        p.moveTo(l + 6f + jitter(0, 14f), t + h * 0.14f)
        for (i in 1..steps) {
            val x = l + (w * i / steps)
            val y = t + jitter(i, 5f)
            p.lineTo(x, y)
        }
        // Feathered right bristle edge
        val rightTeeth = 6
        for (i in 1..rightTeeth) {
            val y = t + (h * i / rightTeeth)
            val x = r + (if (i % 2 == 0) 14f else -8f) + jitter(i + 30, 12f)
            p.lineTo(x, y)
        }
        for (i in steps downTo 0) {
            val x = l + (w * i / steps)
            val y = b + jitter(i + 60, 5f)
            p.lineTo(x, y)
        }
        // Feathered left bristle edge
        for (i in rightTeeth - 1 downTo 1) {
            val y = t + (h * i / rightTeeth)
            val x = l + (if (i % 2 == 0) -14f else 8f) + jitter(i + 90, 12f)
            p.lineTo(x, y)
        }
        p.close()
        return p
    }

    private fun drawVibrantTwoTierBottomHook(
        canvas: Canvas,
        hookText: String,
        myanmarTypeface: Typeface,
    ) {
        val rawLines = splitIntoHeadlineLines(hookText).take(2)
        if (rawLines.isEmpty()) return

        val maxSafeWidth = OUT_W * 0.92f
        val centerX = OUT_W / 2f

        val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = myanmarTypeface
            isFakeBoldText = true
            style = Paint.Style.FILL
            setShadowLayer(10f, 0f, 4f, Color.argb(235, 0, 0, 0))
        }
        val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            typeface = myanmarTypeface
            isFakeBoldText = true
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        fun autoFitSize(text: String, preferred: Float, minSize: Float): Float {
            fillPaint.textSize = preferred
            val w = fillPaint.measureText(text).coerceAtLeast(1f)
            return if (w > maxSafeWidth) {
                (preferred * (maxSafeWidth / w)).coerceAtLeast(minSize)
            } else {
                preferred
            }
        }

        if (rawLines.size == 1) {
            val line = rawLines[0]
            val sz = autoFitSize(line, 50f, 26f)
            fillPaint.textSize = sz
            strokePaint.textSize = sz
            strokePaint.strokeWidth = (sz * 0.24f).coerceIn(8f, 15f)
            val measuredW = fillPaint.measureText(line)
            val fm = fillPaint.fontMetrics
            val boxBottom = OUT_H - 24f
            val boxTop = boxBottom - sz * 1.44f
            val brushRect = RectF(
                (centerX - measuredW / 2f - 48f).coerceAtLeast(16f),
                boxTop,
                (centerX + measuredW / 2f + 48f).coerceAtMost(OUT_W - 16f),
                boxBottom,
            )
            drawRedPaintBrushSlash(canvas, brushRect, seed = 41, tiltDeg = -0.5f)
            val baselineY = boxTop + (brushRect.height() - (fm.descent - fm.ascent)) / 2f - fm.ascent
            val xDraw = centerX - measuredW / 2f
            fillPaint.color = Color.parseColor("#FFFFE814")
            canvas.drawText(line, xDraw, baselineY, strokePaint)
            canvas.drawText(line, xDraw, baselineY, fillPaint)
            return
        }

        // Line 2 (bottom): bold cyan full-width text with heavy black outline (NO box, never clips!)
        val line2 = rawLines[1]
        val sz2 = autoFitSize(line2, 46f, 22f)
        fillPaint.textSize = sz2
        strokePaint.textSize = sz2
        strokePaint.strokeWidth = (sz2 * 0.25f).coerceIn(8f, 14f)
        val w2 = fillPaint.measureText(line2)
        val fm2 = fillPaint.fontMetrics
        val baseline2 = (OUT_H - 20f) - fm2.descent

        // Line 1 (above line 2): centered crimson brush stroke with bright white-gold text
        val line1 = rawLines[0]
        val sz1 = autoFitSize(line1, 52f, 24f)
        val topBrushBottom = (baseline2 + fm2.ascent - 6f).coerceAtMost(OUT_H - 76f)
        val topBrushTop = topBrushBottom - sz1 * 1.38f

        fillPaint.textSize = sz1
        strokePaint.textSize = sz1
        strokePaint.strokeWidth = (sz1 * 0.24f).coerceIn(8f, 15f)
        val w1 = fillPaint.measureText(line1)
        val fm1 = fillPaint.fontMetrics
        val brushRect = RectF(
            (centerX - w1 / 2f - 52f).coerceAtLeast(18f),
            topBrushTop,
            (centerX + w1 / 2f + 52f).coerceAtMost(OUT_W - 18f),
            topBrushBottom,
        )
        drawRedPaintBrushSlash(canvas, brushRect, seed = 29, tiltDeg = -0.6f)
        val baseline1 = topBrushTop + (brushRect.height() - (fm1.descent - fm1.ascent)) / 2f - fm1.ascent
        val x1 = centerX - w1 / 2f
        fillPaint.color = Color.WHITE
        canvas.drawText(line1, x1, baseline1, strokePaint)
        canvas.drawText(line1, x1, baseline1, fillPaint)

        // Draw Line 2 (vibrant cyan)
        fillPaint.textSize = sz2
        strokePaint.textSize = sz2
        strokePaint.strokeWidth = (sz2 * 0.25f).coerceIn(8f, 14f)
        val x2 = centerX - w2 / 2f
        fillPaint.color = Color.parseColor("#FF00F0FF")
        canvas.drawText(line2, x2, baseline2, strokePaint)
        canvas.drawText(line2, x2, baseline2, fillPaint)
    }

    private fun drawGoldCornerScroll(
        canvas: Canvas,
        anchorX: Float,
        anchorY: Float,
        mirrorX: Boolean,
        goldShader: Shader,
    ) {
        val dir = if (mirrorX) -1f else 1f
        val p = Path().apply {
            moveTo(anchorX, anchorY)
            cubicTo(
                anchorX - 18f * dir, anchorY - 4f,
                anchorX - 24f * dir, anchorY - 28f,
                anchorX + 6f * dir, anchorY - 34f,
            )
            cubicTo(
                anchorX + 20f * dir, anchorY - 36f,
                anchorX + 26f * dir, anchorY - 18f,
                anchorX + 44f * dir, anchorY - 12f,
            )
            cubicTo(
                anchorX + 28f * dir, anchorY - 2f,
                anchorX + 12f * dir, anchorY + 6f,
                anchorX, anchorY,
            )
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = goldShader
            setShadowLayer(8f, 0f, 2f, Color.argb(200, 0, 0, 0))
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#FF6E4306")
        }
        canvas.drawPath(p, fill)
        canvas.drawPath(p, stroke)
    }

    private fun buildStyledHookSpannable(lines: List<String>): SpannableString {
        val joined = lines.joinToString("\n")
        val span = SpannableString(joined)
        val firstLineEnd = lines.firstOrNull()?.length ?: 0
        // Line 1: white base + yellow highlight for Latin/acronym keywords (e.g., NPC, S+, OP)
        span.setSpan(ForegroundColorSpan(Color.WHITE), 0, firstLineEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val firstLine = lines.firstOrNull().orEmpty()
        findYellowHighlightRanges(firstLine).forEach { range ->
            span.setSpan(
                ForegroundColorSpan(Color.parseColor("#FFFFE814")),
                range.first,
                (range.last + 1).coerceAtMost(firstLineEnd),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        // Line 2+: vivid cyan/aqua (matching reference poster)
        if (firstLineEnd < joined.length) {
            span.setSpan(
                ForegroundColorSpan(Color.parseColor("#FF00EEFF")),
                firstLineEnd + 1,
                joined.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return span
    }

    private fun drawClassicPoster(
        canvas: Canvas,
        headline: String,
        badgeText: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
        position: ThumbnailTextPosition,
        myanmarTypeface: Typeface,
    ) {
        if (showScrim) {
            val (topA, midA, botA) = when (position) {
                ThumbnailTextPosition.TOP_LEFT, ThumbnailTextPosition.TOP_RIGHT -> Triple(195, 75, 45)
                ThumbnailTextPosition.CENTER -> Triple(95, 175, 95)
                else -> Triple(35, 70, 225)
            }
            val scrimPaint = Paint().apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    OUT_H.toFloat(),
                    intArrayOf(
                        Color.argb(topA, 0, 0, 0),
                        Color.argb(midA, 0, 0, 0),
                        Color.argb(botA, 0, 0, 0),
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, OUT_W.toFloat(), OUT_H.toFloat(), scrimPaint)
        }

        val cleanBadge = badgeText.trim()
        if (cleanBadge.isNotEmpty()) {
            val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (accentColorArgb == Color.parseColor("#FFFF4D29")) Color.WHITE else Color.parseColor("#0A0A0D")
                textSize = 32f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val textW = badgeTextPaint.measureText(cleanBadge)
            val badgeLeft = if (position == ThumbnailTextPosition.TOP_LEFT) OUT_W - textW - 96f else 48f
            val badgeRect = RectF(badgeLeft, 44f, badgeLeft + textW + 48f, 100f)
            val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorArgb }
            canvas.drawRoundRect(badgeRect, 18f, 18f, badgeBgPaint)
            canvas.drawText(cleanBadge, badgeRect.left + 24f, badgeRect.top + 39f, badgeTextPaint)
        }

        val cleanHeadline = headline.trim()
        if (cleanHeadline.isNotEmpty()) {
            val fontSize = when (sizeTier) {
                0 -> 50f
                1 -> 64f
                else -> 78f
            }
            val textMaxW = when (position) {
                ThumbnailTextPosition.TOP_LEFT, ThumbnailTextPosition.TOP_RIGHT -> (OUT_W * 0.56f).toInt()
                else -> OUT_W - 140
            }
            val alignment = when (position) {
                ThumbnailTextPosition.BOTTOM_CENTER, ThumbnailTextPosition.CENTER -> Layout.Alignment.ALIGN_CENTER
                ThumbnailTextPosition.TOP_RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }

            val strokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 14f
                strokeJoin = Paint.Join.ROUND
                textSize = fontSize
                typeface = myanmarTypeface
                isFakeBoldText = true
            }
            val strokeLayout = StaticLayout.Builder
                .obtain(cleanHeadline, 0, cleanHeadline.length, strokePaint, textMaxW)
                .setAlignment(alignment)
                .setLineSpacing(10f, 1.08f)
                .setMaxLines(4)
                .build()

            val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
                textSize = fontSize
                typeface = myanmarTypeface
                isFakeBoldText = true
                setShadowLayer(16f, 0f, 4f, Color.argb(235, 0, 0, 0))
            }
            val fillLayout = StaticLayout.Builder
                .obtain(cleanHeadline, 0, cleanHeadline.length, fillPaint, textMaxW)
                .setAlignment(alignment)
                .setLineSpacing(10f, 1.08f)
                .setMaxLines(4)
                .build()

            val textX = when (position) {
                ThumbnailTextPosition.TOP_LEFT, ThumbnailTextPosition.BOTTOM_LEFT -> 48f
                ThumbnailTextPosition.TOP_RIGHT -> OUT_W - textMaxW - 48f
                else -> 70f
            }
            val textY = when (position) {
                ThumbnailTextPosition.TOP_LEFT, ThumbnailTextPosition.TOP_RIGHT -> 56f
                ThumbnailTextPosition.CENTER -> (OUT_H - fillLayout.height) / 2f
                else -> OUT_H - fillLayout.height - 56f
            }
            canvas.save()
            canvas.translate(textX, textY)
            strokeLayout.draw(canvas)
            fillLayout.draw(canvas)
            canvas.restore()
        }
    }

    /**
     * Splits a headline or hook into 1–2 punchy balanced lines.
     * Respects explicit newline if present; otherwise splits near the midpoint on whitespace.
     */
    internal fun splitIntoHeadlineLines(text: String): List<String> {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return emptyList()
        if (cleaned.contains('\n')) {
            return cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(2)
        }
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size >= 2 && cleaned.length >= 12) {
            val mid = cleaned.length / 2
            var bestIdx = 1
            var bestDiff = Int.MAX_VALUE
            var running = 0
            for (i in 0 until words.lastIndex) {
                running += words[i].length + (if (i > 0) 1 else 0)
                val diff = abs(running - mid)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i + 1
                }
            }
            return listOf(
                words.subList(0, bestIdx).joinToString(" "),
                words.subList(bestIdx, words.size).joinToString(" "),
            )
        }
        // Fallback for continuous Burmese script without spaces: split near midpoint safely away from vowel/virama marks
        if (cleaned.length > 18) {
            var splitAt = cleaned.length / 2
            while (splitAt < cleaned.length - 4 && isMyanmarCombiningMark(cleaned[splitAt])) {
                splitAt++
            }
            if (splitAt in 4 until cleaned.length - 4) {
                return listOf(cleaned.substring(0, splitAt).trim(), cleaned.substring(splitAt).trim())
            }
        }
        return listOf(cleaned)
    }

    private fun isMyanmarCombiningMark(ch: Char): Boolean {
        val code = ch.code
        return code in 0x102B..0x103E || code in 0x1056..0x1059 || code in 0x105E..0x1060 || code in 0x1062..0x1064 || code in 0x1067..0x106D
    }

    /**
     * Highlights short Latin/numeric hook tokens (e.g., "NPC", "S+", "OP", "100%") in yellow.
     */
    internal fun findYellowHighlightRanges(line: String): List<IntRange> {
        val regex = Regex("""(?<=^|\s)[A-Za-z0-9][A-Za-z0-9+\-%]{0,8}(?=$|\s|[.,!?)])""")
        return regex.findAll(line).map { it.range }.toList()
    }
}

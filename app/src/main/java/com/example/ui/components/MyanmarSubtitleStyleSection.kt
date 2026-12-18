package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.MAX_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.MIN_SUBTITLE_FONT_SIZE_PX
import com.example.ui.theme.MyanmarSubtitleFont
import com.example.ui.theme.SAMPLE_MYANMAR_SUBTITLE
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun MyanmarSubtitleStyleSection(
    selectedFontId: String,
    fontSizePx: Float,
    showBackdrop: Boolean,
    previewText: String,
    onSelectFont: (String) -> Unit,
    onFontSizeChange: (Float) -> Unit,
    onBackdropChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedFont = remember(selectedFontId) { MyanmarSubtitleFont.byId(selectedFontId) }
    val selectedFontFamily = remember(selectedFont) { selectedFont.toComposeFontFamily() }
    val displayText = previewText.trim().ifBlank { SAMPLE_MYANMAR_SUBTITLE }

    // Map video canvas px (32..62 on 1080p) proportionally to preview sp (14..25)
    val previewSp = remember(fontSizePx) {
        val ratio = ((fontSizePx - MIN_SUBTITLE_FONT_SIZE_PX) /
            (MAX_SUBTITLE_FONT_SIZE_PX - MIN_SUBTITLE_FONT_SIZE_PX)).coerceIn(0f, 1f)
        (14f + ratio * 11f).sp
    }

    val presetIndex = when {
        fontSizePx <= 37f -> 0
        fontSizePx <= 48f -> 1
        else -> 2
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Live Subtitle Preview Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 112.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF1F2430),
                            Color(0xFF141720),
                            Color(0xFF0A0B0F),
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Text(
                text = "PREVIEW · ${selectedFont.label}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                modifier = Modifier.align(Alignment.TopStart),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(top = 24.dp)
                    .then(
                        if (showBackdrop) {
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xB80C0C10))
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        } else {
                            Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        }
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = displayText,
                    style = TextStyle(
                        fontFamily = selectedFontFamily,
                        fontSize = previewSp,
                        lineHeight = previewSp * 1.42f,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        shadow = Shadow(
                            color = Color(0xEA000000),
                            offset = Offset(0f, 2f),
                            blurRadius = if (showBackdrop) 4f else 9f,
                        ),
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("subtitle_live_preview_text"),
                )
            }
        }

        // 5 Myanmar Fonts Selector
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FontDownload,
                contentDescription = null,
                tint = EmberRed,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "မြန်မာဖောင့် ရွေးချယ်ရန် (5 Fonts)",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MyanmarSubtitleFont.entries.forEach { font ->
                val isSelected = font.id == selectedFont.id
                val fontFamily = remember(font) { font.toComposeFontFamily() }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) EmberSoft else CardSurface,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) EmberRed else SubtleBorder,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectFont(font.id) }
                        .testTag("subtitle_font_option_${font.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = font.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) EmberRed else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = font.styleHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = font.samplePreview,
                                style = TextStyle(
                                    fontFamily = fontFamily,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    color = TextPrimary,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Selected font",
                                tint = EmberRed,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // Subtitle Font Size Controls
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "ဖောင့်အရွယ်အစား (Font Size)",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                )
                Text(
                    text = "${fontSizePx.roundToInt()} px",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmberRed,
                )
            }
            SegmentedToggle(
                options = listOf("Small", "Medium", "Large"),
                selectedIndex = presetIndex,
                onSelect = { idx ->
                    val presetPx = when (idx) {
                        0 -> 34f
                        1 -> 42f
                        else -> 54f
                    }
                    onFontSizeChange(presetPx)
                },
                testTagPrefix = "subtitle_size_preset",
            )
            Slider(
                value = fontSizePx.coerceIn(MIN_SUBTITLE_FONT_SIZE_PX, MAX_SUBTITLE_FONT_SIZE_PX),
                onValueChange = onFontSizeChange,
                valueRange = MIN_SUBTITLE_FONT_SIZE_PX..MAX_SUBTITLE_FONT_SIZE_PX,
                colors = SliderDefaults.colors(
                    thumbColor = EmberRed,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.testTag("subtitle_font_size_slider"),
            )
        }

        // Dark Backdrop Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Dark Backdrop Box",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "စာတန်းနောက်ခံ အနက်ရောင်အကွက် ထည့်ရန်",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
            Switch(
                checked = showBackdrop,
                onCheckedChange = onBackdropChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = TextPrimary,
                    checkedTrackColor = EmberRed,
                    uncheckedThumbColor = TextMuted,
                    uncheckedTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.testTag("subtitle_backdrop_switch"),
            )
        }
    }
}

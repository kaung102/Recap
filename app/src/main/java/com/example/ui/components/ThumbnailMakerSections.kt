package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.ThumbnailGenre
import com.example.data.remote.ThumbnailTextPosition
import com.example.data.remote.VideoThumbnailAnalysis
import com.example.media.VideoMetadataHelper
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun GenreSelectionGrid(
    selectedGenre: ThumbnailGenre,
    onSelectGenre: (ThumbnailGenre) -> Unit,
) {
    val rows = remember { ThumbnailGenre.entries.chunked(2) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEach { genre ->
                    val active = genre == selectedGenre
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (active) {
                                    Brush.linearGradient(listOf(EmberRed, Color(0xFFFF7A18)))
                                } else {
                                    Brush.linearGradient(listOf(CardSurfaceElevated, CardSurfaceElevated))
                                }
                            )
                            .border(
                                width = 1.dp,
                                color = if (active) Color(0xFFFF9248) else SubtleBorder,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable { onSelectGenre(genre) }
                            .padding(horizontal = 12.dp, vertical = 14.dp)
                            .testTag("thumb_genre_${genre.id}"),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(genre.emoji, fontSize = 18.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = genre.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SuggestedTitlesCard(
    titles: List<String>,
    selectedTitle: String,
    onSelectTitle: (String) -> Unit,
) {
    if (titles.isEmpty()) return
    DarkStudioCard {
        Text(
            text = "AI ထုတ်ပေးထားသော ခေါင်းစဉ် ၁၅ ခု",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "ကြိုက်တဲ့ခေါင်းစဉ်ကို နှိပ်ရွေးပြီး Thumbnail ပေါ်မှာ တိုက်ရိုက်သုံးနိုင်ပါတယ်။",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            titles.forEachIndexed { idx, title ->
                val active = title == selectedTitle
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) EmberRed.copy(alpha = 0.16f) else ObsidianBg,
                    border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectTitle(title) }
                        .testTag("thumb_suggested_title_$idx"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (active) EmberRed else TextMuted,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TextPositionDropdown(
    selectedPosition: ThumbnailTextPosition,
    onSelectPosition: (ThumbnailTextPosition) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianBg,
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { expanded = true }
                .testTag("thumb_position_dropdown"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = selectedPosition.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Choose text position",
                    tint = TextSecondary,
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = CardSurfaceElevated,
        ) {
            ThumbnailTextPosition.entries.forEach { pos ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = pos.label,
                            color = if (pos == selectedPosition) EmberRed else TextPrimary,
                            fontWeight = if (pos == selectedPosition) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectPosition(pos)
                    },
                )
            }
        }
    }
}

@Composable
fun ResultPosterCard(
    posterBitmap: Bitmap?,
    fallbackBitmap: Bitmap?,
    isGeneratingPoster: Boolean,
    isBusy: Boolean,
    selectedPosition: ThumbnailTextPosition,
    resolutionLabel: String = "3D Donghua Poster",
    onSelectPosition: (ThumbnailTextPosition) -> Unit,
    onRegeneratePoster: () -> Unit,
    onUseOriginalFrame: () -> Unit = {},
    onBurnAndSave: () -> Unit,
) {
    DarkStudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Brush.linearGradient(listOf(EmberRed, Color(0xFFFF8A00))))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "အဆင့် (၃) - ရလဒ်",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, SubtleBorder),
            ) {
                Text(
                    text = resolutionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "AI ဖန်တီးထားသော ဇာတ်လမ်း Poster ပုံ",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            if ((fallbackBitmap != null || posterBitmap != null) && !isGeneratingPoster) {
                Surface(
                    shape = CircleShape,
                    color = CardSurfaceElevated,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onRegeneratePoster)
                        .testTag("thumb_regen_poster_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Regenerate AI poster",
                            tint = EmberRed,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianBg)
                .border(1.dp, SubtleBorder, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isGeneratingPoster -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp),
                    ) {
                        CircularProgressIndicator(
                            color = EmberRed,
                            trackColor = CardSurfaceElevated,
                            strokeWidth = 3.5.dp,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "ဇာတ်လမ်းကို လေ့လာပြီး 3D Donghua Poster အသစ် ဖန်တီးနေပါသည်...",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFFF8B3D),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "စက္ကန့်အနည်းငယ် စောင့်ဆိုင်းပေးပါ",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                posterBitmap != null -> {
                    Image(
                        bitmap = posterBitmap.asImageBitmap(),
                        contentDescription = "Generated 3D Donghua Poster",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                fallbackBitmap != null -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = EmberRed,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Video ထဲက ဇာတ်လမ်းနဲ့ကိုက်ညီတဲ့\n3D Donghua Poster အသစ်ကို AI နဲ့ ဖန်တီးပေးပါမည်",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = EmberRed.copy(alpha = 0.2f),
                                border = BorderStroke(1.dp, EmberRed),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = onRegeneratePoster)
                                    .testTag("thumb_retry_ai_poster_button"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "AI Poster ဖန်တီးမည်",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = onUseOriginalFrame)
                                    .testTag("thumb_use_original_frame_button"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "မူရင်း Frame သုံးမည်",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = TextSecondary,
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    Text(
                        text = "အဆင့် (၁) မှာ ပုံ (သို့) Video Frame ရွေးပြီး\nအဆင့် (၂) ခလုတ်ကို နှိပ်ပါ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        TextPositionDropdown(
            selectedPosition = selectedPosition,
            onSelectPosition = onSelectPosition,
        )

        Spacer(Modifier.height(12.dp))

        // Outlined Ember Button matching IMG_20261219_145859_173
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = CardSurfaceElevated.copy(alpha = 0.6f),
            border = BorderStroke(1.2.dp, EmberRed.copy(alpha = if (posterBitmap != null) 0.7f else 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = posterBitmap != null && !isBusy && !isGeneratingPoster) {
                    onBurnAndSave()
                }
                .testTag("thumb_burn_burmese_button"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (posterBitmap != null) EmberRed else TextMuted,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isBusy) "မြန်မာစာ ရိုက်ထည့်နေပါသည်..." else "ပုံပေါ်သို့ မြန်မာစာ ရိုက်ထည့်မည် (Download အသင့်)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (posterBitmap != null) TextPrimary else TextMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun YouTubePreviewCard(
    renderedBitmap: Bitmap?,
    posterBitmap: Bitmap?,
    headline: String,
    durationLabel: String,
    textPosition: ThumbnailTextPosition,
    showScrim: Boolean,
) {
    val activeBmp = renderedBitmap ?: posterBitmap
    DarkStudioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 24.dp, height = 17.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFFF0000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = "YouTube တွင် မြင်ရမည့်ပုံစံ (Preview)",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )
        }

        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101014)),
            contentAlignment = Alignment.Center,
        ) {
            if (activeBmp != null) {
                Image(
                    bitmap = activeBmp.asImageBitmap(),
                    contentDescription = "YouTube thumbnail preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "AI Poster အသစ် ဖန်တီးပြီးပါက ဤနေရာတွင် မြင်ရပါမည်",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(16.dp),
                )
            }

            // Show live Burmese overlay preview if not yet baked into renderedBitmap
            if (renderedBitmap == null && activeBmp != null && headline.isNotBlank()) {
                if (showScrim) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to if (textPosition == ThumbnailTextPosition.TOP_LEFT || textPosition == ThumbnailTextPosition.TOP_RIGHT) Color.Black.copy(alpha = 0.65f) else Color.Transparent,
                                    0.5f to if (textPosition == ThumbnailTextPosition.CENTER) Color.Black.copy(alpha = 0.55f) else Color.Transparent,
                                    1f to if (textPosition == ThumbnailTextPosition.BOTTOM_CENTER || textPosition == ThumbnailTextPosition.BOTTOM_LEFT) Color.Black.copy(alpha = 0.78f) else Color.Transparent,
                                )
                            )
                    )
                }
                val align = when (textPosition) {
                    ThumbnailTextPosition.TOP_LEFT -> Alignment.TopStart
                    ThumbnailTextPosition.TOP_RIGHT -> Alignment.TopEnd
                    ThumbnailTextPosition.CENTER -> Alignment.Center
                    ThumbnailTextPosition.BOTTOM_LEFT -> Alignment.BottomStart
                    ThumbnailTextPosition.BOTTOM_CENTER -> Alignment.BottomCenter
                }
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        shadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 8f),
                    ),
                    color = Color.White,
                    textAlign = when (textPosition) {
                        ThumbnailTextPosition.BOTTOM_CENTER, ThumbnailTextPosition.CENTER -> TextAlign.Center
                        ThumbnailTextPosition.TOP_RIGHT -> TextAlign.End
                        else -> TextAlign.Start
                    },
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(align)
                        .fillMaxWidth(
                            if (textPosition == ThumbnailTextPosition.TOP_LEFT || textPosition == ThumbnailTextPosition.TOP_RIGHT) 0.58f else 0.9f
                        )
                        .padding(12.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
            ) {
                Text(
                    text = durationLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(EmberRed, EmberDeep))),
                contentAlignment = Alignment.Center,
            ) {
                Text("L", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline.ifBlank { "သင့်ဗီဒီယို ခေါင်းစဉ်..." },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Recap Studio • 128K views • 2 hours ago",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
fun YouTubeMetadataCard(
    youtubeTitle: String,
    youtubeDescription: String,
    isGenerating: Boolean,
    onRegenerate: () -> Unit,
) {
    val context = LocalContext.current
    fun copyText(label: String, content: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, content))
        Toast.makeText(context, "$label ကူးယူပြီးပါပြီ", Toast.LENGTH_SHORT).show()
    }

    DarkStudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 28.dp, height = 20.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xFFFF0000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "YouTube တင်ရန် အဆင်သင့် Title & Description",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = CircleShape,
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = !isGenerating, onClick = onRegenerate)
                    .testTag("thumb_regen_metadata_button"),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (isGenerating) {
                        CircularProgressIndicator(
                            color = EmberRed,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "Regenerate metadata",
                            tint = Color(0xFFFFA54F),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = "ပြန်ရေးမည်",
                        fontSize = 10.sp,
                        color = TextPrimary,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Video Title box
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "YouTube Video Title (ခေါင်းစဉ်)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = youtubeTitle.isNotBlank()) {
                        copyText("Title", youtubeTitle)
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("thumb_copy_title_button"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = "Copy title",
                        tint = EmberRed,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Copy ကူးမည်",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmberRed,
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ObsidianBg,
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = youtubeTitle.ifBlank { "AI ခေါင်းစဉ်ထုတ်ပြီးတာနဲ့ အလိုအလျောက် ပေါ်လာပါမည်..." },
                style = MaterialTheme.typography.bodyMedium,
                color = if (youtubeTitle.isNotBlank()) TextPrimary else TextMuted,
                modifier = Modifier.padding(14.dp),
            )
        }

        Spacer(Modifier.height(14.dp))

        // Description box
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Video Description & Hashtags (အကြောင်းအရာ)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.Transparent,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = youtubeDescription.isNotBlank()) {
                        copyText("Description", youtubeDescription)
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("thumb_copy_desc_button"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.ContentCopy,
                        contentDescription = "Copy description",
                        tint = EmberRed,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Copy ကူးမည်",
                        style = MaterialTheme.typography.labelLarge,
                        color = EmberRed,
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ObsidianBg,
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = youtubeDescription.ifBlank { "ဇာတ်လမ်းအကျဉ်း + Hashtags တွေကို ဒီမှာ အလိုအလျောက် ရေးပေးပါမည်..." },
                style = MaterialTheme.typography.bodyMedium,
                color = if (youtubeDescription.isNotBlank()) TextPrimary else TextMuted,
                modifier = Modifier.padding(14.dp),
            )
        }
    }
}

@Composable
fun VideoAnalysisSummaryCard(
    analysis: VideoThumbnailAnalysis,
    timestampsMs: List<Long>,
) {
    val cyan = Color(0xFF00E5FF)
    val gold = Color(0xFFFFD53D)
    DarkStudioCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = cyan,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "AI Video ခွဲခြမ်းစိတ်ဖြာမှု ရလဒ်",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
        }
        if (analysis.bestFrameIndices.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val pickedLabels = analysis.bestFrameIndices.map { idx ->
                val ts = timestampsMs.getOrNull(idx)?.let { VideoMetadataHelper.formatDuration(it) }
                if (ts != null) "Frame #${idx + 1} ($ts)" else "Frame #${idx + 1}"
            }
            Text(
                text = "ရွေးချယ်ထားသော အကောင်းဆုံး Frame: ${pickedLabels.joinToString(" • ")}",
                style = MaterialTheme.typography.labelMedium,
                color = cyan,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (analysis.protagonistAppearance.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "အဓိကဇာတ်ကောင် ပုံပန်းသွင်ပြင်",
                style = MaterialTheme.typography.labelLarge,
                color = gold,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = analysis.protagonistAppearance,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
        if (analysis.excitingScenes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "ထူးခြားတဲ့ Scene များ",
                style = MaterialTheme.typography.labelLarge,
                color = gold,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                analysis.excitingScenes.take(4).forEach { scene ->
                    Text(
                        text = "▸ $scene",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                    )
                }
            }
        }
    }
}


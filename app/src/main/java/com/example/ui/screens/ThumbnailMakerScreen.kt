package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.VideoMetadataHelper
import com.example.ui.ThumbnailMakerUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.TopStudioBar
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ThumbnailMakerScreen(
    uiState: ThumbnailMakerUiState,
    onBack: () -> Unit,
    onPickVideo: (Uri) -> Unit,
    onPickImage: (Uri) -> Unit,
    onSeekVideoFrame: (Long) -> Unit,
    onExportThumbnail: (
        headline: String,
        badgeText: String,
        accentColorArgb: Int,
        showScrim: Boolean,
        sizeTier: Int,
    ) -> Unit,
    onClearMessages: () -> Unit,
) {
    var headline by remember { mutableStateOf("မထင်မှတ်ထားတဲ့ ဇာတ်သိမ်း") }
    var badgeText by remember { mutableStateOf("PART 1") }
    var showScrim by remember { mutableStateOf(true) }
    var accentIndex by remember { mutableIntStateOf(0) }
    var sizeTier by remember { mutableIntStateOf(1) } // 0=Compact, 1=Bold, 2=Giant

    val accentColors = remember {
        listOf(
            EmberRed,
            Color(0xFFFBBF24),
            Color(0xFF22D3EE),
            Color(0xFFF4F4F6),
        )
    }
    val badgePresets = remember { listOf("PART 1", "FULL RECAP", "EPISODE 1", "FINALE") }
    val selectedAccent = accentColors[accentIndex]

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickVideo(uri)
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickImage(uri)
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = "Thumbnail Maker",
                onBack = onBack,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Live 16:9 Thumbnail Cover Preview
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF121218))
                            .border(1.dp, SubtleBorder, RoundedCornerShape(18.dp)),
                    ) {
                        val previewBmp: Bitmap? = uiState.sourceBitmap
                        if (previewBmp != null) {
                            Image(
                                bitmap = previewBmp.asImageBitmap(),
                                contentDescription = "Thumbnail background preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Column(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(40.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Pick a video frame or image",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }

                        if (showScrim) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to Color.Black.copy(alpha = 0.15f),
                                            0.45f to Color.Black.copy(alpha = 0.25f),
                                            1.0f to Color.Black.copy(alpha = 0.88f),
                                        )
                                    )
                            )
                        }

                        if (badgeText.isNotBlank()) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(14.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = selectedAccent,
                            ) {
                                Text(
                                    text = badgeText.trim(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (accentIndex == 0) TextPrimary else Color(0xFF0A0A0D),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }

                        if (headline.isNotBlank()) {
                            val fontSizeSp = when (sizeTier) {
                                0 -> 18.sp
                                1 -> 22.sp
                                else -> 26.sp
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(5.dp)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(selectedAccent),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = headline,
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontSize = fontSizeSp,
                                        lineHeight = fontSizeSp * 1.25f,
                                        fontWeight = FontWeight.ExtraBold,
                                        shadow = Shadow(
                                            color = Color.Black.copy(alpha = 0.92f),
                                            offset = Offset(0f, 3f),
                                            blurRadius = 8f,
                                        ),
                                    ),
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Source Pickers
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("thumb_pick_video_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = CardSurface,
                                contentColor = TextPrimary,
                            ),
                        ) {
                            Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Video Frame")
                        }
                        OutlinedButton(
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("thumb_pick_image_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SubtleBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = CardSurface,
                                contentColor = TextPrimary,
                            ),
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Gallery Image")
                        }
                    }
                }

                // Video Frame Scrubber
                if (uiState.isVideoSource && uiState.sourceDurationMs > 0L) {
                    item {
                        DarkStudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Frame Timestamp",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = "${VideoMetadataHelper.formatDuration(uiState.currentPositionMs)} / ${VideoMetadataHelper.formatDuration(uiState.sourceDurationMs)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = EmberRed,
                                )
                            }
                            Slider(
                                value = uiState.currentPositionMs.toFloat(),
                                onValueChange = { pos -> onSeekVideoFrame(pos.toLong()) },
                                valueRange = 0f..uiState.sourceDurationMs.toFloat().coerceAtLeast(1000f),
                                colors = SliderDefaults.colors(
                                    thumbColor = EmberRed,
                                    activeTrackColor = EmberRed,
                                    inactiveTrackColor = CardSurfaceElevated,
                                ),
                                modifier = Modifier.testTag("thumb_frame_slider"),
                            )
                        }
                    }
                }

                // Text & Badge Controls
                item {
                    DarkStudioCard {
                        Text(
                            text = "Cover Title & Badge",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = headline,
                            onValueChange = { headline = it },
                            label = { Text("Headline (Myanmar / English)", color = TextSecondary) },
                            maxLines = 2,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ObsidianBg,
                                unfocusedContainerColor = ObsidianBg,
                                focusedBorderColor = EmberRed,
                                unfocusedBorderColor = SubtleBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("thumb_headline_input"),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = badgeText,
                            onValueChange = { badgeText = it },
                            label = { Text("Top Badge Label", color = TextSecondary) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ObsidianBg,
                                unfocusedContainerColor = ObsidianBg,
                                focusedBorderColor = EmberRed,
                                unfocusedBorderColor = SubtleBorder,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("thumb_badge_input"),
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            badgePresets.forEach { preset ->
                                val selected = badgeText.equals(preset, ignoreCase = true)
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { badgeText = preset },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) EmberRed.copy(alpha = 0.2f) else ObsidianBg,
                                    border = BorderStroke(1.dp, if (selected) EmberRed else SubtleBorder),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = preset,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) EmberRed else TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Headline Size",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(6.dp))
                        SegmentedToggle(
                            options = listOf("Compact", "Bold", "Giant"),
                            selectedIndex = sizeTier,
                            onSelect = { sizeTier = it },
                            testTagPrefix = "thumb_size_toggle",
                        )

                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Accent Color",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextSecondary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                accentColors.forEachIndexed { idx, color ->
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(color)
                                            .border(
                                                width = if (idx == accentIndex) 3.dp else 1.dp,
                                                color = if (idx == accentIndex) TextPrimary else SubtleBorder,
                                                shape = CircleShape,
                                            )
                                            .clickable { accentIndex = idx }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Dark Bottom Gradient Scrim",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                            )
                            Switch(
                                checked = showScrim,
                                onCheckedChange = { showScrim = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TextPrimary,
                                    checkedTrackColor = EmberRed,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = CardSurfaceElevated,
                                ),
                            )
                        }
                    }
                }

                item {
                    EmberGradientButton(
                        text = if (uiState.isBusy) "Saving Cover..." else "Save 1280×720 Cover to Gallery",
                        icon = Icons.Rounded.Save,
                        enabled = uiState.sourceBitmap != null && !uiState.isBusy,
                        onClick = {
                            onExportThumbnail(
                                headline,
                                badgeText,
                                selectedAccent.toArgb(),
                                showScrim,
                                sizeTier,
                            )
                        },
                        testTag = "thumb_save_button",
                    )
                }

                uiState.errorMessage?.let { err ->
                    item { ErrorBanner(message = err, onDismiss = onClearMessages) }
                }

                uiState.infoMessage?.let { info ->
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onClearMessages),
                            shape = RoundedCornerShape(14.dp),
                            color = SuccessGreenBg,
                            border = BorderStroke(1.dp, SuccessGreenBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen)
                                Spacer(Modifier.width(8.dp))
                                Text(info, style = MaterialTheme.typography.bodyMedium, color = SuccessGreen)
                            }
                        }
                    }
                }
            }
        }
    }
}

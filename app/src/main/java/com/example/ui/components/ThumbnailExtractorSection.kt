package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.media.ExtractedVideoFrame
import com.example.media.VideoMetadataHelper
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun ThumbnailExtractorSection(
    durationMs: Long,
    frames: List<ExtractedVideoFrame>,
    selectedTimestampMs: Long?,
    isExtracting: Boolean,
    onExtractFrames: () -> Unit,
    onExtractCustomFrame: (Long) -> Unit,
    onSelectFrame: (Long) -> Unit,
    onApplyThumbnail: (timestampMs: Long, saveToGallery: Boolean) -> Unit,
) {
    val safeDuration = durationMs.coerceAtLeast(1000L)
    var scrubFraction by remember { mutableFloatStateOf(0.25f) }
    val scrubMs = (safeDuration * scrubFraction).toLong()
    val activeTimestampMs = selectedTimestampMs ?: frames.firstOrNull()?.timestampMs

    DarkStudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Video Frame Extraction (Thumbnail)",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    text = "Extract frames for your project cover or save a thumbnail image to Gallery.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }
            if (isExtracting) {
                CircularProgressIndicator(
                    color = EmberRed,
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onExtractFrames,
            enabled = !isExtracting,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("extract_frames_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesomeMotion,
                contentDescription = null,
                tint = EmberRed,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (frames.isEmpty()) "Extract 6 Thumbnail Frames" else "Re-extract Frames",
                color = TextPrimary,
            )
        }

        if (frames.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                frames.forEachIndexed { idx, frame ->
                    val isSelected = frame.timestampMs == activeTimestampMs
                    val imgBitmap = remember(frame.bitmap) { frame.bitmap.asImageBitmap() }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            if (isSelected) 2.dp else 1.dp,
                            if (isSelected) EmberRed else SubtleBorder,
                        ),
                        modifier = Modifier
                            .width(124.dp)
                            .height(78.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectFrame(frame.timestampMs) }
                            .testTag("extracted_frame_$idx"),
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                bitmap = imgBitmap,
                                contentDescription = "Frame at ${VideoMetadataHelper.formatDuration(frame.timestampMs)}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = VideoMetadataHelper.formatDuration(frame.timestampMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                )
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(20.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(EmberRed),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected frame",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Custom Frame Timestamp", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(
                text = VideoMetadataHelper.formatDuration(scrubMs),
                style = MaterialTheme.typography.labelMedium,
                color = EmberRed,
            )
        }
        Slider(
            value = scrubFraction,
            onValueChange = { scrubFraction = it },
            valueRange = 0f..0.98f,
            colors = SliderDefaults.colors(
                thumbColor = EmberRed,
                activeTrackColor = EmberRed,
                inactiveTrackColor = CardSurfaceElevated,
            ),
            modifier = Modifier.testTag("thumbnail_timestamp_slider"),
        )
        OutlinedButton(
            onClick = { onExtractCustomFrame(scrubMs) },
            enabled = !isExtracting,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SubtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("capture_custom_frame_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Image,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("Capture Frame at ${VideoMetadataHelper.formatDuration(scrubMs)}", color = TextPrimary)
        }

        if (activeTimestampMs != null) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmberSoft,
                    border = BorderStroke(1.dp, EmberRed),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isExtracting) {
                            onApplyThumbnail(activeTimestampMs, false)
                        }
                        .testTag("set_project_thumbnail_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = EmberRed,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Use as Cover", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurfaceElevated,
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !isExtracting) {
                            onApplyThumbnail(activeTimestampMs, true)
                        }
                        .testTag("save_thumbnail_gallery_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAlt,
                            contentDescription = null,
                            tint = SuccessGreen,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Save JPG", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                }
            }
        }
    }
}

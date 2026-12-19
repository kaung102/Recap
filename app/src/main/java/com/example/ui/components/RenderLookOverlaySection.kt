package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ApiKeySettings
import com.example.media.AspectRatioPreset
import com.example.media.OverlayCorner
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File
import java.util.Locale

@Composable
fun RenderLookOverlaySection(
    settings: ApiKeySettings,
    onUpdateLook: (aspectRatioId: String, zoom: Float, mirror: Boolean, bgBlur: Float) -> Unit,
    onPickLogoUri: (Uri) -> Unit,
    onClearLogo: () -> Unit,
    onUpdateLogoStyle: (scale: Float, alpha: Float, cornerId: String) -> Unit,
    onUpdateWatermark: (text: String, alpha: Float, cornerId: String) -> Unit,
    onPickBgmUri: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onUpdateBgmVolume: (Float) -> Unit,
) {
    val selectedRatio = AspectRatioPreset.byId(settings.renderAspectRatioId)
    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) onPickLogoUri(uri) }

    val bgmPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onPickBgmUri(uri) }

    val hasLogoFile = settings.renderLogoPath.isNotBlank() && File(settings.renderLogoPath).exists()
    val hasBgmFile = settings.renderBgmPath.isNotBlank() && File(settings.renderBgmPath).exists()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Card 1: LookSpec (Aspect Ratio, Zoom, Mirror, Background Blur)
        DarkStudioCard {
            Text(
                text = "Look & Framing (GlPartRenderer)",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Applied per part in OpenGL ES/EGL before zero-reencode MP4 concatenation.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))

            Text("Aspect Ratio", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            SegmentedToggle(
                options = AspectRatioPreset.entries.map { it.label },
                selectedIndex = AspectRatioPreset.entries.indexOf(selectedRatio).coerceAtLeast(0),
                onSelect = { idx ->
                    val preset = AspectRatioPreset.entries[idx]
                    onUpdateLook(preset.id, settings.renderZoom, settings.renderMirrorHorizontal, settings.renderBackgroundBlur)
                },
                testTagPrefix = "render_aspect_toggle",
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Zoom", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text(
                    text = String.format(Locale.US, "%.2fx", settings.renderZoom),
                    style = MaterialTheme.typography.labelMedium,
                    color = EmberRed,
                )
            }
            Slider(
                value = settings.renderZoom,
                onValueChange = { z ->
                    onUpdateLook(settings.renderAspectRatioId, z, settings.renderMirrorHorizontal, settings.renderBackgroundBlur)
                },
                valueRange = 1.0f..1.6f,
                colors = SliderDefaults.colors(
                    thumbColor = EmberRed,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.testTag("render_zoom_slider"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Mirror / Flip Horizontal", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Flip video frames left-to-right", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Switch(
                    checked = settings.renderMirrorHorizontal,
                    onCheckedChange = { checked ->
                        onUpdateLook(settings.renderAspectRatioId, settings.renderZoom, checked, settings.renderBackgroundBlur)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = TextPrimary,
                        checkedTrackColor = EmberRed,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = CardSurfaceElevated,
                    ),
                    modifier = Modifier.testTag("render_mirror_switch"),
                )
            }

            AnimatedVisibility(visible = selectedRatio != AspectRatioPreset.ORIGINAL) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Background Blur Fill", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(
                            text = "${(settings.renderBackgroundBlur * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = EmberRed,
                        )
                    }
                    Slider(
                        value = settings.renderBackgroundBlur,
                        onValueChange = { b ->
                            onUpdateLook(settings.renderAspectRatioId, settings.renderZoom, settings.renderMirrorHorizontal, b)
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = EmberRed,
                            activeTrackColor = EmberRed,
                            inactiveTrackColor = CardSurfaceElevated,
                        ),
                        modifier = Modifier.testTag("render_blur_slider"),
                    )
                }
            }
        }

        // Card 2: OverlaySpec (Logo Image & Watermark Text)
        DarkStudioCard {
            Text(
                text = "Logo & Watermark Overlay",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(10.dp))

            // Watermark text
            OutlinedTextField(
                value = settings.renderWatermarkText,
                onValueChange = { txt ->
                    onUpdateWatermark(txt.take(40), settings.renderWatermarkAlpha, settings.renderWatermarkCornerId)
                },
                label = { Text("Watermark text (optional)") },
                placeholder = { Text("@YourChannel") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = EmberRed,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = EmberRed,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = EmberRed,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("render_watermark_input"),
            )

            AnimatedVisibility(visible = settings.renderWatermarkText.isNotBlank()) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    CornerSelectorRow(
                        label = "Watermark Corner",
                        selectedCorner = OverlayCorner.byId(settings.renderWatermarkCornerId),
                        testTagPrefix = "watermark_corner",
                        onSelect = { corner ->
                            onUpdateWatermark(settings.renderWatermarkText, settings.renderWatermarkAlpha, corner.id)
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    LabeledPercentSlider(
                        label = "Watermark Opacity",
                        value = settings.renderWatermarkAlpha,
                        range = 0.15f..0.9f,
                        testTag = "watermark_alpha_slider",
                        onChange = { a ->
                            onUpdateWatermark(settings.renderWatermarkText, a, settings.renderWatermarkCornerId)
                        },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Logo picker
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (hasLogoFile) EmberSoft else ObsidianBg,
                    border = BorderStroke(1.dp, if (hasLogoFile) EmberRed else SubtleBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            logoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("pick_render_logo_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = EmberRed, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (hasLogoFile) settings.renderLogoName.ifBlank { "Logo selected" } else "Pick Channel Logo (PNG/JPG)",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (hasLogoFile) {
                    IconButton(
                        onClick = onClearLogo,
                        modifier = Modifier.testTag("clear_render_logo_button"),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove logo", tint = TextSecondary)
                    }
                }
            }

            AnimatedVisibility(visible = hasLogoFile) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    CornerSelectorRow(
                        label = "Logo Corner",
                        selectedCorner = OverlayCorner.byId(settings.renderLogoCornerId),
                        testTagPrefix = "logo_corner",
                        onSelect = { corner ->
                            onUpdateLogoStyle(settings.renderLogoScale, settings.renderLogoAlpha, corner.id)
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    LabeledPercentSlider(
                        label = "Logo Size",
                        value = settings.renderLogoScale,
                        range = 0.08f..0.32f,
                        testTag = "logo_scale_slider",
                        onChange = { s ->
                            onUpdateLogoStyle(s, settings.renderLogoAlpha, settings.renderLogoCornerId)
                        },
                    )
                    LabeledPercentSlider(
                        label = "Logo Opacity",
                        value = settings.renderLogoAlpha,
                        range = 0.2f..1.0f,
                        testTag = "logo_alpha_slider",
                        onChange = { a ->
                            onUpdateLogoStyle(settings.renderLogoScale, a, settings.renderLogoCornerId)
                        },
                    )
                }
            }
        }

        // Card 3: Optional Background Music (mixed in Mp4Tools.muxFinalMixed)
        DarkStudioCard {
            Text(
                text = "Background Music (AAC Mix)",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Looped & mixed with narration during Mp4Tools.muxFinalMixed into AAC (no video re-encode).",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (hasBgmFile) EmberSoft else ObsidianBg,
                    border = BorderStroke(1.dp, if (hasBgmFile) EmberRed else SubtleBorder),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { bgmPicker.launch(arrayOf("audio/*")) }
                        .testTag("pick_render_bgm_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = EmberRed, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (hasBgmFile) settings.renderBgmName.ifBlank { "BGM selected" } else "Add Background Music (optional)",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (hasBgmFile) {
                    IconButton(
                        onClick = onClearBgm,
                        modifier = Modifier.testTag("clear_render_bgm_button"),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove background music", tint = TextSecondary)
                    }
                }
            }

            AnimatedVisibility(visible = hasBgmFile) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    LabeledPercentSlider(
                        label = "Music Volume",
                        value = settings.renderBgmVolume,
                        range = 0f..0.6f,
                        testTag = "render_bgm_volume_slider",
                        onChange = onUpdateBgmVolume,
                    )
                }
            }
        }
    }
}

@Composable
private fun CornerSelectorRow(
    label: String,
    selectedCorner: OverlayCorner,
    testTagPrefix: String,
    onSelect: (OverlayCorner) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OverlayCorner.entries.forEach { corner ->
                val active = corner == selectedCorner
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (active) EmberSoft else ObsidianBg,
                    border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(corner) }
                        .testTag("${testTagPrefix}_${corner.id}"),
                ) {
                    Text(
                        text = corner.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) TextPrimary else TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LabeledPercentSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        Text(
            text = "${(value * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = EmberRed,
        )
    }
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        colors = SliderDefaults.colors(
            thumbColor = EmberRed,
            activeTrackColor = EmberRed,
            inactiveTrackColor = CardSurfaceElevated,
        ),
        modifier = Modifier.testTag(testTag),
    )
}

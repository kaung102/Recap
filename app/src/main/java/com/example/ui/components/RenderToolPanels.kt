package com.example.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.AspectRatioPreset
import com.example.media.BlurBoxSpec
import com.example.media.FrameFillMode
import com.example.media.LookFilterPreset
import com.example.media.MirrorMode
import com.example.media.RenderStudioConfig
import com.example.media.TextOverlayItem
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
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
import kotlin.math.roundToInt

@Composable
fun RenderToolPanelContent(
    activeTab: RenderStudioTab,
    config: RenderStudioConfig,
    thumbnailPath: String,
    burnSubtitles: Boolean,
    subtitleFontSizePx: Float,
    subtitleShowBackdrop: Boolean,
    bgmPath: String,
    bgmName: String,
    bgmVolume: Float,
    selectedPhotoId: String?,
    selectedTextId: String?,
    onUpdateConfig: (RenderStudioConfig) -> Unit,
    onToggleBurnSubtitles: (Boolean) -> Unit,
    onUpdateSubtitleFontSize: (Float) -> Unit,
    onToggleSubtitleBackdrop: (Boolean) -> Unit,
    onPickOverlayPhoto: (Uri) -> Unit,
    onSelectPhoto: (String?) -> Unit,
    onSelectText: (String?) -> Unit,
    onPickBgm: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onUpdateBgmVolume: (Float) -> Unit,
    onOpenWatermarksSheet: () -> Unit,
    selectedBlurBoxId: String? = null,
    onSelectBlurBox: (String?) -> Unit = {},
) {
    DarkStudioCard {
        when (activeTab) {
            RenderStudioTab.RATIO -> RatioToolPanel(config, onUpdateConfig)
            RenderStudioTab.SIZE -> SizeToolPanel(config, onUpdateConfig)
            RenderStudioTab.MOVE -> MoveToolPanel(config, onUpdateConfig)
            RenderStudioTab.ZOOM -> ZoomToolPanel(config, onUpdateConfig)
            RenderStudioTab.FILL -> FillToolPanel(config, onUpdateConfig)
            RenderStudioTab.MIRROR -> MirrorToolPanel(config, onUpdateConfig)
            RenderStudioTab.LOOK -> LookToolPanel(config, thumbnailPath, onUpdateConfig)
            RenderStudioTab.OVERLAY -> OverlayToolPanel(
                config = config,
                selectedPhotoId = selectedPhotoId,
                selectedTextId = selectedTextId,
                onUpdateConfig = onUpdateConfig,
                onPickOverlayPhoto = onPickOverlayPhoto,
                onSelectPhoto = onSelectPhoto,
                onSelectText = onSelectText,
            )
            RenderStudioTab.MUSIC -> MusicToolPanel(bgmPath, bgmName, bgmVolume, onPickBgm, onClearBgm, onUpdateBgmVolume)
            RenderStudioTab.EXTRAS -> ExtrasToolPanel(
                config = config,
                burnSubtitles = burnSubtitles,
                subtitleFontSizePx = subtitleFontSizePx,
                subtitleShowBackdrop = subtitleShowBackdrop,
                selectedBlurBoxId = selectedBlurBoxId,
                onSelectBlurBox = onSelectBlurBox,
                onUpdateConfig = onUpdateConfig,
                onToggleBurnSubtitles = onToggleBurnSubtitles,
                onUpdateSubtitleFontSize = onUpdateSubtitleFontSize,
                onToggleSubtitleBackdrop = onToggleSubtitleBackdrop,
                onOpenWatermarksSheet = onOpenWatermarksSheet,
            )
        }
    }
}

@Composable
private fun RatioToolPanel(config: RenderStudioConfig, onUpdate: (RenderStudioConfig) -> Unit) {
    val selected = AspectRatioPreset.byId(config.aspectRatioId)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("OUTPUT RATIO", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Text(selected.label, style = MaterialTheme.typography.labelMedium, color = EmberRed)
    }
    Spacer(Modifier.height(10.dp))
    val rows = AspectRatioPreset.entries.chunked(4)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { preset ->
                    val active = preset == selected
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) EmberSoft else ObsidianBg,
                        border = BorderStroke(1.dp, if (active) EmberRed else SubtleBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onUpdate(config.copy(aspectRatioId = preset.id)) }
                            .testTag("ratio_preset_${preset.id}"),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            val iconW = when (preset) {
                                AspectRatioPreset.LANDSCAPE_16_9 -> 24.dp
                                AspectRatioPreset.LANDSCAPE_4_3 -> 20.dp
                                AspectRatioPreset.PORTRAIT_9_16 -> 12.dp
                                AspectRatioPreset.PORTRAIT_3_4, AspectRatioPreset.PORTRAIT_4_5 -> 15.dp
                                else -> 17.dp
                            }
                            val iconH = when (preset) {
                                AspectRatioPreset.LANDSCAPE_16_9 -> 13.dp
                                AspectRatioPreset.LANDSCAPE_4_3 -> 15.dp
                                AspectRatioPreset.PORTRAIT_9_16 -> 22.dp
                                AspectRatioPreset.PORTRAIT_3_4, AspectRatioPreset.PORTRAIT_4_5 -> 20.dp
                                else -> 17.dp
                            }
                            Box(
                                Modifier
                                    .size(iconW, iconH)
                                    .border(1.5.dp, if (active) EmberRed else TextSecondary, RoundedCornerShape(3.dp))
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(preset.label, fontSize = 11.sp, color = if (active) TextPrimary else TextSecondary)
                        }
                    }
                }
                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SizeToolPanel(config: RenderStudioConfig, onUpdate: (RenderStudioConfig) -> Unit) {
    PanelHeaderWithReset("VIDEO SIZE") { onUpdate(config.copy(videoSize = 1.0f)) }
    Spacer(Modifier.height(8.dp))
    StepperSlider(
        value = config.videoSize,
        range = 0.5f..1.5f,
        step = 0.05f,
        onChange = { onUpdate(config.copy(videoSize = it.coerceIn(0.5f, 1.5f))) },
    )
    Text(
        text = String.format(Locale.US, "%.2fx", config.videoSize),
        fontSize = 26.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
    Text("Scales evenly, never stretched", style = MaterialTheme.typography.bodySmall, color = TextMuted)
}

@Composable
private fun MoveToolPanel(config: RenderStudioConfig, onUpdate: (RenderStudioConfig) -> Unit) {
    PanelHeaderWithReset("MOVE") { onUpdate(config.copy(panX = 0f, panY = 0f)) }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Left / right", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        Text("${config.panX.roundToInt()}", style = MaterialTheme.typography.labelMedium, color = EmberRed)
    }
    Slider(
        value = config.panX,
        onValueChange = { onUpdate(config.copy(panX = it)) },
        valueRange = -100f..100f,
        colors = emberSliderColors(),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Up / down", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        Text("${config.panY.roundToInt()}", style = MaterialTheme.typography.labelMedium, color = EmberRed)
    }
    Slider(
        value = config.panY,
        onValueChange = { onUpdate(config.copy(panY = it)) },
        valueRange = -100f..100f,
        colors = emberSliderColors(),
    )
}

@Composable
private fun ZoomToolPanel(config: RenderStudioConfig, onUpdate: (RenderStudioConfig) -> Unit) {
    PanelHeaderWithReset("ZOOM") { onUpdate(config.copy(zoom = 1.0f)) }
    Spacer(Modifier.height(8.dp))
    StepperSlider(
        value = config.zoom,
        range = 1.0f..2.0f,
        step = 0.05f,
        onChange = { onUpdate(config.copy(zoom = it.coerceIn(1.0f, 2.0f))) },
    )
    Text(
        text = "${(config.zoom * 100).roundToInt()}%",
        fontSize = 26.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary,
    )
    Text("Crops in, picture box stays put", style = MaterialTheme.typography.bodySmall, color = TextMuted)
}

@Composable
private fun FillToolPanel(config: RenderStudioConfig, onUpdate: (RenderStudioConfig) -> Unit) {
    val selected = FrameFillMode.byId(config.fillModeId)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("FRAME FILL", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Text("Behind the video", style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
    Spacer(Modifier.height(10.dp))
    SegmentedToggle(
        options = FrameFillMode.entries.map { it.label },
        selectedIndex = FrameFillMode.entries.indexOf(selected).coerceAtLeast(0),
        onSelect = { idx -> onUpdate(config.copy(fillModeId = FrameFillMode.entries[idx].id)) },
        testTagPrefix = "fill_mode_toggle",
    )
    AnimatedVisibility(visible = selected == FrameFillMode.BLUR) {
        Column {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Blur strength", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Text("${(config.backgroundBlur * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = EmberRed)
            }
            Slider(
                value = config.backgroundBlur,
                onValueChange = { onUpdate(config.copy(backgroundBlur = it)) },
                valueRange = 0f..1f,
                colors = emberSliderColors(),
            )
        }
    }
}

@Composable
private fun MirrorToolPanel(config: RenderStudioConfig, onUpdate: (RenderStudioConfig) -> Unit) {
    val selected = MirrorMode.byId(config.mirrorModeId)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("MIRROR", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Text("Flip the picture", style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
    Spacer(Modifier.height(10.dp))
    SegmentedToggle(
        options = MirrorMode.entries.map { it.label },
        selectedIndex = MirrorMode.entries.indexOf(selected).coerceAtLeast(0),
        onSelect = { idx -> onUpdate(config.copy(mirrorModeId = MirrorMode.entries[idx].id)) },
        testTagPrefix = "mirror_mode_toggle",
    )
    Spacer(Modifier.height(14.dp))
    SwitchSettingRow(
        title = tr("Effect ပါ - TT", "Motion Effect - TT"),
        subtitle = tr("ဗီဒီယိုတွင် ချဲ့/ရွှေ့ လှုပ်ရှားမှုအနည်းငယ် ထည့်မည်", "Subtle zoom/pan breathing motion across clips"),
        checked = config.motionEffect,
        onCheckedChange = { onUpdate(config.copy(motionEffect = it)) },
    )
}

@Composable
private fun LookToolPanel(
    config: RenderStudioConfig,
    thumbnailPath: String,
    onUpdate: (RenderStudioConfig) -> Unit,
) {
    var lookSubTab by remember { mutableStateOf(0) } // 0=Grain, 1=Hue, 2=Filter
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.weight(1f)) {
            SegmentedToggle(
                options = listOf("Grain", "Hue", "Filter"),
                selectedIndex = lookSubTab,
                onSelect = { lookSubTab = it },
                testTagPrefix = "look_subtab",
            )
        }
        Text(
            text = "RESET",
            style = MaterialTheme.typography.labelMedium,
            color = EmberRed,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    onUpdate(config.copy(grain = 0, hueDegrees = 0f, filterPresetId = LookFilterPreset.NONE.id))
                }
                .padding(horizontal = 8.dp, vertical = 12.dp),
        )
    }
    Spacer(Modifier.height(12.dp))

    when (lookSubTab) {
        0 -> {
            StepperSlider(
                value = config.grain.toFloat(),
                range = 0f..100f,
                step = 5f,
                onChange = { onUpdate(config.copy(grain = it.roundToInt().coerceIn(0, 100))) },
            )
            Text("${config.grain}", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text("Film-like noise, moves every frame • 0 = off", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        1 -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                        )
                    )
            )
            Slider(
                value = config.hueDegrees,
                onValueChange = { onUpdate(config.copy(hueDegrees = it)) },
                valueRange = -180f..180f,
                colors = emberSliderColors(),
            )
            Text("${config.hueDegrees.roundToInt()}°", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Text("Shifts the colours • brightness stays the same", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        else -> {
            val thumbBitmap = remember(thumbnailPath) {
                if (thumbnailPath.isNotBlank() && File(thumbnailPath).exists()) {
                    runCatching { BitmapFactory.decodeFile(thumbnailPath) }.getOrNull()
                } else null
            }
            val selectedFilter = LookFilterPreset.byId(config.filterPresetId)
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
            ) {
                items(LookFilterPreset.entries) { preset ->
                    val active = preset == selectedFilter
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onUpdate(config.copy(filterPresetId = preset.id)) }
                            .testTag("filter_preset_${preset.id}"),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(CardSurfaceElevated)
                                .border(
                                    width = if (active) 2.dp else 1.dp,
                                    color = if (active) EmberRed else SubtleBorder,
                                    shape = RoundedCornerShape(8.dp),
                                ),
                        ) {
                            if (thumbBitmap != null) {
                                Image(
                                    bitmap = thumbBitmap.asImageBitmap(),
                                    contentDescription = preset.label,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = ColorFilter.colorMatrix(buildLookColorMatrix(0f, preset)),
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = preset.label,
                            fontSize = 10.sp,
                            color = if (active) EmberRed else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverlayToolPanel(
    config: RenderStudioConfig,
    selectedPhotoId: String?,
    selectedTextId: String?,
    onUpdateConfig: (RenderStudioConfig) -> Unit,
    onPickOverlayPhoto: (Uri) -> Unit,
    onSelectPhoto: (String?) -> Unit,
    onSelectText: (String?) -> Unit,
) {
    var subTab by remember { mutableStateOf(0) } // 0=Photo, 1=Text
    var newTextDraft by remember { mutableStateOf("") }
    var newTextColor by remember { mutableStateOf(STUDIO_COLOR_SWATCHES.first()) }
    var newTextBackdrop by remember { mutableStateOf(false) }
    val activeTxtForSync = config.textOverlays.firstOrNull { it.id == selectedTextId } ?: config.textOverlays.firstOrNull()
    LaunchedEffect(activeTxtForSync?.id) {
        if (activeTxtForSync != null) {
            newTextColor = activeTxtForSync.colorArgb
            newTextBackdrop = activeTxtForSync.showBackdrop
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) onPickOverlayPhoto(uri) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("OVERLAY", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${config.photoOverlays.size} photos • ${config.textOverlays.size} texts",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onUpdateConfig(config.copy(lockOverlays = !config.lockOverlays)) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (config.lockOverlays) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = null,
                    tint = if (config.lockOverlays) EmberRed else TextSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    if (config.lockOverlays) "Locked" else "Unlocked",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (config.lockOverlays) EmberRed else TextSecondary,
                )
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    SegmentedToggle(
        options = listOf("Photo", "Text"),
        selectedIndex = subTab,
        onSelect = { subTab = it },
        testTagPrefix = "overlay_subtab",
    )
    Spacer(Modifier.height(12.dp))

    if (subTab == 0) {
        val activePhoto = config.photoOverlays.firstOrNull { it.id == selectedPhotoId } ?: config.photoOverlays.firstOrNull()
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            config.photoOverlays.forEach { photo ->
                val bmp = remember(photo.path) {
                    if (File(photo.path).exists()) runCatching { BitmapFactory.decodeFile(photo.path) }.getOrNull() else null
                }
                val isSel = photo.id == activePhoto?.id
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardSurfaceElevated)
                        .border(if (isSel) 2.dp else 1.dp, if (isSel) EmberRed else SubtleBorder, RoundedCornerShape(10.dp))
                        .clickable { onSelectPhoto(photo.id) },
                ) {
                    if (bmp != null) {
                        Image(bmp.asImageBitmap(), contentDescription = photo.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = ObsidianBg,
                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    .testTag("add_overlay_photo_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add photo overlay", tint = EmberRed)
                }
            }
            if (activePhoto != null) {
                IconButton(
                    onClick = {
                        val remaining = config.photoOverlays.filterNot { it.id == activePhoto.id }
                        onUpdateConfig(config.copy(photoOverlays = remaining))
                        onSelectPhoto(remaining.firstOrNull()?.id)
                    },
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete photo", tint = EmberRed)
                }
            }
        }
        if (activePhoto != null) {
            Spacer(Modifier.height(10.dp))
            SliderLabeled("SIZE", "${(activePhoto.sizeFraction * 100).roundToInt()}%", activePhoto.sizeFraction, 0.08f..0.60f) { s ->
                onUpdateConfig(
                    config.copy(
                        photoOverlays = config.photoOverlays.map {
                            if (it.id == activePhoto.id) it.copy(sizeFraction = s) else it
                        }
                    )
                )
            }
            SliderLabeled("OPACITY", "${(activePhoto.opacity * 100).roundToInt()}%", activePhoto.opacity, 0.0f..1.0f) { a ->
                onUpdateConfig(
                    config.copy(
                        photoOverlays = config.photoOverlays.map {
                            if (it.id == activePhoto.id) it.copy(opacity = a) else it
                        }
                    )
                )
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text("Select a photo to adjust its size and opacity.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = newTextDraft,
                onValueChange = { newTextDraft = it.take(60) },
                placeholder = { Text("Enter text...") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = EmberRed,
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = EmberRed,
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("overlay_text_input"),
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (newTextDraft.isNotBlank()) EmberRed else CardSurfaceElevated,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = newTextDraft.isNotBlank()) {
                        val item = TextOverlayItem(
                            id = "txt_${System.currentTimeMillis()}",
                            text = newTextDraft.trim(),
                            colorArgb = newTextColor,
                            showBackdrop = newTextBackdrop,
                        )
                        onUpdateConfig(config.copy(textOverlays = config.textOverlays + item))
                        onSelectText(item.id)
                        newTextDraft = ""
                    }
                    .testTag("overlay_add_text_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add text overlay", tint = Color.White)
                }
            }
        }
        val activeTxt = config.textOverlays.firstOrNull { it.id == selectedTextId } ?: config.textOverlays.firstOrNull()
        Spacer(Modifier.height(8.dp))
        Text(
            text = tr("စာတန်း အရောင်", "Text color"),
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        ColorSwatchRow(selectedArgb = activeTxt?.colorArgb ?: newTextColor) { c ->
            newTextColor = c
            if (activeTxt != null) {
                onUpdateConfig(
                    config.copy(
                        textOverlays = config.textOverlays.map {
                            if (it.id == activeTxt.id) it.copy(colorArgb = c) else it
                        }
                    )
                )
            }
        }
        if (config.textOverlays.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                config.textOverlays.forEach { t ->
                    val active = t.id == activeTxt?.id
                    val rawColor = Color(t.colorArgb)
                    val isDarkText = rawColor.luminance() < 0.14f
                    val chipBg = when {
                        t.showBackdrop && !isDarkText -> Color.Black
                        isDarkText -> Color(0xFFE5E7EB)
                        active -> EmberSoft
                        else -> ObsidianBg
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = chipBg,
                        border = BorderStroke(if (active) 2.dp else 1.dp, if (active) EmberRed else SubtleBorder),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSelectText(t.id)
                                newTextColor = t.colorArgb
                                newTextBackdrop = t.showBackdrop
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = t.text,
                                color = rawColor,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                if (activeTxt != null) {
                    IconButton(
                        onClick = {
                            val remaining = config.textOverlays.filterNot { it.id == activeTxt.id }
                            onUpdateConfig(config.copy(textOverlays = remaining))
                            onSelectText(remaining.firstOrNull()?.id)
                        },
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete text", tint = EmberRed)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        SwitchSettingRow(
            title = tr("စာတန်း နောက်ခံအမည်း", "Text black background"),
            subtitle = if (activeTxt?.showBackdrop ?: newTextBackdrop) {
                tr("ဖွင့်ထားသည် (စာသားပိုပေါ်လွင်မည်)", "On — crisp black box behind text")
            } else {
                tr("ပိတ်ထားသည်", "Off")
            },
            checked = activeTxt?.showBackdrop ?: newTextBackdrop,
            onCheckedChange = { enabled ->
                newTextBackdrop = enabled
                if (activeTxt != null) {
                    onUpdateConfig(
                        config.copy(
                            textOverlays = config.textOverlays.map {
                                if (it.id == activeTxt.id) it.copy(showBackdrop = enabled) else it
                            }
                        )
                    )
                }
            },
        )
        if (activeTxt != null) {
            if (activeTxt.showBackdrop) {
                SliderLabeled(
                    label = tr("နောက်ခံ အမှောင် (BG Opacity)", "BG OPACITY"),
                    valueText = "${(activeTxt.backdropOpacity * 100).roundToInt()}%",
                    value = activeTxt.backdropOpacity,
                    range = 0.2f..1.0f,
                ) { bgA ->
                    onUpdateConfig(
                        config.copy(
                            textOverlays = config.textOverlays.map {
                                if (it.id == activeTxt.id) it.copy(backdropOpacity = bgA) else it
                            }
                        )
                    )
                }
            }
            SliderLabeled("SIZE", "${(activeTxt.sizeFraction * 100).roundToInt()}%", activeTxt.sizeFraction, 0.03f..0.18f) { s ->
                onUpdateConfig(
                    config.copy(
                        textOverlays = config.textOverlays.map {
                            if (it.id == activeTxt.id) it.copy(sizeFraction = s) else it
                        }
                    )
                )
            }
            SliderLabeled("OPACITY", "${(activeTxt.opacity * 100).roundToInt()}%", activeTxt.opacity, 0.1f..1.0f) { a ->
                onUpdateConfig(
                    config.copy(
                        textOverlays = config.textOverlays.map {
                            if (it.id == activeTxt.id) it.copy(opacity = a) else it
                        }
                    )
                )
            }
        } else {
            Spacer(Modifier.height(6.dp))
            Text("Add text above, then drag it in the preview to move it.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }
}

@Composable
private fun MusicToolPanel(
    bgmPath: String,
    bgmName: String,
    bgmVolume: Float,
    onPickBgm: (Uri) -> Unit,
    onClearBgm: () -> Unit,
    onUpdateBgmVolume: (Float) -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickBgm(uri)
    }
    val hasBgm = bgmPath.isNotBlank() && File(bgmPath).exists()

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(EmberSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = EmberRed)
        }
        Spacer(Modifier.height(8.dp))
        Text("Add background music", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Text(
            "Plays softly under the voice. No music = renders as before.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            EmberGradientButton(
                text = if (hasBgm) bgmName.ifBlank { "Change song" } else "+ Pick a song",
                onClick = { picker.launch(arrayOf("audio/*")) },
                modifier = Modifier.weight(1f),
                testTag = "pick_render_bgm_button",
            )
            if (hasBgm) {
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onClearBgm) {
                    Icon(Icons.Rounded.Close, contentDescription = "Remove song", tint = TextSecondary)
                }
            }
        }
        if (hasBgm) {
            Spacer(Modifier.height(10.dp))
            SliderLabeled("Music volume", "${(bgmVolume * 100).roundToInt()}%", bgmVolume, 0f..0.6f, onUpdateBgmVolume)
        }
    }
}

@Composable
private fun ExtrasToolPanel(
    config: RenderStudioConfig,
    burnSubtitles: Boolean,
    subtitleFontSizePx: Float,
    subtitleShowBackdrop: Boolean,
    selectedBlurBoxId: String?,
    onSelectBlurBox: (String?) -> Unit,
    onUpdateConfig: (RenderStudioConfig) -> Unit,
    onToggleBurnSubtitles: (Boolean) -> Unit,
    onUpdateSubtitleFontSize: (Float) -> Unit,
    onToggleSubtitleBackdrop: (Boolean) -> Unit,
    onOpenWatermarksSheet: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SwitchSettingRow(
            title = tr("မူရင်းစာဖုံး Blur ကွက်", "Cover original subtitle Blur box"),
            subtitle = tr("Blur ကွက် ၃ ခုအထိ ထည့်ပြီး Preview ပေါ်မှာ ဆွဲရွှေ့နိုင်ပါသည်", "Up to 3 blur boxes · drag on Preview to position"),
            checked = config.blurBox.enabled || config.extraBlurBoxes.any { it.enabled },
            onCheckedChange = { enabled ->
                if (enabled) {
                    val updated = config.copy(blurBox = config.blurBox.copy(enabled = true))
                    onUpdateConfig(updated)
                    onSelectBlurBox(updated.blurBox.id)
                } else {
                    onUpdateConfig(
                        config.copy(
                            blurBox = config.blurBox.copy(enabled = false),
                            extraBlurBoxes = config.extraBlurBoxes.map { it.copy(enabled = false) },
                        )
                    )
                }
            },
        )
        AnimatedVisibility(visible = config.blurBox.enabled || config.extraBlurBoxes.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val allBoxes = config.allBlurBoxes
                allBoxes.forEachIndexed { idx, box ->
                    key(box.id) {
                        val isSelected = selectedBlurBoxId == box.id || (selectedBlurBoxId == null && idx == 0)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurfaceElevated,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) EmberRed else SubtleBorder,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onSelectBlurBox(box.id) }
                                            .padding(horizontal = 4.dp)
                                            .testTag("select_blur_box_$idx"),
                                    ) {
                                        Text(
                                            text = "Blur ${idx + 1}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isSelected) EmberRed else TextPrimary,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = if (box.enabled) tr("ဖွင့် · ${box.safeBlur}", "On · ${box.safeBlur}") else tr("ပိတ်", "Off"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextMuted,
                                        )
                                    }
                                    Switch(
                                        checked = box.enabled,
                                        onCheckedChange = { checked ->
                                            onSelectBlurBox(box.id)
                                            onUpdateConfig(config.updateBlurBoxById(box.id) { it.copy(enabled = checked) })
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = EmberRed,
                                        ),
                                        modifier = Modifier.testTag("blur_box_toggle_$idx"),
                                    )
                                    IconButton(
                                        onClick = {
                                            val updated = config.removeBlurBoxById(box.id)
                                            onUpdateConfig(updated)
                                            onSelectBlurBox(updated.activeBlurBoxes.firstOrNull()?.id)
                                        },
                                        modifier = Modifier.testTag("delete_blur_box_$idx"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = tr("Blur ဖျက်ရန်", "Delete blur box"),
                                            tint = if (allBoxes.size > 1) EmberSoft else TextSecondary,
                                        )
                                    }
                                }
                                AnimatedVisibility(visible = box.enabled) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    onSelectBlurBox(box.id)
                                                    onUpdateConfig(
                                                        config.updateBlurBoxById(box.id) {
                                                            it.copy(left = 0f, top = 0f, width = 1f)
                                                        }
                                                    )
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("blur_snap_top_$idx"),
                                            ) {
                                                Text(
                                                    tr("အပေါ်အပြည့်", "Top Full"),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    onSelectBlurBox(box.id)
                                                    onUpdateConfig(
                                                        config.updateBlurBoxById(box.id) {
                                                            it.copy(
                                                                left = 0f,
                                                                top = (1f - it.safeHeight).coerceAtLeast(0f),
                                                                width = 1f,
                                                            )
                                                        }
                                                    )
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("blur_snap_bottom_$idx"),
                                            ) {
                                                Text(
                                                    tr("အောက်အပြည့်", "Bottom Full"),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    onSelectBlurBox(box.id)
                                                    onUpdateConfig(
                                                        config.updateBlurBoxById(box.id) {
                                                            it.copy(left = 0f, width = 1f)
                                                        }
                                                    )
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, SubtleBorder),
                                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("blur_snap_width_$idx"),
                                            ) {
                                                Text(
                                                    tr("ဘေးအပြည့်", "Full Width"),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        SliderLabeled(
                                            label = tr("Blur အား", "Blur strength"),
                                            valueText = "${box.safeBlur}",
                                            value = box.safeBlur.toFloat(),
                                            range = 2f..40f,
                                        ) { v ->
                                            onSelectBlurBox(box.id)
                                            onUpdateConfig(config.updateBlurBoxById(box.id) { it.copy(blurStrength = v.roundToInt()) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (config.canAddBlurBox) {
                    OutlinedButton(
                        onClick = {
                            val updated = config.addBlurBox()
                            onUpdateConfig(updated)
                            onSelectBlurBox(updated.extraBlurBoxes.lastOrNull()?.id)
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = EmberRed),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("add_blur_box_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = tr("Blur ထပ်ထည့်မည်", "Add blur box"),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            tr(
                                "Blur ထပ်ထည့်မည် (${allBoxes.size}/${BlurBoxSpec.MAX_BLUR_BOXES})",
                                "Add Blur Box (${allBoxes.size}/${BlurBoxSpec.MAX_BLUR_BOXES})",
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        SwitchSettingRow(
            title = tr("စာတန်းထိုး (Subtitles)", "Subtitles"),
            subtitle = tr("ဗီဒီယိုထဲ ထိုးမည် + SRT ဖိုင်ထုတ်မည်", "Burn into video + export SRT"),
            checked = burnSubtitles,
            onCheckedChange = onToggleBurnSubtitles,
        )
        SwitchSettingRow(
            title = tr("စာတန်းပုံစံ", "Subtitle style"),
            subtitle = if (config.subtitleShortChunks) {
                tr("စာတန်းအတို (Short chunks)", "Short chunks")
            } else {
                tr("စာကြောင်းအပြည့် (Whole line)", "Whole line")
            },
            checked = config.subtitleShortChunks,
            onCheckedChange = { onUpdateConfig(config.copy(subtitleShortChunks = it)) },
        )
        SwitchSettingRow(
            title = tr("အင်္ဂလိပ် + မြန်မာ စာတန်း ၂ ကြောင်း", "English above Burmese"),
            subtitle = tr("မြန်မာစာတန်းအပေါ်မှာ မူရင်းအင်္ဂလိပ်စာတန်းပါ ထိုးမည်", "Show source English line above Burmese subtitle"),
            checked = config.englishAboveBurmese,
            onCheckedChange = { onUpdateConfig(config.copy(englishAboveBurmese = it)) },
        )
        SwitchSettingRow(
            title = tr("SRT အလိုအလျောက်သိမ်းရန်", "Auto-save SRT"),
            subtitle = tr("Render ပြီးလျှင် Downloads ထဲ သိမ်းမည်", "Save to Downloads after render"),
            checked = config.autoSaveSrt,
            onCheckedChange = { onUpdateConfig(config.copy(autoSaveSrt = it)) },
        )

        // Watermarks row -> modal bottom sheet
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenWatermarksSheet)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(tr("Watermarks (စာ/လိုဂို)", "Watermarks (Text / Logo)"), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                val statusParts = buildList {
                    if (config.watermark.textEnabled && config.watermark.text.isNotBlank()) {
                        add(tr("စာသား: ${config.watermark.text}", "Text: ${config.watermark.text}"))
                    }
                    if (config.watermark.logoEnabled && config.watermarkLogos.isNotEmpty()) {
                        add(
                            if (config.watermark.logoMoving) tr("လိုဂို: ပြေး", "Logo: Moving")
                            else tr("လိုဂို: ဖွင့်", "Logo: On")
                        )
                    }
                }
                Text(
                    text = if (statusParts.isEmpty()) tr("ပိတ်ထားသည်", "Off") else statusParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary)
        }

        SwitchSettingRow(
            title = tr("စာတန်း / လိုဂို / Blur လော့ခ်ချမည်", "Lock overlays / logo / blur"),
            subtitle = tr("မတော်တဆ ရွေ့မသွားအောင် ထိန်းထားမည်", "Prevent accidental dragging on preview"),
            checked = config.lockOverlays,
            onCheckedChange = { onUpdateConfig(config.copy(lockOverlays = it)) },
        )

        SliderLabeled(
            label = tr("စာတန်း အရွယ်အစား", "Subtitle size"),
            valueText = "${((subtitleFontSizePx / 46f) * 100f).roundToInt()}%",
            value = subtitleFontSizePx,
            range = 28f..64f,
            onChange = onUpdateSubtitleFontSize,
        )

        Column {
            Text(tr("စာတန်း အရောင်", "Subtitle color"), style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            ColorSwatchRow(selectedArgb = config.subtitleColorArgb) { c ->
                onUpdateConfig(config.copy(subtitleColorArgb = c))
            }
        }

        SwitchSettingRow(
            title = tr("စာတန်း နောက်ခံအမည်း", "Subtitle backdrop"),
            subtitle = if (subtitleShowBackdrop) tr("ဖွင့်", "On") else tr("ပိတ်", "Off"),
            checked = subtitleShowBackdrop,
            onCheckedChange = onToggleSubtitleBackdrop,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable {
                    onUpdateConfig(config.copy(subtitleCenterX = 0.5f, subtitleCenterY = 0.88f))
                }
                .padding(vertical = 10.dp)
                .testTag("reset_subtitle_position_btn"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    tr("စာတန်း နေရာ ပြန်ချိန်မည်", "Reset subtitle position"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary,
                )
                Text(
                    tr(
                        "Preview ပေါ်မှာ ကြိုက်တဲ့နေရာ ဆွဲရွှေ့နိုင်ပါတယ် (လက်ရှိ Y: ${(config.subtitleCenterY * 100f).roundToInt()}%)",
                        "Drag subtitle freely on Preview (Current Y: ${(config.subtitleCenterY * 100f).roundToInt()}%)",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
            Text(
                tr("ပြန်ထား", "Reset"),
                style = MaterialTheme.typography.labelMedium,
                color = EmberRed,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatermarksBottomSheet(
    config: RenderStudioConfig,
    onUpdateConfig: (RenderStudioConfig) -> Unit,
    onAddOverlayPhotoUri: (Uri) -> Unit = {},
    onReplaceLogoUri: (Uri) -> Unit = onAddOverlayPhotoUri,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onReplaceLogoUri(uri)
        }
    }
    var wmTextDraft by remember { mutableStateOf(config.watermark.text) }
    LaunchedEffect(config.watermark.text) {
        if (wmTextDraft != config.watermark.text) wmTextDraft = config.watermark.text
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
    ) {
        val wm = config.watermark
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("Watermarks (စာနှင့် လိုဂို)", "Watermarks (Text & Logo)"), style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Text(
                tr(
                    "ဗီဒီယိုထဲ ထည့်သွင်းပါမည်။ Preview မှာ အနေအထား တိုက်ရိုက်မြင်နိုင်သည်။",
                    "Shown on the exported video. Preview updates live.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
            )

            SwitchSettingRow(
                title = tr("စာသား Watermark", "Text Watermark"),
                subtitle = tr("ဗီဒီယိုထဲမှာ အလိုအလျောက် ရွေ့နေမည်", "Drifts gently across the video"),
                checked = wm.textEnabled,
                onCheckedChange = { onUpdateConfig(config.copy(watermark = wm.copy(textEnabled = it))) },
            )
            AnimatedVisibility(visible = wm.textEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = wmTextDraft,
                        onValueChange = { next ->
                            val trimmed = next.take(36)
                            wmTextDraft = trimmed
                            onUpdateConfig(config.copy(watermark = wm.copy(text = trimmed)))
                        },
                        placeholder = { Text(tr("Channel အမည်...", "Channel name...")) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = EmberRed,
                            unfocusedBorderColor = SubtleBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = EmberRed,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SliderLabeled(tr("အကြည်အထူ (Opacity)", "Opacity"), "${(wm.textOpacity * 100).roundToInt()}%", wm.textOpacity, 0.15f..1.0f) {
                        onUpdateConfig(config.copy(watermark = wm.copy(textOpacity = it)))
                    }
                    SliderLabeled(tr("အမြန်နှုန်း", "Speed"), "${(wm.speed * 100).roundToInt()}%", wm.speed, 0.05f..1.0f) {
                        onUpdateConfig(config.copy(watermark = wm.copy(speed = it)))
                    }
                    SliderLabeled(tr("စာလုံးအရွယ်", "Text size"), "${(wm.textSizeScale * 100).roundToInt()}%", wm.textSizeScale, 0.6f..1.8f) {
                        onUpdateConfig(config.copy(watermark = wm.copy(textSizeScale = it)))
                    }
                }
            }

            SwitchSettingRow(
                title = tr("လိုဂို Watermark", "Logo Watermark"),
                subtitle = if (config.watermarkLogos.isEmpty()) {
                    tr("လိုဂိုပုံ ရွေးပြီး ဟိုပြေးဒီပြေး သို့မဟုတ် တစ်နေရာထဲ ထားနိုင်ပါသည်", "Pick a logo image and roam or place it anywhere")
                } else if (wm.logoEnabled) {
                    if (wm.logoMoving) {
                        tr("ဗီဒီယိုထဲမှာ အလိုအလျောက် ဟိုပြေးဒီပြေး ရွေ့နေမည်", "Drifts across the video automatically")
                    } else {
                        tr("Preview ပေါ်မှာ ဆွဲရွှေ့နိုင်သည်", "Draggable on Preview")
                    }
                } else {
                    tr(
                        "Preview နဲ့ Render မှာ ဖျောက်ထားသည် (${config.watermarkLogos.size} လိုဂို သိမ်းထား)",
                        "Hidden in Preview & Render (${config.watermarkLogos.size} saved)",
                    )
                },
                checked = wm.logoEnabled,
                onCheckedChange = { checked ->
                    onUpdateConfig(
                        config.copy(
                            watermark = wm.copy(logoEnabled = checked),
                            lockOverlays = if (checked) false else config.lockOverlays,
                        )
                    )
                },
            )
            AnimatedVisibility(visible = wm.logoEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwitchSettingRow(
                        title = tr("လိုဂို ဟိုပြေးဒီပြေး ရွေ့မည်", "Move logo around"),
                        subtitle = if (wm.logoMoving) {
                            tr("စာသား Watermark လို အလိုအလျောက် ရွေ့လျားနေမည်", "Bounces gently like Text Watermark")
                        } else {
                            tr("Preview ပေါ်မှာ ကိုယ်တိုင် ဆွဲချထားသည့် နေရာတွင် ရပ်နေမည်", "Stays fixed where you drag it")
                        },
                        checked = wm.logoMoving,
                        onCheckedChange = { moving ->
                            onUpdateConfig(config.copy(watermark = wm.copy(logoMoving = moving)))
                        },
                    )
                    SliderLabeled(
                        label = tr("လိုဂို အကြည်အထူ (Opacity)", "Logo opacity"),
                        valueText = "${(wm.logoOpacity * 100).roundToInt()}%",
                        value = wm.logoOpacity,
                        range = 0.15f..1.0f,
                    ) {
                        onUpdateConfig(config.copy(watermark = wm.copy(logoOpacity = it)))
                    }
                    AnimatedVisibility(visible = wm.logoMoving) {
                        SliderLabeled(
                            label = tr("လိုဂို အမြန်နှုန်း (Speed)", "Logo speed"),
                            valueText = "${(wm.logoSpeed * 100).roundToInt()}%",
                            value = wm.logoSpeed,
                            range = 0.05f..1.0f,
                        ) {
                            onUpdateConfig(config.copy(watermark = wm.copy(logoSpeed = it)))
                        }
                    }
                    SliderLabeled(
                        label = tr("လိုဂို အရွယ်အစား (Size)", "Logo size"),
                        valueText = "${(wm.logoSizeScale * 100).roundToInt()}%",
                        value = wm.logoSizeScale,
                        range = 0.4f..2.0f,
                    ) {
                        onUpdateConfig(config.copy(watermark = wm.copy(logoSizeScale = it)))
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        logoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                    .testTag("watermarks_replace_logo_button"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (config.watermarkLogos.isEmpty()) {
                            tr("လိုဂိုပုံ ရွေးရန်", "Pick Logo Image")
                        } else {
                            tr("လိုဂိုပုံ အစားထိုးရန်", "Replace Logo Image")
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                    )
                }
            }
            if (config.watermarkLogos.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmberSoft,
                    border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onUpdateConfig(
                                config.copy(
                                    photoOverlays = config.photoOverlays.filterNot { it.isWatermarkLogo },
                                    watermark = wm.copy(logoEnabled = false),
                                )
                            )
                        }
                        .testTag("watermarks_remove_logo_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = EmberRed, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (config.watermarkLogos.size == 1) {
                                tr("လိုဂို Watermark ဖျက်ရန်", "Remove Logo Watermark")
                            } else {
                                tr("လိုဂို Watermark ဖျက်ရန် (${config.watermarkLogos.size})", "Remove Logo Watermarks (${config.watermarkLogos.size})")
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = EmberRed,
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            EmberGradientButton(text = tr("ပြီးပါပြီ", "Done"), onClick = onDismiss)
        }
    }
}

@Composable
private fun PanelHeaderWithReset(title: String, onReset: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Text(
            text = "RESET",
            style = MaterialTheme.typography.labelMedium,
            color = EmberRed,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onReset)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun StepperSlider(value: Float, range: ClosedFloatingPointRange<Float>, step: Float, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange((value - step).coerceIn(range.start, range.endInclusive)) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Remove, contentDescription = "Decrease", tint = TextPrimary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, colors = emberSliderColors(), modifier = Modifier.weight(1f))
        IconButton(onClick = { onChange((value + step).coerceIn(range.start, range.endInclusive)) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Add, contentDescription = "Increase", tint = TextPrimary)
        }
    }
}

@Composable
private fun SliderLabeled(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = EmberRed)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, colors = emberSliderColors())
    }
}

@Composable
private fun SwitchSettingRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextPrimary,
                checkedTrackColor = EmberRed,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = CardSurfaceElevated,
            ),
        )
    }
}

@Composable
private fun ColorSwatchRow(selectedArgb: Long, onSelect: (Long) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        STUDIO_COLOR_SWATCHES.forEach { argb ->
            val selected = argb == selectedArgb
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(argb) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(if (selected) 2.5.dp else 1.dp, if (selected) EmberRed else SubtleBorder, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun emberSliderColors() = SliderDefaults.colors(
    thumbColor = EmberRed,
    activeTrackColor = EmberRed,
    inactiveTrackColor = CardSurfaceElevated,
)

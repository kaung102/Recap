package com.example.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.StoryEvaluationResult
import com.example.data.remote.StoryPickerPresets
import com.example.data.remote.StoryRecommendation
import com.example.data.remote.StoryVerdict
import com.example.ui.StoryPickerUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.ErrorBanner
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ErrorCrimsonBg
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberBg

@Composable
fun StoryPickerScreen(
    uiState: StoryPickerUiState,
    hasGeminiKey: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectTab: (Int) -> Unit,
    onUpdateUrlInput: (String) -> Unit,
    onEvaluateLink: () -> Unit,
    onSendLinkToDownloader: (String) -> Unit,
    onSelectGenre: (String) -> Unit,
    onUpdateCustomGenreQuery: (String) -> Unit,
    onSearchStories: () -> Unit,
    onClearError: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("ဇာတ်လမ်းရွေး Mode", "Story Picker Mode"),
                onBack = onBack,
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Key warning banner if no Gemini key
                if (!hasGeminiKey) {
                    item {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(onClick = onOpenSettings)
                                .testTag("story_picker_missing_key_banner"),
                            shape = RoundedCornerShape(14.dp),
                            color = WarningAmberBg,
                            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.Warning, contentDescription = null, tint = WarningAmber)
                                Text(
                                    text = tr(
                                        "Settings ထဲမှာ GEMINI_API_KEY အရင်ထည့်ပေးပါ (နှိပ်ပြီး သွားရန်)",
                                        "Add GEMINI_API_KEY in Settings first (tap to open)",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                // Segmented Mode Tabs: Link Evaluator vs Story Finder
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = CardSurface,
                        border = BorderStroke(1.dp, SubtleBorder),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StoryPickerTabButton(
                                icon = Icons.Rounded.Link,
                                label = tr("Link စစ်ဆေး", "Evaluate Link"),
                                selected = uiState.selectedTab == 0,
                                onClick = { onSelectTab(0) },
                                modifier = Modifier.weight(1f),
                                testTag = "story_tab_evaluate",
                            )
                            StoryPickerTabButton(
                                icon = Icons.Rounded.Explore,
                                label = tr("ဇာတ်လမ်းရှာ", "Find Stories"),
                                selected = uiState.selectedTab == 1,
                                onClick = { onSelectTab(1) },
                                modifier = Modifier.weight(1f),
                                testTag = "story_tab_finder",
                            )
                        }
                    }
                }

                uiState.errorMessage?.let { err ->
                    item {
                        ErrorBanner(message = err, onDismiss = onClearError)
                    }
                }

                if (uiState.selectedTab == 0) {
                    // TAB 0: LINK EVALUATOR
                    item {
                        DarkStudioCard {
                            Text(
                                text = tr("Link ထည့်ပြီး စိတ်ဝင်စားမလား စစ်မယ်", "Paste Any Video Link to Evaluate"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tr(
                                    "YouTube / TikTok / Bilibili / FB / IG / Telegram ဘယ် Link ပဲထည့်ထည့် မြန်မာ Recap လုပ်ရင် လူကြည့်ချင်မလား AI နဲ့ စစ်ဆေးပေးပါမယ်။",
                                    "Paste any link to check Burmese recap appeal, hook potential, strengths, risks, and title ideas.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = uiState.urlInput,
                                onValueChange = onUpdateUrlInput,
                                placeholder = {
                                    Text(tr("Link (သို့) Bilibili Share စာသား ကူးထည့်ပါ", "Paste video link or share text"), color = TextMuted)
                                },
                                singleLine = true,
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                            if (!pasted.isNullOrBlank()) onUpdateUrlInput(pasted)
                                        },
                                        modifier = Modifier.testTag("story_paste_link_btn"),
                                    ) {
                                        Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste link", tint = EmberRed)
                                    }
                                },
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
                                    .testTag("story_url_input"),
                            )
                            Spacer(Modifier.height(12.dp))
                            if (uiState.isEvaluating) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(CardSurfaceElevated),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    CircularProgressIndicator(
                                        color = EmberRed,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        tr("ဇာတ်လမ်း စစ်ဆေးနေပါတယ်...", "Evaluating story appeal..."),
                                        color = TextPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                            } else {
                                EmberGradientButton(
                                    text = tr("ကြည့်ချင်လား စစ်ဆေးမယ်", "Evaluate Recap Appeal"),
                                    icon = Icons.Rounded.AutoAwesome,
                                    onClick = onEvaluateLink,
                                    enabled = uiState.urlInput.isNotBlank() && hasGeminiKey,
                                    testTag = "story_evaluate_button",
                                )
                            }
                        }
                    }

                    uiState.evaluation?.let { eval ->
                        item {
                            StoryEvaluationCard(
                                eval = eval,
                                onDownloadClick = { onSendLinkToDownloader(eval.url) },
                            )
                        }
                    }
                } else {
                    // TAB 1: STORY FINDER BY GENRE
                    item {
                        DarkStudioCard {
                            Text(
                                text = tr("အမျိုးအစားအလိုက် ဇာတ်လမ်းရှာမယ်", "Find Stories by Genre"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tr(
                                    "System ကားဆို System ၊ နတ်ဘုရားဆို နတ်ဘုရား — လူကြိုက်များပြီး Recap လုပ်လို့ကောင်းမယ့် ဇာတ်ကားအစစ်တွေ ရှာပေးပါမယ်။",
                                    "Pick a genre or type your own (e.g. System, Gods, Cultivation) to discover top recap ideas.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StoryPickerPresets.genres.forEach { preset ->
                                    val selected = preset.id == uiState.selectedGenreId
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectGenre(preset.id) },
                                        label = {
                                            Text(
                                                text = tr(preset.labelMm, preset.labelEn),
                                                maxLines = 1,
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = EmberRed.copy(alpha = 0.22f),
                                            selectedLabelColor = TextPrimary,
                                            containerColor = CardSurfaceElevated,
                                            labelColor = TextSecondary,
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = SubtleBorder,
                                            selectedBorderColor = EmberRed,
                                        ),
                                        modifier = Modifier.testTag("story_genre_${preset.id}"),
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = uiState.customGenreQuery,
                                onValueChange = onUpdateCustomGenreQuery,
                                placeholder = {
                                    Text(
                                        tr("ကိုယ်တိုင်ရိုက်ရှာရန် (ဥပမာ - System ကား / နတ်ဘုရား)", "Custom keyword (e.g. overpowered system donghua)"),
                                        color = TextMuted,
                                    )
                                },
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
                                    .testTag("story_custom_query_input"),
                            )
                            Spacer(Modifier.height(12.dp))
                            if (uiState.isSearching) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(CardSurfaceElevated),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    CircularProgressIndicator(
                                        color = EmberRed,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        tr("ဇာတ်လမ်းများ ရှာဖွေနေပါတယ်...", "Finding top stories..."),
                                        color = TextPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                            } else {
                                EmberGradientButton(
                                    text = tr("ဇာတ်လမ်း ရှာမယ်", "Find Top Stories"),
                                    icon = Icons.Rounded.Search,
                                    onClick = onSearchStories,
                                    enabled = hasGeminiKey,
                                    testTag = "story_search_button",
                                )
                            }
                        }
                    }

                    items(uiState.recommendations, key = { it.title + it.searchQuery }) { rec ->
                        StoryRecommendationCard(
                            item = rec,
                            onOpenYoutube = { uriHandler.openUri(rec.youtubeSearchUrl) },
                            onOpenBilibili = { uriHandler.openUri(rec.bilibiliSearchUrl) },
                        )
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun StoryPickerTabButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String,
) {
    Surface(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(11.dp),
        color = if (selected) EmberRed else Color.Transparent,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) Color.White else TextSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Color.White else TextSecondary,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoryEvaluationCard(
    eval: StoryEvaluationResult,
    onDownloadClick: () -> Unit,
) {
    val accent = when (eval.verdict) {
        StoryVerdict.MUST_RECAP -> SuccessGreen
        StoryVerdict.MAYBE -> WarningAmber
        StoryVerdict.SKIP -> ErrorCrimson
    }
    val bgTint = when (eval.verdict) {
        StoryVerdict.MUST_RECAP -> SuccessGreenBg
        StoryVerdict.MAYBE -> WarningAmberBg
        StoryVerdict.SKIP -> ErrorCrimsonBg
    }

    DarkStudioCard(borderColor = accent.copy(alpha = 0.5f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = bgTint,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = when (eval.verdict) {
                            StoryVerdict.MUST_RECAP -> Icons.Rounded.ThumbUp
                            StoryVerdict.MAYBE -> Icons.Rounded.Warning
                            StoryVerdict.SKIP -> Icons.Rounded.ThumbDown
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = tr(eval.verdict.labelMm, eval.verdict.labelEn),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                    )
                }
            }
            Text(
                text = "${eval.score}/100",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = accent,
            )
        }

        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { eval.score / 100f },
            color = accent,
            trackColor = CardSurfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50)),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = eval.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                append(eval.platform)
                if (eval.durationSec > 0) append(" • ${eval.durationSec / 60}m ${eval.durationSec % 60}s")
            },
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
        )

        if (eval.detectedGenres.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                eval.detectedGenres.forEach { g ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, SubtleBorder),
                    ) {
                        Text(
                            text = g,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        if (eval.summaryMm.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(eval.summaryMm, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        }

        if (eval.hookPotentialMm.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Hook ဆွဲဆောင်အား", "Hook Potential"),
                style = MaterialTheme.typography.labelMedium,
                color = EmberRed,
                fontWeight = FontWeight.Bold,
            )
            Text(eval.hookPotentialMm, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }

        if (eval.whyWatch.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                tr("လူကြည့်ချင်မည့် အချက်များ", "Why Viewers Will Watch"),
                style = MaterialTheme.typography.labelMedium,
                color = SuccessGreen,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            eval.whyWatch.forEach { line ->
                Row(
                    modifier = Modifier.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(15.dp).padding(top = 2.dp))
                    Text(line, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                }
            }
        }

        if (eval.whySkip.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                tr("သတိထားစရာ / အားနည်းချက်", "Risks / Weaknesses"),
                style = MaterialTheme.typography.labelMedium,
                color = WarningAmber,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            eval.whySkip.forEach { line ->
                Text("• $line", style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.padding(vertical = 1.dp))
            }
        }

        if (eval.recapAngleMm.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        tr("Recap ပြန်ပြောသင့်သည့် ရှုထောင့်", "Recommended Recap Angle"),
                        style = MaterialTheme.typography.labelMedium,
                        color = EmberRed,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(eval.recapAngleMm, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                }
            }
        }

        if (eval.suggestedTitlesMm.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                tr("အကြံပြု မြန်မာ ခေါင်းစဉ်များ", "Suggested Burmese Titles"),
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            eval.suggestedTitlesMm.forEachIndexed { idx, title ->
                Text("${idx + 1}. $title", style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.padding(vertical = 1.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        EmberGradientButton(
            text = tr("ဒီ Link ကို ဒေါင်းလုဒ်ဆွဲမယ်", "Send to Video Downloader"),
            icon = Icons.Rounded.Download,
            onClick = onDownloadClick,
            testTag = "story_send_to_downloader_btn",
        )
    }
}

@Composable
private fun StoryRecommendationCard(
    item: StoryRecommendation,
    onOpenYoutube: () -> Unit,
    onOpenBilibili: () -> Unit,
) {
    DarkStudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.burmeseTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Text(
                    text = "${item.title} • ${item.formatType}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = SuccessGreenBg,
                border = BorderStroke(1.dp, SuccessGreenBorder),
            ) {
                Text(
                    text = "${item.interestScore}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = SuccessGreen,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = CardSurfaceElevated,
        ) {
            Text(
                text = item.genre,
                style = MaterialTheme.typography.labelSmall,
                color = EmberRed,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

        if (item.synopsisMm.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(item.synopsisMm, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
        }
        if (item.whyPopularMm.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = tr("လူကြိုက်များရတဲ့ အကြောင်း: ", "Why popular: ") + item.whyPopularMm,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenYoutube)
                    .testTag("story_open_youtube_btn"),
                shape = RoundedCornerShape(12.dp),
                color = EmberRed.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.5f)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = EmberRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("YouTube ရှာ", "YouTube"), style = MaterialTheme.typography.labelLarge, color = EmberRed)
                }
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenBilibili)
                    .testTag("story_open_bilibili_btn"),
                shape = RoundedCornerShape(12.dp),
                color = CardSurfaceElevated,
                border = BorderStroke(1.dp, SubtleBorder),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Bilibili ရှာ", "Bilibili"), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                }
            }
        }
    }
}

package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ApiKeySettings
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.WarningBanner
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurface
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberDeep
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun HomeHubScreen(
    projectCount: Int,
    settings: ApiKeySettings,
    onCreateDubbing: () -> Unit,
    onOpenBilibili: () -> Unit,
    onOpenEpisodeMaker: () -> Unit,
    onOpenThumbnailMaker: () -> Unit,
    onOpenCombineClips: () -> Unit,
    onOpenSubtitleMode: () -> Unit,
    onOpenHookMaker: () -> Unit = {},
    onOpenStoryboard: () -> Unit = {},
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var fabExpanded by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.linearGradient(listOf(EmberRed, EmberDeep))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MovieCreation,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recap Studio",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary,
                    )
                    Text(
                        text = tr("မြန်မာ AI အသံသွင်းနှင့် ဗီဒီယိုတည်းဖြတ်ကိရိယာ", "AI Dubbing & Video Recap Studio"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                IconButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.testTag("home_history_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = tr("မှတ်တမ်း", "History"),
                        tint = TextPrimary,
                    )
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("home_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = tr("ဆက်တင်များ", "Settings"),
                        tint = TextPrimary,
                    )
                }
            }
        },
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.navigationBarsPadding(),
            ) {
                AnimatedVisibility(
                    visible = fabExpanded,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = CardSurfaceElevated,
                        border = BorderStroke(1.dp, SubtleBorder),
                        shadowElevation = 10.dp,
                        modifier = Modifier.padding(bottom = 12.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(190.dp)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FabMenuItem(
                                icon = Icons.Rounded.History,
                                label = "${tr("မှတ်တမ်း", "History")} ($projectCount)",
                                onClick = {
                                    fabExpanded = false
                                    onOpenHistory()
                                },
                                testTag = "fab_menu_history",
                            )
                            FabMenuItem(
                                icon = Icons.Rounded.Settings,
                                label = tr("ဆက်တင်နှင့် Keys", "Settings & Keys"),
                                onClick = {
                                    fabExpanded = false
                                    onOpenSettings()
                                },
                                testTag = "fab_menu_settings",
                            )
                        }
                    }
                }

                FloatingActionButton(
                    onClick = { fabExpanded = !fabExpanded },
                    containerColor = EmberRed,
                    contentColor = TextPrimary,
                    shape = CircleShape,
                    modifier = Modifier.testTag("home_fab_menu"),
                ) {
                    Icon(
                        imageVector = if (fabExpanded) Icons.Rounded.Close else Icons.Rounded.Menu,
                        contentDescription = "Quick Menu",
                    )
                }
            }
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!settings.hasAssemblyAiKey || !settings.hasGeminiKey) {
                    item {
                        val missing = buildList {
                            if (!settings.hasAssemblyAiKey) add("AssemblyAI")
                            if (!settings.hasGeminiKey) add("Gemini")
                        }.joinToString(" & ")
                        WarningBanner(
                            message = tr(
                                "$missing API key မထည့်ရသေးပါ။ Step 2 နဲ့ Step 3 အတွက် ဆက်တင်မှာ ထည့်ပေးပါ။",
                                "$missing API key is missing. Add it in Settings for Step 2 and Step 3.",
                            ),
                            actionLabel = tr("ထည့်ရန်", "Add Key"),
                            onAction = onOpenSettings,
                        )
                    }
                }

                // Studio Highlights Card
                item {
                    DarkStudioCard(
                        containerColor = CardSurfaceElevated,
                        borderColor = EmberRed.copy(alpha = 0.28f),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(EmberSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = EmberRed,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("Nara Mini v1 + ဖုန်းတွင်း GL Render", "Nara Mini v1 + On-Device GL Render"),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr("အခမဲ့ မြန်မာအသံ • မြန်ဆန်သော ဗီဒီယိုထုတ်လုပ်မှု", "Kokoro ONNX Burmese Voice • Fast Export"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }

                // Hero Pill 1: Create Dubbing
                item {
                    HeroActionBanner(
                        icon = Icons.Rounded.GraphicEq,
                        title = tr("အသံသွင်း ဗီဒီယိုလုပ်မည်", "Create Dubbing"),
                        subtitle = tr("ဇာတ်ကားရှည်များကို မြန်မာ Recap ပြုလုပ်ရန်", "Turn long videos into Burmese recaps"),
                        onClick = onCreateDubbing,
                        testTag = "hub_create_dubbing",
                    )
                }

                // Hero Pill 2: Universal Video Downloader (YouTube, TikTok, Bilibili, etc.)
                item {
                    HeroActionBanner(
                        icon = Icons.Rounded.Download,
                        title = tr("ဗီဒီယို ဒေါင်းလုဒ် (Link အားလုံး)", "Video Downloader (All Links)"),
                        subtitle = tr("YouTube · TikTok · Telegram · Bilibili · FB · IG · MP4", "Download YouTube, TikTok, Telegram, Bilibili & more"),
                        onClick = onOpenBilibili,
                        testTag = "hub_bilibili_downloader",
                    )
                }

                // Hero Pill 3: Hook Trailer Mode (5-minute teaser from recap video)
                item {
                    HeroActionBanner(
                        icon = Icons.Rounded.MovieFilter,
                        title = tr("Hook Mode · ၅ မိနစ် Trailer", "Hook Mode · 5m Teaser"),
                        subtitle = tr("ပြီးသား Recap ထဲက အhookဆုံးအပိုင်းများ ရွေးထုတ်ရန်", "AI-cut thrilling trailer from your recap video"),
                        onClick = onOpenHookMaker,
                        testTag = "hub_hook_maker",
                    )
                }

                // Storyboard Recap (Original/Licensed Visuals — Copyright-Safe Workflow)
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onOpenStoryboard)
                            .testTag("hub_storyboard_recap"),
                        shape = RoundedCornerShape(18.dp),
                        color = SuccessGreen.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SuccessGreen.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VerifiedUser,
                                    contentDescription = null,
                                    tint = SuccessGreen,
                                    modifier = Modifier.size(23.dp),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tr("Storyboard Recap · မူပိုင်ခွင့်ကင်း", "Storyboard Recap · Original Visuals"),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = tr(
                                        "ကိုယ်ပိုင်/AI ပုံရိပ် + မြန်မာအသံသွင်း Slideshow Video",
                                        "Own or AI artwork synced to your Burmese narration",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = SuccessGreen,
                            )
                        }
                    }
                }

                // 2x2 Grid Row 1: Episode Maker & Thumbnail Maker
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ToolGridCard(
                            icon = Icons.Rounded.ContentCut,
                            title = tr("အပိုင်းခွဲရန်", "Episode Maker"),
                            subtitle = tr("အပိုင်းလိုက် ဖြတ်ရန်", "Split into parts"),
                            isNew = false,
                            onClick = onOpenEpisodeMaker,
                            modifier = Modifier.weight(1f),
                            testTag = "hub_episode_maker",
                        )
                        ToolGridCard(
                            icon = Icons.Rounded.Image,
                            title = tr("Thumbnail လုပ်ရန်", "Thumbnail Maker"),
                            subtitle = tr("ကာဗာပုံ ဖန်တီးရန်", "Create cover art"),
                            isNew = false,
                            onClick = onOpenThumbnailMaker,
                            modifier = Modifier.weight(1f),
                            testTag = "hub_thumbnail_maker",
                        )
                    }
                }

                // 2x2 Grid Row 2: Combine Clips & Subtitle Mode
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ToolGridCard(
                            icon = Icons.Rounded.VideoLibrary,
                            title = tr("ဗီဒီယိုဆက်ရန်", "Combine Clips"),
                            subtitle = tr("ကလစ်များ ပေါင်းရန်", "Join clips fast"),
                            isNew = true,
                            onClick = onOpenCombineClips,
                            modifier = Modifier.weight(1f),
                            testTag = "hub_combine_clips",
                        )
                        ToolGridCard(
                            icon = Icons.Rounded.ClosedCaption,
                            title = tr("စာတန်းထိုးရန်", "Subtitle Mode"),
                            subtitle = tr("စာတန်းသီးသန့် ထိုးရန်", "Burn subtitles only"),
                            isNew = true,
                            onClick = onOpenSubtitleMode,
                            modifier = Modifier.weight(1f),
                            testTag = "hub_subtitle_mode",
                        )
                    }
                }

                // Footer badge matching screenshot
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = SuccessGreen,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tr("သင့်ဖုန်းထဲတွင်သာ အလုပ်လုပ်သည်", "Processed on your device"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroActionBanner(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(EmberRed, EmberDeep)))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 16.dp)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(TextPrimary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextPrimary.copy(alpha = 0.86f),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = TextPrimary,
            )
        }
    }
}

@Composable
private fun ToolGridCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    isNew: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(modifier = modifier) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(onClick = onClick)
                .testTag(testTag),
            shape = shape,
            color = CardSurface,
            border = BorderStroke(1.dp, SubtleBorder),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(EmberSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = EmberRed,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (isNew) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 8.dp),
                shape = RoundedCornerShape(50),
                color = EmberRed,
            ) {
                Text(
                    text = "NEW",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun FabMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = EmberRed,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = TextPrimary,
        )
    }
}

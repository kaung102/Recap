package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import com.example.data.local.APP_LANG_ENGLISH
import com.example.data.local.APP_LANG_MYANMAR
import com.example.data.local.ApiKeySettings
import com.example.data.remote.GeminiKeyPool
import com.example.data.remote.GeminiKeyStatus
import com.example.media.VideoMetadataHelper
import com.example.tts.VoiceProfile
import com.example.ui.KeyTestState
import com.example.ui.VoiceOverUiState
import com.example.ui.components.DarkStudioCard
import com.example.ui.components.EmberGradientButton
import com.example.ui.components.SegmentedToggle
import com.example.ui.components.SuccessStatusPill
import com.example.ui.components.TopStudioBar
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: ApiKeySettings,
    keyTestState: KeyTestState,
    voiceOverState: VoiceOverUiState,
    onBack: () -> Unit,
    onChangeAppLanguage: (String) -> Unit,
    onSaveKeys: (assemblyKey: String, geminiKeysRaw: String) -> Unit,
    onAddGeminiKeys: (String) -> Unit = {},
    onRemoveGeminiKey: (String) -> Unit = {},
    onTestAssemblyKey: (String) -> Unit,
    onTestGeminiKey: (String) -> Unit,
    onDownloadVoice: (VoiceProfile) -> Unit,
    onCancelDownloadVoice: () -> Unit = {},
    onDeleteVoice: (String) -> Unit,
    onUpdateFinalVoiceSpeed: (Float) -> Unit,
    onToggleSteadyPace: (Boolean) -> Unit,
    onToggleNormalizeLoudness: (Boolean) -> Unit,
) {
    var assemblyInput by remember { mutableStateOf(settings.assemblyAiApiKey) }
    var geminiInput by remember { mutableStateOf("") }
    var showAssembly by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }
    var finalSpeed by remember { mutableFloatStateOf(settings.renderVoiceSpeed) }

    LaunchedEffect(settings.assemblyAiApiKey, settings.renderVoiceSpeed) {
        if (assemblyInput.isEmpty() && settings.assemblyAiApiKey.isNotEmpty()) {
            assemblyInput = settings.assemblyAiApiKey
        }
        finalSpeed = settings.renderVoiceSpeed
    }

    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopStudioBar(
                title = tr("ဆက်တင်နှင့် API Keys", "Settings & API Keys"),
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
                item {
                    DarkStudioCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = EmberRed)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = tr("အက်ပ် ဘာသာစကား", "App Language"),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tr(
                                "မြန်မာ ရွေးလျှင် အက်ပ်တစ်ခုလုံး မြန်မာစာဖြင့် ပြမည်။ English ရွေးလျှင် အင်္ဂလိပ်စာဖြင့် ပြမည်။",
                                "Switch the entire app between 100% Burmese and 100% English instantly.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        SegmentedToggle(
                            options = listOf("မြန်မာ", "English"),
                            selectedIndex = if (settings.isBurmese) 0 else 1,
                            onSelect = { idx ->
                                onChangeAppLanguage(if (idx == 0) APP_LANG_MYANMAR else APP_LANG_ENGLISH)
                            },
                            testTagPrefix = "app_lang_toggle",
                        )
                    }
                }

                item {
                    DarkStudioCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = EmberRed)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = tr("API Keys (စက်ထဲတွင်သာ သိမ်းထားသည်)", "API Keys (Stored on device)"),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tr(
                                "API Key များကို သင့်ဖုန်းထဲက DataStore တွင်သာ သိမ်းထားပြီး AssemblyAI သို့မဟုတ် Gemini ခေါ်ဆိုချိန်တွင်သာ အသုံးပြုပါသည်။",
                                "API keys are saved only in local DataStore on your phone and sent only when calling AssemblyAI or Gemini.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(16.dp))

                        // AssemblyAI Key
                        Text(
                            text = "STEP 2 • ASSEMBLYAI_API_KEY",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = assemblyInput,
                            onValueChange = {
                                assemblyInput = it
                                savedBanner = false
                            },
                            placeholder = { Text("Paste AssemblyAI API key", color = TextMuted) },
                            singleLine = true,
                            visualTransformation = if (showAssembly) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(
                                    onClick = { showAssembly = !showAssembly },
                                    modifier = Modifier.testTag("toggle_assembly_visibility"),
                                ) {
                                    Icon(
                                        imageVector = if (showAssembly) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle AssemblyAI key visibility",
                                        tint = TextSecondary,
                                    )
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
                                .testTag("assembly_key_input"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !keyTestState.assemblyTesting) {
                                        onTestAssemblyKey(assemblyInput)
                                    }
                                    .testTag("test_assembly_key_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (keyTestState.assemblyTesting) {
                                        CircularProgressIndicator(
                                            color = EmberRed,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = tr("AssemblyAI Key စစ်ရန်", "Test AssemblyAI Key"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                    )
                                }
                            }
                            keyTestState.assemblyResult?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (keyTestState.assemblySuccess == true) SuccessGreen else ErrorCrimson,
                                    modifier = Modifier.padding(start = 10.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        // Gemini Multi-Key Pool (up to 100 keys with automatic failover)
                        val savedKeys = settings.geminiApiKeys
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "STEP 3 • GEMINI_API_KEY POOL",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, if (savedKeys.isNotEmpty()) SuccessGreenBorder else SubtleBorder),
                            ) {
                                Text(
                                    text = "${savedKeys.size} / ${GeminiKeyPool.MAX_KEYS} keys",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (savedKeys.isNotEmpty()) SuccessGreen else TextMuted,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = tr(
                                "Key အများဆုံး ၁၀၀ ထိ ထည့်ထားနိုင်ပါတယ်။ Key တစ်ခု limit ကုန်သွားတာနဲ့ နောက် Key ကို အလိုအလျောက် ပြောင်းသုံးပေးပါတယ်။",
                                "Add up to 100 keys (paste one or multiple lines/commas). Automatically rotates when any key hits daily quota.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = geminiInput,
                            onValueChange = {
                                geminiInput = it
                                savedBanner = false
                            },
                            placeholder = {
                                Text(
                                    tr("AIza... Key ၁ ခု သို့မဟုတ် အများကြီး ကူးထည့်ပါ (အများဆုံး ၁၀၀)", "Paste 1 or up to 100 AIza... keys (newline or comma separated)"),
                                    color = TextMuted,
                                )
                            },
                            minLines = 2,
                            maxLines = 5,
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
                                .testTag("gemini_key_input"),
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = EmberRed.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = geminiInput.isNotBlank() && savedKeys.size < GeminiKeyPool.MAX_KEYS) {
                                        onAddGeminiKeys(geminiInput)
                                        geminiInput = ""
                                        savedBanner = true
                                    }
                                    .testTag("add_gemini_keys_button"),
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = tr("Key ထည့်မည်", "Add Key(s)"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CardSurfaceElevated,
                                border = BorderStroke(1.dp, SubtleBorder),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !keyTestState.geminiTesting && (savedKeys.isNotEmpty() || geminiInput.isNotBlank())) {
                                        onTestGeminiKey(geminiInput)
                                    }
                                    .testTag("test_gemini_key_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (keyTestState.geminiTesting) {
                                        CircularProgressIndicator(
                                            color = EmberRed,
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(
                                        text = tr("အားလုံး စစ်မည်", "Test All Keys"),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextPrimary,
                                    )
                                }
                            }
                        }
                        keyTestState.geminiResult?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (keyTestState.geminiSuccess == true) SuccessGreen else ErrorCrimson,
                            )
                        }

                        if (savedKeys.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                savedKeys.forEachIndexed { idx, key ->
                                    val status = keyTestState.geminiKeyStatuses[key]
                                        ?: GeminiKeyPool.statusFor(key)
                                    val badgeText = when (status) {
                                        GeminiKeyStatus.READY -> tr("အဆင်သင့်", "Ready")
                                        GeminiKeyStatus.RATE_LIMITED -> tr("Limit ပြည့်", "Limit")
                                        GeminiKeyStatus.INVALID -> tr("မမှန်", "Invalid")
                                    }
                                    val badgeColor = when (status) {
                                        GeminiKeyStatus.READY -> SuccessGreen
                                        GeminiKeyStatus.RATE_LIMITED -> EmberRed
                                        GeminiKeyStatus.INVALID -> ErrorCrimson
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = ObsidianBg,
                                        border = BorderStroke(1.dp, SubtleBorder),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "#${idx + 1}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = TextMuted,
                                                modifier = Modifier.width(28.dp),
                                            )
                                            Text(
                                                text = GeminiKeyPool.maskKey(key),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = TextPrimary,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = badgeColor.copy(alpha = 0.16f),
                                            ) {
                                                Text(
                                                    text = badgeText,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = badgeColor,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                )
                                            }
                                            IconButton(
                                                onClick = { onRemoveGeminiKey(key) },
                                                modifier = Modifier.testTag("delete_gemini_key_$idx"),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "Remove Gemini key ${idx + 1}",
                                                    tint = TextSecondary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        EmberGradientButton(
                            text = tr("API Keys သိမ်းရန်", "Save API Keys"),
                            icon = Icons.Rounded.Save,
                            onClick = {
                                val mergedRaw = GeminiKeyPool.encodeKeys(
                                    GeminiKeyPool.mergeKeys(settings.geminiApiKeys, geminiInput)
                                )
                                onSaveKeys(assemblyInput, mergedRaw)
                                geminiInput = ""
                                savedBanner = true
                            },
                            testTag = "save_api_keys_button",
                        )

                        if (savedBanner) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SuccessGreenBg,
                                border = BorderStroke(1.dp, SuccessGreenBorder),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessGreen)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = tr("API key များကို သိမ်းပြီးပါပြီ။", "API keys saved."),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = SuccessGreen,
                                    )
                                }
                            }
                        }
                    }
                }

                // Voice Speed & Background Processing Card
                item {
                    DarkStudioCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = EmberRed)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = tr("အသံအမြန်နှုန်းနှင့် နောက်ခံလုပ်ဆောင်မှု", "Voice Speed & Background"),
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tr(
                                "အသံဖိုင်များကို 1.0x ပုံမှန်နှုန်းဖြင့် ထုတ်ပေးပါသည်။ အသံထုတ်ပြီးမှ နောက်ဆုံးအမြန်နှုန်းကို အောက်တွင် သို့မဟုတ် အဆင့် ၅ Render တွင် ညှိနိုင်ပါသည်။",
                                "Voice clips are generated at 1.0x natural pace. Adjust final playback speed below or inside Step 5 Render.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("နောက်ဆုံး အသံအမြန်နှုန်း", "Final voice speed"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = String.format(Locale.US, "%.2fx", finalSpeed),
                                style = MaterialTheme.typography.labelLarge,
                                color = EmberRed,
                            )
                            TextButton(
                                onClick = {
                                    finalSpeed = 1.0f
                                    onUpdateFinalVoiceSpeed(1.0f)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_reset_voice_speed_button"),
                            ) {
                                Text(tr("1.00x ပြန်ထား", "Reset 1.00x"), color = TextSecondary)
                            }
                        }
                        Slider(
                            value = finalSpeed,
                            onValueChange = { finalSpeed = it },
                            onValueChangeFinished = { onUpdateFinalVoiceSpeed(finalSpeed) },
                            valueRange = 0.75f..1.45f,
                            colors = SliderDefaults.colors(
                                thumbColor = EmberRed,
                                activeTrackColor = EmberRed,
                                inactiveTrackColor = CardSurfaceElevated,
                            ),
                            modifier = Modifier.testTag("settings_final_voice_speed_slider"),
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = tr("VoxCPM2 အမြန်နှုန်းငြိမ်ထား (1.0x)", "VoxCPM2 Steady Pace Lock (1.0x)"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "အသံတစ်ကြောင်းနှင့်တစ်ကြောင်း မြန်လိုက်နှေးလိုက် မဖြစ်အောင် ထိန်းပေးသည်။",
                                        "Prevents fast/slow jumps between cloned voice lines.",
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                )
                            }
                            Switch(
                                checked = settings.voxCpmSteadyPace,
                                onCheckedChange = onToggleSteadyPace,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TextPrimary,
                                    checkedTrackColor = EmberRed,
                                ),
                                modifier = Modifier.testTag("settings_steady_pace_switch"),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = tr("အသံအတိုးအကျယ် အလိုအလျောက်ညှိ", "Auto-Level Voice Volume"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                )
                                Text(
                                    text = tr(
                                        "စာကြောင်းတိုင်းနှင့် Render ထုတ်ချိန်တွင် အသံအား တညီတည်းဖြစ်အောင် ညှိပေးသည်။",
                                        "Normalizes loudness evenly across every line & on Render.",
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                )
                            }
                            Switch(
                                checked = settings.normalizeVoiceLoudness,
                                onCheckedChange = onToggleNormalizeLoudness,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = TextPrimary,
                                    checkedTrackColor = EmberRed,
                                ),
                                modifier = Modifier.testTag("settings_normalize_loudness_switch"),
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        val ctx = LocalContext.current
                        val pm = remember(ctx) { ctx.getSystemService(Context.POWER_SERVICE) as PowerManager }
                        val isBatteryUnrestricted = remember(ctx) {
                            runCatching { pm.isIgnoringBatteryOptimizations(ctx.packageName) }.getOrDefault(false)
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ObsidianBg,
                            border = BorderStroke(1.dp, if (isBatteryUnrestricted) SuccessGreenBorder else SubtleBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BatteryChargingFull,
                                        contentDescription = null,
                                        tint = if (isBatteryUnrestricted) SuccessGreen else EmberRed,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = if (isBatteryUnrestricted) {
                                            tr("စခရင်ပိတ်ထားလည်း ဆက်လုပ်ခွင့် ဖွင့်ပြီးပါပြီ", "Background Unrestricted Enabled")
                                        } else {
                                            tr("စခရင်ပိတ်လည်း အလုပ်မရပ်စေရန်", "Keep Running With Screen Off")
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isBatteryUnrestricted) SuccessGreen else TextPrimary,
                                    )
                                }
                                Text(
                                    text = tr(
                                        "အသံဖိုင်ဒေါင်းလုဒ်၊ စာဖော်၊ ဘာသာပြန်၊ အသံသွင်း၊ Video ခွဲ/ဆက် နှင့် Render လုပ်နေချိန်တွင် ဖန်သားပိတ်ထားသော်လည်း ဆက်လုပ်နေစေရန် Battery Unrestricted ကို ဖွင့်ထားပေးပါ။",
                                        "Allow unrestricted battery so downloads, transcription, translation, voiceover, video split/combine, and rendering never pause when your screen turns off.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                                if (!isBatteryUnrestricted) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                ctx.startActivity(
                                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, EmberRed.copy(alpha = 0.6f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_battery_unrestricted_button"),
                                    ) {
                                        Text(
                                            text = tr("Battery Optimization ပိတ်ရန် ဖွင့်ပါ", "Open Battery Settings"),
                                            color = TextPrimary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Nara Mini v1 ONNX Voice Pack Manager
                item {
                    Text(
                        text = tr(
                            "NARA MINI V1 (KOKORO BY HEXGRAD) မြန်မာအသံများ (24 KHZ MONO)",
                            "NARA MINI V1 (KOKORO BY HEXGRAD) VOICE PACKS (24 KHZ MONO)",
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                    )
                }

                items(VoiceProfile.ALL_VOICES, key = { it.id }) { voice ->
                    val installed = voiceOverState.installedVoiceIds.contains(voice.id)
                    val diskSize = voiceOverState.voiceSizes[voice.id] ?: 0L
                    val dlProgress = voiceOverState.downloadProgress?.takeIf { it.voiceId == voice.id }

                    DarkStudioCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${voice.displayName} (${voice.id})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                )
                                val estMb = (voice.expectedSizeBytes / (1024L * 1024L)).toInt()
                                Text(
                                    text = if (installed) {
                                        "${tr("ထည့်သွင်းပြီး", "Installed")} • ${VideoMetadataHelper.formatFileSize(diskSize)}"
                                    } else {
                                        "${voice.description} • ~${estMb} MB"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                )
                            }
                            if (installed) {
                                SuccessStatusPill(tr("အသင့်ဖြစ်", "Ready"))
                                Spacer(Modifier.width(4.dp))
                                IconButton(
                                    onClick = { onDeleteVoice(voice.id) },
                                    modifier = Modifier.testTag("settings_delete_voice_${voice.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${voice.displayName}",
                                        tint = TextMuted,
                                    )
                                }
                            } else if (dlProgress == null) {
                                IconButton(
                                    onClick = { onDownloadVoice(voice) },
                                    modifier = Modifier.testTag("settings_download_voice_${voice.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = "Download ${voice.displayName}",
                                        tint = EmberRed,
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = onCancelDownloadVoice,
                                    modifier = Modifier.testTag("settings_cancel_download_voice_${voice.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = tr("ဒေါင်းလုဒ် ရပ်ရန်", "Cancel download"),
                                        tint = TextSecondary,
                                    )
                                }
                            }
                        }

                        if (dlProgress != null) {
                            Spacer(Modifier.height(8.dp))
                            val pct = (dlProgress.overallFraction * 100).toInt().coerceIn(0, 100)
                            val doneMb = dlProgress.overallDownloadedBytes / (1024f * 1024f)
                            val totalMb = dlProgress.overallTotalBytes.coerceAtLeast(1L) / (1024f * 1024f)
                            Text(
                                text = String.format(
                                    Locale.US,
                                    tr("%.1f / %.0f MB • %d%% ဒေါင်းနေသည်", "%.1f / %.0f MB • %d%% downloading"),
                                    doneMb,
                                    totalMb,
                                    pct,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmberRed,
                            )
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { dlProgress.overallFraction },
                                color = EmberRed,
                                trackColor = CardSurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                        }
                    }
                }
            }
        }
    }
}

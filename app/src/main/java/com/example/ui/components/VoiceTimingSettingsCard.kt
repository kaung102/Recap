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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.tr
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Shared dark-studio controls for Voice Speed, Pitch, Pause between lines,
 * and Keep original video (automatically locked off in Retell recap style).
 */
@Composable
fun VoiceTimingSettingsCard(
    speed: Float,
    pitchSemitones: Float,
    pauseBetweenLines: Boolean,
    keepOriginalVideo: Boolean,
    isRetellMode: Boolean,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onTogglePauseBetweenLines: (Boolean) -> Unit,
    onToggleKeepOriginalVideo: (Boolean) -> Unit,
) {
    val safeSpeed = speed.coerceIn(0.75f, 1.45f)
    val safePitch = pitchSemitones.coerceIn(-5f, 5f)
    val effectiveKov = keepOriginalVideo && !isRetellMode

    DarkStudioCard {
        Text(
            text = tr("အသံအမြန်နှုန်းနှင့် အချိန်ညှိခြင်း", "Voice Speed & Timing"),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
        )
        Spacer(Modifier.height(10.dp))

        // Speed stepper + slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr("အမြန်", "Speed"),
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                modifier = Modifier.width(56.dp),
            )
            RoundStepButton(
                icon = Icons.Rounded.Remove,
                contentDescription = "Decrease voice speed",
                testTag = "voice_speed_dec_button",
                onClick = { onSpeedChange(((safeSpeed - 0.05f) * 20f).roundToInt() / 20f) },
            )
            Slider(
                value = safeSpeed,
                onValueChange = { onSpeedChange((it * 20f).roundToInt() / 20f) },
                valueRange = 0.75f..1.45f,
                colors = SliderDefaults.colors(
                    thumbColor = TextPrimary,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.weight(1f),
            )
            RoundStepButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Increase voice speed",
                testTag = "voice_speed_inc_button",
                onClick = { onSpeedChange(((safeSpeed + 0.05f) * 20f).roundToInt() / 20f) },
            )
            Text(
                text = String.format(Locale.US, "%.2fx", safeSpeed),
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                modifier = Modifier.width(46.dp),
            )
        }

        Spacer(Modifier.height(4.dp))

        // Pitch stepper + slider
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr("အသံနိမ့်မြင့်", "Pitch"),
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                modifier = Modifier.width(68.dp),
            )
            RoundStepButton(
                icon = Icons.Rounded.Remove,
                contentDescription = "Decrease voice pitch",
                testTag = "voice_pitch_dec_button",
                onClick = { onPitchChange((safePitch - 0.5f).coerceIn(-5f, 5f)) },
            )
            Slider(
                value = safePitch,
                onValueChange = { onPitchChange((it * 2f).roundToInt() / 2f) },
                valueRange = -5f..5f,
                colors = SliderDefaults.colors(
                    thumbColor = TextPrimary,
                    activeTrackColor = EmberRed,
                    inactiveTrackColor = CardSurfaceElevated,
                ),
                modifier = Modifier.weight(1f),
            )
            RoundStepButton(
                icon = Icons.Rounded.Add,
                contentDescription = "Increase voice pitch",
                testTag = "voice_pitch_inc_button",
                onClick = { onPitchChange((safePitch + 0.5f).coerceIn(-5f, 5f)) },
            )
            val pitchLabel = when {
                safePitch > 0.05f -> String.format(Locale.US, "+%.1fst", safePitch)
                safePitch < -0.05f -> String.format(Locale.US, "%.1fst", safePitch)
                else -> "0 st"
            }
            Text(
                text = pitchLabel,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                modifier = Modifier.width(46.dp),
            )
        }

        Spacer(Modifier.height(10.dp))

        // Pause between lines toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr("စာကြောင်းကြား ခဏနားမည်", "Pause between lines"),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                )
                Text(
                    text = tr(
                        "ဖွင့်: သဘာဝအတိုင်း ခဏနား · ပိတ်: တောက်လျှောက်ဆက်ပြော",
                        "On: natural pauses · Off: continuous narration",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Switch(
                checked = pauseBetweenLines,
                onCheckedChange = onTogglePauseBetweenLines,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = TextPrimary,
                    checkedTrackColor = EmberRed,
                ),
                modifier = Modifier.testTag("pause_between_lines_switch"),
            )
        }

        Spacer(Modifier.height(12.dp))

        // Keep original video toggle (locked OFF in Retell mode)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isRetellMode) 0.55f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = tr("မူရင်းဗီဒီယို အခန်းများ ထိန်းမည် (KOV)", "Keep original video (KOV)"),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                    )
                    if (isRetellMode) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = tr("Retell မုဒ်တွင် ပိတ်ထားသည်", "Disabled in Retell mode"),
                            tint = EmberRed,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    text = tr(
                        "စကားမပြောတဲ့ အခန်းတွေကို မူရင်းအတိုင်း ထားပေးပါမည်။",
                        "Preserves silent/original scenes at original timing.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            Switch(
                checked = effectiveKov,
                onCheckedChange = { if (!isRetellMode) onToggleKeepOriginalVideo(it) },
                enabled = !isRetellMode,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = TextPrimary,
                    checkedTrackColor = EmberRed,
                ),
                modifier = Modifier.testTag("keep_original_video_switch"),
            )
        }

        Spacer(Modifier.height(8.dp))

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (isRetellMode) EmberSoft else ObsidianBg,
            border = BorderStroke(1.dp, if (isRetellMode) EmberRed.copy(alpha = 0.45f) else SubtleBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val hintText = when {
                isRetellMode -> tr(
                    "Retell (Recap style) သုံးထားလို့ Keep original video ပိတ်ထားပါသည်။ မူရင်းအချိန်အတိုင်း နားနားပြီး ပြောချင်ရင် Step 3 မှာ Translate ကို ရွေးပါ။",
                    "Keep original video is locked off in Retell (recap) mode. Switch Step 3 to Translate to preserve original timing.",
                )
                effectiveKov -> tr(
                    "KOV ဖွင့်ထားပါသည် — စကားမပြောတဲ့ အခန်းတွေကို မူရင်းအတိုင်း ထားပေးမည် (ဥပမာ ၄၀ မိနစ်ကားဆို ၄၀ မိနစ်ဝန်းကျင် ပြန်ထွက်မည်)။",
                    "KOV is ON — silent scenes are kept at original length.",
                )
                else -> tr(
                    "KOV ပိတ်ထားပါသည် — စကားမပြောတဲ့ အခန်းတွေကို ကျော်ပြီး တောက်လျှောက်ပြောမည် (Recap ပုံစံ ဇာတ်လမ်းတိုမည်)။",
                    "KOV is OFF — silent gaps are skipped for continuous recap flow.",
                )
            }
            Text(
                text = hintText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isRetellMode) TextPrimary else TextMuted,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
    }
}

@Composable
private fun RoundStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(CardSurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

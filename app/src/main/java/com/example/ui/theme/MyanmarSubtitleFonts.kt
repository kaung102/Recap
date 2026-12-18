package com.example.ui.theme

import android.content.Context
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.example.R

const val DEFAULT_SUBTITLE_FONT_SIZE_PX = 42f
const val MIN_SUBTITLE_FONT_SIZE_PX = 32f
const val MAX_SUBTITLE_FONT_SIZE_PX = 62f
const val DEFAULT_SUBTITLE_SHOW_BACKDROP = true
const val SAMPLE_MYANMAR_SUBTITLE = "နမူနာ မြန်မာစာတန်းထိုး ပုံစံဖြစ်ပါသည်။"

/**
 * Curated Unicode Myanmar fonts bundled locally in res/font/ for Compose preview
 * and Media3 on-device subtitle burn-in rendering.
 */
enum class MyanmarSubtitleFont(
    val id: String,
    val label: String,
    val styleHint: String,
    val samplePreview: String,
    @param:FontRes val fontResId: Int,
) {
    NOTO_SANS(
        id = "noto_sans_myanmar",
        label = "Noto Sans Myanmar",
        styleHint = "Bold · ရှင်းလင်းပြတ်သား",
        samplePreview = "ဇာတ်လမ်းအကျဉ်း စတင်ပါပြီ",
        fontResId = R.font.noto_sans_myanmar,
    ),
    NOTO_SERIF(
        id = "noto_serif_myanmar",
        label = "Noto Serif Myanmar",
        styleHint = "Serif · ရုပ်ရှင်စတိုင်",
        samplePreview = "ဇာတ်လမ်းအကျဉ်း စတင်ပါပြီ",
        fontResId = R.font.noto_serif_myanmar,
    ),
    PADAUK_BOLD(
        id = "padauk_bold",
        label = "Padauk Bold",
        styleHint = "Rounded · ဖတ်ရလွယ်ကူ",
        samplePreview = "ဇာတ်လမ်းအကျဉ်း စတင်ပါပြီ",
        fontResId = R.font.padauk_bold,
    ),
    THARLON(
        id = "tharlon",
        label = "Tharlon",
        styleHint = "Classic · သတင်း/စာတန်း",
        samplePreview = "ဇာတ်လမ်းအကျဉ်း စတင်ပါပြီ",
        fontResId = R.font.tharlon,
    ),
    MYANMAR_SANS_PRO(
        id = "myanmar_sans_pro",
        label = "Myanmar Sans Pro",
        styleHint = "Modern · ကျစ်လျစ်သပ်ရပ်",
        samplePreview = "ဇာတ်လမ်းအကျဉ်း စတင်ပါပြီ",
        fontResId = R.font.myanmar_sans_pro,
    );

    fun toComposeFontFamily(): FontFamily = FontFamily(
        Font(resId = fontResId, weight = FontWeight.Normal)
    )

    fun resolveTypeface(context: Context): Typeface {
        return runCatching { ResourcesCompat.getFont(context, fontResId) }
            .getOrNull()
            ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    companion object {
        fun byId(id: String?): MyanmarSubtitleFont {
            return entries.firstOrNull { it.id == id } ?: NOTO_SANS
        }
    }
}

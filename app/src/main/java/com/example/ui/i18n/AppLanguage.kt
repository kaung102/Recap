package com.example.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

const val APP_LANG_MYANMAR = "my"
const val APP_LANG_ENGLISH = "en"

/**
 * Provides the active UI language (`true` = Burmese, `false` = English) everywhere in Compose.
 * Switching the toggle in Settings immediately recomposes all screens with zero restart.
 */
val LocalIsBurmese = compositionLocalOf { true }

/**
 * Convenience composable helper that returns [my] when Burmese is selected, or [en] when English is selected.
 */
@Composable
fun tr(my: String, en: String): String = if (LocalIsBurmese.current) my else en

/**
 * Non-composable helper for ViewModel/formatter code where [isBurmese] is passed explicitly.
 */
fun trText(isBurmese: Boolean, my: String, en: String): String = if (isBurmese) my else en

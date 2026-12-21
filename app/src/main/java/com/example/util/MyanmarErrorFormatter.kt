package com.example.util

/**
 * Translates raw network, API, media, and system error messages into natural,
 * user-friendly Burmese while preserving key error codes for troubleshooting.
 */
object MyanmarErrorFormatter {

    fun toBurmese(raw: String?, isBurmese: Boolean = true): String {
        val msg = raw.orEmpty().trim()
        if (!isBurmese) {
            return msg.ifBlank { "An unexpected error occurred." }
        }
        if (msg.isBlank()) return "မမျှော်လင့်သော အမှားတစ်ခု ဖြစ်ပွားခဲ့ပါသည်။"
        // If message is already predominantly Burmese, keep it as-is.
        val burmeseCount = msg.count { it in '\u1000'..'\u109F' }
        if (burmeseCount >= 8) return msg

        val lower = msg.lowercase()
        return when {
            lower.contains("http 503") || lower.contains("high demand") || lower.contains("overloaded") || lower.contains("unavailable") ->
                "Gemini ဆာဗာ လူသုံးများနေပါတယ် (503)။ Model တွေအကုန်လုံး ခဏအလုပ်ရှုပ်နေတာပါ — စက္ကန့်အနည်းငယ်စောင့်ပြီး ပြန်နှိပ်ပေးပါ (သို့မဟုတ် Auto Mode / gemini-2.5-flash-lite ရွေးပေးပါ)။"
            lower.contains("invalid api key") || lower.contains("(1004)") || lower.contains("unauthorized") || lower.contains("(401)") ->
                "API Key မှားနေပါတယ် (401/1004)။ Settings ထဲမှာ API Key ကို ပြန်စစ်ပေးပါ။"
            lower.contains("rate limit") || lower.contains("quota") || lower.contains("(429)") || lower.contains("resource_exhausted") ->
                "အသုံးပြုမှုကန့်သတ်ချက် ပြည့်နေပါတယ် (429)။ ခဏစောင့်ပြီး ပြန်စမ်းပါ။"
            lower.contains("timeout") || lower.contains("timed out") ->
                "အင်တာနက် နှေးနေလို့ အချိန်ကျော်သွားပါတယ်။ လိုင်းပြန်ကောင်းချိန်မှာ ပြန်စမ်းပါ။"
            lower.contains("unable to resolve host") || lower.contains("no internet") || lower.contains("offline") ||
                lower.contains("unknownhost") || lower.contains("connectexception") || lower.contains("failed to connect") ->
                "အင်တာနက်လိုင်း မရပါ။ လိုင်းဖွင့်ပြီး ပြန်စမ်းပေးပါ။"
            lower.contains("voice_id") && (lower.contains("expired") || lower.contains("not found") || lower.contains("invalid")) ->
                "သိမ်းထားတဲ့ Voice Clone ID သက်တမ်းကုန်နေပါတယ်။ အသံနမူနာကို ပြန်ပြီး Clone လုပ်ပေးပါ။"
            lower.contains("no transcript segments") ->
                "စာသားဖော်ထားတာ မရှိသေးပါ။ Step 2 Transcription ကို အရင်လုပ်ပေးပါ။"
            lower.contains("no generated voiceover") ->
                "အသံဖိုင်များ မထုတ်ရသေးပါ။ Step 4 Voice Over ကို အရင်လုပ်ပေးပါ။"
            lower.contains("source video file is missing") ->
                "မူရင်း ဗီဒီယိုဖိုင်ကို မတွေ့တော့ပါ။ ဗီဒီယိုကို ပြန်ထည့်ပေးပါ။"
            lower.contains("0 frames") ->
                "ဗီဒီယို အပိုင်းတစ်ခုကို ပြင်ဆင်လို့ မရပါ။ ဗီဒီယိုဖိုင်ကို စစ်ဆေးပြီး ပြန်စမ်းပါ။"
            lower.contains("aac encoder") || lower.contains("audio stream") ->
                "အသံပေါင်းစပ်ရာတွင် အမှားဖြစ်သွားပါတယ်။ Render ကို ပြန်စမ်းပေးပါ။"
            lower.contains("cancelled") || lower.contains("canceled") ->
                "လုပ်ဆောင်ချက်ကို ရပ်တန့်လိုက်ပါပြီ။"
            lower.contains("upload failed") ->
                "အသံဖိုင် Upload တင်ရာတွင် မအောင်မြင်ပါ။ အင်တာနက်လိုင်း စစ်ဆေးပြီး ပြန်စမ်းပါ။ ($msg)"
            lower.contains("transcription") && lower.contains("failed") ->
                "စာသားဖော်ရာတွင် အမှားဖြစ်သွားပါတယ်။ ($msg)"
            lower.contains("assemblyai") ->
                "AssemblyAI ချိတ်ဆက်မှု အမှားဖြစ်သွားပါတယ်။ ($msg)"
            lower.contains("gemini") ->
                "Gemini ဘာသာပြန်ရာတွင် အမှားဖြစ်သွားပါတယ်။ ($msg)"
            lower.contains("storage") || lower.contains("enospc") || lower.contains("no space") ->
                "ဖုန်းထဲမှာ Storage နေရာလွတ် မလောက်ပါ။ ဖိုင်အဟောင်းများ ဖျက်ပြီး ပြန်စမ်းပါ။"
            lower.contains("permission") ->
                "ခွင့်ပြုချက် လိုအပ်နေပါတယ်။ Settings မှ ခွင့်ပြုချက် ဖွင့်ပေးပါ။"
            else -> "အမှားဖြစ်ပွားပါသည် — $msg"
        }
    }
}

package com.example.tts

data class VoiceProfile(
    val id: String,
    val displayName: String,
    val genderLabel: String,
    val description: String,
    val expectedSizeBytes: Long = DEFAULT_VOICE_PACK_BYTES,
) {
    fun fileUrl(fileName: String): String =
        "https://huggingface.co/YeeNyunn/nara-mini-v1/resolve/main/onnx/$id/$fileName"

    fun mirrorUrls(fileName: String): List<String> = listOf(
        "https://huggingface.co/YeeNyunn/nara-mini-v1/resolve/main/onnx/$id/$fileName?download=true",
        "https://huggingface.co/amkyawdev/nara-mini-v1-voices/resolve/main/onnx/$id/$fileName?download=true",
        "https://huggingface.co/amkyawdev/nara-mini-v1-voices/resolve/main/$id/$fileName?download=true",
    )

    fun expectedFileBytes(fileName: String): Long = when (fileName) {
        "encoder.onnx" -> 78_200_000L // ~74.6 MB
        "decoder.onnx" -> 111_600_000L // ~106.5 MB
        "voice.json" -> 150_000L // ~0.15 MB
        else -> 1_000_000L
    }

    companion object {
        const val DEFAULT_VOICE_PACK_BYTES = 189_950_000L // ~181 MB per voice pack

        val ALL_VOICES: List<VoiceProfile> = listOf(
            VoiceProfile(
                id = "shoon",
                displayName = "Shoon (ရွှန်း)",
                genderLabel = "Female",
                description = "Clear & expressive Burmese/English narrator",
            ),
            VoiceProfile(
                id = "thazin",
                displayName = "Thazin (သဇင်)",
                genderLabel = "Female",
                description = "Warm storytelling voice for drama & romance recaps",
            ),
            VoiceProfile(
                id = "ko-banyar",
                displayName = "Ko Banyar (ကိုဗညား)",
                genderLabel = "Male",
                description = "Crisp, balanced movie recap narrator",
            ),
            VoiceProfile(
                id = "htet-myat",
                displayName = "Htet Myat (ထက်မြက်)",
                genderLabel = "Male",
                description = "Deep dramatic voice for thriller & action recaps",
            ),
        )

        fun byId(id: String): VoiceProfile =
            ALL_VOICES.firstOrNull { it.id == id } ?: ALL_VOICES.first()
    }
}

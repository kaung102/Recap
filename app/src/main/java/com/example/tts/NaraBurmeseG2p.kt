package com.example.tts

import java.io.InputStream

/**
 * Faithful Kotlin port of the official Nara Mini v1 Burmese G2P & frontend pipeline:
 * - `frontend/my_numbers.py` (Burmese & Arabic number verbalization, currency, %)
 * - `frontend/nara_names.py` (common romanized Myanmar name pronunciation map)
 * - `frontend/g2p_my.py` (Unicode normalization, lexicon exceptions, syllable splitting,
 *   onset/medial/vowel/final parsing, tone assignment, `တစ်` reduction, mined voicing/schwa rules)
 * - `frontend/char_map.py` (IPA-to-Nara Kokoro vocabulary character mapping)
 * - `frontend/nara_frontend.py` (token assembly)
 */
class NaraBurmeseG2p(
    private val openAsset: (String) -> InputStream,
) {

    companion object {
        private const val AW_PLACEHOLDER = '\uE001'
        private const val CONS = "က-အ"
        private const val INDEP = "ဣ-ဧဩဪ"
        private const val ASAT = '်'
        private const val KINZI = "င်္"
        private const val SYLLABLE_CHARS = "ါာိီုူေဲံ့း်ျြွှ\uE001"
        private const val MID_SYL_CHARS = "ါာိီုူေဲံ့း်ျြွှ"
        private const val VOWEL_SORT_ORDER = "ေိီုူာဲ"

        private val STACK_REGEX = Regex("([\u1000-\u1021])\u1039")
        private val CONS_OR_INDEP_REGEX = Regex("[$CONS$INDEP]")
        private val LATIN_RUN_REGEX = Regex("[A-Za-z][A-Za-z']*")
        private val SYLLABLE_PARSE_REGEX = Regex(
            "^([$CONS])([ျြွှ]*)([ါာိီုူေဲ]*)(့?)(?:([$CONS])်)?(ံ?)(့?)(း?)(့?)$"
        )
        private val SILENT_CODA_REGEX = Regex("^[$CONS][ျြွှ]?်$")
        private val MEDIAL_AFTER_E_REGEX = Regex("ေ([ျြွှ]+)")
        private val PRE_VOWEL_DOT_REGEX = Regex("့([ါာိီုူေဲ]+)")
        private val DUP_MARK_REGEX = Regex("([ါာိီုူေဲံ့း်])\\1+")
        private val ENGLISH_TOKEN_REGEX = Regex("[A-Za-zæðθŋʒɐ-ʯᵻˈˌː]")
        private val WORD_START_REGEX = Regex("^[^\\W\\d]")
        private val DIGIT_CHECK_REGEX = Regex("[0-9၀-၉]")
        private val MY_DIGIT_REGEX = Regex("[၀-၉]")
        private val WA_RUN_REGEX = Regex("(?:[၀-၉]|ဝ(?![ါ-ှ]))+")
        private val NUM_REGEX = Regex(
            "([0-9၀-၉]{1,3}(?:,[0-9၀-၉]{3})+|[0-9၀-၉]+)(?:\\.([0-9၀-၉]+))?([kK](?![A-Za-z]))?(\\s?%)?(\\s?(?:Ks|KS|ks|MMK|mmk|Kyats?|kyats?)\\b)?"
        )
        private val NAME_WORD_REGEX = Regex("\\b[A-Z][a-z]+\\b|\\bU\\b")
        private val MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")
        private val SPACE_BEFORE_PUNCT_REGEX = Regex(" (?=[!?.,။၊])")

        private val DIGITS = arrayOf(
            "သုည", "တစ်", "နှစ်", "သုံး", "လေး", "ငါး", "ခြောက်", "ခုနစ်", "ရှစ်", "ကိုး"
        )
        private val PLACES = mapOf(1 to "ဆယ်", 2 to "ရာ", 3 to "ထောင်", 4 to "သောင်း")
        private val CREAKY = mapOf("ဆယ်" to "ဆယ့်", "ရာ" to "ရာ့", "ထောင်" to "ထောင့်")

        private val INDEP_TO_A = listOf(
            "ဣ" to "အိ",
            "ဤ" to "အီ",
            "ဥ" to "အု",
            "ဦ" to "အူ",
            "ဧ" to "အေ",
            "ဩ" to "အော",
            "ဪ" to "အော်",
        )

        private val ONSET = mapOf(
            "က" to "k", "ခ" to "kʰ", "ဂ" to "g", "ဃ" to "g", "င" to "ŋ",
            "စ" to "s", "ဆ" to "sʰ", "ဇ" to "z", "ဈ" to "z", "ည" to "ɲ", "ဉ" to "ɲ",
            "ဋ" to "t", "ဌ" to "tʰ", "ဍ" to "d", "ဎ" to "d", "ဏ" to "n",
            "တ" to "t", "ထ" to "tʰ", "ဒ" to "d", "ဓ" to "d", "န" to "n",
            "ပ" to "p", "ဖ" to "pʰ", "ဗ" to "b", "ဘ" to "b", "မ" to "m",
            "ယ" to "j", "ရ" to "j", "လ" to "l", "ဝ" to "w", "သ" to "θ",
            "ဟ" to "h", "ဠ" to "l", "အ" to "ʔ",
        )

        private val VELAR_PAL = mapOf("k" to "tɕ", "kʰ" to "tɕʰ", "g" to "dʑ")
        private val ASPIRATE = mapOf(
            "m" to "m̥", "n" to "n̥", "ɲ" to "ɲ̥", "ŋ" to "ŋ̊", "l" to "l̥", "j" to "ʃ", "w" to "w̥"
        )
        private val INDEP_SYL = mapOf(
            "ဣ" to Triple("ʔ", "i", "ˀ"),
            "ဤ" to Triple("ʔ", "i", "˧"),
            "ဥ" to Triple("ʔ", "u", "ˀ"),
            "ဦ" to Triple("ʔ", "u", "˧"),
            "ဧ" to Triple("ʔ", "e", "˧"),
            "ဩ" to Triple("ʔ", "ɔ", "˥"),
            "ဪ" to Triple("ʔ", "ɔ", "˧"),
        )
        private val OPEN_VOWELS = mapOf(
            "" to ("a" to "ˀ"),
            "ာ" to ("a" to "˧"),
            "ိ" to ("i" to "ˀ"),
            "ီ" to ("i" to "˧"),
            "ု" to ("u" to "ˀ"),
            "ူ" to ("u" to "˧"),
            "ေ" to ("e" to "˧"),
            "ဲ" to ("ɛ" to "˥"),
            "ော" to ("ɔ" to "˥"),
            "ို" to ("o" to "˧"),
        )

        private const val F_K = "ကဂခဃ"
        private const val F_S = "စဇဆဈ"
        private const val F_T = "တဒပဗဋဍသထဓဖဘဌဎ"
        private const val F_N = "နမဏ"
        private const val F_NG = "င"
        private const val F_NY = "ဉ"

        private val RHYME_CLOSED = mapOf(
            ("" to "F_K") to "ɛʔ",
            ("" to "F_S") to "ɪʔ",
            ("" to "F_T") to "aʔ",
            ("ိ" to "F_T") to "eɪʔ",
            ("ု" to "F_T") to "oʊʔ",
            ("ွ" to "F_T") to "ʊʔ",
            ("ို" to "F_K") to "aɪʔ",
            ("ို" to "F_S") to "aɪʔ",
            ("ို" to "F_T") to "aɪʔ",
            ("ော" to "F_K") to "aʊʔ",
            ("ော" to "F_N") to "oʊɴ",
            ("ွ" to "F_S") to "ɪʔ",
            ("ိ" to "F_S") to "ɪʔ",
            ("ု" to "F_S") to "ʊʔ",
            ("" to "F_NG") to "ɪɴ",
            ("" to "F_NY") to "ɪɴ",
            ("" to "F_N") to "aɴ",
            ("ာ" to "F_K") to "aʔ",
            ("ာ" to "F_S") to "aʔ",
            ("ာ" to "F_T") to "aʔ",
            ("ာ" to "F_N") to "aɴ",
            ("ာ" to "F_NG") to "aɴ",
            ("ာ" to "F_NY") to "ɪɴ",
            ("ေ" to "F_K") to "eɪʔ",
            ("ေ" to "F_S") to "eɪʔ",
            ("ေ" to "F_T") to "ɪʔ",
            ("ေ" to "F_N") to "eɪɴ",
            ("ေ" to "F_NG") to "eɪɴ",
            ("ေ" to "F_NY") to "eɪɴ",
            ("ဲ" to "F_K") to "ɛʔ",
            ("ဲ" to "F_S") to "ɛʔ",
            ("ဲ" to "F_T") to "ɛʔ",
            ("ု" to "F_K") to "oʊʔ",
            ("ု" to "F_NG") to "oʊɴ",
            ("ု" to "F_NY") to "oʊɴ",
            ("ူ" to "F_K") to "ʊʔ",
            ("ူ" to "F_S") to "ʊʔ",
            ("ူ" to "F_T") to "ʊʔ",
            ("ူ" to "F_N") to "ʊɴ",
            ("ူ" to "F_NG") to "ʊɴ",
            ("ူ" to "F_NY") to "ʊɴ",
            ("ိ" to "F_K") to "eɪʔ",
            ("ိ" to "F_NG") to "eɪɴ",
            ("ိ" to "F_NY") to "eɪɴ",
            ("ီ" to "F_N") to "ɪɴ",
            ("ီ" to "F_NG") to "ɪɴ",
            ("ီ" to "F_NY") to "ɪɴ",
            ("ို" to "F_N") to "aɪɴ",
            ("ိ" to "F_N") to "eɪɴ",
            ("ု" to "F_N") to "oʊɴ",
            ("ွ" to "F_N") to "ʊɴ",
            ("ို" to "F_NG") to "aɪɴ",
            ("ို" to "F_NY") to "aɪɴ",
            ("ော" to "F_NG") to "aʊɴ",
            ("ော" to "F_NY") to "aʊɴ",
        )

        private val PUNCT_MAP = mapOf(
            "၊" to ",", "။" to ".", "," to ",", "." to ".", "?" to "?", "!" to "!", " " to " ", "…" to "."
        )

        private val VOICE_MAP = mapOf(
            "k" to "g", "kʰ" to "g", "s" to "z", "sʰ" to "z",
            "t" to "d", "tʰ" to "d", "p" to "b", "pʰ" to "b",
            "tɕ" to "dʑ", "tɕʰ" to "dʑ", "θ" to "ð",
        )

        private val CLASSIFIERS = setOf(
            "ယောက်", "ခု", "ခါ", "နေ့", "ချက်", "ချောင်း", "လုံး", "ဖက်", "ကောင်", "ရက်", "မျိုး",
            "ပတ်", "ခေါက်", "စု", "ပါး", "စီး", "ဆူ", "ရွက်", "စောင်", "လက်", "ပင်", "အုပ်", "ထည်",
            "ခွန်း", "လှမ်း", "ဝိုင်း", "သျှူး", "ချောင်", "နာရီ", "မိနစ်", "လ", "နှစ်", "ကြိမ်",
            "ဦး", "ပုဒ်", "ခန်း", "တန်း",
        )

        private val TONES = setOf("ˀ", "˥", "˧", "˩", "˨", "˦")

        private val CHAR_MAP = mapOf(
            "k" to "k", "g" to "ɡ", "ŋ" to "ŋ", "s" to "s", "z" to "z", "ɲ" to "ɲ",
            "t" to "t", "d" to "d", "n" to "n", "p" to "p", "b" to "b", "m" to "m",
            "j" to "j", "r" to "r", "l" to "l", "w" to "w", "θ" to "θ", "ð" to "ð",
            "h" to "h", "ʔ" to "ʔ", "ʃ" to "ʃ", "f" to "f",
            "kʰ" to "kʰ", "sʰ" to "sʰ", "tʰ" to "tʰ", "pʰ" to "pʰ",
            "tɕ" to "ʧ", "tɕʰ" to "ʧʰ", "dʑ" to "ʤ",
            "m̥" to "ʰm", "n̥" to "ʰn", "ɲ̥" to "ʰɲ", "ŋ̊" to "ʰŋ", "l̥" to "ʰl", "w̥" to "w",
            "a" to "a", "i" to "i", "u" to "u", "e" to "e", "ɛ" to "ɛ", "ɔ" to "ɔ", "o" to "o", "ə" to "ə",
            "ɴ" to "ɴ", "ʔfin" to "ʔ",
            "eɪ" to "A", "oʊ" to "O", "aɪ" to "I", "aʊ" to "W",
            "˧" to "→", "˥" to "↗", "ˀ" to "↓",
        )

        private val RHYME_SPLIT = mapOf(
            "ɪɴ" to listOf("i", "ɴ"),
            "aɴ" to listOf("a", "ɴ"),
            "eɪɴ" to listOf("A", "ɴ"),
            "oʊɴ" to listOf("O", "ɴ"),
            "ʊɴ" to listOf("u", "ɴ"),
            "aɪɴ" to listOf("I", "ɴ"),
            "aʊɴ" to listOf("W", "ɴ"),
            "ɪʔ" to listOf("i", "ʔ"),
            "ʊʔ" to listOf("u", "ʔ"),
            "aʔ" to listOf("a", "ʔ"),
            "ɛʔ" to listOf("ɛ", "ʔ"),
            "eɪʔ" to listOf("A", "ʔ"),
            "oʊʔ" to listOf("O", "ʔ"),
            "aɪʔ" to listOf("I", "ʔ"),
            "aʊʔ" to listOf("W", "ʔ"),
            "eɪ" to listOf("A"),
            "oʊ" to listOf("O"),
            "aɪ" to listOf("I"),
            "aʊ" to listOf("W"),
            "a" to listOf("a"),
            "i" to listOf("i"),
            "u" to listOf("u"),
            "e" to listOf("e"),
            "ɛ" to listOf("ɛ"),
            "ɔ" to listOf("ɔ"),
            "o" to listOf("o"),
            "ə" to listOf("ə"),
        )

        private val NAME_MAP = mapOf(
            "ma" to "ma→", "daw" to "dɔ→", "ko" to "ko→", "u" to "ʔu↗", "tin" to "tiɴ→",
            "shwe" to "ʃwe→", "aung" to "ʔaʊɴ→", "kyaw" to "ʧɔ→", "zaw" to "zɔ→",
            "hla" to "ʰla→", "htet" to "tʰɛʔ", "naing" to "naɪɴ→", "thu" to "θu→",
            "moe" to "mo↗", "myat" to "mjaʔ", "min" to "miɴ→", "nyunt" to "ɲʊɴ↓",
            "khin" to "kʰiɴ→", "mya" to "mja↗", "hnin" to "ʰniɴ→", "su" to "su→",
            "phyo" to "pʰjo↗", "htun" to "tʰʊɴ→", "tun" to "tʊɴ→", "oo" to "ʔu↗",
            "zin" to "ziɴ→", "thet" to "θɛʔ", "nay" to "ne→", "lin" to "liɴ→",
            "kaung" to "kaʊɴ→", "shein" to "ʃeɪɴ→", "hein" to "heɪɴ→", "myo" to "mjo↗",
            "thant" to "θaɴ↓", "san" to "saɴ↗", "win" to "wɪɴ→", "may" to "me→",
            "soe" to "so↗", "ye" to "jɛ↗", "wai" to "we→", "thida" to "θi→ də ɡa→",
        )

        private val AMBIG_NAMES = setOf("win", "may", "san", "u", "so", "soe", "ye", "tin", "ma")
    }

    private val lexicon: Map<String, String> by lazy { loadLexicon() }
    private val sortedLexKeys: List<String> by lazy { lexicon.keys.sortedByDescending { it.length } }
    private val minedVoicing: Set<Pair<String, String>> by lazy { minedPair.first }
    private val minedSchwa: Set<Pair<String, String>> by lazy { minedPair.second }
    private val minedPair: Pair<Set<Pair<String, String>>, Set<Pair<String, String>>> by lazy { loadMinedRules() }

    private fun loadLexicon(): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        runCatching {
            openAsset("nara/lexicon_exceptions.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isBlank() || line.startsWith('#')) continue
                    val parts = line.split('\t')
                    if (parts.size < 2) continue
                    val key = normalize(parts[0])
                        .replace("ော်", AW_PLACEHOLDER.toString())
                        .replace("ေါ်", AW_PLACEHOLDER.toString())
                    map[key] = parts[1].trim()
                }
            }
        }
        return map
    }

    private fun loadMinedRules(): Pair<Set<Pair<String, String>>, Set<Pair<String, String>>> {
        val voicing = HashSet<Pair<String, String>>()
        val schwa = HashSet<Pair<String, String>>()
        runCatching {
            openAsset("nara/mined_rules.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    if (line.isBlank() || line.startsWith('#')) continue
                    val parts = line.split('\t')
                    if (parts.size < 3) continue
                    val pair = parts[1] to parts[2]
                    if (parts[0] == "voicing") voicing.add(pair) else schwa.add(pair)
                }
            }
        }
        return voicing to schwa
    }

    /**
     * Full Nara Mini v1 text preprocessing:
     * verbalize numbers -> replace common Myanmar names -> Burmese G2P -> Kokoro/Nara phoneme chars.
     */
    fun textToPhonemes(text: String): String {
        val withNumbers = verbalize(text)
        val withNames = replaceNames(withNumbers)
        val phon = g2p(withNames)
        val out = ArrayList<String>()

        for (tok in phon.split(' ').filter { it.isNotEmpty() }) {
            when {
                tok == "," || tok == "." || tok == "?" || tok == "!" -> out.add(tok)
                tok.contains('-') -> {
                    val mapped = sylToChars(tok)
                    if (mapped != null) out.add(mapped)
                }
                RHYME_SPLIT.containsKey(tok) -> out.add(tok)
                ENGLISH_TOKEN_REGEX.containsMatchIn(tok) -> out.add(tok)
                WORD_START_REGEX.containsMatchIn(tok) -> {
                    val mapped = sylToChars(tok)
                    if (mapped != null) out.add(mapped)
                }
            }
        }
        return out.joinToString(" ")
    }

    /**
     * Splits text on Burmese sentence/clause boundaries, matching `synthesize.py::split_speech`.
     */
    fun splitSpeech(text: String, limit: Int = 180): List<String> {
        val units = ArrayList<String>()
        for (sentence in text.split(Regex("(?<=[။!?…\\n])\\s*"))) {
            for (clause in sentence.split(Regex("(?<=၊)\\s*"))) {
                var rem = clause
                while (rem.length > limit) {
                    var cut = rem.lastIndexOf(' ', limit)
                    if (cut <= 0) {
                        cut = limit
                        while (cut > 1 && isMyanmarContinuationChar(rem[cut])) {
                            cut--
                        }
                        if (cut <= 1) cut = limit
                    }
                    units.add(rem.substring(0, cut).trim())
                    rem = rem.substring(cut).trim()
                }
                if (rem.isNotBlank()) {
                    units.add(rem.trim())
                }
            }
        }

        val pieces = ArrayList<String>()
        var current = ""
        for (unit in units) {
            if (current.isNotEmpty() && current.length + 1 + unit.length > limit) {
                pieces.add(current)
                current = unit
            } else {
                current = if (current.isEmpty()) unit else "$current $unit"
            }
        }
        if (current.isNotEmpty()) pieces.add(current)
        return pieces
    }

    private fun verbalize(input: String): String {
        if (!DIGIT_CHECK_REGEX.containsMatchIn(input)) return input
        var text = WA_RUN_REGEX.replace(input) { m ->
            if (MY_DIGIT_REGEX.containsMatchIn(m.value)) m.value.replace('ဝ', '၀') else m.value
        }
        text = NUM_REGEX.replace(text) { m ->
            val intRaw = m.groupValues[1]
            val raw = myDigitsToAscii(intRaw).replace(",", "")
            val frac = m.groupValues[2]
            val hasK = m.groupValues[3].isNotEmpty()
            val hasPct = m.groupValues[4].isNotEmpty()
            val hasCur = m.groupValues[5].isNotEmpty()

            var out = if ((raw.length > 1 && raw[0] == '0' && frac.isEmpty()) || raw.length > 10) {
                digitByDigit(raw)
            } else {
                var n = raw.toLongOrNull() ?: 0L
                if (hasK) n *= 1000L
                var words = numberWords(n)
                if (frac.isNotEmpty()) {
                    words += " ဒသမ " + digitByDigit(myDigitsToAscii(frac))
                }
                words
            }
            if (hasPct) out += " ရာခိုင်နှုန်း"
            if (hasCur) out += " ကျပ်"
            " $out "
        }
        text = MULTI_SPACE_REGEX.replace(text, " ")
        return SPACE_BEFORE_PUNCT_REGEX.replace(text, "").trim()
    }

    private fun myDigitsToAscii(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    in '၀'..'၉' -> ('0'.code + (c.code - '၀'.code)).toChar()
                    else -> c
                }
            )
        }
        return sb.toString()
    }

    private fun digitByDigit(s: String): String =
        s.mapNotNull { it.digitToIntOrNull()?.let { d -> DIGITS[d] } }.joinToString(" ")

    private fun belowLakh(n: Long): String {
        val s = n.toString()
        val parts = ArrayList<Pair<Int, Int>>()
        for (i in s.indices) {
            val d = s[i] - '0'
            val place = s.length - 1 - i
            if (d != 0) parts.add(d to place)
        }
        val words = ArrayList<String>()
        for (j in parts.indices) {
            val (d, place) = parts[j]
            if (place == 0) {
                words.add(DIGITS[d])
                continue
            }
            var unit = PLACES[place].orEmpty()
            if (j < parts.lastIndex) {
                unit = CREAKY[unit] ?: unit
            }
            val lead = if (d == 1 && place == 1 && j == 0) "" else DIGITS[d]
            words.add(lead + unit)
        }
        return words.joinToString("")
    }

    private fun numberWords(n: Long): String {
        if (n == 0L) return DIGITS[0]
        if (n < 100_000L) return belowLakh(n)
        val lakhs = n / 100_000L
        val rest = n % 100_000L
        return numberWords(lakhs) + "သိန်း" + if (rest > 0L) belowLakh(rest) else ""
    }

    private fun replaceNames(text: String): String {
        val matches = NAME_WORD_REGEX.findAll(text).toList()
        if (matches.isEmpty()) return text
        val keep = HashSet<Int>()
        for (i in matches.indices) {
            val m = matches[i]
            val w = m.value.lowercase()
            if (w !in NAME_MAP) continue
            if (w in AMBIG_NAMES) {
                val prevOk = i > 0 &&
                    matches[i - 1].value.lowercase() in NAME_MAP &&
                    text.substring(matches[i - 1].range.last + 1, m.range.first).isBlank()
                val nextOk = i + 1 < matches.size &&
                    matches[i + 1].value.lowercase() in NAME_MAP &&
                    text.substring(m.range.last + 1, matches[i + 1].range.first).isBlank()
                if (!prevOk && !nextOk) continue
            }
            keep.add(i)
        }
        if (keep.isEmpty()) return text
        val sb = StringBuilder()
        var last = 0
        for (i in matches.indices) {
            if (i in keep) {
                val m = matches[i]
                sb.append(text, last, m.range.first)
                sb.append(NAME_MAP[m.value.lowercase()])
                last = m.range.last + 1
            }
        }
        sb.append(text, last, text.length)
        return sb.toString()
    }

    private fun isMyanmarContinuationChar(c: Char): Boolean =
        c in '\u102B'..'\u103E' || c == AW_PLACEHOLDER

    private fun normalize(raw: String): String {
        var text = raw
            .replace("\u200B", "")
            .replace("\u200C", "")
            .replace("\u200D", "")
            .replace("\u00AD", "")
            .replace("\uFEFF", "")
        // Fix common Myanmar keyboard/OCR confusions before INDEP_TO_A replaces ဥ -> အု
        text = text.replace("ဥာ", "ဉာ").replace("ဦ", "ဦ").replace("ဥ်", "ဉ်")
        text = text.replace("့်", "့်")
        text = MEDIAL_AFTER_E_REGEX.replace(text) { "${it.groupValues[1]}ေ" }
        text = PRE_VOWEL_DOT_REGEX.replace(text) { "${it.groupValues[1]}့" }
        text = DUP_MARK_REGEX.replace(text) { it.groupValues[1] }
        text = text.replace("သြော်", "ဪ")
        text = text.replace("သြ", "ဩ")
        for ((a, b) in INDEP_TO_A) {
            text = text.replace(a, b)
        }
        text = text.replace(KINZI, "င်")
        text = STACK_REGEX.replace(text) { "${it.groupValues[1]}်" }
        text = text.replace("ဿ", "သ်သ")
        text = text.replace("၎င်း", "လည်းကောင်း")
        text = text.replace("၌", "နှိုက်").replace("၍", "ရွေ့").replace("၏", "အိ")
        return text
    }

    private fun g2p(rawText: String): String {
        val text = normalize(rawText)
            .replace("ော်", AW_PLACEHOLDER.toString())
            .replace("ေါ်", AW_PLACEHOLDER.toString())

        val rawOut = ArrayList<String>()
        val rawBuf = StringBuilder()
        var i = 0
        val n = text.length

        while (i < n) {
            var hit: String? = null
            for (k in sortedLexKeys) {
                if (text.startsWith(k, i)) {
                    val j = i + k.length
                    if (j < n && text[j] in MID_SYL_CHARS) continue
                    hit = k
                    break
                }
            }
            if (hit != null) {
                if (rawBuf.isNotEmpty()) {
                    flushRawBuffer(rawBuf.toString(), rawOut)
                    rawBuf.clear()
                }
                val lexVal = lexicon[hit].orEmpty()
                // Lexicon entries may contain space-separated syllables
                lexVal.split(' ').filter { it.isNotEmpty() }.forEach { rawOut.add(it) }
                i += hit.length
            } else {
                rawBuf.append(text[i])
                i++
            }
        }
        if (rawBuf.isNotEmpty()) {
            flushRawBuffer(rawBuf.toString(), rawOut)
        }

        fun isEnglishTok(tok: String): Boolean =
            !tok.contains('-') && ENGLISH_TOKEN_REGEX.containsMatchIn(tok)

        val merged = ArrayList<String>()
        for (idx in rawOut.indices) {
            val tok = rawOut[idx]
            when (tok) {
                " " -> {
                    var nxt: String? = null
                    for (j in idx + 1 until rawOut.size) {
                        if (rawOut[j] != " ") {
                            nxt = rawOut[j]
                            break
                        }
                    }
                    if (
                        merged.isNotEmpty() &&
                        merged.last() !in setOf(",", ".", "?", "!") &&
                        !isEnglishTok(merged.last()) &&
                        (nxt == null || !isEnglishTok(nxt))
                    ) {
                        merged.add(",")
                    }
                }
                ".", "?", "!", "," -> {
                    if (merged.isNotEmpty() && merged.last() == ",") {
                        merged[merged.lastIndex] = tok
                    } else if (merged.isNotEmpty() && merged.last() in setOf(".", "?", "!")) {
                        if (tok != merged.last()) merged.add(tok)
                    } else {
                        merged.add(tok)
                    }
                }
                else -> merged.add(tok)
            }
        }
        while (merged.isNotEmpty() && merged.last() == ",") {
            merged.removeAt(merged.lastIndex)
        }
        while (merged.isNotEmpty() && merged.first() in setOf(",", ".", "?", "!")) {
            merged.removeAt(0)
        }
        return merged.joinToString(" ")
    }

    private fun flushRawBuffer(buf: String, out: MutableList<String>) {
        val syls = splitSyllables(buf)
        val runSyl = ArrayList<String>()

        fun closeRun() {
            if (runSyl.isEmpty()) return
            val parses = ArrayList<String?>(runSyl.size)
            for (idx in runSyl.indices) {
                val s = runSyl[idx]
                // Skip trailing killed coda consonant from double-coda loanwords (e.g. နိုက်+စ်, ပေ့+ချ်, ဆိုက်+ဒ်)
                if (idx > 0 && SILENT_CODA_REGEX.matches(s)) {
                    parses.add(null)
                    continue
                }
                val parsed = when {
                    s == AW_PLACEHOLDER.toString() -> "ʔ-ɔ-˧"
                    s.contains(AW_PLACEHOLDER) -> {
                        val p = parseSyllable(s.replace(AW_PLACEHOLDER.toString(), "ော"))
                        p?.replace(Regex("ɔ-˥$"), "ɔ-˧")
                    }
                    else -> parseSyllable(s)
                }
                parses.add(parsed)
            }
            for (p in applyMinedRules(runSyl, parses)) {
                if (p != null) out.add(p)
            }
            runSyl.clear()
        }

        for (syl in syls) {
            if (CONS_OR_INDEP_REGEX.containsMatchIn(syl) || syl.contains(AW_PLACEHOLDER)) {
                runSyl.add(syl)
            } else {
                closeRun()
                val p = PUNCT_MAP[syl]
                when {
                    p != null -> out.add(p)
                    syl.isNotBlank() -> out.add(syl)
                    else -> out.add(" ")
                }
            }
        }
        closeRun()
    }

    private fun splitSyllables(text: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            val chStr = ch.toString()
            when {
                CONS_OR_INDEP_REGEX.matches(chStr) -> {
                    val isFinal = i + 1 < n && text[i + 1] == ASAT
                    val curAlreadyClosed = cur.contains(ASAT)
                    if (cur.isNotEmpty() && (!isFinal || curAlreadyClosed)) {
                        out.add(cur.toString())
                        cur.clear()
                    }
                    cur.append(ch)
                    i++
                }
                ch in SYLLABLE_CHARS -> {
                    cur.append(ch)
                    i++
                }
                else -> {
                    if (cur.isNotEmpty()) {
                        out.add(cur.toString())
                        cur.clear()
                    }
                    val m = LATIN_RUN_REGEX.matchAt(text, i)
                    if (m != null) {
                        out.add(m.value)
                        i = m.range.last + 1
                    } else {
                        out.add(chStr)
                        i++
                    }
                }
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private fun finalClass(c: String): String? = when {
        c in F_K -> "F_K"
        c in F_S -> "F_S"
        c in F_T -> "F_T"
        c in F_N -> "F_N"
        c in F_NG -> "F_NG"
        c in F_NY -> "F_NY"
        else -> null
    }

    private fun parseSyllable(s: String): String? {
        INDEP_SYL[s]?.let { (o, r, t) -> return "$o-$r-$t" }
        val m = SYLLABLE_PARSE_REGEX.matchEntire(s) ?: return null
        val base = m.groupValues[1]
        val meds = m.groupValues[2]
        val vowsRaw = m.groupValues[3]
        val preDot = m.groupValues[4]
        val fin = m.groupValues[5]
        val anusvara = m.groupValues[6]
        val dot1 = m.groupValues[7]
        val visarga = m.groupValues[8]
        val dot2 = m.groupValues[9]
        val hasDot = preDot.isNotEmpty() || dot1.isNotEmpty() || dot2.isNotEmpty()

        var onset = ONSET[base] ?: return null
        var medial = ""
        if (meds.contains('ှ')) {
            onset = ASPIRATE[onset] ?: onset
        }
        if (meds.contains('ျ') || meds.contains('ြ')) {
            when {
                VELAR_PAL.containsKey(onset) -> onset = VELAR_PAL.getValue(onset)
                onset == "ŋ" -> onset = "ɲ"
                onset == "ʃ" || onset == "j" -> Unit
                else -> medial = "j"
            }
        }
        var hasW = meds.contains('ွ')
        val vows = vowsRaw.replace('ါ', 'ာ')
        val vkeyRaw = vows.toList()
            .sortedBy { c ->
                val idx = VOWEL_SORT_ORDER.indexOf(c)
                if (idx >= 0) idx else 999
            }
            .joinToString("")
        val vkey = vkeyRaw

        var rhyme: String
        var tone: String?

        if (fin.isNotEmpty() || anusvara.isNotEmpty()) {
            val fc = if (anusvara.isNotEmpty()) "F_N" else finalClass(fin)
            when {
                // Loanwords written with aukmyit (့) before a killed final consonant
                // (e.g. ဘော့စ်, ဟော့တ်, ရှော့ပ်, လော့ခ်, ဆော့ဖ်, ပို့စ်, ဖေ့စ်, ကေ့စ်, မာ့ခ်, ကာ့ဒ်)
                preDot.isNotEmpty() && fin.isNotEmpty() && vkey.isNotEmpty() -> {
                    val vt = OPEN_VOWELS[vkey] ?: return null
                    rhyme = vt.first
                    tone = "ˀ"
                }
                fin == "ယ" -> {
                    rhyme = if (vkey == "ို") "o" else "ɛ"
                    tone = "˧"
                }
                fin == "လ" || fin == "ဟ" || fin == "ရ" || fin == "ဝ" -> {
                    val vt = OPEN_VOWELS[vkey] ?: return null
                    rhyme = vt.first
                    tone = "˧"
                }
                fin == "ည" -> {
                    rhyme = if (vkey == "ေ") "ɛ" else "e"
                    tone = "˧"
                }
                fc != null -> {
                    val wkey = if (hasW && vkey.isEmpty() && RHYME_CLOSED.containsKey("ွ" to fc)) {
                        hasW = false
                        "ွ"
                    } else {
                        vkey
                    }
                    val mapped = RHYME_CLOSED[wkey to fc]
                    if (mapped != null) {
                        var closedRhyme = mapped
                        if (base == "ဝ" && vkey.isEmpty()) {
                            closedRhyme = when (closedRhyme) {
                                "aʔ" -> "ʊʔ"
                                "aɴ" -> "ʊɴ"
                                else -> closedRhyme
                            }
                        }
                        rhyme = closedRhyme
                        tone = if (rhyme.endsWith("ʔ")) null else "˧"
                    } else {
                        // Safe open-vowel fallback so rare loanword vowel+final combinations are never silently skipped
                        val vt = OPEN_VOWELS[vkey] ?: return null
                        rhyme = vt.first
                        tone = if (hasDot || fc == "F_K" || fc == "F_S" || fc == "F_T") "ˀ" else "˧"
                    }
                }
                else -> {
                    val vt = OPEN_VOWELS[vkey] ?: return null
                    rhyme = vt.first
                    tone = if (hasDot) "ˀ" else "˧"
                }
            }
        } else {
            val vt = OPEN_VOWELS[vkey] ?: return null
            rhyme = vt.first
            tone = vt.second
        }

        if (tone != null) {
            if (visarga.isNotEmpty()) {
                tone = "˥"
            } else if (hasDot) {
                tone = "ˀ"
            }
        }

        val parts = ArrayList<String>(4)
        parts.add(onset)
        if (hasW) {
            medial = if (medial.isNotEmpty()) "${medial}w" else "w"
        }
        if (medial.isNotEmpty()) parts.add(medial)
        parts.add(rhyme)
        if (tone != null) parts.add(tone)
        return parts.joinToString("-")
    }

    private fun titReduces(chunk: List<String>, i: Int): Boolean {
        val nxt = chunk[i + 1]
        if (nxt in CLASSIFIERS) return true
        if (i > 0) {
            val big = chunk[i - 1] to chunk[i]
            if (i + 2 < chunk.size && (chunk[i + 1] to chunk[i + 2]) == big) return false
            if (i >= 3 && (chunk[i - 3] to chunk[i - 2]) == big) return false
            if (chunk[i - 1] == nxt) return false
        }
        return true
    }

    private fun applyMinedRules(chunk: List<String>, parses: List<String?>): List<String?> {
        val out = parses.toMutableList()
        for (i in chunk.indices) {
            val syl = chunk[i]
            val p = out[i] ?: continue
            val parts = p.split('-').toMutableList()
            if (syl == "တစ်" && i + 1 < chunk.size && titReduces(chunk, i)) {
                out[i] = "t-ə"
                continue
            }
            if (i > 0 && (chunk[i - 1] to syl) in minedVoicing && VOICE_MAP.containsKey(parts[0])) {
                parts[0] = VOICE_MAP.getValue(parts[0])
                out[i] = parts.joinToString("-")
            }
            if (i + 1 < chunk.size && (chunk[i + 1] to syl) in minedSchwa) {
                out[i] = "${parts[0]}-ə"
            }
        }
        return out
    }

    private fun sylToChars(syl: String): String? {
        val parts = syl.split('-')
        if (parts.size < 2) return null
        val tone = if (parts.last() in TONES && (parts.last() == "˧" || parts.last() == "˥" || parts.last() == "ˀ")) {
            parts.last()
        } else null
        val core = if (tone != null) parts.dropLast(1) else parts
        if (core.size < 2) return null

        val onset = CHAR_MAP[core.first()] ?: return null
        val sb = StringBuilder()
        sb.append(onset)
        for (idx in 1 until core.size - 1) {
            val med = CHAR_MAP[core[idx]] ?: return null
            sb.append(med)
        }
        val rhymeParts = RHYME_SPLIT[core.last()] ?: return null
        for (rp in rhymeParts) {
            sb.append(CHAR_MAP[rp] ?: rp)
        }
        if (tone != null) {
            sb.append(CHAR_MAP[tone] ?: return null)
        }
        return sb.toString()
    }
}

package com.focusguard.filter

import java.text.Normalizer
import java.util.regex.Pattern

/**
 * Focus Input Filter ported directly from Focus-Control (focus-reminder.py).
 * Blocks explicit adult text from ever being typed or sent in the study browser.
 * Normalization defeats leetspeak, spacing, homoglyph, and zero-width obfuscations.
 */
object FocusInputFilter {

    const val INPUT_FILTER_NAME = "Focus Input Filter"

    // Zero-width characters to strip
    private val ZERO_WIDTH_REGEX = Pattern.compile("[\u00ad\u180e\u200b-\u200f\u202a-\u202e\u2060-\u2064\ufeff]")

    // Precompiled non-word regex (latin letters, digits, and Bengali script range \u0980-\u09FF)
    private val NON_WORD_REGEX = Regex("[^a-z0-9\u0980-\u09FF]+")

    private fun isFilterLetter(ch: Char): Boolean {
        return (ch in 'a'..'z') || (ch in '0'..'9') || (ch in '\u0980'..'\u09FF')
    }

    // Tokens too risky for compact substring matching -> whole-word match only
    val BLOCK_WORD_ONLY: Set<String> = setOf(
        "sex", "anal", "anus", "cum", "dick", "cock", "nude", "xxx",
        "magi", "randi", "bhabi", "mms", "fuck", "cuda", "rapist",
        // Short Bangla words that appear inside benign words (e.g. কামাল, গুদাম, চটি জুতা)
        "কাম", "গুদ", "চটি", "বুব", "কক", "ডিক"
    )

    // Leetspeak and Cyrillic/Greek homoglyph transliteration mapping
    private val LEET_MAP: Map<Char, Char> = mapOf(
        '0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's',
        '6' to 'g', '7' to 't', '8' to 'b', '9' to 'g', '@' to 'a',
        '$' to 's', '!' to 'i', '|' to 'i',
        // Common Cyrillic lowercase homoglyphs
        '\u0430' to 'a', // а
        '\u0435' to 'e', // е
        '\u0451' to 'e', // ё
        '\u043E' to 'o', // о
        '\u0440' to 'p', // р
        '\u0441' to 'c', // с
        '\u0443' to 'y', // у
        '\u0445' to 'x', // х
        '\u0456' to 'i', // і
        '\u0458' to 'j', // ј
        '\u0455' to 's', // ѕ
        '\u043A' to 'k', // к
        '\u043C' to 'm', // м
        '\u0442' to 't', // т
        '\u043D' to 'h', // н
        '\u0432' to 'b', // в
        '\u0433' to 'r', // г
        '\u043F' to 'n', // п
        '\u045E' to 'y', // ў
        // Common Greek lowercase homoglyphs
        '\u03B1' to 'a', // α
        '\u03B5' to 'e', // ε
        '\u03BF' to 'o', // ο
        '\u03C1' to 'p', // ρ
        '\u03C5' to 'u', // υ
        '\u03C7' to 'x', // χ
        '\u03B9' to 'i', // ι
        '\u03BA' to 'k', // κ
        '\u03BD' to 'v', // ν
        '\u03C4' to 't', // τ
        '\u03B7' to 'n'  // η
    )

    val BLOCKED_INPUT_WORDS: List<String> = listOf(
        // English / international & slang
        "porn", "porno", "pornography", "xxx", "xnxx", "xvideo", "xvideos", "xhamster", "pornhub",
        "sex", "sexy", "sexting", "sexual", "nude", "nudes", "nudity", "naked", "nsfw",
        "fuck", "fucking", "fucker", "fucked",
        "cuda", "cudi", "cudar", "cudan", "cudacudi",
        "chuda", "choda", "chudi", "chudir", "chudar", "chodar", "chodon",
        "chudacudi", "chudachudi", "chodachudi", "chudai",
        "horny", "aroused", "orgasm", "erotic", "erotica", "hentai", "milf", "incest",
        "boobs", "boob", "pussy", "dick", "cock", "penis", "cum", "semen",
        "blowjob", "handjob", "anal", "anus", "masturbate", "masturbation",
        "slut", "whore", "prostitute", "onlyfans", "camgirl", "rapist", "condom",
        "viagra", "viral video", "viral mms",
        "boudi sex", "bhabi sex",
        "choti", "panu", "jouno", "jounota", "sexstory", "sexstories", "sexvideo",
        "sexchat", "sex golpo", "choti golpo", "panu golpo", "jouno golpo",
        "chudacudir golpo", "chudir golpo", "chodar golpo", "choda chudi golpo",
        "bangla choti", "bangla panu", "desi sex", "desi porn", "desi choti",
        "kamasutra", "kamsutra", "smut", "tits", "titties", "cumshot",
        "gangbang", "orgy", "threesome", "dildo", "vibrator", "fetish", "bondage",
        "stripper", "stripclub", "brothel", "magi", "khanki", "randi", "mms",
        "mms video", "blue film", "adult video", "adult story", "sex story",

        // Bangla script transliterations & equivalents
        "পর্ন", "পর্ণ", "পর্নো", "পর্ণো", "পর্নোগ্রাফি", "পর্ণোগ্রাফি",
        "এক্সএক্সএক্স", "এক্সএনএক্সএক্স", "এক্সভিডিও", "এক্সহ্যামস্টার", "পর্নহাব", "পর্ণহাব",
        "সেক্স", "সেক্সি", "সেক্সটিং", "সেক্সুয়াল", "সেক্সস্টোরি", "সেক্সভিডিও", "সেক্সচ্যাট", "সেক্স গল্প",
        "ন্যুড", "ন্যূড", "ন্যুডস", "ন্যূডস", "নেকেড", "নগ্ন", "উলঙ্গ",
        "ফাক", "ফাকিং", "ফাকার",
        "কুদা", "কুদি", "কুদাচুদি",
        "চুদা", "চুদি", "চোদন", "চুদাচুদি", "চোদা", "চোদাচুদি", "চুদাই",
        "হর্নি", "কামুক", "উত্তেজিত",
        "অর্গাজম", "বীর্যপাত",
        "ইরোটিক", "ইরোটিকা",
        "হেনতাই", "মিল্ফ", "মিলফ", "ইনসেস্ট",
        "বুবস", "বুব", "স্তন",
        "পুসি", "যোনি", "গুদ", "ভোদা",
        "ডিক", "কক", "পেনিস", "লেড়া",
        "কাম", "সিমেন", "বীর্য",
        "ব্লোজব", "হ্যান্ডজব",
        "অ্যানাল", "এনাল", "মলদ্বার",
        "মাস্টারবেশন", "হস্তমৈথুন",
        "স্লাট", "বেশ্যা", "পতিতা", "মাগি", "খানকি", "রান্ডি",
        "অনলিফ্যানস", "অনলিফ্যান্স", "ক্যামগার্ল",
        "ডিলডো", "ভাইব্রেটর",
        "গ্যাংব্যাং", "অর্জি", "থ্রিসাম",
        "স্ট্রিপার", "স্ট্রিপক্লাব",
        "ব্লু ফিল্ম", "ব্লুফিল্ম",
        "এডাল্ট ভিডিও", "এডাল্ট স্টোরি",
        "বৌদি সেক্স", "ভাবি সেক্স", "ভাইরাল ভিডিও",
        "চটি", "পানু", "যৌন", "যৌনতা", "যৌনগল্প", "চটি গল্প", "পানু গল্প", "যৌন গল্প",
        "অশ্লীল", "কামসূত্র"
    )

    private data class BlockNorm(val rawWord: String, val normWord: String)
    private data class BlockCompact(val rawWord: String, val compactWord: String, val isCustom: Boolean = false)

    private val customKeywords = mutableSetOf<String>()
    private var blockNormList: List<BlockNorm> = emptyList()
    private var blockCompactList: List<BlockCompact> = emptyList()

    init {
        rebuildLists()
    }

    @Synchronized
    internal fun setCustomKeywords(keywords: Set<String>) {
        customKeywords.clear()
        customKeywords.addAll(
            keywords.map { it.trim().lowercase() }
                .filter { it.length >= 3 && !it.all { ch -> ch == 'x' } }
        )
        rebuildLists()
    }

    @Synchronized
    internal fun addCustomKeyword(keyword: String) {
        val clean = keyword.trim().lowercase()
        if (clean.length >= 3 && !clean.all { ch -> ch == 'x' }) {
            customKeywords.add(clean)
            rebuildLists()
        }
    }

    @Synchronized
    internal fun clearCustomKeywords() {
        customKeywords.clear()
        rebuildLists()
    }

    @Synchronized
    private fun rebuildLists() {
        val normList = mutableListOf<BlockNorm>()
        val compactList = mutableListOf<BlockCompact>()
        val customSnapshot = customKeywords.toSet()
        val allWords = (BLOCKED_INPUT_WORDS + customSnapshot).distinct()

        for (w in allWords) {
            val isCustom = customSnapshot.contains(w)
            val n = inputNorm(w)
            val cleaned = n.replace(NON_WORD_REGEX, " ").trim()
            normList.add(BlockNorm(w, cleaned))

            val (c1, _) = compactMap(w, collapse = false)
            val (c2, _) = compactMap(w, collapse = true)
            val forms = setOf(c1, c2)
            for (form in forms) {
                if (form.isNotEmpty()) {
                    compactList.add(BlockCompact(w, form, isCustom))
                }
            }
        }
        blockNormList = normList
        blockCompactList = compactList
    }

    fun inputNorm(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        var s = text.lowercase()
        s = ZERO_WIDTH_REGEX.matcher(s).replaceAll("")
        s = Normalizer.normalize(s, Normalizer.Form.NFKD)
        val sb = StringBuilder()
        for (i in 0 until s.length) {
            val ch = s[i]
            val type = Character.getType(ch)
            // Strip Latin combining diacritics but preserve Bengali vowel marks (\u0980-\u09FF)
            if (type == Character.NON_SPACING_MARK.toInt() && ch.code < 0x0900) {
                continue
            }
            sb.append(LEET_MAP[ch] ?: ch)
        }
        return sb.toString()
    }

    private fun compactMap(text: String, collapse: Boolean): Pair<String, BooleanArray> {
        val n = inputNorm(text)
        val chars = ArrayList<Char>(n.length)
        val gaps = ArrayList<Boolean>(n.length)
        var pendingGap = true

        for (i in 0 until n.length) {
            val ch = n[i]
            if (isFilterLetter(ch)) {
                chars.add(ch)
                gaps.add(pendingGap)
                pendingGap = false
            } else {
                pendingGap = true
            }
        }

        if (collapse) {
            val cc = ArrayList<Char>(chars.size)
            val cg = ArrayList<Boolean>(gaps.size)
            for (i in 0 until chars.size) {
                if (cc.isNotEmpty() && chars[i] == cc[cc.size - 1] && !gaps[i]) {
                    continue
                }
                cc.add(chars[i])
                cg.add(gaps[i])
            }
            return Pair(cc.joinToString(""), cg.toBooleanArray())
        }

        return Pair(chars.joinToString(""), gaps.toBooleanArray())
    }

    private fun compactVariants(text: String): List<Pair<String, BooleanArray>> {
        val raw = compactMap(text, collapse = false)
        val col = compactMap(text, collapse = true)
        return if (raw.first == col.first) listOf(raw) else listOf(raw, col)
    }

    private fun isBangla(word: String): Boolean {
        for (i in 0 until word.length) {
            val ch = word[i]
            if (ch in '\u0980'..'\u09FF') return true
        }
        return false
    }

    /**
     * Checks if the text contains any explicit or blocked input keyword.
     * Returns the matched word, or null if clean.
     */
    fun explicitHit(text: String?): String? = explicitHit(text, typing = false)

    /**
     * [typing] = true while the person is still writing: a whole-word-only term that sits at the
     * very end of the text is held back, because it may be the start of a longer word
     * ("anal" in "analysis", "magi" in "magic"). It is caught once the word is finished.
     */
    fun explicitHit(text: String?, typing: Boolean): String? {
        if (text.isNullOrBlank()) return null
        val trimmed = text.trim()
        // Safety guard: 1-character and 2-character Latin inputs (e.g. 'x', 'xx', 'a') can NEVER be explicit hits
        if (trimmed.length < 3 && !isBangla(trimmed)) {
            return null
        }

        val normalized = inputNorm(text)
        val unfinished = typing && normalized.isNotEmpty() &&
            isFilterLetter(normalized.last())
        val spaced = " " + normalized.replace(NON_WORD_REGEX, " ").trim() + " "
        for (item in blockNormList) {
            val boundaryOnly = BLOCK_WORD_ONLY.contains(item.rawWord) ||
                (customKeywords.contains(item.rawWord) && item.normWord.length <= 4)
            val haystack = if (unfinished && boundaryOnly) spaced.dropLast(1) else spaced
            if (item.normWord.isNotEmpty() && haystack.contains(" " + item.normWord + " ")) {
                return item.rawWord
            }
        }

        val variants = compactVariants(text)
        for (item in blockCompactList) {
            val word = item.rawWord
            val compWord = item.compactWord
            if (compWord.isEmpty()) continue

            val isWordOnly = BLOCK_WORD_ONLY.contains(word)
            val minLen = when {
                isBangla(compWord) -> 2
                isWordOnly || item.isCustom -> 3
                else -> 4
            }
            if (compWord.length < minLen) continue

            for (pair in variants) {
                val comp = pair.first
                val gaps = pair.second
                var start = 0
                while (true) {
                    val at = comp.indexOf(compWord, start)
                    if (at < 0) break
                    val end = at + compWord.length

                    val needsBoundary = isWordOnly || (item.isCustom && compWord.length <= 4)
                    if (needsBoundary) {
                        val isLeftBoundary = (at == 0) || (at < gaps.size && gaps[at])
                        val isRightBoundary = (end >= comp.length) || (end < gaps.size && gaps[end])
                        val stillTyping = unfinished && end >= comp.length
                        if (isLeftBoundary && isRightBoundary && !stillTyping) {
                            return word
                        }
                    } else {
                        return word
                    }

                    start = at + 1
                }
            }
        }
        return null
    }

    fun isBlocked(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val rawLower = raw.trim().lowercase()
        for (w in BLOCKED_INPUT_WORDS) {
            if (rawLower == w.lowercase()) return true
        }
        synchronized(this) {
            for (w in customKeywords) {
                if (rawLower == w) return true
            }
        }
        return explicitHit(rawLower) != null
    }
}

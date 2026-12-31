package com.almuraqib.app.engine

object TextNormalizer {

    // All regexes avoid lookbehind/lookahead so Android ICU Pattern.compile() can NEVER throw!
    private val zeroWidthRegex = Regex("[\u200B-\u200F\u202A-\u202E\uFEFF]")
    private val arabicDiacriticsRegex = Regex("[\u064B-\u065F\u0670\u0640]")
    private val punctuationNoiseRegex = Regex("""[._\-*~`|/\\+=#%&^(){}\[\]<>:;,"'!?]+""")
    private val repeatedLettersRegex = Regex("""(.)\1{2,}""")
    private val multiSpaceRegex = Regex("""\s+""")

    private val leetMap = mapOf(
        '0' to 'o',
        '1' to 'i',
        '3' to 'e',
        '4' to 'a',
        '5' to 's',
        '7' to 't',
        '8' to 'b',
        '@' to 'a',
        '$' to 's',
        '!' to 'i'
    )

    private val arabiziReplacements = listOf(
        "3'" to "gh",
        "7'" to "kh",
        "3" to "a",
        "7" to "h",
        "5" to "kh",
        "2" to "a",
        "6" to "t",
        "9" to "s",
        "8" to "q"
    )

    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.lowercase()
        text = zeroWidthRegex.replace(text, "")
        text = arabicDiacriticsRegex.replace(text, "")

        text = text
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ى', 'ي')
            .replace('ة', 'ه')
            .replace('ؤ', 'و')
            .replace('ئ', 'ي')

        text = punctuationNoiseRegex.replace(text, " ")

        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(leetMap[ch] ?: ch)
        }
        text = sb.toString()

        text = multiSpaceRegex.replace(text, " ").trim()
        text = collapseSpacedSingleLetters(text)
        text = repeatedLettersRegex.replace(text, "$1$1")
        return text
    }

    fun normalizeArabizi(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.lowercase()
        text = zeroWidthRegex.replace(text, "")
        for ((digit, latin) in arabiziReplacements) {
            text = text.replace(digit, latin)
        }
        text = punctuationNoiseRegex.replace(text, " ")
        text = multiSpaceRegex.replace(text, " ").trim()
        text = collapseSpacedSingleLetters(text)
        text = repeatedLettersRegex.replace(text, "$1$1")
        return text
    }

    /**
     * يدمج الحروف المفردة المتتالية بدون استخدام Regex lookbehind
     * مثال: "س ك س" -> "سكس" ، "p o r n" -> "porn"
     */
    private fun collapseSpacedSingleLetters(text: String): String {
        val parts = text.split(' ').filter { it.isNotEmpty() }
        if (parts.size < 2) return text
        val result = ArrayList<String>(parts.size)
        val buffer = StringBuilder()
        for (token in parts) {
            if (token.length == 1 && token[0].isLetter()) {
                buffer.append(token)
            } else {
                if (buffer.isNotEmpty()) {
                    result.add(buffer.toString())
                    buffer.setLength(0)
                }
                result.add(token)
            }
        }
        if (buffer.isNotEmpty()) {
            result.add(buffer.toString())
        }
        return result.joinToString(" ")
    }
}

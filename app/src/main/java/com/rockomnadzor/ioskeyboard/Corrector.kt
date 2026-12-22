package com.rockomnadzor.ioskeyboard

/** Подсказки и автоисправление по частотному словарю. */
class Corrector(lines: Sequence<String>, private val alphabet: String) {
    private val freq = HashMap<String, Long>()
    private val sorted: Array<String>

    init {
        for (line in lines) {
            val space = line.indexOf(' ')
            if (space > 0) freq[line.substring(0, space)] = line.substring(space + 1).trim().toLong()
        }
        sorted = freq.keys.toTypedArray().also { it.sort() }
    }

    /** Слова с частотами, для ввода свайпом. */
    val words: Map<String, Long> get() = freq

    fun known(word: String) = word.lowercase() in freq

    /** Самые частые слова с таким началом. */
    fun completions(prefix: String, limit: Int = 3): List<String> {
        val p = prefix.lowercase()
        if (p.isEmpty()) return emptyList()
        var i = sorted.binarySearch(p).let { if (it < 0) -it - 1 else it }
        val found = ArrayList<String>()
        while (i < sorted.size && sorted[i].startsWith(p)) found.add(sorted[i++])
        return found.sortedByDescending { freq[it] }.take(limit).map { matchCase(prefix, it) }
    }

    /** Замена для слова с опечаткой или null, если менять не нужно. */
    fun correction(word: String): String? {
        if (word.length < 2) {
            return if (word == "i" && 'a' in alphabet) "I" else null
        }
        // сокращения без апострофа: im -> I'm
        CONTRACTIONS[word.lowercase()]?.let { return matchCase(word, it) }
        val w = word.lowercase()
        val own = freq[w]
        if (own != null && own >= RARE) return null
        // аббревиатуры и смешанный регистр не трогаем
        if (word.drop(1).any { it.isUpperCase() }) return null
        val best = edits(w).filter { it in freq }.maxByOrNull { freq.getValue(it) } ?: return null
        // редкое слово из словаря считаем опечаткой, только если рядом есть несравнимо более частое
        if (own != null && freq.getValue(best) < own * 200) return null
        return matchCase(word, best)
    }

    private fun edits(w: String): Sequence<String> = sequence {
        for (i in w.indices) {
            yield(w.removeRange(i, i + 1))
            if (i + 1 < w.length) yield(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2))
            for (c in alphabet) yield(w.substring(0, i) + c + w.substring(i + 1))
        }
        for (i in 0..w.length) for (c in alphabet) yield(w.substring(0, i) + c + w.substring(i))
    }

    private fun matchCase(typed: String, word: String): String {
        val fixed = if (word == "i" || word.startsWith("i'")) "I" + word.drop(1) else word
        return when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> fixed.uppercase()
            typed.firstOrNull()?.isUpperCase() == true -> fixed.replaceFirstChar { it.uppercase() }
            else -> fixed
        }
    }

    private companion object {
        const val RARE = 200L
        val CONTRACTIONS = mapOf(
            "im" to "i'm", "ive" to "i've", "dont" to "don't", "doesnt" to "doesn't",
            "didnt" to "didn't", "cant" to "can't", "wont" to "won't", "isnt" to "isn't",
            "thats" to "that's", "youre" to "you're", "theyre" to "they're",
        )
    }
}

package com.rockomnadzor.ioskeyboard

import java.math.BigDecimal
import java.math.MathContext

/** «Умные» функции без Android: калькулятор, эмодзи по словам, замены, обучение. */
object Smart {
    /** «25*4=» перед курсором -> «100». null, если это не пример. */
    fun calculate(before: String): String? {
        if (!before.endsWith("=")) return null
        val expression = before.dropLast(1).takeLastWhile { it.isDigit() || it in "+-*/×÷.,() " }.trim()
        if (expression.none { it.isDigit() } || expression.drop(1).none { it in "+-*/×÷" }) return null
        return runCatching {
            val parser = Parser(expression.replace('×', '*').replace('÷', '/').replace(',', '.').replace(" ", ""))
            val value = parser.sum()
            require(parser.finished)
            value.round(MathContext(10)).stripTrailingZeros().toPlainString()
        }.getOrNull()
    }

    private class Parser(private val s: String) {
        private var i = 0
        private var depth = 0
        val finished get() = i == s.length

        fun sum(): BigDecimal {
            var value = product()
            while (i < s.length && s[i] in "+-") {
                value = if (s[i++] == '+') value.add(product()) else value.subtract(product())
            }
            return value
        }

        private fun product(): BigDecimal {
            var value = atom()
            while (i < s.length && s[i] in "*/") {
                value = if (s[i++] == '*') value.multiply(atom()) else value.divide(atom(), MathContext.DECIMAL64)
            }
            return value
        }

        private fun atom(): BigDecimal {
            require(++depth < 50)
            val result = when {
                s[i] == '-' -> { i++; atom().negate() }
                s[i] == '(' -> { i++; sum().also { require(s[i++] == ')') } }
                else -> {
                    val start = i
                    while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                    BigDecimal(s.substring(start, i))
                }
            }
            depth--
            return result
        }
    }

    private val EMOJI = (
        "привет 👋,пока 👋,спасибо 🙏,пожалуйста 🙏,люблю ❤️,сердце ❤️,смех 😂,смешно 😂,ахах 😂,хаха 😂," +
        "грустно 😢,плачу 😭,круто 😎,класс 👍,ок 👌,окей 👌,да ✅,нет ❌,огонь 🔥,топ 🔝,деньги 💰,еда 🍔," +
        "пицца 🍕,кофе ☕,чай 🍵,кот 🐱,кошка 🐱,собака 🐶,дом 🏠,школа 🏫,работа 💼,игра 🎮,музыка 🎵," +
        "телефон 📱,машина 🚗,сон 😴,спать 😴,праздник 🎉,поздравляю 🎉,подарок 🎁,солнце ☀️,снег ❄️," +
        "дождь 🌧️,звезда ⭐,думаю 🤔,злой 😡,шок 😱,поцелуй 😘,победа 🏆,время ⏰," +
        "hello 👋,hi 👋,bye 👋,thanks 🙏,love ❤️,lol 😂,haha 😂,sad 😢,cool 😎,ok 👌,yes ✅,no ❌," +
        "fire 🔥,money 💰,pizza 🍕,coffee ☕,cat 🐱,dog 🐶,home 🏠,game 🎮,music 🎵,party 🎉,gift 🎁"
        ).split(',').associate { it.substringBefore(' ') to it.substringAfter(' ') }

    fun emojiFor(word: String): String? = EMOJI[word.lowercase()]

    /** Строки вида «спс=спасибо». */
    fun replacements(text: String): Map<String, String> = text.lines().mapNotNull {
        val key = it.substringBefore('=', "").trim().lowercase()
        val value = it.substringAfter('=', "").trim()
        if (key.isEmpty() || value.isEmpty()) null else key to value
    }.toMap()

    /** Слово перед набираемым, если между ними только пробелы. */
    fun previousWord(before: String, current: String): String {
        val head = before.dropLast(current.length).trimEnd(' ')
        return head.takeLastWhile { it.isLetter() || it == '\'' || it == '-' }.lowercase()
    }
}

/** Слова и пары слов, которые набирает пользователь. */
class UserWords(text: String = "") {
    private val words = LinkedHashMap<String, Int>()
    private val pairs = LinkedHashMap<String, Int>()

    init {
        for (line in text.lineSequence()) {
            val p = line.split('\t')
            if (p.size == 3) (if (p[0] == "w") words else pairs)[p[1]] = p[2].toIntOrNull() ?: continue
        }
    }

    fun learn(previous: String, word: String, weight: Int = 1) {
        val w = word.lowercase()
        if (w.length !in 2..30 || !w.all { it.isLetter() || it == '\'' || it == '-' }) return
        bump(words, w, weight)
        if (previous.isNotEmpty()) bump(pairs, "${previous.lowercase()} $w", 1)
    }

    private fun bump(map: LinkedHashMap<String, Int>, key: String, weight: Int) {
        // свежие записи в конце, при переполнении выпадают самые старые
        val count = (map.remove(key) ?: 0) + weight
        map[key] = count
        if (map.size > LIMIT) map.remove(map.keys.first())
    }

    /** Набранное хотя бы дважды считаем настоящим словом. */
    fun known(word: String) = (words[word.lowercase()] ?: 0) >= 2

    fun completions(prefix: String): List<String> {
        val p = prefix.lowercase()
        return words.entries.filter { it.value >= 2 && it.key.startsWith(p) && it.key != p }
            .sortedByDescending { it.value }.take(2).map { it.key }
    }

    fun next(previous: String): List<String> {
        val start = previous.lowercase() + " "
        return pairs.entries.filter { it.key.startsWith(start) }
            .sortedByDescending { it.value }.take(3).map { it.key.substring(start.length) }
    }

    fun serialize() = buildString {
        for ((k, v) in words) append("w\t").append(k).append('\t').append(v).append('\n')
        for ((k, v) in pairs) append("p\t").append(k).append('\t').append(v).append('\n')
    }

    private companion object {
        const val LIMIT = 3000
    }
}

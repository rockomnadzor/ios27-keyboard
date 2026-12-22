package com.rockomnadzor.ioskeyboard

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Распознаёт слово по траектории пальца: сравнивает её с ломаной через центры букв
 * каждого словарного слова и учитывает частоту слова.
 */
object SwipeDecoder {
    private const val SAMPLES = 40

    class Point(val x: Float, val y: Float)

    /**
     * @param path точки касания
     * @param keys центры клавиш с буквами
     * @param keyWidth ширина клавиши, единица измерения ошибки
     */
    fun decode(
        path: List<Point>,
        keys: Map<Char, Point>,
        keyWidth: Float,
        words: Map<String, Long>,
        limit: Int = 4,
    ): List<String> {
        if (path.size < 2) return emptyList()
        val user = resample(path)
        val userLength = length(path)
        val start = path.first()
        val end = path.last()
        val near = keyWidth * 1.3f
        val firsts = keys.filterValues { distance(it, start) <= near }.keys
        val lasts = keys.filterValues { distance(it, end) <= near }.keys

        val found = ArrayList<Pair<String, Double>>()
        for ((word, count) in words) {
            if (word.length < 2 || letter(word.first()) !in firsts || letter(word.last()) !in lasts) continue
            val points = shape(word, keys) ?: continue
            val wordLength = length(points)
            if (abs(wordLength - userLength) > maxOf(keyWidth * 3, userLength * 0.45f)) continue
            val ideal = resample(points)
            var sum = 0f
            for (i in 0 until SAMPLES) sum += distance(user[i], ideal[i])
            val ends = distance(start, points.first()) + distance(end, points.last())
            val score = (sum / SAMPLES + 0.35f * ends) / keyWidth - 0.055 * ln(count.toDouble() + 1)
            found.add(word to score)
        }
        return found.sortedBy { it.second }.take(limit).map { it.first }
    }

    /** Буква на клавиатуре: ё и ъ набираются через е и ь. */
    private fun letter(c: Char) = when (c) {
        'ё' -> 'е'
        'ъ' -> 'ь'
        else -> c
    }

    /** Центры букв слова по порядку, без апострофов, дефисов и повторов. */
    private fun shape(word: String, keys: Map<Char, Point>): List<Point>? {
        val points = ArrayList<Point>(word.length)
        for (c in word) {
            if (c == '\'' || c == '-') continue
            val p = keys[letter(c)] ?: return null
            if (points.lastOrNull() !== p) points.add(p)
        }
        return points.takeIf { it.size > 1 }
    }

    private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)

    private fun length(path: List<Point>): Float {
        var total = 0f
        for (i in 1 until path.size) total += distance(path[i - 1], path[i])
        return total
    }

    /** Равномерно расставляет SAMPLES точек вдоль ломаной. */
    private fun resample(path: List<Point>): List<Point> {
        val step = length(path) / (SAMPLES - 1)
        val out = ArrayList<Point>(SAMPLES)
        out.add(path.first())
        var walked = 0f
        var i = 1
        var from = path.first()
        while (out.size < SAMPLES && i < path.size) {
            val to = path[i]
            val d = distance(from, to)
            if (walked + d >= step && d > 0f) {
                val t = (step - walked) / d
                from = Point(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
                out.add(from)
                walked = 0f
            } else {
                walked += d
                from = to
                i++
            }
        }
        while (out.size < SAMPLES) out.add(path.last())
        return out
    }
}

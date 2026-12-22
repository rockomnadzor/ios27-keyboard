package com.rockomnadzor.ioskeyboard

import com.rockomnadzor.ioskeyboard.SwipeDecoder.Point
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class SwipeDecoderTest {
    private fun words(name: String) = File("src/main/assets/$name.txt").readLines()
        .filter { it.isNotBlank() }.associate { it.substringBefore(' ') to it.substringAfter(' ').toLong() }

    private fun layout(rows: List<String>, keyW: Float, gap: Float) = HashMap<Char, Point>().apply {
        rows.forEachIndexed { r, row ->
            val width = row.length * keyW + (row.length - 1) * gap
            row.forEachIndexed { i, c -> put(c, Point((390 - width) / 2 + i * (keyW + gap) + keyW / 2, 74f + r * 56f)) }
        }
    }

    /** Неточный палец: случайное смещение у каждой буквы и много промежуточных точек. */
    private fun swipe(word: String, keys: Map<Char, Point>, noise: Float, random: Random): List<Point> {
        val corners = word.map {
            val p = keys.getValue(it)
            Point(p.x + (random.nextFloat() - 0.5f) * noise, p.y + (random.nextFloat() - 0.5f) * noise)
        }
        return corners.zipWithNext().flatMap { (a, b) ->
            (0..10).map { Point(a.x + (b.x - a.x) * it / 10f, a.y + (b.y - a.y) * it / 10f) }
        }
    }

    private fun check(lang: String, rows: List<String>, keyW: Float, gap: Float, samples: List<String>) {
        val keys = layout(rows, keyW, gap)
        val dictionary = words(lang)
        val random = Random(7)
        var first = 0
        var total = 0
        val missed = ArrayList<String>()
        for (word in samples) repeat(5) {
            val got = SwipeDecoder.decode(swipe(word, keys, keyW * 0.5f, random), keys, keyW, dictionary)
            total++
            if (got.firstOrNull() == word) first++
            if (word !in got) missed.add("$word -> $got")
        }
        println("$lang: top1 $first/$total, missed $missed")
        assertTrue("$lang missed: $missed", missed.size <= total / 10)
        assertTrue("$lang top1 $first/$total", first >= total * 3 / 4)
    }

    @Test fun english() = check("en", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), 32.4f, 6f,
        listOf("hello", "world", "keyboard", "please", "thanks", "today", "good", "morning", "people", "because"))

    @Test fun russian() = check("ru", listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"), 29.8f, 5f,
        listOf("привет", "спасибо", "сегодня", "хорошо", "клавиатура", "пока", "только", "можно", "работа", "почему"))
}

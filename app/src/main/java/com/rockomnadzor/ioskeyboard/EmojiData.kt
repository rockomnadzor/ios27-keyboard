package com.rockomnadzor.ioskeyboard

import android.graphics.Paint

class Emoji(val base: String, val variants: List<String>)
class EmojiCategory(val title: String, val icon: String, val items: List<Emoji>)

/** Все эмодзи Unicode из assets/emoji.txt; символ * отмечает эмодзи с цветами кожи. */
object EmojiData {
    private val TITLES = listOf(
        "Смайлы" to "😀", "Люди" to "👋", "Животные и природа" to "🐶", "Еда и напитки" to "🍔",
        "Путешествия" to "🚗", "Активности" to "⚽", "Предметы" to "💡", "Символы" to "❤️", "Флаги" to "🏁",
    )
    private val TONES = intArrayOf(0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF)

    fun load(lines: List<String>): List<EmojiCategory> {
        // эмодзи, которых нет в шрифте телефона, не показываем
        val paint = Paint()
        return lines.filter { it.isNotBlank() }.mapIndexed { i, line ->
            val items = line.trim().split(' ').mapNotNull { token ->
                val base = token.removeSuffix("*")
                if (!paint.hasGlyph(base)) return@mapNotNull null
                val variants = if (token.endsWith("*")) {
                    TONES.map { tone(base, it) }.filter { paint.hasGlyph(it) }
                } else emptyList()
                Emoji(base, variants)
            }
            EmojiCategory(TITLES[i].first, TITLES[i].second, items)
        }
    }

    /** Модификатор цвета кожи ставится после первого символа, вместо FE0F. */
    fun tone(base: String, tone: Int): String {
        val first = Character.charCount(base.codePointAt(0))
        val rest = base.substring(first).removePrefix("\uFE0F")
        return base.substring(0, first) + String(Character.toChars(tone)) + rest
    }
}

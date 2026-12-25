package com.rockomnadzor.ioskeyboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/** Объёмная отрисовка: тени, градиентные клавиши, кромки и свечение. Общая для всех стилей. */
class Rich {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val box = RectF()
    private val bodies = HashMap<String, LinearGradient>()
    private val rims = HashMap<String, LinearGradient>()

    fun clear() {
        bodies.clear()
        rims.clear()
    }

    fun key(canvas: Canvas, key: RectF, radius: Float, color: Int, style: Style, unit: Float) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        // мягкая тень в три слоя: размытие без дорогих эффектов
        val strength = if (style.dark) 0x2E else 0x18
        for (i in 3 downTo 1) {
            paint.color = Color.argb(strength / i, 0, 0, 0)
            val grow = (i - 1) * 0.7f * unit
            box.set(key.left - grow, key.top + unit, key.right + grow, key.bottom + (0.8f + i * 0.9f) * unit)
            canvas.drawRoundRect(box, radius + grow, radius + grow, paint)
        }
        // тело: сверху светлее, снизу глубже
        val id = "$color:${key.top.toInt()}:${key.bottom.toInt()}"
        paint.color = -1
        paint.shader = bodies.getOrPut(id) {
            val lift = if (style.dark) 0.13f else 0.0f
            val sink = if (style.dark) 0.16f else 0.07f
            LinearGradient(0f, key.top, 0f, key.bottom,
                intArrayOf(shade(color, lift), color, shade(color, -sink)), floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(key, radius, radius, paint)
        // кромка: светлый верх, еле заметные бока и слабый отсвет снизу
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit
        val bright = when {
            style.gloss -> 0xD9
            style.dark -> 0x66
            else -> 0xFF
        }
        paint.shader = rims.getOrPut("${key.top.toInt()}:${key.bottom.toInt()}:$bright") {
            LinearGradient(0f, key.top, 0f, key.bottom,
                intArrayOf(Color.argb(bright, 255, 255, 255), Color.argb(bright / 10, 255, 255, 255),
                    Color.argb(bright / 4, 255, 255, 255)),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        }
        box.set(key)
        box.inset(unit * 0.5f, unit * 0.5f)
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
    }

    /** Ореол вокруг нажатой клавиши и свет внутри неё. */
    fun glow(canvas: Canvas, key: RectF, radius: Float, color: Int, amount: Float, unit: Float) {
        if (amount <= 0f) return
        paint.shader = null
        paint.style = Paint.Style.STROKE
        for (i in 1..4) {
            paint.strokeWidth = 2.2f * unit
            paint.color = color
            paint.alpha = (amount * 120 / (i * i * 0.6f + 0.4f)).toInt().coerceAtMost(255)
            box.set(key)
            box.inset(-(i - 0.5f) * 1.7f * unit, -(i - 0.5f) * 1.7f * unit)
            canvas.drawRoundRect(box, radius + i * 1.7f * unit, radius + i * 1.7f * unit, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = -1
        paint.shader = RadialGradient(key.centerX(), key.bottom, maxOf(key.width(), key.height()),
            (color and 0x00FFFFFF) or ((amount * 170).toInt() shl 24), color and 0x00FFFFFF, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(key, radius, radius, paint)
        paint.shader = null
    }

    companion object {
        /** Осветляет (amount > 0) или затемняет цвет, прозрачность сохраняется. */
        fun shade(color: Int, amount: Float): Int {
            val target = if (amount > 0) 255 else 0
            val t = kotlin.math.abs(amount)
            fun mix(c: Int) = (c + (target - c) * t).toInt()
            return Color.argb(Color.alpha(color), mix(Color.red(color)), mix(Color.green(color)), mix(Color.blue(color)))
        }
    }
}

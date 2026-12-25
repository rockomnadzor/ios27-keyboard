package com.rockomnadzor.ioskeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View

/** Маленькая копия клавиатуры в выбранном стиле. */
@SuppressLint("ViewConstructor")
class StylePreview(context: Context, private val style: Style, private val font: Typeface) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = style.background or 0xFF000000.toInt()
        paint.shader = LinearGradient(0f, 0f, w * 0.4f, h, style.background, style.backgroundEnd, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(0f, 0f, w, h, 10f * d, 10f * d, paint)
        paint.shader = null

        val gap = 3f * d
        val keyW = (w - gap * 8) / 7
        val keyH = (h - gap * 4) / 3
        val rows = listOf("QWERTYU", "ASDFGH", "")
        rows.forEachIndexed { r, letters ->
            val y = gap + r * (keyH + gap)
            var x = gap + r * keyW / 2
            for (letter in letters) {
                key(canvas, x, y, keyW, keyH, style.key, d)
                paint.color = style.text
                paint.typeface = font
                paint.textSize = keyH * 0.5f
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(letter.toString(), x + keyW / 2, y + keyH * 0.68f, paint)
                x += keyW + gap
            }
        }
        val y = gap + 2 * (keyH + gap)
        key(canvas, gap, y, keyW * 1.4f, keyH, style.special, d)
        key(canvas, gap * 2 + keyW * 1.4f, y, w - keyW * 2.8f - gap * 4, keyH, style.key, d)
        key(canvas, w - gap - keyW * 1.4f, y, keyW * 1.4f, keyH, style.accent, d)
    }

    private fun key(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, d: Float) {
        box.set(x, y, x + w, y + h)
        val r = style.radius * d * 0.55f
        paint.style = Paint.Style.FILL
        paint.color = 0x40000000
        canvas.drawRoundRect(box.left, box.top + d, box.right, box.bottom + 1.5f * d, r, r, paint)
        paint.color = -1
        paint.shader = LinearGradient(0f, box.top, 0f, box.bottom,
            Rich.shade(color, if (style.dark) 0.13f else 0f), Rich.shade(color, if (style.dark) -0.16f else -0.07f),
            Shader.TileMode.CLAMP)
        canvas.drawRoundRect(box, r, r, paint)
        paint.shader = null
        if (style.border != 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = d
            paint.color = style.border
            canvas.drawRoundRect(box, r, r, paint)
            paint.style = Paint.Style.FILL
        }
    }
}

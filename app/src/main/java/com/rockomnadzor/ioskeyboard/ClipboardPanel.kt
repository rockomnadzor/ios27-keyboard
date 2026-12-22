package com.rockomnadzor.ioskeyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs

/** Список скопированного: тап вставляет, справа — закрепить и удалить. */
class ClipboardPanel(
    private val view: View,
    private val settings: Settings,
    private val paste: (String) -> Unit,
    private val feedback: () -> Unit,
) {
    private val history = ClipHistory(view.context)
    private var items = emptyList<Clip>()
    private val area = RectF()
    private var unit = 1f
    private var scroll = 0f
    private var font: Typeface = Typeface.DEFAULT

    private val scroller = OverScroller(view.context)
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private var velocity: VelocityTracker? = null
    private var pointer = -1
    private var downY = 0f
    private var lastY = 0f
    private var downX = 0f
    private var dragging = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val header get() = 32f * unit
    private val row get() = 48f * unit
    private val button get() = 40f * unit
    private val maxScroll get() = maxOf(0f, items.size * row - (area.height() - header))

    fun layout(bounds: RectF, unit: Float) {
        this.unit = unit
        area.set(bounds)
        font = settings.typeface()
        refresh()
    }

    fun refresh() {
        items = history.items
        scroll = scroll.coerceIn(0f, maxScroll)
        view.invalidate()
    }

    fun open() {
        scroller.forceFinished(true)
        scroll = 0f
    }

    /** Возвращает true, пока список ещё крутится. */
    fun draw(canvas: Canvas, style: Style): Boolean {
        val moving = scroller.computeScrollOffset()
        if (moving) scroll = scroller.currY.toFloat().coerceIn(0f, maxScroll)

        text(canvas, "Буфер обмена", area.left + 6f * unit, area.top + header / 2, 14f, style.text, Paint.Align.LEFT)
        if (items.any { !it.pinned }) {
            text(canvas, "Очистить", area.right - 6f * unit, area.top + header / 2, 14f, style.hint, Paint.Align.RIGHT)
        }
        if (items.isEmpty()) {
            val message = if (settings.clipboard) "Скопируйте что-нибудь, и оно появится здесь"
            else "История буфера выключена в настройках"
            text(canvas, message, area.centerX(), area.centerY(), 13f, style.hint, Paint.Align.CENTER)
            return false
        }

        val save = canvas.save()
        canvas.clipRect(area.left, area.top + header, area.right, area.bottom)
        items.forEachIndexed { i, clip ->
            val top = area.top + header + i * row - scroll
            if (top > area.bottom || top + row < area.top + header) return@forEachIndexed
            paint.style = Paint.Style.FILL
            paint.color = style.key
            val r = minOf(style.radius, 14f) * unit
            canvas.drawRoundRect(area.left, top + 3f * unit, area.right, top + row - 3f * unit, r, r, paint)

            val y = top + row / 2
            paint.typeface = font
            paint.textSize = 15f * unit
            val width = area.width() - 2 * button - 20f * unit
            val line = clip.text.take(200).replace('\n', ' ')
            var fit = paint.breakText(line, true, width, null)
            val shown = if (fit < line.length) {
                fit = paint.breakText(line, true, width - paint.measureText("…"), null)
                line.substring(0, fit) + "…"
            } else line
            text(canvas, shown, area.left + 12f * unit, y, 15f, style.text, Paint.Align.LEFT)
            pin(canvas, area.right - button * 1.5f, y, if (clip.pinned) style.accent else style.hint, clip.pinned)
            cross(canvas, area.right - button * 0.5f, y, style.hint)
        }
        canvas.restoreToCount(save)
        return moving
    }

    private fun text(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, align: Paint.Align) {
        paint.style = Paint.Style.FILL
        paint.typeface = font
        paint.textSize = size * unit
        paint.textAlign = align
        paint.color = color
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun pin(canvas: Canvas, x: Float, y: Float, color: Int, filled: Boolean) {
        paint.color = color
        paint.strokeWidth = 1.5f * unit
        paint.strokeCap = Paint.Cap.ROUND
        paint.style = if (filled) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        val head = Path().apply {
            moveTo(x - 4f * unit, y - 9f * unit)
            lineTo(x + 4f * unit, y - 9f * unit)
            lineTo(x + 3f * unit, y - 2f * unit)
            lineTo(x + 7f * unit, y + 2f * unit)
            lineTo(x - 7f * unit, y + 2f * unit)
            lineTo(x - 3f * unit, y - 2f * unit)
            close()
        }
        canvas.drawPath(head, paint)
        canvas.drawLine(x, y + 2f * unit, x, y + 9f * unit, paint)
    }

    private fun cross(canvas: Canvas, x: Float, y: Float, color: Int) {
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * unit
        val d = 5f * unit
        canvas.drawLine(x - d, y - d, x + d, y + d, paint)
        canvas.drawLine(x + d, y - d, x - d, y + d, paint)
    }

    private fun tap(x: Float, y: Float) {
        if (y < area.top + header) {
            if (x > area.right - 90f * unit) {
                feedback()
                history.clear()
                refresh()
            }
            return
        }
        val clip = items.getOrNull(((y - area.top - header + scroll) / row).toInt()) ?: return
        feedback()
        when {
            x > area.right - button -> history.remove(clip)
            x > area.right - 2 * button -> history.togglePin(clip)
            else -> paste(clip.text)
        }
        refresh()
    }

    /** true, если касание относится к списку. */
    fun touch(event: MotionEvent): Boolean {
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (pointer != -1 || !area.contains(event.getX(i), event.getY(i))) return pointer != -1
                pointer = event.getPointerId(i)
                downX = event.getX(i)
                downY = event.getY(i)
                lastY = downY
                dragging = !scroller.isFinished
                scroller.forceFinished(true)
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
            }
            MotionEvent.ACTION_MOVE -> {
                val p = event.findPointerIndex(pointer)
                if (p < 0) return false
                velocity?.addMovement(event)
                val y = event.getY(p)
                if (!dragging && abs(y - downY) > slop) dragging = true
                if (dragging) scroll = (scroll - (y - lastY)).coerceIn(0f, maxScroll)
                lastY = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(i) != pointer) return false
                if (!dragging) tap(downX, downY)
                else velocity?.let {
                    it.addMovement(event)
                    it.computeCurrentVelocity(1000)
                    scroller.fling(0, scroll.toInt(), 0, -it.getYVelocity(pointer).toInt(), 0, 0, 0, maxScroll.toInt())
                }
                reset()
            }
            MotionEvent.ACTION_CANCEL -> reset()
        }
        view.invalidate()
        return true
    }

    fun reset() {
        velocity?.recycle()
        velocity = null
        pointer = -1
        dragging = false
    }
}

package com.rockomnadzor.ioskeyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs

/** Прокручиваемая сетка эмодзи с недавними и выбором цвета кожи. */
class EmojiPanel(
    private val view: View,
    private val settings: Settings,
    private val pick: (String) -> Unit,
    private val feedback: () -> Unit,
) {
    private class Cell(val emoji: Emoji, val x: Float, val y: Float)
    private class Section(val title: String, val top: Float, val cells: List<Cell>)

    private val all by lazy {
        EmojiData.load(view.context.assets.open("emoji.txt").bufferedReader().readLines())
    }
    val icons get() = listOf("🕘") + all.map { it.icon }

    private val area = RectF()
    private var unit = 1f
    private var columns = COLUMNS
    private var cellW = 0f
    private var cellH = 0f
    private var sections = emptyList<Section>()
    private var contentHeight = 0f
    private var scroll = 0f

    private val scroller = OverScroller(view.context)
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private var velocity: VelocityTracker? = null
    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var pointer = -1
    private var dragging = false
    private var held: Cell? = null
    private var choices: List<String>? = null
    private var choice = 0
    private val choiceBox = RectF()
    private var longPress: Runnable? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun layout(bounds: RectF, unit: Float) {
        this.unit = unit
        area.set(bounds)
        columns = maxOf(COLUMNS, (area.width() / (47f * unit)).toInt())
        cellW = area.width() / columns
        cellH = 42f * unit
        build()
        scroll = scroll.coerceIn(0f, maxScroll)
    }

    private val maxScroll get() = maxOf(0f, contentHeight - area.height())

    private fun build() {
        var y = 0f
        val recent = settings.recentEmoji.map { Emoji(it, emptyList()) }
        val list = listOf("Недавние" to recent) + all.map { it.title to it.items }
        sections = list.map { (title, items) ->
            val top = y
            if (items.isNotEmpty()) y += HEADER * unit
            val cells = items.mapIndexed { i, e -> Cell(e, (i % columns) * cellW, y + (i / columns) * cellH) }
            y += ((items.size + columns - 1) / columns) * cellH
            Section(title, top, cells)
        }
        contentHeight = y
    }

    /** Открытие панели с начала: недавние, а если их нет, то смайлы. */
    fun open() {
        build()
        scroller.forceFinished(true)
        scroll = 0f
    }

    fun jump(index: Int) {
        val target = (sections.getOrNull(index)?.top ?: return).coerceAtMost(maxScroll)
        scroller.forceFinished(true)
        if (settings.animations) {
            scroller.startScroll(0, scroll.toInt(), 0, (target - scroll).toInt(), 300)
        } else scroll = target
        view.invalidate()
    }

    /** Раздел, который сейчас наверху. */
    val current get() = sections.indexOfLast { it.top <= scroll + HEADER * unit }.coerceAtLeast(0)

    /** Возвращает true, пока список ещё крутится. */
    fun draw(canvas: Canvas, style: Style): Boolean {
        val moving = scroller.computeScrollOffset()
        if (moving) scroll = scroller.currY.toFloat().coerceIn(0f, maxScroll)
        val save = canvas.save()
        canvas.clipRect(area)
        canvas.translate(area.left, area.top - scroll)
        val from = scroll - cellH
        val to = scroll + area.height()
        for (section in sections) {
            if (section.top > to) break
            if (section.cells.isEmpty()) continue
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = 11f * unit
            paint.textAlign = Paint.Align.LEFT
            paint.color = style.hint
            canvas.drawText(section.title.uppercase(), 6f * unit, section.top + 14f * unit, paint)
            for (cell in section.cells) {
                if (cell.y < from || cell.y > to) continue
                if (cell === held && !dragging) {
                    paint.color = style.pressed
                    canvas.drawRoundRect(cell.x, cell.y, cell.x + cellW, cell.y + cellH, 9f * unit, 9f * unit, paint)
                }
                glyph(canvas, cell.emoji.base, cell.x + cellW / 2, cell.y + cellH / 2, 27f)
            }
        }
        canvas.restoreToCount(save)
        choices?.let { drawChoices(canvas, style, it) }
        return moving
    }

    private fun glyph(canvas: Canvas, s: String, x: Float, y: Float, size: Float) {
        paint.typeface = Typeface.DEFAULT
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * unit
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun drawChoices(canvas: Canvas, style: Style, items: List<String>) {
        paint.color = style.popup or 0xFF000000.toInt()
        canvas.drawRoundRect(choiceBox, 12f * unit, 12f * unit, paint)
        val w = choiceBox.width() / items.size
        paint.color = style.accent
        canvas.drawRoundRect(choiceBox.left + choice * w, choiceBox.top, choiceBox.left + (choice + 1) * w,
            choiceBox.bottom, 12f * unit, 12f * unit, paint)
        items.forEachIndexed { i, e -> glyph(canvas, e, choiceBox.left + w * (i + 0.5f), choiceBox.centerY(), 27f) }
    }

    private fun cellAt(x: Float, y: Float): Cell? {
        val cx = x - area.left
        val cy = y - area.top + scroll
        return sections.asSequence().flatMap { it.cells }
            .firstOrNull { cx >= it.x && cx < it.x + cellW && cy >= it.y && cy < it.y + cellH }
    }

    /** true, если касание относится к сетке. */
    fun touch(event: MotionEvent): Boolean {
        val i = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (pointer != -1 || !area.contains(event.getX(i), event.getY(i))) return pointer != -1
                pointer = event.getPointerId(i)
                downX = event.getX(i)
                downY = event.getY(i)
                lastY = downY
                // касание во время прокрутки только останавливает её
                dragging = !scroller.isFinished
                scroller.forceFinished(true)
                velocity = VelocityTracker.obtain().also { it.addMovement(event) }
                held = if (dragging) null else cellAt(downX, downY)
                held?.let { cell ->
                    if (cell.emoji.variants.isNotEmpty()) {
                        longPress = Runnable { showChoices(cell) }.also { handler.postDelayed(it, 350) }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val p = event.findPointerIndex(pointer)
                if (p < 0) return false
                velocity?.addMovement(event)
                val x = event.getX(p)
                val y = event.getY(p)
                val items = choices
                if (items != null) {
                    choice = ((x - choiceBox.left) / (choiceBox.width() / items.size)).toInt().coerceIn(0, items.size - 1)
                } else {
                    if (!dragging && (abs(y - downY) > slop || abs(x - downX) > slop * 3)) {
                        dragging = true
                        cancelLongPress()
                    }
                    if (dragging) scroll = (scroll - (y - lastY)).coerceIn(0f, maxScroll)
                }
                lastY = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(i) != pointer) return false
                val items = choices
                if (items != null) commit(items[choice])
                else if (!dragging) held?.let { commit(it.emoji.base) }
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

    private fun showChoices(cell: Cell) {
        val items = listOf(cell.emoji.base) + cell.emoji.variants
        val w = 42f * unit * items.size
        val left = (area.left + cell.x + cellW / 2 - w / 2).coerceIn(area.left, maxOf(area.left, area.right - w))
        val bottom = maxOf(area.top + cell.y - scroll, area.top + 46f * unit)
        choiceBox.set(left, bottom - 46f * unit, left + w, bottom)
        choices = items
        choice = 0
        feedback()
        view.invalidate()
    }

    private fun commit(emoji: String) {
        feedback()
        // порядок в сетке недавних обновится при следующем открытии, чтобы кнопки не прыгали
        settings.recentEmoji = (listOf(emoji) + settings.recentEmoji.filter { it != emoji }).take(COLUMNS * 4)
        pick(emoji)
    }

    private fun cancelLongPress() {
        longPress?.let { handler.removeCallbacks(it) }
        longPress = null
    }

    fun reset() {
        cancelLongPress()
        velocity?.recycle()
        velocity = null
        pointer = -1
        held = null
        choices = null
        dragging = false
    }

    private companion object {
        const val COLUMNS = 8
        const val HEADER = 20f
    }
}

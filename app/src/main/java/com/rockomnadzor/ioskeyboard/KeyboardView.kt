package com.rockomnadzor.ioskeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import kotlin.math.abs

/** Вся клавиатура рисуется на Canvas. Размеры заданы в долях макета шириной 390. */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener) : View(context) {
    interface Listener {
        fun onText(text: String)
        fun onSpace()
        fun onDelete()
        fun onEnter()
        fun onSuggestion(index: Int)
        fun onToggleAutocorrect()
        fun onLanguage(russian: Boolean)
        fun onMic()
        fun onFeedback(source: View)
    }

    private enum class Type { CHAR, SHIFT, DELETE, MODE, SYMBOLS, SPACE, ENTER, EMOJI, MIC, SUGGESTION, TOGGLE, ABC, TAB }
    private class Key(val type: Type, val label: String, val box: RectF, val index: Int = 0)
    private enum class Page { LETTERS, NUMBERS, SYMBOLS, EMOJI }

    var russian = false
    var autocorrectOn = true
        set(value) { field = value; invalidate() }
    var suggestions: List<String> = emptyList()
        set(value) { field = value; rebuild() }
    var highlight = -1
        set(value) { field = value; invalidate() }

    private var page = Page.LETTERS
    private var shift = false
    private var caps = false
    private var lastShiftTap = 0L
    private var emojiTab = 0

    private var keys: List<Key> = emptyList()
    private var unit = 1f
    private var bottomInset = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)

    private val pressed = HashMap<Int, Key>()
    private var downX = 0f
    private var alternate: String? = null
    private var swiped = false
    private val handler = Handler(Looper.getMainLooper())

    private val repeatDelete = object : Runnable {
        override fun run() {
            listener.onDelete()
            handler.postDelayed(this, 50)
        }
    }
    private var longPress: Runnable? = null

    init {
        setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val bottom = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else insets.systemWindowInsetBottom
            if (bottom != bottomInset) { bottomInset = bottom; requestLayout() }
            insets
        }
    }

    fun reset(numbers: Boolean) {
        page = if (numbers) Page.NUMBERS else Page.LETTERS
        cancelTouches()
        rebuild()
    }

    fun autoShift(on: Boolean) {
        if (caps || shift == on) return
        shift = on
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        unit = unitFor(w)
        setMeasuredDimension(w, (HEIGHT * unit).toInt() + bottomInset)
    }

    // в альбомной ориентации клавиатура не выше 60% экрана
    private fun unitFor(width: Int) =
        minOf(width / WIDTH, resources.displayMetrics.heightPixels * 0.6f / HEIGHT)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        unit = unitFor(w)
        rebuild()
    }

    private fun box(x: Float, y: Float, w: Float, h: Float): RectF {
        val left = (width - WIDTH * unit) / 2
        return RectF(left + x * unit, y * unit, left + (x + w) * unit, (y + h) * unit)
    }

    private fun rebuild() {
        if (width == 0) return
        val list = ArrayList<Key>()
        if (page == Page.EMOJI) buildEmoji(list) else {
            for (i in 0 until 3) list.add(Key(Type.SUGGESTION, suggestions.getOrElse(i) { "" }, box(4f + i * 118f, 4f, 118f, 40f), i))
            list.add(Key(Type.TOGGLE, "", box(358f, 4f, 30f, 40f)))
            when (page) {
                Page.LETTERS -> buildLetters(list)
                else -> buildNumbers(list)
            }
            val modeLabel = if (page == Page.LETTERS) "123" else if (russian) "АБВ" else "ABC"
            list.add(Key(Type.MODE, modeLabel, box(6f, ROW4, 92f, KEY_H)))
            list.add(Key(Type.SPACE, "", box(104f, ROW4, 188f, KEY_H)))
            list.add(Key(Type.ENTER, "", box(298f, ROW4, 86f, KEY_H)))
        }
        list.add(Key(Type.EMOJI, "", box(16f, 270f, 48f, 40f)))
        list.add(Key(Type.MIC, "", box(326f, 270f, 48f, 40f)))
        keys = list
        invalidate()
    }

    private fun row(list: MutableList<Key>, chars: List<String>, y: Float, x: Float, w: Float, gap: Float) {
        chars.forEachIndexed { i, c -> list.add(Key(Type.CHAR, c, box(x + i * (w + gap), y, w, KEY_H))) }
    }

    private fun buildLetters(list: MutableList<Key>) {
        val rows = if (russian) RU else EN
        val gap = if (russian) 5f else 6f
        val keyW = (378f - gap * (rows[0].length - 1)) / rows[0].length
        rows.forEachIndexed { r, s ->
            val rowW = s.length * keyW + (s.length - 1) * gap
            row(list, s.map { it.toString() }, ROW1 + r * PITCH, (WIDTH - rowW) / 2, keyW, gap)
        }
        val side = if (russian) 32f else 45f
        list.add(Key(Type.SHIFT, "", box(6f, ROW3, side, KEY_H)))
        list.add(Key(Type.DELETE, "", box(384f - side, ROW3, side, KEY_H)))
    }

    private fun buildNumbers(list: MutableList<Key>) {
        val numbers = page == Page.NUMBERS
        val first = if (numbers) "1234567890" else "[]{}#%^*+="
        val second = if (numbers) "-/:;()${if (russian) "₽" else "$"}&@\"" else "_\\|~<>€£¥•"
        row(list, first.map { it.toString() }, ROW1, 6f, 32.4f, 6f)
        row(list, second.map { it.toString() }, ROW1 + PITCH, 6f, 32.4f, 6f)
        row(list, ".,?!'".map { it.toString() }, ROW3, 61f, 48.8f, 6f)
        list.add(Key(Type.SYMBOLS, if (numbers) "#+=" else "123", box(6f, ROW3, 45f, KEY_H)))
        list.add(Key(Type.DELETE, "", box(339f, ROW3, 45f, KEY_H)))
    }

    private fun buildEmoji(list: MutableList<Key>) {
        EMOJI[emojiTab].split(' ').forEachIndexed { i, e ->
            list.add(Key(Type.CHAR, e, box(7f + (i % 8) * 47f, 8f + (i / 8) * 42f, 47f, 42f), -1))
        }
        list.add(Key(Type.ABC, if (russian) "АБВ" else "ABC", box(6f, 222f, 52f, 36f)))
        EMOJI.forEachIndexed { i, s -> list.add(Key(Type.TAB, s.substringBefore(' '), box(64f + i * 44f, 222f, 44f, 36f), i)) }
        list.add(Key(Type.DELETE, "", box(332f, 222f, 52f, 36f)))
    }

    // ---------- рисование ----------

    override fun onDraw(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = BACKGROUND
        val r = 26f * unit
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height + r, r, r, paint)

        if (page != Page.EMOJI) {
            paint.color = 0xFF45474E.toInt()
            for (x in floatArrayOf(122f, 240f, 357f)) canvas.drawRect(box(x, 12f, 1f, 24f), paint)
        }
        for (key in keys) draw(canvas, key)
        pressed.values.lastOrNull { it.type == Type.CHAR && it.index >= 0 }?.let { popup(canvas, it) }
    }

    private fun draw(canvas: Canvas, key: Key) {
        val down = pressed.containsValue(key)
        val cx = key.box.centerX()
        val cy = key.box.centerY()
        when (key.type) {
            Type.CHAR -> if (key.index < 0) {
                if (down) background(canvas, key.box, PRESSED)
                text(canvas, key.label, cx, cy, 26f)
            } else {
                background(canvas, key.box, if (down) PRESSED else KEY)
                // на клавишах всегда заглавные, как на макете iOS 27
                text(canvas, if (page == Page.LETTERS) key.label.uppercase() else key.label, cx, cy, if (russian && page == Page.LETTERS) 20f else 21f)
            }
            Type.SHIFT -> {
                val on = shift || caps
                background(canvas, key.box, if (on) 0xFFE9E9EC.toInt() else KEY)
                shiftIcon(canvas, cx, cy, if (on) 0xFF111216.toInt() else WHITE)
            }
            Type.DELETE -> {
                background(canvas, key.box, if (down) PRESSED else KEY)
                deleteIcon(canvas, cx, cy)
            }
            Type.MODE, Type.SYMBOLS, Type.ABC -> {
                background(canvas, key.box, if (down) PRESSED else KEY)
                text(canvas, key.label, cx, cy, 16f)
            }
            Type.SPACE -> {
                background(canvas, key.box, if (down) PRESSED else KEY)
                text(canvas, if (russian) "RU EN" else "EN RU", key.box.right - 24f * unit, key.box.bottom - 10f * unit, 10f, 0xFF8E9097.toInt())
            }
            Type.ENTER -> {
                background(canvas, key.box, if (down) PRESSED else KEY)
                enterIcon(canvas, cx, cy)
            }
            Type.SUGGESTION -> {
                if (down || key.index == highlight) {
                    background(canvas, RectF(key.box).apply { inset(5f * unit, 3f * unit) }, KEY)
                }
                text(canvas, key.label, cx, cy, 16f, 0xFFD6D7DC.toInt(), key.box.width() - 12f * unit)
            }
            Type.TOGGLE -> toggleIcon(canvas, cx, cy)
            Type.TAB -> {
                if (key.index == emojiTab) background(canvas, key.box, KEY)
                text(canvas, key.label, cx, cy, 20f)
            }
            Type.EMOJI -> emojiIcon(canvas, cx, cy)
            Type.MIC -> micIcon(canvas, cx, cy)
        }
    }

    private fun shown(label: String) = if (page == Page.LETTERS && (shift || caps)) label.uppercase() else label

    private fun background(canvas: Canvas, box: RectF, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawRoundRect(box, 8f * unit, 8f * unit, paint)
    }

    private fun text(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = WHITE, maxWidth: Float = 0f) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.typeface = regular
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * unit
        if (maxWidth > 0) {
            val w = paint.measureText(s)
            if (w > maxWidth) paint.textSize *= maxWidth / w
        }
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun popup(canvas: Canvas, key: Key) {
        val box = RectF(key.box).apply {
            inset(-7f * unit, 0f)
            offset(0f, -46f * unit)
            if (left < 2f) offset(2f - left, 0f)
            if (right > width - 2f) offset(width - 2f - right, 0f)
        }
        background(canvas, box, PRESSED)
        text(canvas, alternate ?: shown(key.label), box.centerX(), box.centerY(), 30f)
    }

    private fun stroke(color: Int, w: Float = 1.6f) {
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.strokeWidth = w * unit
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    private fun path(cx: Float, cy: Float, vararg p: Float) = Path().apply {
        moveTo(cx + p[0] * unit, cy + p[1] * unit)
        for (i in 2 until p.size step 2) lineTo(cx + p[i] * unit, cy + p[i + 1] * unit)
    }

    private fun shiftIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val arrow = path(cx, cy, 0f, -10f, 10f, 0f, 5f, 0f, 5f, 7f, -5f, 7f, -5f, 0f, -10f, 0f)
        arrow.close()
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.color = color
        paint.strokeWidth = unit
        canvas.drawPath(arrow, paint)
        if (caps) canvas.drawRect(cx - 5f * unit, cy + 9f * unit, cx + 5f * unit, cy + 11f * unit, paint)
    }

    private fun deleteIcon(canvas: Canvas, cx: Float, cy: Float) {
        stroke(WHITE)
        val p = path(cx, cy, -11f, 0f, -5f, -8f, 11f, -8f, 11f, 8f, -5f, 8f)
        p.close()
        canvas.drawPath(p, paint)
        canvas.drawPath(path(cx, cy, -1f, -4f, 7f, 4f), paint)
        canvas.drawPath(path(cx, cy, 7f, -4f, -1f, 4f), paint)
    }

    private fun enterIcon(canvas: Canvas, cx: Float, cy: Float) {
        stroke(WHITE)
        canvas.drawPath(path(cx, cy, 2f, -7f, 10f, -7f, 10f, 2f, -10f, 2f), paint)
        canvas.drawPath(path(cx, cy, -5f, -3f, -10f, 2f, -5f, 7f), paint)
    }

    private fun toggleIcon(canvas: Canvas, cx: Float, cy: Float) {
        val color = if (autocorrectOn) 0xFFB9BBC1.toInt() else 0xFF5C5E65.toInt()
        stroke(color, 1.4f)
        for (dy in floatArrayOf(-5f, 0f, 5f)) {
            canvas.drawPath(path(cx, cy, if (dy == 0f) -9f else -11f, dy, -5f, dy), paint)
        }
        text(canvas, "A", cx + 4f * unit, cy, 18f, color)
    }

    private fun emojiIcon(canvas: Canvas, cx: Float, cy: Float) {
        paint.style = Paint.Style.FILL
        paint.color = WHITE
        canvas.drawCircle(cx, cy, 13f * unit, paint)
        paint.color = BACKGROUND
        canvas.drawCircle(cx - 4.5f * unit, cy - 4f * unit, 2f * unit, paint)
        canvas.drawCircle(cx + 4.5f * unit, cy - 4f * unit, 2f * unit, paint)
        canvas.drawArc(cx - 8f * unit, cy - 7f * unit, cx + 8f * unit, cy + 9f * unit, 0f, 180f, true, paint)
    }

    private fun micIcon(canvas: Canvas, cx: Float, cy: Float) {
        paint.style = Paint.Style.FILL
        paint.color = WHITE
        canvas.drawRoundRect(cx - 4.5f * unit, cy - 14f * unit, cx + 4.5f * unit, cy + 3f * unit, 4.5f * unit, 4.5f * unit, paint)
        stroke(WHITE, 2f)
        canvas.drawArc(cx - 8.5f * unit, cy - 10f * unit, cx + 8.5f * unit, cy + 7f * unit, 0f, 180f, false, paint)
        canvas.drawLine(cx, cy + 7f * unit, cx, cy + 12f * unit, paint)
        canvas.drawLine(cx - 6f * unit, cy + 12f * unit, cx + 6f * unit, cy + 12f * unit, paint)
    }

    // ---------- касания ----------

    /** Ближайшая клавиша, чтобы не было «мёртвых» промежутков. */
    private fun keyAt(x: Float, y: Float): Key? {
        val max = 14f * unit
        return keys.minByOrNull { distance(it.box, x, y) }?.takeIf { distance(it.box, x, y) <= max * max }
    }

    private fun distance(b: RectF, x: Float, y: Float): Float {
        val dx = maxOf(b.left - x, 0f, x - b.right)
        val dy = maxOf(b.top - y, 0f, y - b.bottom)
        return dx * dx + dy * dy
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val i = event.actionIndex
        val id = event.getPointerId(i)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // быстрый набор двумя пальцами: предыдущая буква вводится сразу
                for ((other, key) in pressed.toMap()) if (key.type == Type.CHAR || key.type == Type.SPACE) release(other)
                val key = keyAt(event.getX(i), event.getY(i)) ?: return true
                press(id, key, event.getX(i))
            }
            MotionEvent.ACTION_MOVE -> for (p in 0 until event.pointerCount) {
                val pid = event.getPointerId(p)
                val key = pressed[pid] ?: continue
                if (key.type == Type.SPACE) {
                    if (!swiped && abs(event.getX(p) - downX) > 50f * unit) swiped = true
                } else if (key.type == Type.CHAR && key.index >= 0 && alternate == null) {
                    val next = keyAt(event.getX(p), event.getY(p))
                    if (next != null && next != key && next.type == Type.CHAR) {
                        cancelLongPress()
                        pressed[pid] = next
                        invalidate()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> release(id)
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        return true
    }

    private fun press(id: Int, key: Key, x: Float) {
        pressed[id] = key
        alternate = null
        listener.onFeedback(this)
        when (key.type) {
            Type.DELETE -> {
                listener.onDelete()
                handler.postDelayed(repeatDelete, 400)
            }
            Type.SHIFT -> {
                val now = System.currentTimeMillis()
                if (now - lastShiftTap < 300) caps = true
                else if (caps) { caps = false; shift = false }
                else shift = !shift
                lastShiftTap = now
            }
            Type.SPACE -> { downX = x; swiped = false }
            Type.CHAR -> ALTERNATES[key.label]?.let { alt ->
                longPress = Runnable {
                    alternate = if (shift || caps) alt.uppercase() else alt
                    invalidate()
                }.also { handler.postDelayed(it, 350) }
            }
            else -> {}
        }
        invalidate()
    }

    private fun release(id: Int) {
        val key = pressed.remove(id) ?: return
        cancelLongPress()
        when (key.type) {
            Type.DELETE -> handler.removeCallbacks(repeatDelete)
            Type.CHAR -> {
                val text = if (key.index < 0) key.label else alternate ?: shown(key.label)
                alternate = null
                if (shift && !caps && page == Page.LETTERS) shift = false
                listener.onText(text)
                // апостроф возвращает на буквы, как в iOS
                if (page == Page.NUMBERS && text == "'") switchTo(Page.LETTERS)
            }
            Type.SPACE -> if (swiped) {
                russian = !russian
                listener.onLanguage(russian)
                rebuild()
            } else {
                listener.onSpace()
                if (page == Page.NUMBERS || page == Page.SYMBOLS) switchTo(Page.LETTERS)
            }
            Type.ENTER -> listener.onEnter()
            Type.MODE -> switchTo(if (page == Page.LETTERS) Page.NUMBERS else Page.LETTERS)
            Type.SYMBOLS -> switchTo(if (page == Page.NUMBERS) Page.SYMBOLS else Page.NUMBERS)
            Type.EMOJI -> switchTo(if (page == Page.EMOJI) Page.LETTERS else Page.EMOJI)
            Type.ABC -> switchTo(Page.LETTERS)
            Type.TAB -> { emojiTab = key.index; rebuild() }
            Type.SUGGESTION -> if (key.label.isNotEmpty()) listener.onSuggestion(key.index)
            Type.TOGGLE -> listener.onToggleAutocorrect()
            Type.MIC -> listener.onMic()
            Type.SHIFT -> {}
        }
        invalidate()
    }

    private fun switchTo(next: Page) {
        page = next
        rebuild()
    }

    override fun cancelLongPress() {
        super.cancelLongPress()
        longPress?.let { handler.removeCallbacks(it) }
        longPress = null
    }

    private fun cancelTouches() {
        pressed.clear()
        alternate = null
        cancelLongPress()
        handler.removeCallbacks(repeatDelete)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancelTouches()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val WIDTH = 390f
        const val HEIGHT = 316f
        const val KEY_H = 45f
        const val PITCH = 57f
        const val ROW1 = 52f
        const val ROW3 = ROW1 + 2 * 57f - 2f
        const val ROW4 = ROW1 + 3 * 57f - 6f

        const val BACKGROUND = 0xFF23252B.toInt()
        const val KEY = 0xFF494B52.toInt()
        const val PRESSED = 0xFF6B6E76.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()

        val EN = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val RU = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        val ALTERNATES = mapOf("е" to "ё", "ь" to "ъ", "." to "…", "-" to "—", "0" to "°", "\"" to "«", "?" to "¿", "!" to "¡")
        val EMOJI = listOf(
            "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😗 😋 😛 😜 🤪 😎 🤩 🥳 😏 😒 😞 😔 😢 😭 😤 😠 😡 🤯 😳 🥺 😱 🤔 💀",
            "👍 👎 👌 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ ✋ 🤚 🖐️ 👋 🤝 👏 🙌 👐 🤲 🙏 ✍️ 💪 👀 👁️ 🧠 👅 👄 🤷 🤦",
            "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 💕 💞 💓 💗 💖 💘 💝 💯 ✅ ❌ ❓ ❗ ⚠️ 🔥 ✨ ⭐ 🌟 💥 💫 💦 💤 🎉",
            "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🐔 🐧 🐦 🦆 🦅 🦉 🐺 🐴 🦄 🐝 🦋 🐢 🐍 🐙 🐬 🌸 🌳",
            "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🍒 🍑 🥭 🍍 🥝 🍅 🥑 🍔 🍟 🍕 🌭 🥪 🌮 🍣 🍜 🍩 🍪 🎂 🍫 ☕ 🍵 🥤 🍺",
            "⚽ 🏀 🎮 🎲 🎯 🎸 🎧 🎬 🚗 🚕 🚌 🚀 ✈️ 🚲 🏠 🏫 📱 💻 ⌚ 📷 💡 🔋 💰 💳 🎁 📚 ✏️ 📌 🔒 🔑 ⏰ 🌍",
        )
    }
}

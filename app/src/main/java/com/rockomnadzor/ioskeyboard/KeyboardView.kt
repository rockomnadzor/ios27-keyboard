package com.rockomnadzor.ioskeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.WindowManager
import android.util.Log
import android.os.SystemClock
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import kotlin.math.abs
import kotlin.math.hypot

/** Вся клавиатура рисуется на Canvas. Размеры заданы в долях макета шириной 390. */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val listener: Listener, private val settings: Settings) : View(context) {
    interface Listener {
        fun onText(text: String)
        fun onSpace()
        fun onDelete()
        fun onEnter()
        fun onSuggestion(index: Int)
        fun onToggleAutocorrect()
        fun onLanguage(russian: Boolean)
        fun onMic()
        fun onSettings()
        fun onSwipe(path: List<SwipeDecoder.Point>, keys: Map<Char, SwipeDecoder.Point>, keyWidth: Float, shift: Boolean, caps: Boolean)
        fun onFeedback(source: View)
    }

    private enum class Type { CHAR, SHIFT, DELETE, MODE, SYMBOLS, SPACE, ENTER, EMOJI, MIC, CLIPBOARD, SUGGESTION, TOGGLE, ABC, TAB }
    private class Key(val type: Type, val label: String, val box: RectF, val index: Int = 0)
    private enum class Page { LETTERS, NUMBERS, SYMBOLS, EMOJI, CLIPBOARD }

    var russian = false
    private var colors = settings.current
    private var typeface = settings.typeface()
    private var heightScale = 1f
    private var offsetY = 0f

    /** Моменты отпускания клавиш для плавного затухания подсветки. */
    private val released = HashMap<String, Long>()
    private var pageTime = 0L
    private var pageSlide = 0f
    private var popupTime = 0L
    private var languageTime = 0L
    private var animating = false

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
    private var backdrop: LinearGradient? = null
    private var backdropHeight = 0
    private val clipboardPanel = ClipboardPanel(this, settings, { listener.onText(it) }, { listener.onFeedback(this) })
    private val emojiPanel = EmojiPanel(this, settings, { listener.onText(it) }, { listener.onFeedback(this) })

    private var keys: List<Key> = emptyList()
    private var unit = 1f
    private var bottomInset = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val pressed = HashMap<Int, Key>()
    private var downX = 0f

    /** Ввод свайпом: палец, его траектория и признак, что это уже свайп. */
    private var trailPointer = -1
    private var swiping = false
    private val trail = ArrayList<SwipeDecoder.Point>()
    private var trailEnd = 0L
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
        applySettings()
        setOnApplyWindowInsetsListener { _, insets ->
            updateInset(insets)
            insets
        }
    }

    private fun updateInset(insets: WindowInsets?) {
        @Suppress("DEPRECATION")
        var bottom = when {
            insets == null -> 0
            Build.VERSION.SDK_INT >= 30 -> insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            else -> insets.systemWindowInsetBottom
        }
        // на части прошивок окну клавиатуры приходит 0, спрашиваем размер панели у системы
        if (Build.VERSION.SDK_INT >= 35) {
            val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
            bottom = maxOf(bottom, metrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom)
        }
        if (bottom != bottomInset) { bottomInset = bottom; requestLayout() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateInset(rootWindowInsets)
    }

    fun applySettings() {
        colors = settings.current
        backdrop = null
        typeface = settings.typeface()
        heightScale = floatArrayOf(0.9f, 1f, 1.12f)[settings.height.coerceIn(0, 2)]
        offsetY = if (settings.suggestions) 0f else -40f
        russian = when (settings.languages) { 1 -> false; 2 -> true; else -> settings.russian }
        requestLayout()
        rebuild()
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
        setMeasuredDimension(w, ((HEIGHT + offsetY) * unit * heightScale).toInt() + bottomInset)
    }

    // в альбомной ориентации клавиатура не выше 60% экрана
    private fun unitFor(width: Int) =
        minOf(width / WIDTH, resources.displayMetrics.heightPixels * 0.55f / (HEIGHT * 1.12f))

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        unit = unitFor(w)
        rebuild()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        post {
            val at = IntArray(2)
            getLocationOnScreen(at)
            Log.d("ios27kbd", "layout top=${at[1]} unit=$unit scale=$heightScale")
        }
    }

    private fun box(x: Float, y: Float, w: Float, h: Float): RectF {
        val left = (width - WIDTH * unit) / 2
        val sy = unit * heightScale
        val dy = y + offsetY
        return RectF(left + x * unit, dy * sy, left + (x + w) * unit, (dy + h) * sy)
    }

    private fun rebuild() {
        if (width == 0) return
        val list = ArrayList<Key>()
        if (page == Page.EMOJI) buildEmoji(list) else if (page == Page.CLIPBOARD) buildClipboard(list) else {
            if (settings.suggestions) {
                list.add(Key(Type.CLIPBOARD, "", box(4f, 4f, 36f, 40f)))
                for (i in 0 until 3) list.add(Key(Type.SUGGESTION, suggestions.getOrElse(i) { "" }, box(41f + i * 105.5f, 4f, 105.5f, 40f), i))
                list.add(Key(Type.TOGGLE, "", box(358f, 4f, 30f, 40f)))
            }
            when (page) {
                Page.LETTERS -> buildLetters(list)
                else -> buildNumbers(list)
            }
            val modeLabel = if (page == Page.LETTERS) "123" else if (russian) "АБВ" else "ABC"
            list.add(Key(Type.MODE, modeLabel, box(6f, ROW4, 48f, KEY_H)))
            list.add(Key(Type.EMOJI, "", box(60f, ROW4, 42f, KEY_H)))
            list.add(Key(Type.SPACE, "", box(108f, ROW4, 174f, KEY_H)))
            list.add(Key(Type.MIC, "", box(288f, ROW4, 42f, KEY_H)))
            list.add(Key(Type.ENTER, "", box(336f, ROW4, 48f, KEY_H)))
        }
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

    private fun buildClipboard(list: MutableList<Key>) {
        list.add(Key(Type.ABC, if (russian) "АБВ" else "ABC", box(6f, ROW4, 70f, KEY_H)))
        list.add(Key(Type.SPACE, "", box(82f, ROW4, 226f, KEY_H)))
        list.add(Key(Type.DELETE, "", box(314f, ROW4, 70f, KEY_H)))
        clipboardPanel.layout(box(8f, 4f - offsetY, 374f, ROW4 + offsetY - 8f), unit)
    }

    /** Буфер изменился, пока панель открыта. */
    fun clipsChanged() {
        if (page == Page.CLIPBOARD) clipboardPanel.refresh()
    }

    private fun buildEmoji(list: MutableList<Key>) {
        list.add(Key(Type.ABC, if (russian) "АБВ" else "ABC", box(4f, ROW4, 44f, KEY_H)))
        emojiPanel.icons.forEachIndexed { i, icon -> list.add(Key(Type.TAB, icon, box(50f + i * 29f, ROW4, 29f, KEY_H), i)) }
        list.add(Key(Type.DELETE, "", box(342f, ROW4, 44f, KEY_H)))
        val grid = box(7f, 4f - offsetY, 376f, ROW4 + offsetY - 8f)
        emojiPanel.layout(grid, unit)
    }

    // ---------- рисование ----------

    private fun id(key: Key) = "${key.type}:${key.label}:${key.box.left.toInt()}:${key.box.top.toInt()}"

    /** 0..1 с мягким торможением; 1 — анимация закончена. */
    private fun progress(since: Long, duration: Int): Float {
        if (!settings.animations) return 1f
        val t = (SystemClock.uptimeMillis() - since).toFloat() / duration
        if (t >= 1f) return 1f
        animating = true
        val rest = 1f - t.coerceAtLeast(0f)
        return 1f - rest * rest * rest
    }

    /** Насколько клавиша подсвечена: 1 пока нажата, потом плавно гаснет. */
    private fun glow(key: Key): Float {
        if (pressed.containsValue(key)) return 1f
        val time = released[id(key)] ?: return 0f
        return 1f - progress(time, 220)
    }

    override fun onDraw(canvas: Canvas) {
        animating = false
        paint.style = Paint.Style.FILL
        val r = 26f * unit
        if (backdrop == null || backdropHeight != height) {
            backdropHeight = height
            backdrop = LinearGradient(0f, 0f, width * 0.4f, height.toFloat(), colors.background,
                colors.backgroundEnd, Shader.TileMode.CLAMP)
        }
        paint.color = colors.background or 0xFF000000.toInt()
        paint.shader = backdrop
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height + r, r, r, paint)
        paint.shader = null

        if (page != Page.EMOJI && page != Page.CLIPBOARD && settings.suggestions) {
            paint.color = colors.divider
            for (x in floatArrayOf(40f, 146f, 251f, 357f)) canvas.drawRect(box(x, 12f, 1f, 24f), paint)
        }

        // появление новой раскладки: проявление и небольшой сдвиг
        val shown = progress(pageTime, 230)
        for (key in keys) {
            val fixed = key.type == Type.SUGGESTION || key.type == Type.TOGGLE ||
                key.type == Type.SPACE || key.type == Type.ENTER || key.type == Type.MIC
            if (shown < 1f && !fixed) {
                val dx = pageSlide * (1f - shown) * 60f * unit
                val dy = if (pageSlide == 0f) (1f - shown) * 10f * unit else 0f
                val save = canvas.saveLayerAlpha(
                    key.box.left + dx - 2, key.box.top + dy - 2,
                    key.box.right + dx + 2, key.box.bottom + dy + 4 * unit, (255 * shown).toInt(),
                )
                canvas.translate(dx, dy)
                draw(canvas, key)
                canvas.restoreToCount(save)
            } else draw(canvas, key)
        }
        if (page == Page.EMOJI && emojiPanel.draw(canvas, colors)) animating = true
        if (page == Page.CLIPBOARD && clipboardPanel.draw(canvas, colors)) animating = true
        if (settings.popup && !swiping) {
            pressed.values.lastOrNull { it.type == Type.CHAR }?.let { popup(canvas, it) }
        }
        drawTrail(canvas)
        if (animating) postInvalidateOnAnimation()
    }

    /** След за пальцем: чем дальше от конца, тем тоньше и прозрачнее. */
    private fun drawTrail(canvas: Canvas) {
        if (trail.size < 2 || !(swiping || trailEnd != 0L)) return
        var fade = 1f
        if (!swiping) {
            fade = 1f - progress(trailEnd, 250)
            if (fade <= 0f) { trail.clear(); trailEnd = 0L; return }
        }
        val from = maxOf(1, trail.size - 40)
        for (i in from until trail.size) {
            val t = (i - from + 1f) / (trail.size - from)
            stroke(colors.accent, 2f + 6f * t)
            paint.alpha = (220 * t * fade).toInt()
            canvas.drawLine(trail[i - 1].x, trail[i - 1].y, trail[i].x, trail[i].y, paint)
        }
        paint.alpha = 255
    }

    private fun mix(a: Int, b: Int, t: Float) = Color.argb(
        (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )

    private fun draw(canvas: Canvas, key: Key) {
        val glow = glow(key)
        val cx = key.box.centerX()
        val cy = key.box.centerY()
        // нажатая клавиша чуть проседает
        val save = canvas.save()
        if (settings.animations && glow > 0f && key.type != Type.SUGGESTION) {
            canvas.scale(1f - 0.05f * glow, 1f - 0.05f * glow, cx, cy)
        }
        val plain = mix(colors.key, colors.pressed, glow)
        val special = mix(colors.special, colors.pressed, glow)
        when (key.type) {
            Type.CHAR -> {
                background(canvas, key.box, plain)
                val label = when {
                    page != Page.LETTERS -> key.label
                    settings.uppercaseKeys || shift || caps -> key.label.uppercase()
                    else -> key.label
                }
                text(canvas, label, cx, cy, if (russian && page == Page.LETTERS) 20f else 22f)
            }
            Type.SHIFT -> {
                val on = shift || caps
                background(canvas, key.box, if (on) colors.accent else special)
                shiftIcon(canvas, cx, cy, if (on) colors.onAccent else colors.text)
            }
            Type.DELETE -> {
                background(canvas, key.box, special)
                deleteIcon(canvas, cx, cy)
            }
            Type.MODE, Type.SYMBOLS, Type.ABC -> {
                background(canvas, key.box, special)
                text(canvas, key.label, cx, cy, 16f)
            }
            Type.SPACE -> {
                background(canvas, key.box, plain)
                // после смены языка на пробеле ненадолго видно его название
                val t = (SystemClock.uptimeMillis() - languageTime) / 1000f
                if (t < 1f) {
                    animating = true
                    val alpha = ((1f - t) * 3f).coerceIn(0f, 1f)
                    text(canvas, if (russian) "Русский" else "English", cx, cy, 16f, mix(colors.text and 0x00FFFFFF, colors.text, alpha))
                }
                if (settings.languages == 0) {
                    text(canvas, if (russian) "RU EN" else "EN RU", key.box.right - 24f * unit, key.box.bottom - 10f * unit, 10f, colors.hint)
                }
            }
            Type.ENTER -> {
                background(canvas, key.box, special)
                enterIcon(canvas, cx, cy)
            }
            Type.EMOJI -> {
                background(canvas, key.box, special)
                emojiIcon(canvas, cx, cy)
            }
            Type.MIC -> {
                background(canvas, key.box, special)
                micIcon(canvas, cx, cy)
            }
            Type.SUGGESTION -> {
                val strength = if (key.index == highlight) 1f else glow
                if (strength > 0f) {
                    background(canvas, RectF(key.box).apply { inset(5f * unit, 3f * unit) },
                        mix(colors.key and 0x00FFFFFF, colors.key, strength), false)
                }
                text(canvas, key.label, cx, cy, 16f, colors.text, key.box.width() - 12f * unit)
            }
            Type.TOGGLE -> toggleIcon(canvas, cx, cy)
            Type.CLIPBOARD -> {
                if (glow > 0f) background(canvas, RectF(key.box).apply { inset(2f * unit, 4f * unit) },
                    mix(colors.key and 0x00FFFFFF, colors.key, glow), false)
                clipboardIcon(canvas, cx, cy)
            }
            Type.TAB -> {
                if (key.index == emojiPanel.current) {
                    background(canvas, RectF(key.box).apply { inset(0f, 6f * unit) }, colors.key, false)
                }
                text(canvas, key.label, cx, cy, 18f)
            }
        }
        canvas.restoreToCount(save)
    }

    private fun shown(label: String) = if (page == Page.LETTERS && (shift || caps)) label.uppercase() else label

    private fun background(canvas: Canvas, box: RectF, color: Int, shadow: Boolean = true) {
        paint.style = Paint.Style.FILL
        val r = colors.radius * unit
        if (shadow && colors.shadow != 0) {
            paint.color = colors.shadow
            canvas.drawRoundRect(box.left, box.top + unit, box.right, box.bottom + 1.4f * unit, r, r, paint)
        }
        paint.color = color
        canvas.drawRoundRect(box, r, r, paint)
        if (shadow && colors.border != 0) {
            stroke(colors.border, 1f)
            canvas.drawRoundRect(box, r, r, paint)
            paint.style = Paint.Style.FILL
        }
    }

    private fun text(canvas: Canvas, s: String, x: Float, y: Float, size: Float, color: Int = colors.text, maxWidth: Float = 0f) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.typeface = typeface
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * unit
        if (maxWidth > 0) {
            val w = paint.measureText(s)
            if (w > maxWidth) paint.textSize *= maxWidth / w
        }
        canvas.drawText(s, x, y - (paint.ascent() + paint.descent()) / 2, paint)
    }

    private fun popup(canvas: Canvas, key: Key) {
        val grow = progress(popupTime, 110)
        val box = RectF(key.box).apply {
            inset(-7f * unit * grow, 0f)
            offset(0f, -48f * unit * grow)
            if (left < 2f) offset(2f - left, 0f)
            if (right > width - 2f) offset(width - 2f - right, 0f)
            if (top < 0f) offset(0f, -top)
        }
        background(canvas, box, colors.popup or 0xFF000000.toInt())
        text(canvas, alternate ?: shown(key.label), box.centerX(), box.centerY(), 22f + 10f * grow)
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
        stroke(colors.text)
        val p = path(cx, cy, -11f, 0f, -5f, -8f, 11f, -8f, 11f, 8f, -5f, 8f)
        p.close()
        canvas.drawPath(p, paint)
        canvas.drawPath(path(cx, cy, -1f, -4f, 7f, 4f), paint)
        canvas.drawPath(path(cx, cy, 7f, -4f, -1f, 4f), paint)
    }

    private fun enterIcon(canvas: Canvas, cx: Float, cy: Float) {
        stroke(colors.text)
        canvas.drawPath(path(cx, cy, 2f, -7f, 10f, -7f, 10f, 2f, -10f, 2f), paint)
        canvas.drawPath(path(cx, cy, -5f, -3f, -10f, 2f, -5f, 7f), paint)
    }

    private fun clipboardIcon(canvas: Canvas, cx: Float, cy: Float) {
        stroke(colors.text, 1.4f)
        canvas.drawRoundRect(cx - 7f * unit, cy - 8f * unit, cx + 7f * unit, cy + 10f * unit, 2.5f * unit, 2.5f * unit, paint)
        canvas.drawRoundRect(cx - 3.5f * unit, cy - 11f * unit, cx + 3.5f * unit, cy - 6f * unit, 1.5f * unit, 1.5f * unit, paint)
        canvas.drawLine(cx - 3.5f * unit, cy - 1f * unit, cx + 3.5f * unit, cy - 1f * unit, paint)
        canvas.drawLine(cx - 3.5f * unit, cy + 4f * unit, cx + 3.5f * unit, cy + 4f * unit, paint)
    }

    private fun toggleIcon(canvas: Canvas, cx: Float, cy: Float) {
        val color = if (autocorrectOn) colors.text else colors.hint
        stroke(color, 1.4f)
        for (dy in floatArrayOf(-5f, 0f, 5f)) {
            canvas.drawPath(path(cx, cy, if (dy == 0f) -9f else -11f, dy, -5f, dy), paint)
        }
        text(canvas, "A", cx + 4f * unit, cy, 18f, color)
    }

    private fun emojiIcon(canvas: Canvas, cx: Float, cy: Float) {
        stroke(colors.text)
        canvas.drawCircle(cx, cy, 10.5f * unit, paint)
        canvas.drawArc(cx - 5.5f * unit, cy - 5f * unit, cx + 5.5f * unit, cy + 6f * unit, 25f, 130f, false, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx - 3.6f * unit, cy - 3f * unit, 1.5f * unit, paint)
        canvas.drawCircle(cx + 3.6f * unit, cy - 3f * unit, 1.5f * unit, paint)
    }

    private fun micIcon(canvas: Canvas, cx: Float, cy: Float) {
        stroke(colors.text)
        canvas.drawRoundRect(cx - 3.8f * unit, cy - 11f * unit, cx + 3.8f * unit, cy + 2f * unit, 3.8f * unit, 3.8f * unit, paint)
        canvas.drawArc(cx - 7f * unit, cy - 8f * unit, cx + 7f * unit, cy + 6f * unit, 0f, 180f, false, paint)
        canvas.drawLine(cx, cy + 6f * unit, cx, cy + 10f * unit, paint)
        canvas.drawLine(cx - 4.5f * unit, cy + 10f * unit, cx + 4.5f * unit, cy + 10f * unit, paint)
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
        if (page == Page.EMOJI && emojiPanel.touch(event)) return true
        if (page == Page.CLIPBOARD && clipboardPanel.touch(event)) return true
        val i = event.actionIndex
        val id = event.getPointerId(i)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // быстрый набор двумя пальцами: предыдущая буква вводится сразу
                for ((other, key) in pressed.toMap()) if (key.type == Type.CHAR || key.type == Type.SPACE) release(other)
                val key = keyAt(event.getX(i), event.getY(i)) ?: return true
                press(id, key, event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (p in 0 until event.pointerCount) {
                val pid = event.getPointerId(p)
                val key = pressed[pid] ?: continue
                if (key.type == Type.SPACE) {
                    if (!swiped && abs(event.getX(p) - downX) > 50f * unit) swiped = true
                } else if (pid == trailPointer && swiping) {
                    for (h in 0 until event.historySize) {
                        trail.add(SwipeDecoder.Point(event.getHistoricalX(p, h), event.getHistoricalY(p, h)))
                    }
                    trail.add(SwipeDecoder.Point(event.getX(p), event.getY(p)))
                    invalidate()
                } else if (key.type == Type.CHAR && alternate == null) {
                    val next = keyAt(event.getX(p), event.getY(p))
                    if (pid == trailPointer) {
                        trail.add(SwipeDecoder.Point(event.getX(p), event.getY(p)))
                        // палец ушёл дальше одной клавиши — это свайп
                        val far = hypot(event.getX(p) - trail[0].x, event.getY(p) - trail[0].y) > 36f * unit
                        if (far && next != null && next != key && next.type == Type.CHAR) {
                            swiping = true
                            cancelLongPress()
                            invalidate()
                            continue
                        }
                    }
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

    private fun press(id: Int, key: Key, x: Float, y: Float) {
        pressed[id] = key
        alternate = null
        popupTime = SystemClock.uptimeMillis()
        listener.onFeedback(this)
        if (key.type == Type.CHAR && page == Page.LETTERS && settings.swipe && key.label.single().isLetter()) {
            trailPointer = id
            swiping = false
            trailEnd = 0L
            trail.clear()
            trail.add(SwipeDecoder.Point(x, y))
        }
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
            Type.EMOJI -> longPress = Runnable {
                pressed.remove(id)
                switchTo(Page.CLIPBOARD)
            }.also { handler.postDelayed(it, 400) }
            Type.TOGGLE -> longPress = Runnable {
                pressed.remove(id)
                listener.onSettings()
            }.also { handler.postDelayed(it, 450) }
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
        released[id(key)] = SystemClock.uptimeMillis()
        if (id == trailPointer) {
            trailPointer = -1
            if (swiping) {
                finishSwipe()
                return
            }
        }
        when (key.type) {
            Type.DELETE -> handler.removeCallbacks(repeatDelete)
            Type.CHAR -> {
                val text = alternate ?: shown(key.label)
                alternate = null
                if (shift && !caps && page == Page.LETTERS) shift = false
                listener.onText(text)
                // апостроф возвращает на буквы, как в iOS
                if (page == Page.NUMBERS && text == "'") switchTo(Page.LETTERS)
            }
            Type.SPACE -> if (swiped && settings.languages == 0) {
                russian = !russian
                listener.onLanguage(russian)
                languageTime = SystemClock.uptimeMillis()
                transition(if (russian) 1f else -1f)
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
            Type.CLIPBOARD -> switchTo(Page.CLIPBOARD)
            Type.TAB -> emojiPanel.jump(key.index)
            Type.SUGGESTION -> if (key.label.isNotEmpty()) listener.onSuggestion(key.index)
            Type.TOGGLE -> listener.onToggleAutocorrect()
            Type.MIC -> listener.onMic()
            Type.SHIFT -> {}
        }
        invalidate()
    }

    private fun finishSwipe() {
        swiping = false
        trailEnd = SystemClock.uptimeMillis()
        val letters = keys.filter { it.type == Type.CHAR && it.label.single().isLetter() }
        if (letters.isNotEmpty()) {
            listener.onSwipe(
                trail.toList(),
                letters.associate { it.label.single() to SwipeDecoder.Point(it.box.centerX(), it.box.centerY()) },
                letters.first().box.width(), shift, caps,
            )
            if (!caps) shift = false
        }
        invalidate()
    }

    private fun transition(slide: Float) {
        pageTime = SystemClock.uptimeMillis()
        pageSlide = slide
        released.clear()
    }

    private fun switchTo(next: Page) {
        transition(0f)
        emojiPanel.reset()
        clipboardPanel.reset()
        if (next == Page.CLIPBOARD) clipboardPanel.open()
        if (next == Page.EMOJI) emojiPanel.open()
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
        trailPointer = -1
        swiping = false
        trail.clear()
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
        const val KEY_H = 45f
        const val PITCH = 56f
        const val ROW1 = 52f
        const val ROW3 = ROW1 + 2 * PITCH
        const val ROW4 = ROW1 + 3 * PITCH
        const val HEIGHT = ROW4 + KEY_H + 9f

        val EN = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val RU = listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю")
        val ALTERNATES = mapOf("е" to "ё", "ь" to "ъ", "." to "…", "-" to "—", "0" to "°", "\"" to "«", "?" to "¿", "!" to "¡")
    }
}

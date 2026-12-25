package com.rockomnadzor.ioskeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Переключатель как в iOS 26: дорожка 64×28, ползунок-«таблетка» 36×24. Под пальцем ползунок
 * вырастает в полтора раза и становится стеклом, едет за пальцем, на ходу вытягивается и
 * садится на место на пружине.
 */
@SuppressLint("ViewConstructor")
class GlassSwitch(
    context: Context,
    checked: Boolean,
    private val dark: Boolean,
    private val onChange: (Boolean) -> Unit,
) : View(context) {
    var isOn = checked
        private set

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val thumb = RectF()
    private val box = RectF()

    /** Пружина: сила тянет к месту, тормоз не даёт болтаться. */
    private class Spring(var value: Float, private val force: Float, soft: Float) {
        var target = value
        var speed = 0f
        private val brake = 2 * soft * sqrt(force)

        fun step(dt: Float) {
            speed += (target - value) * force * dt
            speed -= speed * brake * dt
            value += speed * dt
        }

        fun rest(precision: Float): Boolean {
            if (abs(target - value) > precision || abs(speed) > precision * 10) return false
            value = target
            speed = 0f
            return true
        }
    }

    // центр ползунка, его высота и «стеклянность»
    private val x = Spring(if (checked) ON else OFF, 380f, 0.8f)
    private val size = Spring(REST, 380f, 0.8f)
    private val glass = Spring(0f, 380f, 1f)
    private var frameTime = 0L
    private var downX = 0f
    private var startX = 0f
    private var downTime = 0L
    private var dragged = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val release = Runnable {
        size.target = REST
        glass.target = 0f
        animateSprings()
    }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(((TRACK_W + 2 * PAD_X) * d).toInt(), ((TRACK_H + 2 * PAD_Y) * d).toInt())
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(release)
                downX = event.x
                startX = x.target
                downTime = event.eventTime
                dragged = false
                press()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                if (!dragged && abs(dx) > slop) {
                    dragged = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragged) {
                    x.target = (startX + dx / d).coerceIn(OFF, ON)
                    animateSprings()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragged) set(x.target > (OFF + ON) / 2) else performClick()
                letGo(event.eventTime)
            }
            MotionEvent.ACTION_CANCEL -> {
                x.target = if (isOn) ON else OFF
                letGo(event.eventTime)
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        set(!isOn)
        return true
    }

    /** Переключение нажатием на строку: ползунок коротко становится стеклом. */
    fun toggle() {
        removeCallbacks(release)
        press()
        performClick()
        postDelayed(release, HOLD)
    }

    private fun press() {
        size.target = PRESSED
        glass.target = 1f
        animateSprings()
    }

    private fun letGo(time: Long) {
        // быстрый тап тоже должен успеть показать стекло
        postDelayed(release, (HOLD - (time - downTime)).coerceIn(0, HOLD))
    }

    private fun set(value: Boolean) {
        x.target = if (value) ON else OFF
        animateSprings()
        if (value == isOn) return
        isOn = value
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        onChange(value)
    }

    private fun animateSprings() {
        if (frameTime == 0L) frameTime = System.nanoTime()
        postInvalidateOnAnimation()
    }

    private fun advance() {
        if (frameTime == 0L) return
        val now = System.nanoTime()
        var left = min((now - frameTime) / 1e9f, 0.064f)
        frameTime = now
        while (left > 0f) {
            val dt = min(left, 0.004f)
            x.step(dt)
            size.step(dt)
            glass.step(dt)
            left -= dt
        }
        val still = x.rest(0.05f) and size.rest(0.05f) and glass.rest(0.005f)
        if (still) frameTime = 0L else postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        advance()
        canvas.save()
        canvas.scale(d, d)
        canvas.translate(PAD_X, PAD_Y)

        val on = ((x.value - OFF) / (ON - OFF)).coerceIn(0f, 1f)
        val color = mix(if (dark) 0xFF39393D.toInt() else 0xFFE9E9EB.toInt(), 0xFF34C759.toInt(), on)
        box.set(0f, 0f, TRACK_W, TRACK_H)
        capsule(canvas, box, color)

        // чем быстрее ползунок, тем он длиннее и тоньше
        val stretch = min(abs(x.speed) / 1400f, 0.18f)
        val width = size.value * 1.5f * (1 + stretch)
        val height = size.value / (1 + stretch)
        thumb.set(x.value - width / 2, (TRACK_H - height) / 2, x.value + width / 2, (TRACK_H + height) / 2)

        // нейтральная мягкая тень в три слоя
        for (i in 3 downTo 1) {
            box.set(thumb)
            box.inset(-i * 0.6f, -i * 0.6f)
            box.offset(0f, 1.2f + i * 0.5f)
            capsule(canvas, box, Color.argb(0x0E, 0, 0, 0))
        }

        val g = glass.value.coerceIn(0f, 1f)
        if (g > 0.01f) {
            // стекло: под ним видна увеличенная середина и уменьшенная копия дорожки
            canvas.save()
            clip.reset()
            clip.addRoundRect(thumb, thumb.height() / 2, thumb.height() / 2, Path.Direction.CW)
            canvas.clipPath(clip)
            capsule(canvas, thumb, if (dark) 0xFF2C2C2E.toInt() else 0xFFF9FAF9.toInt())
            box.set(0f, 0f, TRACK_W, TRACK_H)
            val cx = thumb.centerX()
            val cy = thumb.centerY()
            box.set(cx + (box.left - cx) * LENS, cy + (box.top - cy) * LENS,
                cx + (box.right - cx) * LENS, cy + (box.bottom - cy) * LENS)
            capsule(canvas, box, color)
            canvas.restore()
        }
        capsule(canvas, thumb, Color.argb((255 * (1 - g)).toInt(), 255, 255, 255))

        if (g > 0.01f) {
            // кромка линзы: цвет дорожки с бликом сверху
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.6f
            paint.color = -1
            val edge = mix(color, if (dark) 0xFF8E8E93.toInt() else 0xFF9A9DA3.toInt(), 0.35f * (1 - on))
            paint.shader = LinearGradient(0f, thumb.top, 0f, thumb.bottom,
                intArrayOf(edge, mix(edge, -1, 0.8f), edge), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            paint.alpha = (255 * g).toInt()
            box.set(thumb)
            box.inset(0.8f, 0.8f)
            canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, paint)
            paint.shader = null
            paint.strokeWidth = 0.8f
            paint.color = Color.argb(((if (dark) 0x66 else 0xF0) * g).toInt(), 255, 255, 255)
            box.inset(1.4f, 1.4f)
            canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, paint)
            paint.style = Paint.Style.FILL
        }
        canvas.restore()
    }

    private fun capsule(canvas: Canvas, rect: RectF, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        canvas.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, paint)
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun channel(from: Int, to: Int) = (from + (to - from) * t).toInt()
        return Color.argb(channel(Color.alpha(a), Color.alpha(b)), channel(Color.red(a), Color.red(b)),
            channel(Color.green(a), Color.green(b)), channel(Color.blue(a), Color.blue(b)))
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        @Suppress("DEPRECATION")
        info.isChecked = isOn
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(release)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TRACK_W = 64f
        const val TRACK_H = 28f
        const val PAD_X = 16f
        const val PAD_Y = 10f
        const val REST = 24f
        const val PRESSED = 36f
        const val OFF = 20f
        const val ON = 44f
        const val LENS = 0.75f
        const val HOLD = 220L
    }
}

package com.rockomnadzor.ioskeyboard

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import android.provider.Settings as SystemSettings

/** Экран установки и настроек в стиле iOS. */
class SetupActivity : Activity() {
    private lateinit var settings: Settings
    private lateinit var font: Typeface
    private var scrollY = 0

    private val dark get() = settings.dark
    private val background get() = if (dark) 0xFF000000.toInt() else 0xFFF2F2F7.toInt()
    private val card get() = if (dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
    private val main get() = if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    private val gray = 0xFF8E8E93.toInt()
    private val blue = 0xFF0A84FF.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        build()
    }

    private fun build() {
        font = settings.typeface()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }
        root.addView(label("Клавиатура", 34f, main).apply { setPadding(dp(4), 0, 0, dp(8)) })

        root.section("Установка",
            action("Включить клавиатуру") { startActivity(Intent(SystemSettings.ACTION_INPUT_METHOD_SETTINGS)) },
            action("Выбрать клавиатуру") { getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
        )

        root.section("Проверка", EditText(this).apply {
            hint = "Напиши что-нибудь"
            typeface = font
            textSize = 17f
            setTextColor(main)
            setHintTextColor(gray)
            background = null
            setPadding(dp(16), dp(14), dp(16), dp(14))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
        })

        root.section("Стиль клавиатуры", styles())

        root.section("Своё фото на фоне",
            action("Выбрать фото") { pick("image/*", 2) },
            choice("Затемнение", listOf("Слабое", "Среднее", "Сильное"), settings.photoDim) { settings.photoDim = it },
            action("Убрать фото") { settings.photo.delete(); rebuild() },
        )

        root.section("Оформление",
            toggle("Светлая/тёмная iOS как в системе", settings.followSystem) { settings.followSystem = it; rebuild() },
            choice("Высота клавиш", listOf("Низкие", "Обычные", "Высокие"), settings.height) { settings.height = it },
            toggle("Заглавные буквы на клавишах", settings.uppercaseKeys) { settings.uppercaseKeys = it },
            toggle("Анимации", settings.animations) { settings.animations = it },
            toggle("Объёмный дизайн", settings.rich) { settings.rich = it },
            toggle("Подсветка нажатий", settings.keyGlow) { settings.keyGlow = it },
            toggle("Увеличение буквы при нажатии", settings.popup) { settings.popup = it },
            toggle("Ряд цифр сверху", settings.numberRow) { settings.numberRow = it },
            toggle("Маленькие цифры на верхних буквах", settings.hints) { settings.hints = it },
            choice("Одной рукой", listOf("Выкл", "Слева", "Справа"), settings.oneHand) { settings.oneHand = it },
            action("Выбрать свой шрифт (.ttf, .otf)") { pick("*/*", 1) },
            action("Вернуть стандартный шрифт") { settings.customFont.delete(); rebuild() },
        )

        root.section("Ввод",
            choice("Языки", listOf("EN и RU", "EN", "RU"), settings.languages) { settings.languages = it },
            toggle("Ввод свайпом по буквам", settings.swipe) { settings.swipe = it },
            toggle("Подсказки", settings.suggestions) { settings.suggestions = it },
            toggle("Автоисправление", settings.autocorrect) { settings.autocorrect = it },
            toggle("Заглавная в начале предложения", settings.autoCaps) { settings.autoCaps = it },
            toggle("Точка по двойному пробелу", settings.doubleSpace) { settings.doubleSpace = it },
        )

        root.section("Умные функции",
            toggle("Курсор зажатым пробелом", settings.trackpad) { settings.trackpad = it },
            toggle("Калькулятор и эмодзи в подсказках", settings.smart) { settings.smart = it },
            toggle("Запоминать мои слова", settings.learn) { settings.learn = it },
            action("Мои замены (спс → спасибо)") { editReplacements() },
            action("Забыть выученные слова") {
                settings.learned = ""
                Toast.makeText(this, "Забыто", Toast.LENGTH_SHORT).show()
            },
        )

        root.section("Буфер обмена",
            toggle("Сохранять историю", settings.clipboard) { settings.clipboard = it },
            action("Очистить историю") {
                ClipHistory(this).clear()
                Toast.makeText(this, "Очищено, закреплённое осталось", Toast.LENGTH_SHORT).show()
            },
        )

        root.section("Отклик",
            toggle("Звук клавиш", settings.sound) { settings.sound = it },
            toggle("Вибрация", settings.vibration) { settings.vibration = it },
        )

        root.addView(label(
            "Свайп по пробелу меняет язык, а если пробел зажать, палец двигает курсор. " +
                "Нажми «123», доведи до символа и отпусти — вернёшься к буквам. Долгое удержание стирания удаляет слова. " +
                "Долгое нажатие на микрофон включает режим одной руки. Двойной тап по Shift включает Caps Lock. " +
                "Долгое нажатие на кнопку справа от подсказок открывает настройки. Буфер обмена — кнопка слева от подсказок " +
                "или долгое нажатие на клавишу эмодзи. " +
                "Настройки применяются при следующем открытии клавиатуры.", 13f, gray,
        ).apply { setPadding(dp(16), dp(16), dp(16), 0) })

        val scroll = ScrollView(this).apply {
            addView(root)
            isVerticalScrollBarEnabled = false
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(this@SetupActivity.background)
            fitsSystemWindows = true
            addView(scroll)
        })
        scroll.post { scroll.scrollTo(0, scrollY) }
        window.decorView.setBackgroundColor(background)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
        }
        this.scroll = scroll
    }

    private var scroll: ScrollView? = null

    private fun rebuild() {
        scrollY = scroll?.scrollY ?: 0
        build()
    }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        typeface = font
        setTextColor(color)
    }

    private fun LinearLayout.section(title: String, vararg rows: View) {
        addView(label(title.uppercase(), 13f, gray).apply { setPadding(dp(16), dp(20), 0, dp(8)) })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = round(card, 14)
            rows.forEachIndexed { i, row ->
                if (i > 0) {
                    addView(View(context).apply { setBackgroundColor(0x338E8E93) },
                        LinearLayout.LayoutParams(-1, 1).apply { leftMargin = dp(16) })
                }
                addView(row, LinearLayout.LayoutParams(-1, -2))
            }
        })
    }

    private fun action(title: String, run: () -> Unit) = label(title, 17f, blue).apply {
        setPadding(dp(16), dp(14), dp(16), dp(14))
        setOnClickListener { run() }
    }

    @Suppress("UseSwitchCompatOrMaterialCode")
    private fun toggle(title: String, value: Boolean, set: (Boolean) -> Unit) = Switch(this).apply {
        text = title
        typeface = font
        textSize = 17f
        setTextColor(main)
        isChecked = value
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        trackTintList = ColorStateList(states, intArrayOf(0xFF34C759.toInt(), gray))
        thumbTintList = ColorStateList.valueOf(0xFFFFFFFF.toInt())
        setPadding(dp(16), dp(12), dp(12), dp(12))
        setOnCheckedChangeListener { _, on -> set(on) }
    }

    /** Название и сегментированный переключатель. */
    private fun choice(title: String, options: List<String>, value: Int, set: (Int) -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addView(label(title, 17f, main).apply { setPadding(0, 0, 0, dp(8)) })
            val bar = LinearLayout(context).apply {
                background = round(0x2E8E8E93, 9)
                setPadding(dp(2), dp(2), dp(2), dp(2))
            }
            val selected = if (dark) 0xFF636366.toInt() else 0xFFFFFFFF.toInt()
            val items = options.map { label(it, 14f, main).apply { gravity = Gravity.CENTER; setPadding(0, dp(7), 0, dp(7)) } }
            items.forEachIndexed { i, item ->
                item.background = if (i == value) round(selected, 7) else null
                item.setOnClickListener {
                    items.forEachIndexed { j, other -> other.background = if (i == j) round(selected, 7) else null }
                    set(i)
                }
                bar.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
            }
            addView(bar, LinearLayout.LayoutParams(-1, -2))
        }

    /** Карточки стилей с миниатюрами, по две в ряд. */
    private fun styles() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        Style.ALL.withIndex().chunked(2).forEach { pair ->
            val line = LinearLayout(context)
            pair.forEach { (i, style) ->
                val selected = !settings.followSystem && settings.style == i
                line.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    background = round(0, 12).apply { if (selected) setStroke(dp(2), blue) }
                    addView(StylePreview(context, style, font), LinearLayout.LayoutParams(-1, dp(92)))
                    addView(label(style.name, 13f, if (selected) blue else main).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(6), 0, 0)
                    })
                    setOnClickListener {
                        settings.style = i
                        settings.followSystem = false
                        rebuild()
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            if (pair.size == 1) line.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun editReplacements() {
        val input = EditText(this).apply {
            setText(settings.replacements)
            hint = "спс=спасибо\nпж=пожалуйста"
            minLines = 6
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Замены: по одной на строку")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ -> settings.replacements = input.text.toString() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun pick(mime: String, code: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mime
        }, code)
    }

    /** Уменьшаем фото, чтобы клавиатура открывалась быстро. */
    private fun savePhoto(uri: android.net.Uri): Boolean = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        val image = contentResolver.openInputStream(uri)!!.use {
            android.graphics.BitmapFactory.decodeStream(it, null, options)
        }!!
        settings.photo.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
    }.getOrDefault(false)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        if (requestCode == 2) {
            val saved = savePhoto(uri)
            Toast.makeText(this, if (saved) "Фото установлено" else "Не получилось открыть фото", Toast.LENGTH_SHORT).show()
            rebuild()
            return
        }
        val temp = java.io.File(cacheDir, "font")
        val ok = runCatching {
            contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
            // Android молча подставляет стандартный шрифт вместо битого файла
            Typeface.createFromFile(temp) != Typeface.DEFAULT
        }.getOrDefault(false)
        if (ok) temp.copyTo(settings.customFont, overwrite = true)
        temp.delete()
        Toast.makeText(this, if (ok) "Шрифт установлен" else "Это не файл шрифта", Toast.LENGTH_SHORT).show()
        rebuild()
    }
}

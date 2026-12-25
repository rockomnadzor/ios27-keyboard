package com.rockomnadzor.ioskeyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import java.io.File

/** Все настройки клавиатуры. */
class Settings(private val context: Context) {
    val prefs = context.getSharedPreferences("kb", Context.MODE_PRIVATE)

    var autocorrect by bool("autocorrect", true)
    var autoCaps by bool("autocaps", true)
    var doubleSpace by bool("doublespace", true)
    var suggestions by bool("suggestions", true)
    var uppercaseKeys by bool("uppercase", true)
    var popup by bool("popup", true)
    var animations by bool("animations", true)
    var sound by bool("sound", true)
    var vibration by bool("vibration", true)
    var russian by bool("russian", false)
    var clipboard by bool("clipboard", true)
    var swipe by bool("swipe", true)
    var numberRow by bool("numberrow", false)
    var hints by bool("hints", true)
    var learn by bool("learn", true)
    var smart by bool("smart", true)
    var trackpad by bool("trackpad", true)
    var rich by bool("rich", true)
    var keyGlow by bool("keyglow", true)
    /** 0 обычная, 1 под левую руку, 2 под правую */
    var oneHand by int("onehand", 0)
    /** затемнение фото: 0 слабое, 1 среднее, 2 сильное */
    var photoDim by int("photodim", 1)

    var replacements: String
        get() = prefs.getString("replacements", "").orEmpty()
        set(value) = prefs.edit().putString("replacements", value).apply()
    var learned: String
        get() = prefs.getString("learned", "").orEmpty()
        set(value) = prefs.edit().putString("learned", value).apply()

    val photo get() = File(context.filesDir, "background.jpg")

    /** номер в Style.ALL */
    var style by int("style", prefs.getInt("theme", 0).coerceIn(0, 1))
    /** светлая или тёмная iOS по настройке системы */
    var followSystem by bool("followsystem", prefs.getInt("theme", 0) == 2)
    /** 0 низкая, 1 обычная, 2 высокая */
    var height by int("height", 1)
    /** 0 EN и RU, 1 только EN, 2 только RU */
    var languages by int("languages", 0)

    var recentEmoji: List<String>
        get() = prefs.getString("recent", "").orEmpty().split(' ').filter { it.isNotEmpty() }
        set(value) = prefs.edit().putString("recent", value.joinToString(" ")).apply()

    val current: Style
        get() {
            if (photo.exists()) return Style.PHOTO
            if (!followSystem) return Style.ALL.getOrElse(style) { Style.ALL[0] }
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            return Style.ALL[if (night) Style.DARK_INDEX else Style.LIGHT_INDEX]
        }

    val dark get() = current.dark

    val customFont get() = File(context.filesDir, "custom_font")

    fun typeface(): Typeface =
        runCatching { if (customFont.exists()) Typeface.createFromFile(customFont) else null }.getOrNull()
            ?: Typeface.createFromAsset(context.assets, "fonts/inter.ttf")

    private fun bool(key: String, def: Boolean) = object : kotlin.properties.ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getBoolean(key, def)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Boolean) =
            prefs.edit().putBoolean(key, value).apply()
    }

    private fun int(key: String, def: Int) = object : kotlin.properties.ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) = prefs.getInt(key, def)
        override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: Int) =
            prefs.edit().putInt(key, value).apply()
    }
}

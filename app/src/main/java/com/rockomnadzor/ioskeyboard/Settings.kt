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

    /** 0 тёмная, 1 светлая, 2 как в системе */
    var theme by int("theme", 0)
    /** 0 низкая, 1 обычная, 2 высокая */
    var height by int("height", 1)
    /** 0 EN и RU, 1 только EN, 2 только RU */
    var languages by int("languages", 0)

    val dark: Boolean
        get() = when (theme) {
            0 -> true
            1 -> false
            else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }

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

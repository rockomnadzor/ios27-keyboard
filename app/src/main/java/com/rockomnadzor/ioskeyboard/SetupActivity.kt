package com.rockomnadzor.ioskeyboard

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class SetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "iOS 27 Keyboard"
            textSize = 28f
            setPadding(0, 0, 0, pad)
        })
        root.addView(Button(this).apply {
            text = "1. Включить клавиатуру"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "2. Выбрать клавиатуру"
            setOnClickListener {
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }
        })
        root.addView(EditText(this).apply {
            hint = "3. Проверь здесь"
            setHintTextColor(Color.GRAY)
            minLines = 3
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
        })
        root.addView(TextView(this).apply {
            text = "Свайп по пробелу — смена языка EN/RU.\n" +
                "Двойной тап по Shift — Caps Lock.\n" +
                "Долгое нажатие на е и ь — ё и ъ.\n" +
                "Кнопка справа от подсказок — вкл/выкл автоисправление."
            setPadding(0, pad, 0, 0)
        })
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
    }
}

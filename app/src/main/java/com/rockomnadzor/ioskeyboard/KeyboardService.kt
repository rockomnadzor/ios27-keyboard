package com.rockomnadzor.ioskeyboard

import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.text.InputType
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

class KeyboardService : InputMethodService(), KeyboardView.Listener {
    private var view: KeyboardView? = null
    private val correctors = ConcurrentHashMap<String, Corrector>()
    private val settings by lazy { Settings(this) }
    private var secure = false
    private val clips by lazy { ClipHistory(this) }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip() }
    private var email = false

    /** Последнее автоисправление: что набрали и чем заменили (для отмены стиранием). */
    private var undo: Pair<String, String>? = null
    private var skipCorrection: String? = null
    /** Слово, только что набранное свайпом, и другие варианты для него. */
    private var swiped: Pair<String, List<String>>? = null

    private val autocorrect get() = settings.autocorrect

    override fun onCreate() {
        super.onCreate()
        getSystemService(ClipboardManager::class.java).addPrimaryClipChangedListener(clipListener)
        thread {
            load("en", "abcdefghijklmnopqrstuvwxyz'")
            load("ru", "абвгдежзийклмнопрстуфхцчшщъыьэюяё")
            view?.post { refresh() }
        }
    }

    override fun onDestroy() {
        getSystemService(ClipboardManager::class.java).removePrimaryClipChangedListener(clipListener)
        super.onDestroy()
    }

    private fun captureClip() {
        if (!settings.clipboard) return
        clips.capture()
        view?.clipsChanged()
    }

    private fun load(lang: String, abc: String) {
        assets.open("$lang.txt").bufferedReader().useLines { correctors[lang] = Corrector(it, abc) }
    }

    override fun onCreateInputView(): View = KeyboardView(this, this, settings).also { view = it }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        secure = (cls == InputType.TYPE_CLASS_TEXT && variation in listOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        email = cls == InputType.TYPE_CLASS_TEXT && variation in listOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
        )
        undo = null
        swiped = null
        view?.applySettings()
        tintSystemButtons()
        captureClip()
        view?.reset(numbers = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE)
        view?.autocorrectOn = autocorrect
        refresh()
    }

    /** На светлых стилях системные кнопки под клавиатурой должны быть тёмными. */
    private fun tintSystemButtons() {
        if (Build.VERSION.SDK_INT < 30) return
        val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.window?.insetsController?.setSystemBarsAppearance(if (settings.dark) 0 else light, light)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        refresh()
    }

    private val corrector get() = correctors[if (view?.russian == true) "ru" else "en"]

    private fun currentWord(): String {
        val before = currentInputConnection?.getTextBeforeCursor(48, 0) ?: return ""
        return before.takeLastWhile { it.isLetter() || it == '\'' || it == '-' }.toString()
            .trimStart('\'', '-')
    }

    /** Обновляет подсказки и авто-заглавную букву. */
    private fun refresh() {
        val v = view ?: return
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo ?: return
        val caps = settings.autoCaps && !email && !secure && ic.getCursorCapsMode(info.inputType) != 0
        v.autoShift(caps)

        val word = currentWord()
        val c = corrector
        val alternatives = swiped?.takeIf { it.first == word }?.second
        v.suggestions = when {
            alternatives != null -> alternatives
            secure || email -> emptyList()
            word.isEmpty() -> if (v.russian) listOf("Я", "Привет", "Не") else listOf("I", "The", "I’m")
            c == null -> listOf("“$word”")
            else -> {
                val fix = if (autocorrect) c.correction(word) else null
                val more = c.completions(word, 4).filter { it != word && it != fix }
                (listOf("“$word”") + listOfNotNull(fix) + more).take(3)
            }
        }
        v.highlight = if (alternatives == null && autocorrect && word.isNotEmpty() && !secure && !email &&
            v.suggestions.size > 1 && c?.correction(word) != null
        ) 1 else -1
    }

    private fun applyCorrection(separator: String) {
        undo = null
        if (!autocorrect || secure || email) return
        val ic = currentInputConnection ?: return
        val word = currentWord()
        if (word.isEmpty() || word == skipCorrection) return
        val fix = corrector?.correction(word) ?: return
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText(fix, 1)
        undo = word to fix + separator
    }

    override fun onSwipe(
        path: List<SwipeDecoder.Point>, keys: Map<Char, SwipeDecoder.Point>,
        keyWidth: Float, shift: Boolean, caps: Boolean,
    ) {
        val ic = currentInputConnection ?: return
        val dictionary = corrector?.words ?: return
        val found = SwipeDecoder.decode(path, keys, keyWidth, dictionary).map { word ->
            val fixed = if (word == "i" || word.startsWith("i'")) "I" + word.drop(1) else word
            when {
                caps -> fixed.uppercase()
                shift -> fixed.replaceFirstChar { it.uppercase() }
                else -> fixed
            }
        }
        val best = found.firstOrNull() ?: return
        // пробел между словами ставится сам
        val before = ic.getTextBeforeCursor(1, 0)?.lastOrNull()
        val space = if (!secure && !email && before != null && (before.isLetterOrDigit() || before in ".,!?;:)»")) " " else ""
        undo = null
        skipCorrection = null
        swiped = best to found.take(3)
        ic.commitText(space + best, 1)
        refresh()
    }

    override fun onText(text: String) {
        swiped = null
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        val c = text.singleOrNull()
        if (c != null && c in ".,!?;:") applyCorrection(text) else undo = null
        ic.commitText(text, 1)
        ic.endBatchEdit()
        refresh()
    }

    override fun onSpace() {
        swiped = null
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (settings.doubleSpace && !secure && !email && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            undo = null
        } else {
            applyCorrection(" ")
            ic.commitText(" ", 1)
        }
        skipCorrection = null
        ic.endBatchEdit()
        refresh()
    }

    override fun onDelete() {
        val ic = currentInputConnection ?: return
        val last = undo
        undo = null
        // стирание сразу после свайпа убирает всё слово
        val whole = swiped?.first
        swiped = null
        if (whole != null && currentWord() == whole && ic.getSelectedText(0).isNullOrEmpty()) {
            ic.deleteSurroundingText(whole.length, 0)
            refresh()
            return
        }
        if (last != null && ic.getTextBeforeCursor(last.second.length, 0)?.toString() == last.second) {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(last.second.length, 0)
            ic.commitText(last.first, 1)
            ic.endBatchEdit()
            skipCorrection = last.first
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        refresh()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        applyCorrection("\n")
        undo = null
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 &&
            action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) ic.performEditorAction(action) else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        refresh()
    }

    override fun onSuggestion(index: Int) {
        val ic = currentInputConnection ?: return
        val shown = view?.suggestions?.getOrNull(index) ?: return
        val word = currentWord()
        val text = shown.removeSurrounding("“", "”")
        ic.beginBatchEdit()
        if (word.isNotEmpty()) ic.deleteSurroundingText(word.length, 0)
        ic.commitText("$text ", 1)
        ic.endBatchEdit()
        undo = null
        swiped = null
        refresh()
    }

    override fun onToggleAutocorrect() {
        val on = !autocorrect
        settings.autocorrect = on
        view?.autocorrectOn = on
        Toast.makeText(this, if (on) "Автоисправление включено" else "Автоисправление выключено", Toast.LENGTH_SHORT).show()
        refresh()
    }

    override fun onLanguage(russian: Boolean) {
        settings.russian = russian
        undo = null
        refresh()
    }

    override fun onMic() {
        val imm = getSystemService(InputMethodManager::class.java)
        for (ime in imm.enabledInputMethodList) {
            val voice = imm.getEnabledInputMethodSubtypeList(ime, true).firstOrNull { it.mode == "voice" } ?: continue
            if (Build.VERSION.SDK_INT >= 28) {
                switchInputMethod(ime.id, voice)
            } else {
                @Suppress("DEPRECATION")
                imm.setInputMethodAndSubtype(window.window!!.attributes.token, ime.id, voice)
            }
            return
        }
        Toast.makeText(this, "Голосовой ввод не найден", Toast.LENGTH_SHORT).show()
    }

    override fun onSettings() {
        startActivity(Intent(this, SetupActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onFeedback(source: View) {
        if (settings.vibration) source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (settings.sound) {
            getSystemService(AudioManager::class.java).playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.6f)
        }
    }
}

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

    private var private = false
    private var user = UserWords()
    private var replacements = emptyMap<String, String>()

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

    // без этого в горизонтальном режиме Android закрывает приложение своим полем ввода
    override fun onEvaluateFullscreenMode() = false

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
        user = UserWords(settings.learned)
        replacements = Smart.replacements(settings.replacements)
        // в режиме инкогнито ничего не запоминаем
        private = info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        view?.enterLabel = enterLabel(info)
        tintSystemButtons()
        captureClip()
        view?.reset(numbers = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE)
        view?.autocorrectOn = autocorrect
        refresh()
    }

    private fun action(info: EditorInfo?): Int {
        val options = info?.imeOptions ?: 0
        if (options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EditorInfo.IME_ACTION_NONE
        return options and EditorInfo.IME_MASK_ACTION
    }

    private fun enterLabel(info: EditorInfo) = when (action(info)) {
        EditorInfo.IME_ACTION_SEARCH -> "Найти"
        EditorInfo.IME_ACTION_SEND -> "Отпр."
        EditorInfo.IME_ACTION_GO -> "Перейти"
        EditorInfo.IME_ACTION_DONE -> "Готово"
        EditorInfo.IME_ACTION_NEXT -> "Далее"
        else -> ""
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        if (settings.learn) settings.learned = user.serialize()
    }

    private val learning get() = settings.learn && !secure && !email && !private

    private fun learn(word: String, weight: Int = 1) {
        if (!learning || word.isEmpty()) return
        val before = currentInputConnection?.getTextBeforeCursor(96, 0)?.toString().orEmpty().trimEnd()
        val previous = if (before.endsWith(word)) Smart.previousWord(before, word) else ""
        user.learn(previous, word, weight)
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
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val sum = if (settings.smart && !secure) Smart.calculate(before) else null
        var fix: String? = null
        v.suggestions = when {
            secure || email -> emptyList()
            sum != null -> listOf("= $sum")
            alternatives != null -> alternatives
            word.isEmpty() -> {
                // предсказываем следующее слово по тому, что пользователь писал раньше
                val next = if (learning && before.endsWith(" ")) user.next(Smart.previousWord(before, "")) else emptyList()
                (next + if (v.russian) listOf("Я", "Привет", "Не") else listOf("I", "The", "I’m")).distinct().take(3)
            }
            else -> {
                fix = replacement(word) ?: if (autocorrect && !user.known(word)) c?.correction(word) else null
                val own = if (settings.learn) user.completions(word).map { matchCase(word, it) } else emptyList()
                val emoji = if (settings.smart) Smart.emojiFor(word) else null
                val more = own + c?.completions(word, 4).orEmpty()
                val list = (listOf("“$word”") + listOfNotNull(fix) + more.filter { it != word && it != fix }).distinct()
                if (emoji != null) list.take(2) + emoji else list.take(3)
            }
        }
        v.highlight = if (fix != null && v.suggestions.size > 1) 1 else -1
    }

    private fun matchCase(typed: String, word: String) =
        if (typed.first().isUpperCase()) word.replaceFirstChar { it.uppercase() } else word

    private fun replacement(word: String) = replacements[word.lowercase()]?.let { matchCase(word, it) }

    private fun applyCorrection(separator: String) {
        undo = null
        if (secure || email) return
        val ic = currentInputConnection ?: return
        val word = currentWord()
        if (word.isEmpty()) return
        val fix = if (word == skipCorrection) null else replacement(word)
            ?: if (autocorrect && !user.known(word)) corrector?.correction(word) else null
        if (fix == null) {
            learn(word)
            return
        }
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
        learn(currentWord())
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
            // пользователь отменил замену: это его слово
            if (learning) user.learn("", last.first, 2)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        refresh()
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        undo = null
        swiped = null
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        if (before.isEmpty() || !ic.getSelectedText(0).isNullOrEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        } else {
            val trimmed = before.trimEnd()
            val word = trimmed.takeLastWhile { !it.isWhitespace() }
            ic.deleteSurroundingText(before.length - trimmed.length + word.length, 0)
        }
        refresh()
    }

    override fun onCursor(dx: Int, dy: Int) {
        val ic = currentInputConnection ?: return
        undo = null
        swiped = null
        // у края текста стрелки увели бы фокус из поля, поэтому проверяем
        repeat(kotlin.math.abs(dx).coerceAtMost(20)) {
            val rest = if (dx < 0) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
            if (!rest.isNullOrEmpty()) {
                sendDownUpKeyEvents(if (dx < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            }
        }
        repeat(kotlin.math.abs(dy).coerceAtMost(5)) {
            val rest = if (dy < 0) ic.getTextBeforeCursor(500, 0) else ic.getTextAfterCursor(500, 0)
            if (rest?.contains('\n') == true) {
                sendDownUpKeyEvents(if (dy < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
            }
        }
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        applyCorrection("\n")
        undo = null
        val action = action(currentInputEditorInfo)
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) ic.performEditorAction(action) else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        refresh()
    }

    override fun onSuggestion(index: Int) {
        val ic = currentInputConnection ?: return
        val shown = view?.suggestions?.getOrNull(index) ?: return
        // ответ калькулятора дописываем после «=»
        if (shown.startsWith("= ")) {
            ic.commitText(shown.substring(2), 1)
            refresh()
            return
        }
        val word = currentWord()
        // эмодзи добавляем после слова, а не вместо него
        if (word.isNotEmpty() && shown == Smart.emojiFor(word)) {
            ic.commitText(" $shown ", 1)
            refresh()
            return
        }
        val text = shown.removeSurrounding("“", "”")
        ic.beginBatchEdit()
        if (word.isNotEmpty()) ic.deleteSurroundingText(word.length, 0)
        ic.commitText("$text ", 1)
        // нажали на «слово в кавычках» — значит, оно написано правильно
        learn(text, if (shown.startsWith("“")) 2 else 1)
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

    override fun onFeedback(source: View, sound: Int) {
        if (settings.vibration) source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (settings.sound) {
            getSystemService(AudioManager::class.java).playSoundEffect(intArrayOf(
                AudioManager.FX_KEYPRESS_STANDARD, AudioManager.FX_KEYPRESS_DELETE,
                AudioManager.FX_KEYPRESS_SPACEBAR, AudioManager.FX_KEYPRESS_RETURN,
            )[sound], 0.6f)
        }
    }
}

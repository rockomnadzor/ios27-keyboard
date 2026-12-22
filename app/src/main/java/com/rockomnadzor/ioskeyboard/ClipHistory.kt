package com.rockomnadzor.ioskeyboard

import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Clip(val text: String, val pinned: Boolean)

/** История буфера обмена. Хранится только на телефоне. */
class ClipHistory(private val context: Context) {
    private val prefs = context.getSharedPreferences("clips", Context.MODE_PRIVATE)

    /** Сначала закреплённые, потом остальные от новых к старым. */
    var items: List<Clip>
        get() = runCatching {
            val array = JSONArray(prefs.getString("items", "[]"))
            (0 until array.length()).map { array.getJSONObject(it) }
                .map { Clip(it.getString("text"), it.optBoolean("pinned")) }
        }.getOrDefault(emptyList())
        private set(value) {
            val array = JSONArray()
            value.forEach { array.put(JSONObject().put("text", it.text).put("pinned", it.pinned)) }
            prefs.edit().putString("items", array.toString()).apply()
        }

    /** Запоминает то, что сейчас лежит в системном буфере. */
    fun capture() {
        val manager = context.getSystemService(ClipboardManager::class.java)
        val clip = runCatching { manager.primaryClip }.getOrNull() ?: return
        // пароли и другие скрытые данные не сохраняем
        if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        val text = (if (clip.itemCount > 0) clip.getItemAt(0).text else null)?.toString() ?: return
        if (text.isBlank() || text.length > MAX_LENGTH) return
        // один и тот же клип не поднимаем заново и не возвращаем после удаления
        if (text == prefs.getString("last", null)) return
        prefs.edit().putString("last", text).apply()
        val old = items
        if (old.any { it.pinned && it.text == text }) return
        save(listOf(Clip(text, false)) + old.filter { it.text != text })
    }

    fun togglePin(clip: Clip) = save(items.map { if (it.text == clip.text) Clip(it.text, !it.pinned) else it })

    fun remove(clip: Clip) = save(items.filter { it.text != clip.text })

    /** Удаляет всё, кроме закреплённого. */
    fun clear() = save(items.filter { it.pinned })

    private fun save(list: List<Clip>) {
        val (pinned, other) = list.partition { it.pinned }
        items = pinned + other.take(LIMIT)
    }

    private companion object {
        const val LIMIT = 30
        const val MAX_LENGTH = 5000
    }
}

package app.cleanswap

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Правило: какой трек заменять и каким файлом. */
data class Rule(val artist: String, val title: String, val uri: String)

object Rules {
    private const val PREFS = "cleanswap"
    private const val KEY_RULES = "rules"
    private const val KEY_PLAYER = "player"
    private const val KEY_HISTORY = "history"
    const val DEFAULT_PLAYER = "ru.yandex.music"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(c: Context): List<Rule> {
        val array = JSONArray(prefs(c).getString(KEY_RULES, "[]"))
        return (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Rule(o.getString("artist"), o.getString("title"), o.getString("uri"))
        }
    }

    fun save(c: Context, rules: List<Rule>) {
        val array = JSONArray()
        rules.forEach {
            array.put(JSONObject().put("artist", it.artist).put("title", it.title).put("uri", it.uri))
        }
        prefs(c).edit().putString(KEY_RULES, array.toString()).apply()
    }

    fun player(c: Context): String = prefs(c).getString(KEY_PLAYER, null) ?: DEFAULT_PLAYER

    fun setPlayer(c: Context, pkg: String) {
        prefs(c).edit().putString(KEY_PLAYER, pkg.trim().ifEmpty { DEFAULT_PLAYER }).apply()
    }

    fun history(c: Context): String = prefs(c).getString(KEY_HISTORY, "") ?: ""

    /** Хранит 30 последних событий, новые сверху. */
    fun log(c: Context, line: String) {
        val lines = (listOf(line) + history(c).lines()).filter { it.isNotBlank() }.take(30)
        prefs(c).edit().putString(KEY_HISTORY, lines.joinToString("\n")).apply()
    }
}

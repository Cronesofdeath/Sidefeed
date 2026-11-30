package org.sidefeed.android

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal data class SavedLink(val url: String, val title: String, val note: String)

internal class Library(private val prefs: SharedPreferences) {
    fun all(): List<SavedLink> {
        val json = runCatching { JSONArray(prefs.getString("saved", "[]")) }.getOrElse { JSONArray() }
        return (0 until json.length()).mapNotNull { index ->
            val item = json.optJSONObject(index) ?: return@mapNotNull null
            val url = webUrl(item.optString("url")) ?: return@mapNotNull null
            SavedLink(url, item.optString("title"), item.optString("note"))
        }
    }

    fun put(item: SavedLink) {
        val existing = all()
        val index = existing.indexOfFirst { it.url == item.url }
        if (index == -1) write(listOf(item) + existing)
        else write(existing.toMutableList().apply { set(index, item) })
    }

    fun insert(item: SavedLink, index: Int) {
        val items = all().filter { it.url != item.url }.toMutableList()
        items.add(index.coerceIn(0, items.size), item)
        write(items)
    }

    fun remove(url: String) = write(all().filter { it.url != url })

    private fun write(items: List<SavedLink>) {
        val result = JSONArray()
        for (item in items) {
            result.put(JSONObject().put("url", item.url).put("title", item.title).put("note", item.note))
        }
        prefs.edit().putString("saved", result.toString()).apply()
    }
}

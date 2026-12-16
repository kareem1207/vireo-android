package com.vireo.chat

import android.util.Log
import com.vireo.viz.ChartSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class UiMessage(
    val role: String,                 // "user" | "assistant"
    val text: String,
    val streaming: Boolean = false,
    val stats: String? = null,
    val chart: ChartSpec? = null,
    val kind: String = "text",        // "text" | "chart" (chart + streaming = "building chart…")
)

data class ConvMeta(val id: String, val title: String, val updatedAt: Long)

/** File-backed multi-conversation store under filesDir/chats/. Migrates the old single history. */
class ConversationRepository(private val filesDir: File) {

    private val root = File(filesDir, "chats").apply { mkdirs() }
    private val index = File(root, "index.json")

    init { migrateLegacy() }

    fun list(): List<ConvMeta> = runCatching {
        if (!index.exists()) return emptyList()
        val a = JSONArray(index.readText())
        List(a.length()) {
            val o = a.getJSONObject(it)
            ConvMeta(o.getString("id"), o.getString("title"), o.getLong("updatedAt"))
        }.sortedByDescending { it.updatedAt }
    }.getOrElse { Log.w("Vireo", "conversation list failed", it); emptyList() }

    private fun saveIndex(items: List<ConvMeta>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("updatedAt", it.updatedAt)) }
        index.writeText(a.toString())
    }

    fun newId(): String = UUID.randomUUID().toString().take(12)

    fun load(id: String): List<UiMessage> = runCatching {
        val f = File(root, "$id.json")
        if (!f.exists()) return emptyList()
        val a = JSONArray(f.readText())
        val out = List(a.length()) {
            val o = a.getJSONObject(it)
            UiMessage(
                role = o.getString("role"),
                text = o.getString("text"),
                stats = o.optString("stats").ifEmpty { null },
                chart = o.optString("chart").takeIf { c -> c.isNotEmpty() }?.let { c -> ChartSpec.fromJson(c) },
                kind = o.optString("kind", "text"),
            )
        }
        // a crash / kill mid-reply can leave a trailing user turn with no answer
        if (out.lastOrNull()?.role == "user") out.dropLast(1) else out
    }.getOrElse { Log.w("Vireo", "conversation load failed", it); emptyList() }

    fun save(id: String, title: String, messages: List<UiMessage>) {
        runCatching {
            val a = JSONArray()
            messages.filterNot { it.streaming }.forEach {
                a.put(JSONObject().apply {
                    put("role", it.role); put("text", it.text); put("kind", it.kind)
                    if (it.stats != null) put("stats", it.stats)
                    if (it.chart != null) put("chart", it.chart.toJson())
                })
            }
            File(root, "$id.json").writeText(a.toString())
            val others = list().filterNot { it.id == id }
            saveIndex(others + ConvMeta(id, title, System.currentTimeMillis()))
        }.onFailure { Log.w("Vireo", "conversation save failed", it) }
    }

    fun rename(id: String, title: String) = saveIndex(list().map { if (it.id == id) it.copy(title = title) else it })

    fun delete(id: String) {
        File(root, "$id.json").delete()
        saveIndex(list().filterNot { it.id == id })
    }

    fun deleteAll() { list().forEach { delete(it.id) } }

    private fun migrateLegacy() {
        val legacy = File(filesDir, "chat_history.json")
        if (!legacy.exists() || index.exists()) return
        runCatching {
            val a = JSONArray(legacy.readText())
            if (a.length() > 0) {
                val id = newId()
                File(root, "$id.json").writeText(legacy.readText())
                val first = a.getJSONObject(0).optString("text", "Earlier chat").take(40)
                saveIndex(listOf(ConvMeta(id, first.ifBlank { "Earlier chat" }, legacy.lastModified())))
            }
            legacy.delete()
        }
    }
}

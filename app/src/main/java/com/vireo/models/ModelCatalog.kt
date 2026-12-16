package com.vireo.models

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CatalogModel(
    val id: String,
    val name: String,
    val family: String,
    val params: String,
    val quant: String,
    val role: String,          // "chat" | "embedding"
    val sizeBytes: Long,       // 0 = unknown
    val sha256: String,        // "" = unverified (custom models)
    val url: String,
    val minRamMb: Int,
    val contextMax: Int,
    val license: String,
    val notes: String,
    val tags: List<String> = emptyList(),
    val thinking: Boolean = false,
    val custom: Boolean = false,
) {
    val fileName get() = "$id.gguf"
    val sizeMb get() = sizeBytes / (1024.0 * 1024.0)
    val verified get() = sha256.isNotBlank()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("family", family); put("params", params)
        put("quant", quant); put("role", role); put("sizeBytes", sizeBytes); put("sha256", sha256)
        put("url", url); put("minRamMb", minRamMb); put("contextMax", contextMax)
        put("license", license); put("notes", notes); put("thinking", thinking)
        put("tags", JSONArray(tags)); put("custom", custom)
    }

    companion object {
        fun fromJson(o: JSONObject, custom: Boolean = false) = CatalogModel(
            id = o.getString("id"),
            name = o.getString("name"),
            family = o.optString("family"),
            params = o.optString("params"),
            quant = o.optString("quant"),
            role = o.optString("role", "chat"),
            sizeBytes = o.optLong("sizeBytes", 0),
            sha256 = o.optString("sha256").lowercase(),
            url = o.getString("url"),
            minRamMb = o.optInt("minRamMb", 0),
            contextMax = o.optInt("contextMax", 0),
            license = o.optString("license"),
            notes = o.optString("notes"),
            tags = o.optJSONArray("tags")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            thinking = o.optBoolean("thinking", false),
            custom = custom || o.optBoolean("custom", false),
        )
    }
}

/** Reads the bundled assets/model_catalog.json. */
object ModelCatalog {
    fun load(context: Context): List<CatalogModel> = runCatching {
        val raw = context.assets.open("model_catalog.json").bufferedReader().use { it.readText() }
        val arr = JSONObject(raw).getJSONArray("models")
        List(arr.length()) { CatalogModel.fromJson(arr.getJSONObject(it)) }
    }.getOrElse {
        Log.e("Vireo", "model catalog load failed", it)
        emptyList()
    }
}

/** Bundled catalog + the user's own models (added by URL, Hugging Face, or file import). */
class ModelCatalogRepo(context: Context) {
    private val file = File(context.filesDir, "custom_models.json")
    private val bundled = ModelCatalog.load(context)
    private val _models = MutableStateFlow(bundled + loadCustom())
    val models: StateFlow<List<CatalogModel>> = _models.asStateFlow()

    private fun loadCustom(): List<CatalogModel> = runCatching {
        if (!file.exists()) return emptyList()
        val a = JSONArray(file.readText())
        List(a.length()) { CatalogModel.fromJson(a.getJSONObject(it), custom = true) }
    }.getOrElse { Log.w("Vireo", "custom models load failed", it); emptyList() }

    private fun persist() {
        val a = JSONArray()
        _models.value.filter { it.custom }.forEach { a.put(it.toJson()) }
        file.writeText(a.toString())
    }

    fun find(id: String) = _models.value.firstOrNull { it.id == id }

    fun addCustom(m: CatalogModel) {
        val c = m.copy(custom = true)
        _models.value = _models.value.filterNot { it.id == c.id } + c
        persist()
    }

    fun removeCustom(id: String) {
        _models.value = _models.value.filterNot { it.id == id && it.custom }
        persist()
    }
}

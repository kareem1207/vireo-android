package com.vireo.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vireo.ui.ThemeMode

const val DEFAULT_SYSTEM_PROMPT =
    "You are Vireo, a friendly offline study assistant running on the user's phone. " +
    "Explain things clearly and concisely. Use short paragraphs, and use bullet points or " +
    "**bold** where it helps. If you are unsure, say so instead of guessing."

/** User preferences, persisted in SharedPreferences and observable from Compose. */
class AppSettings(context: Context) {
    private val p = context.getSharedPreferences("vireo_settings", Context.MODE_PRIVATE)

    private var _theme by mutableStateOf(
        runCatching { ThemeMode.valueOf(p.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM)
    )
    private var _temp by mutableFloatStateOf(p.getFloat("temp", 0.7f))
    private var _maxTokens by mutableIntStateOf(p.getInt("maxTokens", 512))
    private var _ctx by mutableIntStateOf(p.getInt("ctx", 2048))
    private var _threads by mutableIntStateOf(p.getInt("threads", 2))
    private var _sys by mutableStateOf(p.getString("sys", DEFAULT_SYSTEM_PROMPT) ?: DEFAULT_SYSTEM_PROMPT)
    private var _researcher by mutableStateOf(p.getBoolean("researcher", false))

    var themeMode: ThemeMode
        get() = _theme
        set(v) { _theme = v; p.edit().putString("theme", v.name).apply() }

    var temperature: Float
        get() = _temp
        set(v) { _temp = v; p.edit().putFloat("temp", v).apply() }

    var maxTokens: Int
        get() = _maxTokens
        set(v) { _maxTokens = v; p.edit().putInt("maxTokens", v).apply() }

    var contextSize: Int
        get() = _ctx
        set(v) { _ctx = v; p.edit().putInt("ctx", v).apply() }

    var threads: Int
        get() = _threads
        set(v) { _threads = v; p.edit().putInt("threads", v).apply() }

    var systemPrompt: String
        get() = _sys
        set(v) { _sys = v; p.edit().putString("sys", v).apply() }

    /** Notebook: let a first "Researcher" pass rewrite the question before retrieval. */
    var researcherStep: Boolean
        get() = _researcher
        set(v) { _researcher = v; p.edit().putBoolean("researcher", v).apply() }

    fun resetSystemPrompt() { systemPrompt = DEFAULT_SYSTEM_PROMPT }
}

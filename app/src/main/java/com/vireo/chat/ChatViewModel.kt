package com.vireo.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vireo.llm.ChatMsg
import com.vireo.llm.GenEvent
import com.vireo.llm.GenParams
import com.vireo.llm.LlmEngine
import com.vireo.models.ActiveModel
import com.vireo.settings.AppSettings
import com.vireo.thermal.ThermalGovernor
import com.vireo.thermal.ThermalPacer
import com.vireo.thermal.ThermalSnapshot
import com.vireo.thermal.ThermalTier
import com.vireo.thermal.TelemetryLogger
import com.vireo.ui.Markdown
import com.vireo.viz.ChartParser
import com.vireo.viz.ChartPrompts
import com.vireo.viz.ChartSpec
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ChatState(
    val messages: List<UiMessage> = emptyList(),
    val conversations: List<ConvMeta> = emptyList(),
    val currentId: String? = null,
    val title: String = "New chat",
    val modelName: String = "(no model)",
    val hasModel: Boolean = false,
    val modelReady: Boolean = false,
    val busy: Boolean = false,
    val statusLine: String = "",
    val thermal: ThermalSnapshot = ThermalSnapshot(),
    val effectiveTier: ThermalTier = ThermalTier.NORMAL,
    val ecoMode: Boolean = false,
    val chartMode: Boolean = false,
) {
    val cooling: Boolean get() = busy && effectiveTier == ThermalTier.PAUSE
}

class ChatViewModel(
    private val engine: LlmEngine,
    private val repo: ConversationRepository,
    private val governor: ThermalGovernor,
    private val telemetry: TelemetryLogger,
    private val settings: AppSettings,
    initialActive: ActiveModel?,
    initialEcoMode: Boolean = false,
    private val persistEcoMode: (Boolean) -> Unit = {},
) : ViewModel() {

    private val _state = MutableStateFlow(
        ChatState(
            conversations = repo.list(),
            modelName = initialActive?.label ?: "(no model)",
            hasModel = initialActive != null,
            ecoMode = initialEcoMode,
        )
    )
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private val effectiveTier = MutableStateFlow(ThermalTier.NORMAL)

    private var active: ActiveModel? = initialActive
    private var loadedCtx = 0
    private var loadedThreads = 0
    private var genJob: Job? = null
    @Volatile private var stopRequested = false
    @Volatile private var foreground = true
    @Volatile private var genTokens = 0
    @Volatile private var genStartMs = 0L

    init {
        governor.ecoMode = initialEcoMode
        governor.start()
        viewModelScope.launch { governor.snapshot.collect { _state.value = _state.value.copy(thermal = it) } }
        viewModelScope.launch { effectiveTier.collect { _state.value = _state.value.copy(effectiveTier = it) } }

        if (initialActive == null) {
            _state.value = _state.value.copy(statusLine = "no model — open Models to download one")
        } else {
            loadModel(initialActive)
        }
    }

    // ------------------------------------------------------------ model

    private fun loadModel(a: ActiveModel) {
        active = a
        _state.value = _state.value.copy(
            modelReady = false, hasModel = true, modelName = a.label, statusLine = "loading ${a.label}…",
        )
        val ctx = settings.contextSize
        val threads = settings.threads
        viewModelScope.launch {
            runCatching { engine.load(a.path, nCtx = ctx, nThreads = threads, nBatch = 512) }
                .onSuccess {
                    loadedCtx = ctx; loadedThreads = threads
                    _state.value = _state.value.copy(modelReady = true, statusLine = "ready")
                }
                .onFailure { _state.value = _state.value.copy(statusLine = "load failed: ${it.message}") }
        }
    }

    fun switchModel(a: ActiveModel) {
        if (_state.value.busy) stop()
        loadModel(a)
    }

    /** Called when context size / thread count changed in Settings. */
    fun reloadIfSettingsChanged() {
        val a = active ?: return
        if (_state.value.busy) return
        if (settings.contextSize != loadedCtx || settings.threads != loadedThreads) loadModel(a)
    }

    // ---------------------------------------------------- conversations

    fun newChat() {
        if (_state.value.busy) stop()
        _state.value = _state.value.copy(
            messages = emptyList(), currentId = null, title = "New chat",
            statusLine = if (_state.value.modelReady) "ready" else _state.value.statusLine,
            chartMode = false, conversations = repo.list(),
        )
    }

    fun openChat(id: String) {
        if (_state.value.busy) stop()
        val meta = repo.list().firstOrNull { it.id == id } ?: return
        _state.value = _state.value.copy(
            messages = repo.load(id), currentId = id, title = meta.title, conversations = repo.list(),
        )
    }

    fun renameChat(id: String, title: String) {
        val t = title.trim().ifEmpty { return }
        repo.rename(id, t)
        _state.value = _state.value.copy(
            conversations = repo.list(),
            title = if (_state.value.currentId == id) t else _state.value.title,
        )
    }

    fun deleteChat(id: String) {
        repo.delete(id)
        if (_state.value.currentId == id) newChat()
        _state.value = _state.value.copy(conversations = repo.list())
    }

    fun deleteAllChats() {
        stop(); repo.deleteAll(); newChat()
    }

    private fun persist() {
        val s = _state.value
        val id = s.currentId ?: return
        repo.save(id, s.title, s.messages)
        _state.value = _state.value.copy(conversations = repo.list())
    }

    private fun ensureConversation(firstPrompt: String) {
        if (_state.value.currentId != null) return
        _state.value = _state.value.copy(
            currentId = repo.newId(),
            title = firstPrompt.lineSequence().first().trim().take(42).ifBlank { "New chat" },
        )
    }

    // ------------------------------------------------------------ chat

    fun setChartMode(on: Boolean) { _state.value = _state.value.copy(chartMode = on) }

    fun send(text: String, forceChart: Boolean = false) {
        val prompt = text.trim()
        val s0 = _state.value
        if (prompt.isEmpty() || s0.busy) return

        val chartIntent = forceChart || s0.chartMode || ChartParser.looksLikeChartRequest(prompt)

        // 1) numbers typed by the user: draw straight away, no model needed
        if (chartIntent) {
            ChartParser.fromUserText(prompt)?.let { spec ->
                ensureConversation(prompt)
                _state.value = _state.value.copy(
                    messages = _state.value.messages + UiMessage("user", prompt) +
                        UiMessage("assistant", chartCaption(spec), chart = spec, kind = "chart"),
                    chartMode = false,
                )
                persist()
                return
            }
        }
        if (!s0.modelReady) return

        ensureConversation(prompt)
        stopRequested = false
        effectiveTier.value = ThermalTier.NORMAL
        genTokens = 0
        genStartMs = System.currentTimeMillis()

        val withUser = _state.value.messages + UiMessage("user", prompt)
        _state.value = _state.value.copy(
            messages = withUser + UiMessage("assistant", "", streaming = true, kind = if (chartIntent) "chart" else "text"),
            busy = true,
            statusLine = if (chartIntent) "building chart…" else "generating…",
            chartMode = false,
        )
        persist()

        val a = active
        val reasoning = a?.thinking == true
        val params = if (chartIntent) GenParams(maxTokens = 700, temp = 0.2f)
        else GenParams(maxTokens = settings.maxTokens * (if (reasoning) 2 else 1), temp = settings.temperature)
        val transcript = if (chartIntent) chartTranscript(withUser) else chatTranscript(withUser, a)

        val pacer = ThermalPacer(
            governor = governor,
            isForeground = { foreground },
            isCancelled = { stopRequested },
            effectiveTier = effectiveTier,
        )

        val ticker = viewModelScope.launch {
            while (isActive && _state.value.busy) {
                telemetry.row("tick", currentTps(), governor.snapshot.value, settings.threads)
                delay(5_000)
            }
        }

        genJob = viewModelScope.launch {
            val sb = StringBuilder()
            runCatching {
                engine.generate(transcript, params, pacer).collect { ev ->
                    when (ev) {
                        is GenEvent.Token -> {
                            genTokens++
                            sb.append(ev.piece)
                            if (!chartIntent) {
                                _state.value = _state.value.copy(messages = replaceLast { it.copy(text = sb.toString()) })
                            }
                        }
                        is GenEvent.Done -> {
                            val stats = "%.1f tok/s · %d tokens".format(ev.tokPerSec, ev.nTokens)
                            val full = sb.toString().trim()
                            val finalMsg: UiMessage = if (chartIntent) {
                                val spec = ChartParser.fromModelText(full)
                                if (spec != null) UiMessage("assistant", chartCaption(spec), stats = stats, chart = spec, kind = "chart")
                                else UiMessage(
                                    "assistant",
                                    "I couldn't turn that into a chart. Give me the numbers directly, for example:\n\n" +
                                        "`plot sales: Jan 10, Feb 25, Mar 18`",
                                    stats = stats,
                                )
                            } else {
                                UiMessage("assistant", full.ifEmpty { "[no output]" }, stats = stats)
                            }
                            _state.value = _state.value.copy(
                                messages = replaceLast { finalMsg }, busy = false, statusLine = "ready · $stats",
                            )
                            persist()
                            telemetry.row("done", ev.tokPerSec, governor.snapshot.value, settings.threads)
                        }
                    }
                }
            }.onFailure {
                _state.value = _state.value.copy(
                    messages = replaceLast { m -> m.copy(text = sb.toString() + "\n\n[error: ${it.message}]", streaming = false, kind = "text") },
                    busy = false, statusLine = "error",
                )
            }
            ticker.cancel()
            effectiveTier.value = ThermalTier.NORMAL
        }
    }

    fun regenerate() {
        val s = _state.value
        if (s.busy || !s.modelReady) return
        val msgs = s.messages
        val li = msgs.indexOfLast { it.role == "user" }
        if (li < 0) return
        val prompt = msgs[li].text
        val wasChart = msgs.getOrNull(li + 1)?.kind == "chart"
        _state.value = s.copy(messages = msgs.subList(0, li))
        send(prompt, forceChart = wasChart)
    }

    private fun chatTranscript(history: List<UiMessage>, a: ActiveModel?): List<ChatMsg> {
        val noThink = a?.noThink == true
        val sys = settings.systemPrompt + if (noThink) " /no_think" else ""
        val budget = if (settings.contextSize >= 4096) 11_000 else 5_000
        var used = sys.length
        val picked = ArrayDeque<ChatMsg>()
        for (m in history.asReversed()) {
            val body = when {
                m.kind == "chart" && m.chart != null -> "[chart: ${m.chart.title}]"
                else -> Markdown.answerOnly(m.text)
            }.take(1500)
            if (picked.isNotEmpty() && used + body.length > budget) break
            used += body.length
            picked.addFirst(ChatMsg(m.role, body))
            if (picked.size >= 10) break
        }
        return buildList { add(ChatMsg("system", sys)); addAll(picked) }
    }

    private fun chartTranscript(history: List<UiMessage>): List<ChatMsg> {
        val prompt = history.last().text
        val prevAssistant = history.dropLast(1).lastOrNull { it.role == "assistant" && it.kind != "chart" }
            ?.let { Markdown.answerOnly(it.text).take(700) }
        val user = if (prevAssistant != null) "Earlier in this conversation:\n$prevAssistant\n\nRequest: $prompt" else prompt
        return buildList {
            add(ChatMsg("system", ChartPrompts.SYSTEM))
            ChartPrompts.FEW_SHOT.forEach { (r, c) -> add(ChatMsg(r, c)) }
            add(ChatMsg("user", user))
        }
    }

    fun stop() {
        stopRequested = true
        engine.cancel()
        genJob?.cancel()
        val s = _state.value
        if (s.busy) {
            val last = s.messages.lastOrNull()
            val msgs = if (last != null && last.streaming) {
                if (last.text.isBlank()) s.messages.dropLast(1)
                else s.messages.dropLast(1) + last.copy(streaming = false, kind = "text")
            } else s.messages
            _state.value = s.copy(messages = msgs, busy = false, statusLine = "stopped")
            persist()
        }
    }

    fun setForeground(fg: Boolean) {
        foreground = fg
        if (!fg && _state.value.busy) telemetry.row("background", currentTps(), governor.snapshot.value, settings.threads)
    }

    fun setEcoMode(on: Boolean) {
        governor.ecoMode = on
        persistEcoMode(on)
        _state.value = _state.value.copy(ecoMode = on)
    }

    /** Debug: force a thermal tier so the ECO/PAUSE paths can be demoed on a cool device. */
    fun setDebugTier(tier: ThermalTier?) { governor.debugOverride = tier }
    val debugTier: ThermalTier? get() = governor.debugOverride

    private fun chartCaption(spec: ChartSpec): String =
        "Here’s your ${when (spec.type) { "pie" -> "pie chart"; "line" -> "line chart"; "hbar" -> "bar chart"; else -> "bar chart" }}" +
            " of **${spec.title}** with ${spec.labels.size} data points."

    private fun currentTps(): Float {
        val secs = (System.currentTimeMillis() - genStartMs) / 1000f
        return if (secs > 0.1f) genTokens / secs else 0f
    }

    private fun replaceLast(change: (UiMessage) -> UiMessage): List<UiMessage> {
        val msgs = _state.value.messages.toMutableList()
        if (msgs.isNotEmpty()) msgs[msgs.lastIndex] = change(msgs.last())
        return msgs
    }

    override fun onCleared() {
        stop()
        governor.stop()
    }
}

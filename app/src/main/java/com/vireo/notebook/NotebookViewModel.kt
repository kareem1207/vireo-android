package com.vireo.notebook

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vireo.llm.LlmEngine
import com.vireo.rag.DocExtractor
import com.vireo.rag.DocMeta
import com.vireo.rag.Embedder
import com.vireo.rag.NbEntry
import com.vireo.rag.NbMode
import com.vireo.rag.NotebookRepository
import com.vireo.rag.Page
import com.vireo.rag.RagEvent
import com.vireo.rag.RagPipeline
import com.vireo.rag.VectorStore
import com.vireo.settings.AppSettings
import com.vireo.thermal.ThermalGovernor
import com.vireo.thermal.ThermalPacer
import com.vireo.thermal.ThermalTier
import com.vireo.viz.ChartParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class NotebookUiState(
    val name: String = "",
    val docs: List<DocMeta> = emptyList(),
    val embedReady: Boolean = false,
    val embedModelMissing: Boolean = false,
    val status: String = "",
    val ingesting: Boolean = false,
    val ingestLabel: String = "",
    val ingestDone: Int = 0,
    val ingestTotal: Int = 0,
    val answering: Boolean = false,
    val mode: NbMode = NbMode.ASK,
    val input: String = "",
    val entries: List<NbEntry> = emptyList(),
)

class NotebookViewModel(
    private val appContext: Context,
    private val repo: NotebookRepository,
    private val embedder: Embedder,
    private val chat: LlmEngine,
    private val governor: ThermalGovernor,
    private val settings: AppSettings,
    private val nbId: String,
    nbName: String,
    private val embedModelPath: String?,
    private val noThink: Boolean = false,
) : ViewModel() {

    private val pipeline = RagPipeline(embedder, chat)
    private val store: VectorStore = repo.vectorStore(nbId)
    private val effectiveTier = MutableStateFlow(ThermalTier.NORMAL)
    private var job: Job? = null

    private val _state = MutableStateFlow(
        NotebookUiState(name = nbName, docs = repo.docs(nbId), entries = repo.qa(nbId))
    )
    val state: StateFlow<NotebookUiState> = _state.asStateFlow()

    init {
        store.ensureLoaded()
        if (embedModelPath == null) {
            _state.value = _state.value.copy(
                embedModelMissing = true,
                status = "Get the “EmbeddingGemma 300M” model to enable notebooks",
            )
        } else if (!embedder.isLoaded) {
            _state.value = _state.value.copy(status = "loading search model…")
            viewModelScope.launch {
                runCatching { embedder.load(embedModelPath) }
                    .onSuccess { _state.value = _state.value.copy(embedReady = true, status = "") }
                    .onFailure { _state.value = _state.value.copy(status = "search model failed to load: ${it.message}") }
            }
        } else {
            _state.value = _state.value.copy(embedReady = true, status = "")
        }
    }

    fun setInput(t: String) { _state.value = _state.value.copy(input = t) }
    fun setMode(m: NbMode) { _state.value = _state.value.copy(mode = m) }

    // ------------------------------------------------------------ sources

    fun importDocument(uri: Uri, fileName: String) {
        if (_state.value.ingesting || !_state.value.embedReady) return
        startIngest(fileName) { withContext(Dispatchers.IO) { fileName to DocExtractor.extract(appContext, uri, fileName) } }
    }

    fun addWebPage(rawUrl: String) {
        if (_state.value.ingesting || !_state.value.embedReady) return
        val url = rawUrl.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        startIngest(url) { withContext(Dispatchers.IO) { DocExtractor.extractUrl(url) } }
    }

    private fun startIngest(label: String, load: suspend () -> Pair<String, List<Page>>) {
        _state.value = _state.value.copy(ingesting = true, ingestDone = 0, ingestTotal = 0, ingestLabel = label, status = "reading…")
        viewModelScope.launch {
            runCatching {
                val (name, pages) = load()
                require(pages.isNotEmpty()) { "no readable text found" }
                _state.value = _state.value.copy(status = "indexing $name…", ingestLabel = name)
                val docId = UUID.randomUUID().toString().take(12)
                val n = pipeline.ingest(store, docId, name, pages) { done, total ->
                    _state.value = _state.value.copy(ingestDone = done, ingestTotal = total)
                }
                repo.putDoc(nbId, DocMeta(docId, name, pages.size, n))
            }.onFailure { _state.value = _state.value.copy(status = "couldn't add that: ${it.message}") }
                .onSuccess { _state.value = _state.value.copy(status = "") }
            _state.value = _state.value.copy(ingesting = false, docs = repo.docs(nbId))
        }
    }

    fun removeDoc(docId: String) {
        repo.removeDoc(nbId, docId)
        _state.value = _state.value.copy(docs = repo.docs(nbId))
    }

    // ------------------------------------------------------------ ask

    fun submit() {
        val s = _state.value
        val q = s.input.trim()
        if (s.answering || !s.embedReady || !chat.isLoaded || s.docs.isEmpty()) return
        if (q.isEmpty() && (s.mode == NbMode.ASK || s.mode == NbMode.CHART)) return

        val entry = NbEntry(System.currentTimeMillis(), q, s.mode.name, "", streaming = true)
        _state.value = s.copy(answering = true, input = "", entries = s.entries + entry, status = "")

        val pacer = ThermalPacer(
            governor = governor,
            isForeground = { true },
            isCancelled = { !_state.value.answering },
            effectiveTier = effectiveTier,
        )

        job = viewModelScope.launch {
            val sb = StringBuilder()
            runCatching {
                pipeline.run(store, q, s.mode, settings.researcherStep, pacer, noThink).collect { ev ->
                    when (ev) {
                        is RagEvent.Status -> _state.value = _state.value.copy(status = ev.text)
                        is RagEvent.Sources -> updateLast { it.copy(citations = ev.citations) }
                        is RagEvent.Token -> {
                            sb.append(ev.piece)
                            if (s.mode != NbMode.CHART) updateLast { it.copy(answer = sb.toString()) }
                        }
                        is RagEvent.Done -> finish(s.mode, q, sb.toString(), "%.1f tok/s · %d tokens".format(ev.tokPerSec, ev.nTokens))
                        RagEvent.NoContext -> finishText(
                            if (s.mode == NbMode.ASK) "I couldn't find that in your notes." else "Your notes don't contain enough text for that.",
                        )
                        is RagEvent.Error -> finishText(ev.message)
                    }
                }
            }.onFailure { finishText(sb.toString().ifBlank { "Something went wrong: ${it.message}" }) }
            if (_state.value.answering) _state.value = _state.value.copy(answering = false, status = "")
        }
    }

    private fun finish(mode: NbMode, q: String, raw: String, stats: String) {
        if (mode == NbMode.CHART) {
            val spec = ChartParser.fromModelText(raw)
            updateLast {
                if (spec != null) it.copy(answer = "**${spec.title}**", chart = spec, stats = stats, streaming = false)
                else it.copy(
                    answer = "I couldn't find enough numbers in your notes to chart that. Try naming specific figures to plot.",
                    stats = stats, streaming = false,
                )
            }
        } else {
            updateLast { it.copy(answer = raw.trim().ifEmpty { "[no output]" }, stats = stats, streaming = false) }
        }
        _state.value = _state.value.copy(answering = false, status = "")
        repo.saveQa(nbId, _state.value.entries)
    }

    private fun finishText(text: String) {
        updateLast { it.copy(answer = text, streaming = false) }
        _state.value = _state.value.copy(answering = false, status = "")
        repo.saveQa(nbId, _state.value.entries)
    }

    private fun updateLast(change: (NbEntry) -> NbEntry) {
        val list = _state.value.entries.toMutableList()
        if (list.isNotEmpty()) list[list.lastIndex] = change(list.last())
        _state.value = _state.value.copy(entries = list)
    }

    fun stop() {
        if (!_state.value.answering) return
        _state.value = _state.value.copy(answering = false, status = "")
        chat.cancel()
        job?.cancel()
        updateLast { it.copy(streaming = false, answer = it.answer.ifBlank { "[stopped]" }) }
        repo.saveQa(nbId, _state.value.entries)
    }

    fun clearHistory() {
        stop()
        _state.value = _state.value.copy(entries = emptyList())
        repo.saveQa(nbId, emptyList())
    }

    override fun onCleared() { chat.cancel() }
}

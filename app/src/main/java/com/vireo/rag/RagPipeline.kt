package com.vireo.rag

import com.vireo.llm.ChatMsg
import com.vireo.llm.GenEvent
import com.vireo.llm.GenParams
import com.vireo.llm.LlmEngine
import com.vireo.llm.NoPacer
import com.vireo.llm.TokenPacer
import com.vireo.ui.Markdown
import com.vireo.viz.ChartPrompts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

data class Citation(val index: Int, val fileName: String, val page: Int, val snippet: String)

enum class NbMode(val label: String, val hint: String) {
    ASK("Ask", "Ask about your notes"),
    SUMMARIZE("Summarize", "Optional: what to focus on"),
    QUIZ("Quiz", "Optional: topic to quiz on"),
    CHART("Chart", "What should be charted?"),
}

sealed interface RagEvent {
    data class Status(val text: String) : RagEvent
    data class Sources(val citations: List<Citation>) : RagEvent
    data class Token(val piece: String) : RagEvent
    data class Done(val tokPerSec: Float, val nTokens: Int) : RagEvent
    data object NoContext : RagEvent
    data class Error(val message: String) : RagEvent
}

private const val SYS_ASK =
    "You answer questions using ONLY the numbered context provided. Cite sources inline like [1]. " +
    "If the answer is not in the context, reply exactly: I couldn't find that in your notes."

private const val SYS_SUMMARY =
    "You summarize the numbered context. Write 4 to 7 short bullet points covering the main ideas, " +
    "using only the context. Cite sources inline like [1]."

private const val SYS_QUIZ =
    "You are a tutor. Using ONLY the numbered context, write 5 quiz questions. Use exactly this format for each:\n" +
    "Q1: <the question>\nAnswer: <a short answer> [1]\n\n" +
    "Always write the question line first, then the answer line."

private const val SYS_REWRITE =
    "Rewrite the user's request as a short keyword search query (max 12 words) for finding it in a document. " +
    "Output only the query, nothing else."

class RagPipeline(
    private val embedder: Embedder,
    private val chat: LlmEngine,
) {

    /** Chunk + embed every page of one document into [store]. Returns chunk count. */
    suspend fun ingest(
        store: VectorStore,
        docId: String,
        fileName: String,
        pages: List<Page>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): Int {
        store.ensureLoaded()
        store.removeDoc(docId)
        val raw = Chunker.chunk(pages)
        raw.forEachIndexed { i, rc ->
            val v = embedder.embedDocument(rc.text)
            store.add(Chunk(docId, fileName, rc.page, rc.charStart, rc.text), v)
            onProgress(i + 1, raw.size)
        }
        store.persist()
        return raw.size
    }

    /**
     * Retrieve → grounded, streamed answer. Citations come from retrieval, not the model.
     * With [researcher] on, a first "Researcher" pass rewrites the question into a search query
     * before the "Tutor" pass answers from what was retrieved.
     */
    fun run(
        store: VectorStore,
        question: String,
        mode: NbMode,
        researcher: Boolean,
        pacer: TokenPacer = NoPacer,
        noThink: Boolean = false,
    ): Flow<RagEvent> = flow {
        val nt = if (noThink) " /no_think" else ""
        var searchText = question.ifBlank {
            when (mode) {
                NbMode.SUMMARIZE -> "main ideas and key points overview"
                NbMode.QUIZ -> "important concepts, definitions and facts"
                else -> question
            }
        }
        if (researcher && mode == NbMode.ASK && question.isNotBlank()) {
            emit(RagEvent.Status("researching…"))
            val sb = StringBuilder()
            chat.generate(
                listOf(ChatMsg("system", SYS_REWRITE + nt), ChatMsg("user", question)),
                GenParams(maxTokens = 40, temp = 0.1f), pacer,
            ).collect { if (it is GenEvent.Token) sb.append(it.piece) }
            val q = Markdown.answerOnly(sb.toString()).trim().trim('"').lines().firstOrNull().orEmpty()
            if (q.length in 3..160) searchText = "$q $question"
        }

        emit(RagEvent.Status("searching your notes…"))
        val qv = runCatching { embedder.embedQuery(searchText) }
            .getOrElse { emit(RagEvent.Error("embedding failed: ${it.message}")); return@flow }

        val k = if (mode == NbMode.ASK) 4 else 6
        val hits = store.search(qv, k = k, minScore = if (mode == NbMode.ASK) 0.20f else 0.05f)
        if (hits.isEmpty()) { emit(RagEvent.NoContext); return@flow }

        val citations = hits.mapIndexed { i, (c, _) ->
            Citation(i + 1, c.fileName, c.page, c.text.take(180).replace(Regex("\\s+"), " ").trim())
        }
        emit(RagEvent.Sources(citations))
        emit(RagEvent.Status("answering…"))

        val contextBlock = hits.mapIndexed { i, (c, _) ->
            "[${i + 1}] (${c.fileName} p.${c.page}) ${c.text.take(1100)}"
        }.joinToString("\n\n")

        val (msgs, params) = when (mode) {
            NbMode.ASK -> listOf(
                ChatMsg("system", SYS_ASK + nt),
                ChatMsg("user", "Context:\n$contextBlock\n\nQuestion: $question"),
            ) to GenParams(maxTokens = 400)
            NbMode.SUMMARIZE -> listOf(
                ChatMsg("system", SYS_SUMMARY + nt),
                ChatMsg("user", "Context:\n$contextBlock\n\n" + if (question.isBlank()) "Summarize the main points." else "Focus on: $question"),
            ) to GenParams(maxTokens = 450, temp = 0.4f)
            NbMode.QUIZ -> listOf(
                ChatMsg("system", SYS_QUIZ + nt),
                ChatMsg("user", "Context:\n$contextBlock\n\n" + if (question.isBlank()) "Quiz me on this material." else "Quiz me on: $question"),
            ) to GenParams(maxTokens = 600, temp = 0.5f)
            NbMode.CHART -> buildList {
                add(ChatMsg("system", ChartPrompts.SYSTEM + nt))
                ChartPrompts.FEW_SHOT.forEach { (r, c) -> add(ChatMsg(r, c)) }
                add(ChatMsg("user", "Context:\n$contextBlock\n\nUsing numbers found in the context, make a chart for: $question"))
            } to GenParams(maxTokens = 600, temp = 0.2f)
        }

        chat.generate(msgs, params, pacer).collect { ev ->
            when (ev) {
                is GenEvent.Token -> emit(RagEvent.Token(ev.piece))
                is GenEvent.Done -> emit(RagEvent.Done(ev.tokPerSec, ev.nTokens))
            }
        }
    }.flowOn(Dispatchers.Default)
}

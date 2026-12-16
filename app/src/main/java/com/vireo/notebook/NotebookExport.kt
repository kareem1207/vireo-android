package com.vireo.notebook

import com.vireo.export.ExBlock
import com.vireo.export.ExDoc
import com.vireo.export.Exporter
import com.vireo.rag.NbEntry
import com.vireo.ui.Markdown
import com.vireo.viz.ChartRenderer
import java.text.DateFormat
import java.util.Date

object NotebookExport {

    private fun label(e: NbEntry) = when (e.mode) {
        "SUMMARIZE" -> "Summary"
        "QUIZ" -> "Quiz"
        "CHART" -> "Chart"
        else -> "Question"
    }

    fun entryBlocks(e: NbEntry): List<ExBlock> {
        val out = mutableListOf<ExBlock>()
        out += ExBlock.Heading(2, if (e.question.isBlank()) label(e) else "${label(e)}: ${e.question}")
        out += Exporter.blocksFromMarkdown(Markdown.answerOnly(e.answer))
        e.chart?.let { out += ExBlock.Image(ChartRenderer.render(it, 1100, 680, dark = false), it.title) }
        if (e.citations.isNotEmpty()) {
            out += ExBlock.Heading(3, "Sources")
            e.citations.forEach { c ->
                out += ExBlock.Bullet("[${c.index}] ${c.fileName} · ${if (c.fileName.endsWith(".pdf", true)) "page" else "section"} ${c.page}: ${c.snippet}…", "•")
            }
        }
        return out
    }

    private fun subtitle(model: String, docs: List<String>) =
        "Vireo notebook · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date())} · $model" +
            if (docs.isEmpty()) "" else "\nSources: ${docs.joinToString(", ")}"

    fun session(name: String, model: String, docs: List<String>, entries: List<NbEntry>): ExDoc {
        val blocks = mutableListOf<ExBlock>()
        entries.filterNot { it.streaming }.forEach { blocks += entryBlocks(it); blocks += ExBlock.Rule }
        return ExDoc(name, subtitle(model, docs), blocks)
    }

    fun single(name: String, model: String, docs: List<String>, e: NbEntry) =
        ExDoc(name, subtitle(model, docs), entryBlocks(e))
}

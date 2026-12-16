package com.vireo.chat

import com.vireo.export.ExBlock
import com.vireo.export.ExDoc
import com.vireo.export.Exporter
import com.vireo.ui.Markdown
import com.vireo.viz.ChartRenderer
import java.text.DateFormat
import java.util.Date

/** Turns chat messages into an [ExDoc] ready for PDF / DOCX export. */
object ChatExport {

    private fun subtitle(model: String) =
        "Exported from Vireo · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date())} · $model"

    fun messageBlocks(m: UiMessage): List<ExBlock> {
        val out = mutableListOf<ExBlock>()
        out += Exporter.blocksFromMarkdown(Markdown.answerOnly(m.text))
        m.chart?.let { spec ->
            out += ExBlock.Image(ChartRenderer.render(spec, 1100, 680, dark = false), spec.title)
        }
        return out
    }

    fun conversation(title: String, model: String, messages: List<UiMessage>): ExDoc {
        val blocks = mutableListOf<ExBlock>()
        messages.filterNot { it.streaming }.forEach { m ->
            if (m.role == "user") {
                blocks += ExBlock.Heading(3, "You")
                blocks += ExBlock.Para(m.text)
            } else {
                blocks += ExBlock.Heading(3, "Vireo")
                blocks += messageBlocks(m)
            }
            blocks += ExBlock.Rule
        }
        return ExDoc(title, subtitle(model), blocks)
    }

    fun answer(title: String, model: String, question: String?, m: UiMessage): ExDoc {
        val blocks = mutableListOf<ExBlock>()
        if (!question.isNullOrBlank()) {
            blocks += ExBlock.Heading(3, "Question")
            blocks += ExBlock.Para(question)
            blocks += ExBlock.Heading(3, "Answer")
        }
        blocks += messageBlocks(m)
        return ExDoc(title, subtitle(model), blocks)
    }
}

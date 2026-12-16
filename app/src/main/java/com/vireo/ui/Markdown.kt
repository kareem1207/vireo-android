package com.vireo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Para(val text: String) : MdBlock
    data class Item(val text: String, val marker: String, val indent: Int) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val rows: List<List<String>>) : MdBlock
    data object Rule : MdBlock
}

/** An inline run of text with styling flags. */
data class MdRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val cite: Boolean = false,
)

data class ThinkSplit(val thinking: String?, val answer: String, val thinkingDone: Boolean)

/** Dependency-free Markdown subset: headings, lists, quotes, code, tables, bold/italic/code/[n]. */
object Markdown {

    private val headingRe = Regex("^(#{1,6})\\s+(.*)$")
    private val bulletRe = Regex("^([-*•])\\s+(.*)$")
    private val numberedRe = Regex("^(\\d{1,3})[.)]\\s+(.*)$")
    private val ruleRe = Regex("^(-{3,}|\\*{3,}|_{3,})$")
    private val tableSepRe = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$")
    private val citeRe = Regex("^\\[\\d{1,2}]")

    fun parse(src: String): List<MdBlock> {
        val lines = src.replace("\r", "").split("\n")
        val out = mutableListOf<MdBlock>()
        val para = StringBuilder()
        fun flush() {
            if (para.isNotBlank()) out += MdBlock.Para(para.toString().trim())
            para.clear()
        }
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val t = raw.trim()
            when {
                t.startsWith("```") -> {
                    flush()
                    val lang = t.removePrefix("```").trim()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        if (code.isNotEmpty()) code.append('\n')
                        code.append(lines[i]); i++
                    }
                    out += MdBlock.Code(lang, code.toString())
                }
                t.isEmpty() -> flush()
                ruleRe.matches(t) -> { flush(); out += MdBlock.Rule }
                headingRe.matches(t) -> {
                    flush()
                    val m = headingRe.find(t)!!
                    out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim())
                }
                bulletRe.matches(t) -> {
                    flush()
                    val m = bulletRe.find(t)!!
                    val indent = (raw.length - raw.trimStart().length) / 2
                    out += MdBlock.Item(m.groupValues[2], "•", indent.coerceAtMost(3))
                }
                numberedRe.matches(t) -> {
                    flush()
                    val m = numberedRe.find(t)!!
                    val indent = (raw.length - raw.trimStart().length) / 2
                    out += MdBlock.Item(m.groupValues[2], m.groupValues[1] + ".", indent.coerceAtMost(3))
                }
                t.startsWith(">") -> {
                    flush()
                    out += MdBlock.Quote(t.removePrefix(">").trim())
                }
                t.startsWith("|") && t.count { it == '|' } >= 2 -> {
                    flush()
                    val rows = mutableListOf<List<String>>()
                    while (i < lines.size && lines[i].trim().startsWith("|")) {
                        val row = lines[i].trim()
                        if (!tableSepRe.matches(row)) {
                            rows += row.trim('|').split("|").map { it.trim() }
                        }
                        i++
                    }
                    i--
                    if (rows.isNotEmpty()) out += MdBlock.Table(rows)
                }
                else -> {
                    if (para.isNotEmpty()) para.append('\n')
                    para.append(t)
                }
            }
            i++
        }
        flush()
        return out
    }

    /** Split inline markdown into styled runs. Tolerates unclosed markers (streaming). */
    fun runs(s: String): List<MdRun> {
        val out = mutableListOf<MdRun>()
        val sb = StringBuilder()
        var bold = false
        var italic = false
        fun flush() {
            if (sb.isNotEmpty()) { out += MdRun(sb.toString(), bold = bold, italic = italic); sb.clear() }
        }
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                s.startsWith("**", i) -> { flush(); bold = !bold; i += 2 }
                c == '`' -> {
                    val close = s.indexOf('`', i + 1)
                    if (close > i) {
                        flush()
                        out += MdRun(s.substring(i + 1, close), code = true)
                        i = close + 1
                    } else { sb.append(c); i++ }
                }
                c == '*' -> {
                    val canOpen = !italic && i + 1 < s.length && !s[i + 1].isWhitespace() && s.indexOf('*', i + 1) > 0
                    val canClose = italic && sb.isNotEmpty() && !sb.last().isWhitespace()
                    if (canOpen || canClose) { flush(); italic = !italic } else sb.append(c)
                    i++
                }
                c == '[' && citeRe.containsMatchIn(s.substring(i, minOf(s.length, i + 5))) -> {
                    val end = s.indexOf(']', i)
                    flush()
                    out += MdRun(s.substring(i, end + 1), cite = true)
                    i = end + 1
                }
                else -> { sb.append(c); i++ }
            }
        }
        flush()
        return out
    }

    fun plain(s: String): String = runs(s).joinToString("") { it.text }

    /** Separates <think>…</think> reasoning from the visible answer (Qwen3, DeepSeek-R1, …). */
    fun splitThink(t: String): ThinkSplit {
        val open = t.indexOf("<think>")
        val close = t.indexOf("</think>")
        val r = when {
            open >= 0 && close > open ->
                ThinkSplit(t.substring(open + 7, close).trim(), (t.substring(0, open) + t.substring(close + 8)).trim(), true)
            open >= 0 -> ThinkSplit(t.substring(open + 7).trim(), t.substring(0, open).trim(), false)
            close >= 0 -> ThinkSplit(t.substring(0, close).trim(), t.substring(close + 8).trim(), true)
            else -> ThinkSplit(null, t, true)
        }
        return if (r.thinking != null && r.thinking.isBlank() && r.thinkingDone) r.copy(thinking = null) else r
    }

    fun answerOnly(t: String): String = splitThink(t).answer
}

fun annotate(text: String, codeBg: Color, citeColor: Color): AnnotatedString = buildAnnotatedString {
    Markdown.runs(text).forEach { r ->
        val style = SpanStyle(
            fontWeight = if (r.bold) FontWeight.Bold else null,
            fontStyle = if (r.italic) FontStyle.Italic else null,
            fontFamily = if (r.code) FontFamily.Monospace else null,
            fontSize = if (r.code) 13.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
            background = if (r.code) codeBg else Color.Unspecified,
            color = if (r.cite) citeColor else Color.Unspecified,
        )
        withStyle(style) { append(r.text) }
    }
}

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current,
) {
    val blocks = remember(text) { Markdown.parse(text) }
    val scheme = MaterialTheme.colorScheme
    val codeBg = scheme.surfaceContainerHigh
    val clipboard = LocalClipboardManager.current

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Heading -> Text(
                    annotate(b.text, codeBg, scheme.primary),
                    color = color,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = when (b.level) { 1 -> 22.sp; 2 -> 19.sp; else -> 17.sp },
                    lineHeight = when (b.level) { 1 -> 28.sp; 2 -> 25.sp; else -> 23.sp },
                    modifier = Modifier.padding(top = 4.dp),
                )
                is MdBlock.Para -> Text(
                    annotate(b.text, codeBg, scheme.primary),
                    style = MaterialTheme.typography.bodyLarge, color = color,
                )
                is MdBlock.Item -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
                    Text(
                        b.marker,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.width(if (b.marker.length > 2) 30.dp else 22.dp),
                    )
                    Text(
                        annotate(b.text, codeBg, scheme.primary),
                        style = MaterialTheme.typography.bodyLarge, color = color,
                        modifier = Modifier.weight(1f),
                    )
                }
                is MdBlock.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
                    Box(
                        Modifier.width(3.dp).fillMaxHeight()
                            .background(scheme.primary.copy(alpha = 0.6f), MaterialTheme.shapes.extraSmall)
                    )
                    Text(
                        annotate(b.text, codeBg, scheme.primary),
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant,
                        fontStyle = FontStyle.Italic,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                is MdBlock.Code -> Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                b.lang.ifBlank { "code" },
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                            )
                            IconButton(onClick = { clipboard.setText(AnnotatedString(b.code)) }) {
                                Icon(Icons.Outlined.ContentCopy, "Copy code", Modifier.width(18.dp),
                                    tint = scheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            b.code,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp, lineHeight = 19.sp,
                            color = scheme.onSurface,
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        )
                    }
                }
                is MdBlock.Table -> Column(
                    Modifier.fillMaxWidth().border(1.dp, scheme.outlineVariant, MaterialTheme.shapes.small)
                ) {
                    b.rows.forEachIndexed { ri, row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { cell ->
                                Text(
                                    annotate(cell, codeBg, scheme.primary),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (ri == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = color,
                                    modifier = Modifier.weight(1f).padding(8.dp),
                                )
                            }
                        }
                        if (ri < b.rows.lastIndex) HorizontalDivider(color = scheme.outlineVariant)
                    }
                }
                MdBlock.Rule -> HorizontalDivider(color = scheme.outlineVariant)
            }
        }
    }
}

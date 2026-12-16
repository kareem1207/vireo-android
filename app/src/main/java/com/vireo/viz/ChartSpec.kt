package com.vireo.viz

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class ChartSeries(val name: String, val values: List<Double>)

/** type: "bar" | "hbar" | "line" | "pie" */
data class ChartSpec(
    val type: String,
    val title: String,
    val labels: List<String>,
    val series: List<ChartSeries>,
) {
    val valid: Boolean get() = labels.size >= 2 && series.any { s -> s.values.size >= 2 }

    fun toJson(): String = JSONObject().apply {
        put("type", type); put("title", title)
        put("labels", JSONArray(labels))
        put("series", JSONArray().apply {
            series.forEach { s ->
                put(JSONObject().put("name", s.name).put("values", JSONArray(s.values)))
            }
        })
    }.toString()

    companion object {
        fun fromJson(raw: String): ChartSpec? = runCatching {
            val o = JSONObject(raw)
            val labels = o.getJSONArray("labels").let { a -> List(a.length()) { a.getString(it) } }
            val ser = o.getJSONArray("series").let { a ->
                List(a.length()) { i ->
                    val so = a.getJSONObject(i)
                    ChartSeries(so.optString("name"), so.getJSONArray("values").let { v -> List(v.length()) { v.getDouble(it) } })
                }
            }
            ChartSpec(o.optString("type", "bar"), o.optString("title"), labels, ser)
        }.getOrNull()
    }
}

/** Prompt the model to emit a chart spec. Few-shot because tiny models need an example. */
object ChartPrompts {
    const val SYSTEM =
        "You turn data into a chart specification. Reply with ONLY one JSON object, no prose, " +
        "no markdown fences. Format: {\"type\":\"bar|line|pie|hbar\",\"title\":\"...\"," +
        "\"labels\":[...],\"values\":[...]}. Use real numbers only. Use 3 to 12 data points. " +
        "Pick type: pie for shares of a whole, line for change over time, otherwise bar."

    val FEW_SHOT = listOf(
        "user" to "chart the monthly revenue: Jan 12, Feb 18, Mar 15",
        "assistant" to "{\"type\":\"line\",\"title\":\"Monthly revenue\",\"labels\":[\"Jan\",\"Feb\",\"Mar\"],\"values\":[12,18,15]}",
    )
}

object ChartParser {

    private val requestRe = Regex("\\b(plot|chart|graph|visuali[sz]e|bar ?chart|pie ?chart|line ?graph)\\b", RegexOption.IGNORE_CASE)

    fun looksLikeChartRequest(text: String) = requestRe.containsMatchIn(text)

    private fun guessType(text: String): String {
        val t = text.lowercase(Locale.ROOT)
        return when {
            "pie" in t || "share" in t || "proportion" in t || "donut" in t || "doughnut" in t -> "pie"
            "horizontal" in t || "hbar" in t || "barh" in t -> "hbar"
            "line" in t || "trend" in t || "over time" in t -> "line"
            else -> "bar"
        }
    }

    private fun normType(t: String): String = when (t.lowercase(Locale.ROOT).trim()) {
        "pie", "doughnut", "donut" -> "pie"
        "line", "area", "scatter" -> "line"
        "hbar", "barh", "horizontal", "horizontal bar", "horizontalbar" -> "hbar"
        else -> "bar"
    }

    // ---------- deterministic: numbers typed by the user ----------

    private val numRe = Regex("(-?\\d+(?:[.,]\\d+)?)\\s*%?\\s*$")
    private val prefixRe = Regex(
        "^\\s*(?:(?:please|can you|could you)\\s+)?" +
            "(?:(?:plot|chart|graph|draw|visuali[sz]e|make|create|show)\\b\\s*(?:me\\s+)?)?" +
            "(?:(?:an?|the)\\s+)?" +
            "(?:(?:bar|pie|line|horizontal|column|donut|doughnut)\\s*)?" +
            "(?:(?:chart|graph|plot)\\b\\s*)?" +
            "(?:(?:of|for|showing|with|on)\\b\\s*)?", RegexOption.IGNORE_CASE
    )

    /** "plot sales: Jan 10, Feb 25, Mar 18" -> ChartSpec without involving the model. */
    fun fromUserText(text: String): ChartSpec? {
        var body = text.trim()
        var title = "Chart"
        val colon = body.indexOf(':')
        if (colon in 1..80) {
            val head = body.substring(0, colon)
            title = head.replace(prefixRe, "").trim().trim(',', '-').ifBlank { "Chart" }
            body = body.substring(colon + 1)
        } else {
            body = body.replace(prefixRe, "")
        }
        val labels = mutableListOf<String>()
        val values = mutableListOf<Double>()
        body.split(',', ';', '\n').flatMap { it.split(Regex("\\s+and\\s+")) }.forEach { seg ->
            val s = seg.trim().trimEnd('.')
            val m = numRe.find(s) ?: return@forEach
            val num = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@forEach
            var label = s.substring(0, m.range.first).trim().trimEnd(':', '=', '-', '–').trim()
            if (label.isBlank()) label = "#${labels.size + 1}"
            if (label.split(" ").size > 3) label = label.split(" ").takeLast(3).joinToString(" ")
            labels += label.replaceFirstChar { it.uppercase() }
            values += num
        }
        if (title == "Chart" && labels.size >= 2) {
            Regex("(?:of|for|showing)\\s+([A-Za-z][A-Za-z ]{2,30}?)\\s*(?:[:,]|\\d)", RegexOption.IGNORE_CASE)
                .find(text)?.let { title = it.groupValues[1].trim().replaceFirstChar { c -> c.uppercase() } }
        }
        val spec = ChartSpec(guessType(text), title, labels, listOf(ChartSeries("", values)))
        return spec.takeIf { it.valid }
    }

    // ---------- model output ----------

    fun fromModelText(raw: String): ChartSpec? {
        val text = com.vireo.ui.Markdown.answerOnly(raw)
        jsonCandidates(text).forEach { c -> parseJson(c)?.let { return it } }
        return fromLines(text)
    }

    private fun jsonCandidates(text: String): List<String> {
        val out = mutableListOf<String>()
        Regex("```(?:json|chart)?\\s*([\\s\\S]*?)```").findAll(text).forEach { out += it.groupValues[1].trim() }
        val a = text.indexOf('{'); val b = text.lastIndexOf('}')
        if (a >= 0 && b > a) out += text.substring(a, b + 1)
        return out
    }

    private fun parseJson(s: String): ChartSpec? = runCatching {
        val o = JSONObject(s)
        val type = normType(o.optString("type", "bar"))
        val title = o.optString("title").ifBlank { "Chart" }
        var labels = emptyList<String>()
        var series = emptyList<ChartSeries>()

        fun strList(a: JSONArray) = List(a.length()) { a.get(it).toString() }
        fun numList(a: JSONArray) = List(a.length()) { a.optDouble(it, Double.NaN) }

        when {
            o.has("series") && o.opt("series") is JSONArray -> {
                labels = strList(o.optJSONArray("labels") ?: o.optJSONArray("categories") ?: JSONArray())
                val sa = o.getJSONArray("series")
                series = List(sa.length()) { i ->
                    val so = sa.getJSONObject(i)
                    ChartSeries(so.optString("name"), numList(so.optJSONArray("values") ?: so.getJSONArray("data")))
                }
            }
            o.has("labels") && (o.has("values") || o.has("data")) -> {
                labels = strList(o.getJSONArray("labels"))
                series = listOf(ChartSeries("", numList(o.optJSONArray("values") ?: o.getJSONArray("data"))))
            }
            o.has("data") && o.opt("data") is JSONArray -> {
                val d = o.getJSONArray("data")
                val ls = mutableListOf<String>(); val vs = mutableListOf<Double>()
                for (i in 0 until d.length()) {
                    val e = d.optJSONObject(i) ?: continue
                    ls += (e.opt("label") ?: e.opt("name") ?: e.opt("x") ?: "#${i + 1}").toString()
                    vs += e.optDouble("value", e.optDouble("y", Double.NaN))
                }
                labels = ls; series = listOf(ChartSeries("", vs))
            }
            o.has("x") && o.has("y") -> {
                labels = strList(o.getJSONArray("x")); series = listOf(ChartSeries("", numList(o.getJSONArray("y"))))
            }
            else -> {
                // {"A":1,"B":2}
                val ls = mutableListOf<String>(); val vs = mutableListOf<Double>()
                o.keys().forEach { k ->
                    val v = o.optDouble(k, Double.NaN)
                    if (!v.isNaN() && k !in setOf("type", "title")) { ls += k; vs += v }
                }
                labels = ls; series = listOf(ChartSeries("", vs))
            }
        }
        // drop points whose value is not a number; keep labels and values aligned
        val n = minOf(labels.size, series.minOfOrNull { it.values.size } ?: 0)
        val keep = (0 until n).filter { i -> series.all { !it.values[i].isNaN() } }
        ChartSpec(
            type, title,
            keep.map { labels[it] },
            series.map { s -> ChartSeries(s.name, keep.map { s.values[it] }) },
        ).takeIf { it.valid }
    }.getOrNull()

    private val lineRe = Regex("^[\\s\\-*•\\d.)]*([\\p{L}][^:=\\n]{0,40}?)\\s*[:=\\-–]\\s*\\$?(-?\\d+(?:[.,]\\d+)?)\\s*%?\\s*$")

    private fun fromLines(text: String): ChartSpec? {
        val ls = mutableListOf<String>(); val vs = mutableListOf<Double>()
        text.lines().forEach { line ->
            lineRe.find(line.trim())?.let { m ->
                ls += m.groupValues[1].trim().trim('*')
                vs += m.groupValues[2].replace(',', '.').toDouble()
            }
        }
        return ChartSpec(guessType(text), "Chart", ls, listOf(ChartSeries("", vs))).takeIf { it.valid }
    }
}

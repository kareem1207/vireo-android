package com.vireo.rag

import android.content.Context
import android.net.Uri
import android.text.Html
import android.util.Log
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class Page(val number: Int, val text: String)

/** Pulls numbered plain text out of PDF / DOCX / TXT / MD files and web pages. */
object DocExtractor {

    private const val MAX_PDF_PAGES = 60
    private const val SECTION_CHARS = 2800
    @Volatile private var pdfInit = false

    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    fun extract(context: Context, uri: Uri, fileName: String): List<Page> {
        val lower = fileName.lowercase()
        val mime = context.contentResolver.getType(uri).orEmpty()
        return when {
            lower.endsWith(".pdf") || mime == "application/pdf" -> extractPdf(context, uri)
            lower.endsWith(".docx") || mime.contains("wordprocessingml") -> extractDocx(context, uri)
            else -> extractText(context, uri)
        }
    }

    private fun extractText(context: Context, uri: Uri): List<Page> {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: return emptyList()
        return sectionize(text)
    }

    private fun extractDocx(context: Context, uri: Uri): List<Page> {
        val xml = context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var found: String? = null
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (e.name == "word/document.xml") { found = zis.readBytes().toString(Charsets.UTF_8); break }
                }
                found
            }
        } ?: return emptyList()
        val text = xml
            .replace(Regex("</w:p>"), "\n")
            .replace(Regex("<w:tab/>"), "\t")
            .replace(Regex("<w:br\\s*/>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
        return sectionize(text)
    }

    /** Fetch a web page and return (title, sections). Call off the main thread. */
    fun extractUrl(url: String): Pair<String, List<Page>> {
        val req = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Vireo/0.2")
            .build()
        http.newCall(req).execute().use { r ->
            require(r.isSuccessful) { "page returned HTTP ${r.code}" }
            val raw = r.body?.string()?.take(3_000_000) ?: error("empty page")
            val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(raw)?.groupValues?.get(1)?.let { Html.fromHtml(it, Html.FROM_HTML_MODE_LEGACY).toString().trim() }
                ?.takeIf { it.isNotBlank() } ?: Uri.parse(url).host.orEmpty()
            val cleaned = raw
                .replace(Regex("<(script|style|nav|header|footer|noscript|svg)[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), " ")
                .replace(Regex("<!--[\\s\\S]*?-->"), " ")
                .replace(Regex("</(p|div|li|h[1-6]|tr|br)>", RegexOption.IGNORE_CASE), "\n")
            val text = Html.fromHtml(cleaned, Html.FROM_HTML_MODE_LEGACY).toString()
            val pages = sectionize(text)
            require(pages.isNotEmpty()) { "no readable text found on that page" }
            return title.take(80) to pages
        }
    }

    /** Break long text into numbered ~2.8k-character sections on paragraph boundaries. */
    private fun sectionize(text: String): List<Page> {
        val clean = text.replace("\r", "").lines().map { it.trim() }.joinToString("\n")
            .replace(Regex("\n{3,}"), "\n\n").trim()
        if (clean.isBlank()) return emptyList()
        val out = mutableListOf<Page>()
        val cur = StringBuilder()
        for (para in clean.split("\n\n")) {
            if (cur.isNotEmpty() && cur.length + para.length > SECTION_CHARS) {
                out += Page(out.size + 1, cur.toString().trim()); cur.clear()
            }
            cur.append(para).append("\n\n")
        }
        if (cur.isNotBlank()) out += Page(out.size + 1, cur.toString().trim())
        return out
    }

    private fun extractPdf(context: Context, uri: Uri): List<Page> {
        if (!pdfInit) { PDFBoxResourceLoader.init(context.applicationContext); pdfInit = true }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input).use { doc ->
                val n = minOf(doc.numberOfPages, MAX_PDF_PAGES)
                val stripper = PDFTextStripper()
                (1..n).mapNotNull { p ->
                    stripper.startPage = p
                    stripper.endPage = p
                    val t = runCatching { stripper.getText(doc) }.getOrDefault("")
                    if (t.isBlank()) null else Page(p, t.trim())
                }.also {
                    if (doc.numberOfPages > MAX_PDF_PAGES) {
                        Log.w("Vireo", "PDF has ${doc.numberOfPages} pages; only first $MAX_PDF_PAGES ingested")
                    }
                }
            }
        } ?: emptyList()
    }
}

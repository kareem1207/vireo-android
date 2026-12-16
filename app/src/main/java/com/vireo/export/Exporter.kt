package com.vireo.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import com.vireo.ui.MdBlock
import com.vireo.ui.Markdown
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ExportFormat(val ext: String, val mime: String) {
    PDF("pdf", "application/pdf"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
}

sealed interface ExBlock {
    data class Heading(val level: Int, val text: String) : ExBlock
    data class Para(val text: String) : ExBlock            // inline markdown allowed
    data class Bullet(val text: String, val marker: String = "•", val indent: Int = 0) : ExBlock
    data class Code(val text: String) : ExBlock
    data class Quote(val text: String) : ExBlock
    data class Image(val bitmap: Bitmap, val caption: String? = null) : ExBlock
    data object Rule : ExBlock
}

data class ExDoc(val title: String, val subtitle: String, val blocks: List<ExBlock>)

object Exporter {

    fun blocksFromMarkdown(md: String): List<ExBlock> = Markdown.parse(md).flatMap { b ->
        when (b) {
            is MdBlock.Heading -> listOf(ExBlock.Heading(b.level, b.text))
            is MdBlock.Para -> listOf(ExBlock.Para(b.text))
            is MdBlock.Item -> listOf(ExBlock.Bullet(b.text, b.marker, b.indent))
            is MdBlock.Code -> listOf(ExBlock.Code(b.code))
            is MdBlock.Quote -> listOf(ExBlock.Quote(b.text))
            is MdBlock.Table -> b.rows.map { ExBlock.Para(it.joinToString("   |   ")) }
            MdBlock.Rule -> listOf(ExBlock.Rule)
        }
    }

    // ------------------------------------------------------------------ PDF

    private const val PW = 595
    private const val PH = 842
    private const val MARGIN = 54f

    fun writePdf(doc: ExDoc, out: OutputStream) {
        val pdf = PdfDocument()
        val w = PW - 2 * MARGIN
        var pageNo = 0
        lateinit var page: PdfDocument.Page
        lateinit var canvas: Canvas
        var y = 0f

        fun footer() {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A8E88.toInt(); textSize = 8.5f }
            canvas.drawText("Vireo  ·  offline study assistant", MARGIN, PH - 30f, p)
            p.textAlign = Paint.Align.RIGHT
            canvas.drawText("Page $pageNo", PW - MARGIN, PH - 30f, p)
        }

        fun newPage() {
            if (pageNo > 0) { footer(); pdf.finishPage(page) }
            pageNo++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(PW, PH, pageNo).create())
            canvas = page.canvas
            y = MARGIN
        }

        newPage()

        // title block
        val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF16654B.toInt(); textSize = 22f; typeface = Typeface.DEFAULT_BOLD
        }
        y = drawLayout(canvas, StaticLayout.Builder.obtain(doc.title, 0, doc.title.length, titleP, w.toInt()).build(), MARGIN, y)
        val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6A6E69.toInt(); textSize = 9.5f }
        y += 4f
        y = drawLayout(canvas, StaticLayout.Builder.obtain(doc.subtitle, 0, doc.subtitle.length, subP, w.toInt()).build(), MARGIN, y)
        y += 8f
        canvas.drawLine(MARGIN, y, PW - MARGIN, y, Paint().apply { color = 0xFFDADBD5.toInt(); strokeWidth = 1f })
        y += 14f

        fun flowLayout(layout: StaticLayout, x: Float, extraBottom: Float, bg: Int? = null) {
            var line = 0
            while (line < layout.lineCount) {
                val room = PH - MARGIN - 20f - y
                var last = line
                while (last < layout.lineCount && layout.getLineBottom(last) - layout.getLineTop(line) <= room) last++
                if (last == line) {            // nothing fits on this page
                    if (y > MARGIN + 1f) { newPage(); continue }
                    last = line + 1            // single line taller than a page: force it
                }
                val topOff = layout.getLineTop(line)
                val h = layout.getLineBottom(last - 1) - topOff
                if (bg != null) canvas.drawRect(x - 6f, y - 3f, x + layout.width + 6f, y + h + 3f, Paint().apply { color = bg })
                canvas.save()
                canvas.clipRect(x, y, x + layout.width, y + h)
                canvas.translate(x, y - topOff)
                layout.draw(canvas)
                canvas.restore()
                y += h
                line = last
                if (line < layout.lineCount) newPage()
            }
            y += extraBottom
        }

        fun body(text: CharSequence, size: Float, color: Int, widthPx: Float, bold: Boolean = false, mono: Boolean = false): StaticLayout {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color; textSize = size
                typeface = when { mono -> Typeface.MONOSPACE; bold -> Typeface.DEFAULT_BOLD; else -> Typeface.DEFAULT }
            }
            return StaticLayout.Builder.obtain(text, 0, text.length, p, widthPx.toInt())
                .setLineSpacing(0f, 1.28f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        }

        doc.blocks.forEach { b ->
            when (b) {
                is ExBlock.Heading -> {
                    val size = when (b.level) { 1 -> 17f; 2 -> 14.5f; else -> 12.5f }
                    if (y > PH - MARGIN - 60f) newPage()
                    y += 6f
                    flowLayout(body(styled(b.text), size, 0xFF1B1C1A.toInt(), w, bold = true), MARGIN, 4f)
                }
                is ExBlock.Para -> flowLayout(body(styled(b.text), 10.5f, 0xFF1B1C1A.toInt(), w), MARGIN, 7f)
                is ExBlock.Bullet -> {
                    val ind = 16f + b.indent * 14f
                    val sp = SpannableStringBuilder(b.marker + "  ").append(styled(b.text))
                    flowLayout(body(sp, 10.5f, 0xFF1B1C1A.toInt(), w - ind), MARGIN + ind, 4f)
                }
                is ExBlock.Quote -> flowLayout(body(styled(b.text), 10.5f, 0xFF585C57.toInt(), w - 18f), MARGIN + 18f, 7f)
                is ExBlock.Code -> flowLayout(body(b.text, 9f, 0xFF1B1C1A.toInt(), w - 16f, mono = true), MARGIN + 8f, 9f, bg = 0xFFF0EFEB.toInt())
                ExBlock.Rule -> {
                    canvas.drawLine(MARGIN, y, PW - MARGIN, y, Paint().apply { color = 0xFFDADBD5.toInt(); strokeWidth = 1f })
                    y += 10f
                }
                is ExBlock.Image -> {
                    val iw = min(w, b.bitmap.width.toFloat() * 0.45f).coerceAtLeast(200f)
                    val ih = iw * b.bitmap.height / b.bitmap.width
                    if (y + ih > PH - MARGIN - 20f) newPage()
                    canvas.drawBitmap(b.bitmap, null, android.graphics.RectF(MARGIN, y, MARGIN + iw, y + ih), Paint(Paint.FILTER_BITMAP_FLAG))
                    y += ih + 4f
                    b.caption?.let { flowLayout(body(it, 8.5f, 0xFF6A6E69.toInt(), w), MARGIN, 8f) }
                }
            }
        }
        footer()
        pdf.finishPage(page)
        pdf.writeTo(out)
        pdf.close()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float): Float {
        canvas.save(); canvas.translate(x, y); layout.draw(canvas); canvas.restore()
        return y + layout.height
    }

    private fun styled(md: String): CharSequence {
        val sb = SpannableStringBuilder()
        Markdown.runs(md).forEach { r ->
            val start = sb.length
            sb.append(r.text)
            val end = sb.length
            if (end > start) {
                if (r.bold) sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (r.italic) sb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (r.code) {
                    sb.setSpan(TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(BackgroundColorSpan(0xFFEFEEE9.toInt()), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        return sb
    }

    // ----------------------------------------------------------------- DOCX

    fun writeDocx(doc: ExDoc, out: OutputStream) {
        val images = mutableListOf<Pair<String, ByteArray>>()
        val body = StringBuilder()

        body.append(para("Title", listOf(Run(doc.title))))
        body.append(para("Subtitle", listOf(Run(doc.subtitle))))

        doc.blocks.forEach { b ->
            when (b) {
                is ExBlock.Heading -> body.append(para("Heading${b.level.coerceIn(1, 3)}", runsOf(b.text)))
                is ExBlock.Para -> body.append(para(null, runsOf(b.text)))
                is ExBlock.Bullet -> body.append(
                    para("ListPara", listOf(Run(b.marker + "\t")) + runsOf(b.text), indent = 360 + b.indent * 360)
                )
                is ExBlock.Quote -> body.append(para("Quote", runsOf(b.text)))
                is ExBlock.Code -> b.text.split("\n").forEach { body.append(para("Code", listOf(Run(it, mono = true)))) }
                ExBlock.Rule -> body.append(para(null, listOf(Run("────────────────────────────────"))))
                is ExBlock.Image -> {
                    val id = images.size + 1
                    val bos = ByteArrayOutputStream()
                    b.bitmap.compress(Bitmap.CompressFormat.PNG, 100, bos)
                    images += "chart$id.png" to bos.toByteArray()
                    body.append(imageParagraph(id, b.bitmap.width, b.bitmap.height))
                    b.caption?.let { body.append(para("Caption", listOf(Run(it)))) }
                }
            }
        }

        val ns = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" " +
            "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" " +
            "xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" " +
            "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" " +
            "xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\""
        val documentXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document $ns><w:body>$body" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
            "<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>" +
            "</w:sectPr></w:body></w:document>"

        val rels = StringBuilder(
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rIdStyles\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
        )
        images.forEachIndexed { i, (name, _) ->
            rels.append("<Relationship Id=\"rIdImg${i + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/$name\"/>")
        }
        rels.append("</Relationships>")

        ZipOutputStream(out).use { z ->
            fun put(name: String, data: ByteArray) { z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry() }
            put("[Content_Types].xml", (
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Default Extension=\"png\" ContentType=\"image/png\"/>" +
                    "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                    "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>" +
                    "</Types>").toByteArray())
            put("_rels/.rels", (
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
                    "</Relationships>").toByteArray())
            put("word/document.xml", documentXml.toByteArray())
            put("word/_rels/document.xml.rels", rels.toString().toByteArray())
            put("word/styles.xml", STYLES_XML.toByteArray())
            images.forEach { (name, bytes) -> put("word/media/$name", bytes) }
        }
    }

    private data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val mono: Boolean = false)

    private fun runsOf(md: String): List<Run> =
        Markdown.runs(md).map { Run(it.text, it.bold, it.italic, it.code) }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun para(style: String?, runs: List<Run>, indent: Int? = null): String {
        val ppr = StringBuilder("<w:pPr>")
        if (style != null) ppr.append("<w:pStyle w:val=\"$style\"/>")
        if (indent != null) ppr.append("<w:ind w:left=\"$indent\" w:hanging=\"300\"/>")
        ppr.append("</w:pPr>")
        val r = StringBuilder()
        runs.forEach { run ->
            val rpr = StringBuilder()
            if (run.bold) rpr.append("<w:b/>")
            if (run.italic) rpr.append("<w:i/>")
            if (run.mono) rpr.append("<w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/><w:sz w:val=\"19\"/>")
            val rprXml = if (rpr.isEmpty()) "" else "<w:rPr>$rpr</w:rPr>"
            // a leading marker like "•\t" needs a real tab element
            val parts = run.text.split("\t")
            parts.forEachIndexed { i, part ->
                if (i > 0) r.append("<w:r>$rprXml<w:tab/></w:r>")
                if (part.isNotEmpty()) r.append("<w:r>$rprXml<w:t xml:space=\"preserve\">${esc(part)}</w:t></w:r>")
            }
        }
        return "<w:p>$ppr$r</w:p>"
    }

    private fun imageParagraph(id: Int, pxW: Int, pxH: Int): String {
        val widthEmu = (5.9 * 914400).toLong()          // fits the text column
        val heightEmu = widthEmu * pxH / pxW
        return "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:drawing>" +
            "<wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\"><wp:extent cx=\"$widthEmu\" cy=\"$heightEmu\"/>" +
            "<wp:docPr id=\"$id\" name=\"Chart $id\"/>" +
            "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
            "<pic:pic><pic:nvPicPr><pic:cNvPr id=\"$id\" name=\"chart$id.png\"/><pic:cNvPicPr/></pic:nvPicPr>" +
            "<pic:blipFill><a:blip r:embed=\"rIdImg$id\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
            "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$widthEmu\" cy=\"$heightEmu\"/></a:xfrm>" +
            "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic>" +
            "</a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
    }

    private val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/><w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:rPrDefault>
<w:pPrDefault><w:pPr><w:spacing w:after="140" w:line="288" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>
<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/></w:style>
<w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:qFormat/><w:pPr><w:spacing w:after="60"/></w:pPr><w:rPr><w:b/><w:color w:val="16654B"/><w:sz w:val="44"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Subtitle"><w:name w:val="Subtitle"/><w:basedOn w:val="Normal"/><w:qFormat/><w:pPr><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="6" w:color="DADBD5"/></w:pBdr><w:spacing w:after="240"/></w:pPr><w:rPr><w:color w:val="6A6E69"/><w:sz w:val="20"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before="280" w:after="100"/></w:pPr><w:rPr><w:b/><w:sz w:val="34"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before="220" w:after="80"/></w:pPr><w:rPr><w:b/><w:sz w:val="29"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:qFormat/><w:pPr><w:keepNext/><w:spacing w:before="180" w:after="60"/></w:pPr><w:rPr><w:b/><w:sz w:val="25"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="ListPara"><w:name w:val="List Paragraph"/><w:basedOn w:val="Normal"/><w:pPr><w:spacing w:after="60"/></w:pPr></w:style>
<w:style w:type="paragraph" w:styleId="Quote"><w:name w:val="Quote"/><w:basedOn w:val="Normal"/><w:pPr><w:ind w:left="360"/></w:pPr><w:rPr><w:i/><w:color w:val="585C57"/></w:rPr></w:style>
<w:style w:type="paragraph" w:styleId="Code"><w:name w:val="Code"/><w:basedOn w:val="Normal"/><w:pPr><w:shd w:val="clear" w:color="auto" w:fill="F0EFEB"/><w:spacing w:after="0" w:line="240" w:lineRule="auto"/></w:pPr></w:style>
<w:style w:type="paragraph" w:styleId="Caption"><w:name w:val="caption"/><w:basedOn w:val="Normal"/><w:pPr><w:jc w:val="center"/></w:pPr><w:rPr><w:color w:val="6A6E69"/><w:sz w:val="18"/></w:rPr></w:style>
</w:styles>"""
}

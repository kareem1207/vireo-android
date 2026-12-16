package com.vireo.export

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows a snackbar from anywhere; optionally with an "Open" action for a saved file. */
class Notifier(val show: (message: String, openUri: Uri?, mime: String?) -> Unit)

val LocalNotifier = staticCompositionLocalOf { Notifier { _, _, _ -> } }

/**
 * Returns a function that asks the user where to save, then writes [ExDoc] as PDF or DOCX.
 * The document is built lazily so heavy work (charts, layout) happens off the main thread.
 */
@Composable
fun rememberExporter(): (build: () -> ExDoc, format: ExportFormat, fileName: String) -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val notify = LocalNotifier.current
    var pending by remember { mutableStateOf<(() -> ExDoc)?>(null) }

    fun write(uri: Uri?, fmt: ExportFormat) {
        val build = pending ?: return
        pending = null
        if (uri == null) return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val doc = build()
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                        if (fmt == ExportFormat.PDF) Exporter.writePdf(doc, out) else Exporter.writeDocx(doc, out)
                    }
                }
            }
            result.onSuccess { notify.show("Saved as ${fmt.ext.uppercase()}", uri, fmt.mime) }
                .onFailure { notify.show("Export failed: ${it.message}", null, null) }
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.PDF.mime)) {
        write(it, ExportFormat.PDF)
    }
    val docxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(ExportFormat.DOCX.mime)) {
        write(it, ExportFormat.DOCX)
    }
    return { build, fmt, name ->
        pending = build
        val file = name.replace(Regex("[^A-Za-z0-9 _.-]"), "").trim().ifBlank { "Vireo export" }
        if (fmt == ExportFormat.PDF) pdfLauncher.launch("$file.pdf") else docxLauncher.launch("$file.docx")
    }
}

fun openFileIntent(uri: Uri, mime: String): Intent =
    Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

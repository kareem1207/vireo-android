package com.vireo.notebook

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vireo.export.ExportFormat
import com.vireo.export.rememberExporter
import com.vireo.rag.Citation
import com.vireo.rag.NbEntry
import com.vireo.rag.NbMode
import com.vireo.ui.ChartImage
import com.vireo.ui.Composer
import com.vireo.ui.MarkdownText
import com.vireo.ui.ScreenTopBar
import com.vireo.ui.TypingDots

@Composable
fun NotebookScreen(
    vm: NotebookViewModel,
    modelName: String,
    onOpenModels: () -> Unit,
    onBack: () -> Unit,
) {
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val export = rememberExporter()
    var menu by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var topAdd by remember { mutableStateOf(false) }
    var showUrl by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var name = "document"
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
            }
            vm.importDocument(uri, name)
        }
    }

    val docNames = s.docs.map { it.fileName }
    val lastLen = s.entries.lastOrNull()?.answer?.length ?: 0
    LaunchedEffect(s.entries.size, lastLen) {
        if (s.entries.isNotEmpty()) listState.scrollToItem(listState.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1, Int.MAX_VALUE / 2)
    }

    Scaffold(
        containerColor = cs.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            ScreenTopBar(
                title = s.name,
                onBack = onBack,
                subtitle = "${s.docs.size} source${if (s.docs.size == 1) "" else "s"}  ·  $modelName",
                actions = {
                    Box {
                        IconButton(onClick = { topAdd = true }, enabled = s.embedReady && !s.ingesting) {
                            Icon(Icons.Rounded.Add, "Add source")
                        }
                        DropdownMenu(expanded = topAdd, onDismissRequest = { topAdd = false }) {
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                                text = { Text("PDF, Word, text or Markdown") },
                                onClick = { topAdd = false; picker.launch(arrayOf("*/*")) },
                            )
                            DropdownMenuItem(
                                leadingIcon = { Icon(Icons.Rounded.Language, null) },
                                text = { Text("Web page") },
                                onClick = { topAdd = false; url = ""; showUrl = true },
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val any = s.entries.any { !it.streaming }
                            DropdownMenuItem(text = { Text("Export session as PDF") }, enabled = any, onClick = {
                                menu = false
                                export({ NotebookExport.session(s.name, modelName, docNames, s.entries) }, ExportFormat.PDF, s.name)
                            })
                            DropdownMenuItem(text = { Text("Export session as Word (.docx)") }, enabled = any, onClick = {
                                menu = false
                                export({ NotebookExport.session(s.name, modelName, docNames, s.entries) }, ExportFormat.DOCX, s.name)
                            })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Clear saved answers") }, enabled = any, onClick = { menu = false; vm.clearHistory() })
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).navigationBarsPadding().imePadding()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SourcesCard(
                        s = s,
                        onAddFile = { picker.launch(arrayOf("*/*")) },
                        onAddUrl = { url = ""; showUrl = true },
                        onRemove = vm::removeDoc,
                        onOpenModels = onOpenModels,
                        addMenu = addMenu, setAddMenu = { addMenu = it },
                    )
                }
                if (s.entries.isEmpty()) {
                    item {
                        Text(
                            if (s.docs.isEmpty()) "Add a source above to get started. Everything is processed on your phone."
                            else "Ask a question, or tap Summarize, Quiz or Chart below.",
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    }
                }
                items(s.entries, key = { it.id }) { e ->
                    EntryCard(
                        e = e,
                        onExport = { fmt ->
                            export({ NotebookExport.single(s.name, modelName, docNames, e) }, fmt, s.name)
                        },
                    )
                }
            }

            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                val ready = s.embedReady && s.docs.isNotEmpty()
                Composer(
                    value = s.input,
                    onValueChange = vm::setInput,
                    placeholder = if (!ready) "Add a source first" else s.mode.hint,
                    busy = s.answering,
                    canSend = ready && (s.input.isNotBlank() || s.mode == NbMode.SUMMARIZE || s.mode == NbMode.QUIZ),
                    enabled = ready,
                    onSend = vm::submit,
                    onStop = vm::stop,
                    above = {
                        LazyRow(
                            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(NbMode.entries.toList()) { m ->
                                FilterChip(selected = s.mode == m, onClick = { vm.setMode(m) }, label = { Text(m.label) })
                            }
                        }
                    },
                )
                if (s.status.isNotBlank()) {
                    Text(
                        s.status, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showUrl) {
        AlertDialog(
            onDismissRequest = { showUrl = false },
            title = { Text("Add a web page") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        url, { url = it }, singleLine = true, label = { Text("Page link") },
                        placeholder = { Text("https://en.wikipedia.org/wiki/…") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "The page text is downloaded once and indexed on your phone. Questions still work offline afterwards.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(enabled = url.isNotBlank(), onClick = { vm.addWebPage(url); showUrl = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { showUrl = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SourcesCard(
    s: NotebookUiState,
    onAddFile: () -> Unit,
    onAddUrl: () -> Unit,
    onRemove: (String) -> Unit,
    onOpenModels: () -> Unit,
    addMenu: Boolean,
    setAddMenu: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large, color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant), modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sources", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Box {
                    FilledTonalButton(onClick = { setAddMenu(true) }, enabled = s.embedReady && !s.ingesting) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text("Add")
                    }
                    DropdownMenu(expanded = addMenu, onDismissRequest = { setAddMenu(false) }) {
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.UploadFile, null) },
                            text = { Text("PDF, Word, text or Markdown") }, onClick = { setAddMenu(false); onAddFile() },
                        )
                        DropdownMenuItem(
                            leadingIcon = { Icon(Icons.Rounded.Language, null) },
                            text = { Text("Web page") }, onClick = { setAddMenu(false); onAddUrl() },
                        )
                    }
                }
            }

            if (s.embedModelMissing) {
                Text(
                    "Notebooks need the small “EmbeddingGemma 300M” search model (330 MB, one time).",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                )
                Button(onClick = onOpenModels) { Text("Get the model") }
            }

            if (s.ingesting) {
                Text("Adding ${s.ingestLabel.take(48)}…", style = MaterialTheme.typography.bodyMedium)
                if (s.ingestTotal > 0) LinearProgressIndicator(progress = { s.ingestDone.toFloat() / s.ingestTotal }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                if (s.ingestTotal > 0) Text("${s.ingestDone} of ${s.ingestTotal} passages indexed", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }

            s.docs.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (d.fileName.startsWith("http") || d.pages > 0 && !d.fileName.contains('.')) Icons.Rounded.Language else Icons.Rounded.Description,
                        null, Modifier.size(20.dp), tint = cs.primary,
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(d.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${d.pages} ${if (d.fileName.endsWith(".pdf", true)) "page" else "section"}${if (d.pages == 1) "" else "s"}  ·  ${d.chunks} passages",
                            style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    }
                    IconButton(onClick = { onRemove(d.docId) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, "Remove", Modifier.size(19.dp), tint = cs.onSurfaceVariant)
                    }
                }
            }
            if (s.docs.isEmpty() && !s.ingesting && !s.embedModelMissing) {
                Text("PDF, Word (.docx), text, Markdown or a web page.", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EntryCard(e: NbEntry, onExport: (ExportFormat) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var showSources by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    val modeLabel = when (e.mode) { "SUMMARIZE" -> "Summary"; "QUIZ" -> "Quiz"; "CHART" -> "Chart"; else -> null }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (e.question.isNotBlank() || modeLabel != null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Surface(
                    shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp), color = cs.surfaceContainerHigh,
                    modifier = Modifier.widthIn(max = 320.dp),
                ) {
                    Text(
                        (if (modeLabel != null) "$modeLabel" + (if (e.question.isNotBlank()) ": " else "") else "") + e.question,
                        Modifier.padding(horizontal = 16.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
        Surface(
            shape = MaterialTheme.shapes.large, color = cs.surfaceContainerLowest,
            border = BorderStroke(1.dp, cs.outlineVariant), modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val split = remember(e.answer) { com.vireo.ui.Markdown.splitThink(e.answer) }
                if (split.thinking != null && !split.thinkingDone) {
                    Text("Thinking…", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                }
                when {
                    e.streaming && split.answer.isBlank() -> TypingDots()
                    split.answer.isNotBlank() -> SelectionContainer { MarkdownText(split.answer) }
                }
                e.chart?.let { ChartImage(it) }

                if (e.citations.isNotEmpty()) {
                    TextButton(onClick = { showSources = !showSources }, contentPadding = PaddingValues(0.dp)) {
                        Text(if (showSources) "Hide sources" else "${e.citations.size} sources", style = MaterialTheme.typography.labelLarge)
                    }
                    AnimatedVisibility(showSources) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { e.citations.forEach { CitationRow(it) } }
                    }
                }

                if (!e.streaming && (e.answer.isNotBlank() || e.chart != null)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { clipboard.setText(AnnotatedString(com.vireo.ui.Markdown.answerOnly(e.answer))) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.ContentCopy, "Copy", Modifier.size(19.dp), tint = cs.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { exportMenu = true }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Download, "Export", Modifier.size(19.dp), tint = cs.onSurfaceVariant)
                            }
                            DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                                DropdownMenuItem(text = { Text("Save as PDF") }, onClick = { exportMenu = false; onExport(ExportFormat.PDF) })
                                DropdownMenuItem(text = { Text("Save as Word (.docx)") }, onClick = { exportMenu = false; onExport(ExportFormat.DOCX) })
                            }
                        }
                        e.stats?.let {
                            Spacer(Modifier.size(6.dp))
                            Text(it, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CitationRow(c: Citation) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = cs.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "[${c.index}]  ${c.fileName}  ·  ${if (c.fileName.endsWith(".pdf", true)) "page" else "section"} ${c.page}",
                style = MaterialTheme.typography.labelMedium, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("${c.snippet}…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

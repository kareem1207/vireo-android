package com.vireo.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vireo.export.ExportFormat
import com.vireo.export.rememberExporter
import com.vireo.models.ActiveModel
import com.vireo.thermal.ThermalTier
import com.vireo.ui.ChartImage
import com.vireo.ui.Composer
import com.vireo.ui.Markdown
import com.vireo.ui.MarkdownText
import com.vireo.ui.TypingDots

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    installedModels: List<ActiveModel>,
    activeModelId: String?,
    onPickModel: (String) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenModels: () -> Unit,
) {
    val s by vm.state.collectAsState()
    var input by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val export = rememberExporter()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current

    // keep the newest text in view while streaming, unless the user scrolled up
    val lastText = s.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(s.messages.size, lastText) {
        if (s.messages.isEmpty()) return@LaunchedEffect
        val info = listState.layoutInfo
        val nearBottom = info.visibleItemsInfo.lastOrNull()?.index?.let { it >= info.totalItemsCount - 2 } ?: true
        if (nearBottom && !listState.isScrollInProgress) listState.scrollToItem(s.messages.lastIndex, Int.MAX_VALUE / 2)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { focus.clearFocus(); onOpenDrawer() }) { Icon(Icons.Rounded.Menu, "Menu") } },
                title = {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ModelChip(s, onClick = { pickerOpen = true })
                    }
                },
                actions = {
                    IconButton(onClick = vm::newChat, enabled = s.messages.isNotEmpty()) {
                        Icon(Icons.Rounded.Edit, "New chat")
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            val hasMsgs = s.messages.any { !it.streaming }
                            DropdownMenuItem(
                                text = { Text("Export as PDF") }, enabled = hasMsgs,
                                onClick = {
                                    menuOpen = false
                                    export({ ChatExport.conversation(s.title, s.modelName, s.messages) }, ExportFormat.PDF, s.title)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Export as Word (.docx)") }, enabled = hasMsgs,
                                onClick = {
                                    menuOpen = false
                                    export({ ChatExport.conversation(s.title, s.modelName, s.messages) }, ExportFormat.DOCX, s.title)
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Rename chat") }, enabled = s.currentId != null,
                                onClick = { menuOpen = false; renameOpen = true })
                            DropdownMenuItem(text = { Text("Delete chat") }, enabled = s.currentId != null,
                                onClick = { menuOpen = false; deleteOpen = true })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).navigationBarsPadding().imePadding(),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (s.messages.isEmpty()) {
                    EmptyState(
                        s,
                        onChip = { text, chart -> input = text; vm.setChartMode(chart) },
                        onOpenModels = onOpenModels,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(s.messages, key = { i, _ -> i }) { i, m ->
                            if (m.role == "user") UserBubble(m.text)
                            else AssistantMessage(
                                m = m,
                                isLast = i == s.messages.lastIndex,
                                question = s.messages.getOrNull(i - 1)?.takeIf { it.role == "user" }?.text,
                                canRegenerate = !s.busy && s.modelReady && i == s.messages.lastIndex,
                                onRegenerate = vm::regenerate,
                                onExport = { fmt ->
                                    val q = s.messages.getOrNull(i - 1)?.takeIf { it.role == "user" }?.text
                                    export({ ChatExport.answer(s.title, s.modelName, q, m) }, fmt, s.title)
                                },
                            )
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = s.cooling,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                ) { CoolingPill() }
            }

            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Composer(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = when {
                        s.chartMode -> "Describe the chart, e.g. sales: Jan 10, Feb 25, Mar 18"
                        !s.hasModel -> "Download a model to start"
                        !s.modelReady -> "Loading model…"
                        else -> "Ask anything"
                    },
                    busy = s.busy,
                    canSend = input.isNotBlank() && (s.modelReady || com.vireo.viz.ChartParser.fromUserText(input) != null),
                    enabled = true,
                    onSend = { vm.send(input); input = "" },
                    onStop = vm::stop,
                    above = {
                        Row(
                            Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = s.chartMode,
                                onClick = { vm.setChartMode(!s.chartMode) },
                                label = { Text("Chart") },
                                leadingIcon = { Icon(Icons.Rounded.BarChart, null, Modifier.size(18.dp)) },
                            )
                        }
                    },
                )
                if (s.statusLine.isNotBlank() && s.statusLine != "ready") {
                    Text(
                        s.statusLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (pickerOpen) {
        val sheet = rememberModalBottomSheetState()
        ModalBottomSheet(onDismissRequest = { pickerOpen = false }, sheetState = sheet) {
            Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                Text("Choose a model", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
                if (installedModels.isEmpty()) {
                    Text("No models installed yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                installedModels.forEach { m ->
                    Surface(
                        onClick = { pickerOpen = false; if (m.id != activeModelId) onPickModel(m.id) },
                        shape = MaterialTheme.shapes.medium, color = Color.Transparent,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            if (m.id == activeModelId) Icon(Icons.Rounded.Check, "Active", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                TextButton(onClick = { pickerOpen = false; onOpenModels() }) { Text("Manage and download models") }
            }
        }
    }

    if (renameOpen) {
        var t by remember { mutableStateOf(s.title) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Rename chat") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { s.currentId?.let { vm.renameChat(it, t) }; renameOpen = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text("Cancel") } },
        )
    }
    if (deleteOpen) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text("Delete this chat?") },
            text = { Text("This removes the conversation from your phone. It can't be undone.") },
            confirmButton = { TextButton(onClick = { s.currentId?.let { vm.deleteChat(it) }; deleteOpen = false }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ModelChip(s: ChatState, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dot = when {
        !s.hasModel -> cs.outline
        !s.modelReady -> Color(0xFFE3A321)
        s.thermal.tier == ThermalTier.PAUSE -> Color(0xFFD9546C)
        s.thermal.tier == ThermalTier.ECO -> Color(0xFFE3A321)
        else -> Color(0xFF2BA877)
    }
    Surface(onClick = onClick, shape = CircleShape, color = cs.surfaceContainerHigh) {
        Row(
            Modifier.padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).background(dot, CircleShape))
            Text(s.modelName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 190.dp))
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun CoolingPill() {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.errorContainer) {
        Text(
            "Phone is warm. Cooling down, will resume shortly…",
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

private val SUGGESTIONS = listOf(
    Triple("Explain a concept simply", "Explain this concept simply, like I'm new to it: ", false),
    Triple("Summarize my text", "Summarize this in 5 bullet points:\n\n", false),
    Triple("Quiz me", "Give me a 5-question quiz with answers on: ", false),
    Triple("Plot a chart", "plot sales: Jan 12, Feb 18, Mar 15, Apr 24", true),
)

@Composable
private fun EmptyState(s: ChatState, onChip: (String, Boolean) -> Unit, onOpenModels: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(52.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(26.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("What shall we study?", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            if (s.hasModel) "Everything runs on your phone. No internet, no cloud."
            else "Download a model to get started. It's a one-time download, then Vireo works fully offline.",
            style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        if (!s.hasModel) {
            Button(onClick = onOpenModels) { Text("Get a model") }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SUGGESTIONS.forEach { (label, prompt, chart) ->
                    Surface(
                        onClick = { onChip(prompt, chart) },
                        shape = MaterialTheme.shapes.large,
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (chart) Icons.Rounded.BarChart else Icons.Rounded.AutoAwesome, null,
                                tint = cs.primary, modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(label, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            SelectionContainer {
                Text(text, Modifier.padding(horizontal = 16.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
private fun AssistantMessage(
    m: UiMessage,
    isLast: Boolean,
    question: String?,
    canRegenerate: Boolean,
    onRegenerate: () -> Unit,
    onExport: (ExportFormat) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val split = remember(m.text) { Markdown.splitThink(m.text) }
    var showThinking by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(1500); copied = false } }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(28.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp), tint = cs.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (split.thinking != null) {
                Surface(
                    onClick = { showThinking = !showThinking },
                    shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerLow,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(
                            if (!split.thinkingDone) "Thinking…" else if (showThinking) "Thought process (tap to hide)" else "Thought process (tap to show)",
                            style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant,
                        )
                        if (showThinking || !split.thinkingDone) {
                            Text(
                                split.thinking.takeLast(if (split.thinkingDone) 6000 else 600),
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                                fontStyle = FontStyle.Italic, modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }

            when {
                m.streaming && m.kind == "chart" -> {
                    Text("Building your chart…", style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
                    TypingDots()
                }
                m.streaming && split.answer.isBlank() -> TypingDots()
                else -> if (split.answer.isNotBlank()) SelectionContainer { MarkdownText(split.answer) }
            }

            m.chart?.let { ChartImage(it) }

            if (!m.streaming && (split.answer.isNotBlank() || m.chart != null)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ActionIcon(if (copied) Icons.Rounded.Check else Icons.Outlined.ContentCopy, "Copy") {
                        clipboard.setText(AnnotatedString(split.answer.ifBlank { m.chart?.title.orEmpty() })); copied = true
                    }
                    Box {
                        ActionIcon(Icons.Rounded.Download, "Export") { exportMenu = true }
                        DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                            DropdownMenuItem(text = { Text("Save as PDF") }, onClick = { exportMenu = false; onExport(ExportFormat.PDF) })
                            DropdownMenuItem(text = { Text("Save as Word (.docx)") }, onClick = { exportMenu = false; onExport(ExportFormat.DOCX) })
                        }
                    }
                    if (canRegenerate) ActionIcon(Icons.Rounded.Refresh, "Regenerate", onRegenerate)
                    m.stats?.let {
                        Spacer(Modifier.size(6.dp))
                        Text(it, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(icon, desc, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

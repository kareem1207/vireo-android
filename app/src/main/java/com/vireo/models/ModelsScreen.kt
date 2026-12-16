package com.vireo.models

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vireo.ui.IconRow
import com.vireo.ui.Pill
import com.vireo.ui.ScreenTopBar
import com.vireo.ui.SectionLabel
import com.vireo.ui.VCard
import com.vireo.ui.formatBytes

private val FILTERS = listOf("All", "Installed", "recommended", "fast", "balanced", "quality", "reasoning", "custom")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(vm: ModelsViewModel, onBack: () -> Unit) {
    val s by vm.state.collectAsState()
    var filter by rememberSaveable { mutableStateOf("All") }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val startDownload: (CatalogModel) -> Unit = { m ->
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.download(m)
    }

    val visible = s.rows.filter { r ->
        when (filter) {
            "All" -> true
            "Installed" -> r.installed
            "custom" -> r.model.custom
            else -> filter in r.model.tags
        }
    }
    val chat = visible.filter { it.model.role == "chat" }
    val embed = visible.filter { it.model.role == "embedding" }
    val activeName = s.rows.firstOrNull { it.active }?.model?.name

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            ScreenTopBar("Models", onBack, actions = {
                IconButton(onClick = { showAdd = true }) { Icon(Icons.Rounded.Add, "Add a model") }
            })
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                VCard(container = MaterialTheme.colorScheme.primaryContainer, border = false) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            activeName ?: "No model selected",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            if (activeName != null) "Active chat model. Runs entirely on this phone."
                            else "Download a model below, then tap “Use this model”.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Stat(Icons.Rounded.Storage, "%.1f GB free".format(s.freeStorageMb / 1024.0))
                            Stat(Icons.Rounded.Memory, "%.1f GB RAM".format(s.totalRamMb / 1024.0))
                        }
                    }
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FILTERS) { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }
            }
            if (s.importProgress != null) {
                item {
                    VCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Importing model from phone…", style = MaterialTheme.typography.titleSmall)
                            LinearProgressIndicator(progress = { s.importProgress ?: 0f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            if (chat.isNotEmpty()) item { SectionLabel("Chat models") }
            items(chat, key = { it.model.id }) { r -> ModelCard(r, vm, startDownload) }
            if (embed.isNotEmpty()) item { SectionLabel("Embedding model (needed for notebooks)") }
            items(embed, key = { it.model.id }) { r -> ModelCard(r, vm, startDownload) }
            if (chat.isEmpty() && embed.isEmpty()) {
                item {
                    Text(
                        "Nothing here yet. Try another filter, or tap + to add your own model.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
        }
    }

    if (showAdd) AddModelSheet(vm, onDismiss = { showAdd = false })
}

@Composable
private fun Stat(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun ModelCard(r: ModelRow, vm: ModelsViewModel, onDownload: (CatalogModel) -> Unit) {
    val m = r.model
    val cs = MaterialTheme.colorScheme
    VCard(container = if (r.active) cs.surfaceContainerLowest else cs.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOf(m.family, m.params, m.quant, formatBytes(m.sizeBytes)).filter { it.isNotBlank() }.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                if (r.active) {
                    Icon(Icons.Rounded.CheckCircle, "Active", tint = cs.primary)
                }
            }

            if (m.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.tags.forEach { t ->
                        Pill(
                            t,
                            container = if (t == "recommended") cs.primaryContainer else cs.surfaceContainerHigh,
                            content = if (t == "recommended") cs.onPrimaryContainer else cs.onSurfaceVariant,
                        )
                    }
                    if (m.thinking) Pill("thinks", cs.tertiaryContainer, cs.onTertiaryContainer)
                }
            }
            if (m.notes.isNotBlank()) {
                Text(m.notes, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            }
            if (r.ramWarn && !r.installed) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Warning, null, Modifier.size(16.dp), tint = cs.error)
                    Text("May not fit in this phone's memory", style = MaterialTheme.typography.labelMedium, color = cs.error)
                }
            }

            val d = r.download
            when {
                d != null && d.busy -> {
                    if (d.phase == DownloadPhase.VERIFYING) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Verifying file…", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    } else {
                        LinearProgressIndicator(progress = { d.fraction }, modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${formatBytes(d.bytes)} / ${formatBytes(d.total)}  ·  %.1f MB/s".format(d.bytesPerSec / 1048576.0),
                                style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { vm.cancelDownload(m.id) }) { Text("Pause") }
                        }
                    }
                }
                d != null && d.phase == DownloadPhase.FAILED -> {
                    Text(d.error ?: "Download failed", style = MaterialTheme.typography.bodyMedium, color = cs.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onDownload(m) }) { Text("Retry") }
                        TextButton(onClick = { vm.dismissError(m.id) }) { Text("Dismiss") }
                    }
                }
                r.installed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (m.role == "chat") {
                        if (r.active) FilledTonalButton(onClick = {}, enabled = false) { Text("In use") }
                        else Button(onClick = { vm.activate(m.id) }) { Text("Use this model") }
                    } else {
                        FilledTonalButton(onClick = {}, enabled = false) { Text("Installed") }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { vm.delete(m.id) }) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = cs.onSurfaceVariant) }
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { onDownload(m) }) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(if (m.sizeBytes > 0) "Download · ${formatBytes(m.sizeBytes)}" else "Download")
                    }
                    if (m.custom) {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { vm.delete(m.id) }) { Icon(Icons.Rounded.DeleteOutline, "Remove", tint = cs.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ add model

private enum class AddStage { MENU, URL, HF }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddModelSheet(vm: ModelsViewModel, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var stage by remember { mutableStateOf(AddStage.MENU) }
    val add by vm.add.collectAsState()

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri) { onDismiss() }
    }

    ModalBottomSheet(onDismissRequest = { vm.clearAddError(); onDismiss() }, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (stage) {
                AddStage.MENU -> {
                    Text("Add a model", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
                    Text(
                        "Any GGUF model works. Smaller files (under 2 GB) run best on a phone.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                    )
                    IconRow(Icons.Rounded.Search, "Browse Hugging Face", "Search thousands of GGUF models online") { stage = AddStage.HF; vm.hfSearch("") }
                    IconRow(Icons.Rounded.Link, "Paste a link", "A direct .gguf link or a Hugging Face file page") { stage = AddStage.URL }
                    IconRow(Icons.Rounded.FolderOpen, "Import from this phone", "Pick a .gguf file you already downloaded") {
                        filePicker.launch(arrayOf("*/*"))
                    }
                    add.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp)) }
                }
                AddStage.URL -> UrlForm(vm, add, onBack = { vm.clearAddError(); stage = AddStage.MENU }, onDone = onDismiss)
                AddStage.HF -> HfBrowser(vm, add, onBack = { vm.clearAddError(); stage = AddStage.MENU }, onAdded = onDismiss)
            }
        }
    }
}

@Composable
private fun UrlForm(vm: ModelsViewModel, add: AddModelState, onBack: () -> Unit, onDone: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var sha by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("chat") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text("Paste a link", style = MaterialTheme.typography.titleLarge)
    }
    OutlinedTextField(
        value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
        label = { Text("Model link (.gguf)") }, singleLine = true,
        placeholder = { Text("https://huggingface.co/…/model-Q4_K_M.gguf") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
    )
    OutlinedTextField(
        value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
        label = { Text("Name (optional)") }, singleLine = true,
    )
    OutlinedTextField(
        value = sha, onValueChange = { sha = it }, modifier = Modifier.fillMaxWidth(),
        label = { Text("SHA-256 (optional, to verify)") }, singleLine = true,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("chat" to "Chat model", "embedding" to "Embedding").forEachIndexed { i, (v, label) ->
            SegmentedButton(
                selected = role == v, onClick = { role = v },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
            ) { Text(label) }
        }
    }
    add.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    Button(
        onClick = { vm.addFromUrl(url, name, role, sha, onDone) },
        enabled = url.isNotBlank() && !add.working,
        modifier = Modifier.fillMaxWidth().height(50.dp),
    ) {
        if (add.working) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        else Text("Add and download")
    }
}

@Composable
private fun HfBrowser(vm: ModelsViewModel, add: AddModelState, onBack: () -> Unit, onAdded: () -> Unit) {
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { /* initial popular list is requested when opening the stage */ }
    val repo = add.hfRepo
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (repo != null) vm.hfBack() else onBack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Text(repo?.id ?: "Hugging Face", style = MaterialTheme.typography.titleLarge, maxLines = 1)
    }
    if (repo == null) {
        OutlinedTextField(
            value = q, onValueChange = { q = it }, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search models, e.g. “qwen 1.5b”") }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.hfSearch(q) }),
        )
    }
    if (add.hfLoading) {
        Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
    }
    add.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

    LazyColumn(Modifier.fillMaxWidth().height(420.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (repo == null) {
            items(add.hfResults, key = { it.id }) { r ->
                Surface(onClick = { vm.hfOpen(r) }, shape = MaterialTheme.shapes.medium, color = androidx.compose.ui.graphics.Color.Transparent) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp)) {
                        Text(r.id, style = MaterialTheme.typography.titleSmall)
                        Text("%,d downloads  ·  %d likes".format(r.downloads, r.likes),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        } else {
            if (!add.hfLoading && add.hfFiles.isEmpty() && add.error == null) {
                item { Text("No single-file GGUF models in this repository.", modifier = Modifier.padding(12.dp)) }
            }
            items(add.hfFiles, key = { it.path }) { f ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.fileName, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        Text(
                            formatBytes(f.size) + if (f.sha256 != null) "  ·  verified" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = { vm.hfAdd(repo.id, f); onAdded() }) { Text("Get") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

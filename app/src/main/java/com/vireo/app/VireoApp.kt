package com.vireo.app

import android.app.ActivityManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.ModelTraining
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vireo.chat.ChatScreen
import com.vireo.chat.ChatViewModel
import com.vireo.chat.ConvMeta
import com.vireo.diag.DiagnosticsScreen
import com.vireo.export.Notifier
import com.vireo.export.LocalNotifier
import com.vireo.export.openFileIntent
import com.vireo.llm.LlmEngine
import com.vireo.models.InstalledModels
import com.vireo.models.ModelCatalogRepo
import com.vireo.models.ModelsScreen
import com.vireo.models.ModelsViewModel
import com.vireo.notebook.NotebookListScreen
import com.vireo.notebook.NotebookScreen
import com.vireo.notebook.NotebookViewModel
import com.vireo.rag.Embedder
import com.vireo.rag.Notebook
import com.vireo.rag.NotebookRepository
import com.vireo.settings.AppSettings
import com.vireo.settings.SettingsScreen
import com.vireo.thermal.TelemetryLogger
import com.vireo.thermal.ThermalGovernor
import kotlinx.coroutines.launch

/** Everything the UI needs, built once by [com.vireo.MainActivity]. */
class AppDeps(
    val engine: LlmEngine,
    val embedder: Embedder,
    val catalog: ModelCatalogRepo,
    val installed: InstalledModels,
    val notebooks: NotebookRepository,
    val governor: ThermalGovernor,
    val telemetry: TelemetryLogger,
    val settings: AppSettings,
    val versionName: String,
)

private enum class Dest { CHAT, MODELS, NOTEBOOKS, NOTEBOOK, SETTINGS, DIAG }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VireoApp(deps: AppDeps, chatVm: ChatViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val snack = remember { SnackbarHostState() }
    var dest by rememberSaveable { mutableStateOf(Dest.CHAT) }
    var openNb by remember { mutableStateOf<Notebook?>(null) }
    var pickTick by remember { mutableIntStateOf(0) }

    val models by deps.catalog.models.collectAsState()
    val chat by chatVm.state.collectAsState()
    val installedChat = remember(dest, models, pickTick, chat.modelName) { deps.installed.installedChat(models) }
    val activeId = remember(dest, models, pickTick, chat.modelName) { deps.installed.active(models)?.id }

    val totalRamMb = remember {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        (ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.totalMem / (1024 * 1024)).toInt()
    }

    val notifier = remember {
        Notifier { msg, uri, mime ->
            scope.launch {
                val r = snack.showSnackbar(msg, actionLabel = if (uri != null) "Open" else null, duration = androidx.compose.material3.SnackbarDuration.Long)
                if (r == SnackbarResult.ActionPerformed && uri != null && mime != null) {
                    runCatching { ctx.startActivity(openFileIntent(uri, mime)) }
                        .onFailure { snack.showSnackbar("No app found to open this file") }
                }
            }
        }
    }

    fun go(d: Dest) { dest = d; scope.launch { drawer.close() } }

    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = dest != Dest.CHAT && !drawer.isOpen) {
        when (dest) {
            Dest.NOTEBOOK -> dest = Dest.NOTEBOOKS
            Dest.SETTINGS -> { chatVm.reloadIfSettingsChanged(); dest = Dest.CHAT }
            else -> dest = Dest.CHAT
        }
    }

    CompositionLocalProvider(LocalNotifier provides notifier) {
        Box(Modifier.fillMaxSize()) {
            ModalNavigationDrawer(
                drawerState = drawer,
                gesturesEnabled = dest == Dest.CHAT || drawer.isOpen,
                drawerContent = {
                    AppDrawer(
                        conversations = chat.conversations,
                        currentId = chat.currentId?.takeIf { dest == Dest.CHAT },
                        onNewChat = { chatVm.newChat(); go(Dest.CHAT) },
                        onOpenChat = { chatVm.openChat(it); go(Dest.CHAT) },
                        onRename = chatVm::renameChat,
                        onDelete = chatVm::deleteChat,
                        onNavigate = { go(it) },
                        selected = dest,
                    )
                },
            ) {
                when (dest) {
                    Dest.CHAT -> ChatScreen(
                        vm = chatVm,
                        installedModels = installedChat,
                        activeModelId = activeId,
                        onPickModel = { id ->
                            deps.installed.setActive(id)
                            deps.installed.active(models)?.let { chatVm.switchModel(it) }
                            pickTick++
                        },
                        onOpenDrawer = { scope.launch { drawer.open() } },
                        onOpenModels = { dest = Dest.MODELS },
                    )

                    Dest.MODELS -> {
                        val f = remember {
                            object : ViewModelProvider.Factory {
                                @Suppress("UNCHECKED_CAST")
                                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                                    ModelsViewModel(ctx.applicationContext, deps.catalog, deps.installed, totalRamMb, ctx.filesDir) { _ ->
                                        deps.installed.active(deps.catalog.models.value)?.let { chatVm.switchModel(it) }
                                        dest = Dest.CHAT
                                    } as T
                            }
                        }
                        ModelsScreen(viewModel(factory = f), onBack = { dest = Dest.CHAT })
                    }

                    Dest.NOTEBOOKS -> NotebookListScreen(
                        repo = deps.notebooks,
                        onOpen = { openNb = it; dest = Dest.NOTEBOOK },
                        onBack = { dest = Dest.CHAT },
                    )

                    Dest.NOTEBOOK -> {
                        val nb = openNb
                        if (nb == null) dest = Dest.NOTEBOOKS
                        else {
                            val f = remember(nb.id) {
                                object : ViewModelProvider.Factory {
                                    @Suppress("UNCHECKED_CAST")
                                    override fun <T : ViewModel> create(modelClass: Class<T>): T =
                                        NotebookViewModel(
                                            appContext = ctx.applicationContext,
                                            repo = deps.notebooks,
                                            embedder = deps.embedder,
                                            chat = deps.engine,
                                            governor = deps.governor,
                                            settings = deps.settings,
                                            nbId = nb.id,
                                            nbName = nb.name,
                                            embedModelPath = deps.installed.embeddingPath(deps.catalog.models.value),
                                            noThink = deps.installed.active(deps.catalog.models.value)?.noThink == true,
                                        ) as T
                                }
                            }
                            NotebookScreen(
                                viewModel(key = "nb_${nb.id}", factory = f),
                                modelName = chat.modelName,
                                onOpenModels = { dest = Dest.MODELS },
                                onBack = { dest = Dest.NOTEBOOKS },
                            )
                        }
                    }

                    Dest.SETTINGS -> SettingsScreen(
                        settings = deps.settings, chatVm = chatVm, versionName = deps.versionName,
                        onBack = { chatVm.reloadIfSettingsChanged(); dest = Dest.CHAT },
                    )

                    Dest.DIAG -> DiagnosticsScreen(
                        engine = deps.engine,
                        embedder = deps.embedder,
                        governor = deps.governor,
                        telemetry = deps.telemetry,
                        activeModelLabel = chat.modelName,
                        installedIds = deps.installed.installedIds(),
                        onBack = { dest = Dest.CHAT },
                    )
                }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
        }
    }
}

@Composable
private fun AppDrawer(
    conversations: List<ConvMeta>,
    currentId: String?,
    selected: Dest,
    onNewChat: () -> Unit,
    onOpenChat: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onNavigate: (Dest) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var renaming by remember { mutableStateOf<ConvMeta?>(null) }
    var deleting by remember { mutableStateOf<ConvMeta?>(null) }

    ModalDrawerSheet(drawerContainerColor = cs.surface, modifier = Modifier.fillMaxWidth(0.84f)) {
        Column(Modifier.fillMaxHeight().navigationBarsPadding()) {
            Row(
                Modifier.padding(start = 20.dp, end = 16.dp, top = 22.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(shape = CircleShape, color = cs.primary, modifier = Modifier.size(38.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = cs.onPrimary, modifier = Modifier.size(21.dp))
                    }
                }
                Column {
                    Text("Vireo", style = MaterialTheme.typography.titleLarge)
                    Text("offline study assistant", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            }
            FilledTonalButton(
                onClick = onNewChat,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text("New chat")
            }
            Spacer(Modifier.size(12.dp))

            LazyColumn(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                item {
                    Text(
                        "RECENT", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 6.dp),
                    )
                }
                if (conversations.isEmpty()) {
                    item {
                        Text(
                            "Your chats will appear here.", style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                items(conversations, key = { it.id }) { c ->
                    var menu by remember { mutableStateOf(false) }
                    val sel = c.id == currentId
                    Surface(
                        onClick = { onOpenChat(c.id) },
                        shape = MaterialTheme.shapes.large,
                        color = if (sel) cs.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                    ) {
                        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                c.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                            )
                            Box {
                                IconButton(onClick = { menu = true }, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Rounded.MoreVert, "Chat options", Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = c })
                                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = c })
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = cs.outlineVariant)
            val colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = cs.secondaryContainer)
            listOf(
                Triple(Dest.NOTEBOOKS, "Notebooks", Icons.Rounded.MenuBook),
                Triple(Dest.MODELS, "Models", Icons.Rounded.ModelTraining),
                Triple(Dest.SETTINGS, "Settings", Icons.Rounded.Settings),
                Triple(Dest.DIAG, "Diagnostics", Icons.Rounded.Speed),
            ).forEach { (d, label, icon) ->
                NavigationDrawerItem(
                    label = { Text(label) },
                    icon = { Icon(icon, null) },
                    selected = selected == d || (d == Dest.NOTEBOOKS && selected == Dest.NOTEBOOK),
                    onClick = { onNavigate(d) },
                    colors = colors,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            Spacer(Modifier.size(10.dp))
        }
    }

    renaming?.let { c ->
        var t by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename chat") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { onRename(c.id, t); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this chat?") },
            text = { Text("“${c.title}” will be removed from this phone.") },
            confirmButton = { TextButton(onClick = { onDelete(c.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

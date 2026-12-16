package com.vireo.notebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vireo.rag.Notebook
import com.vireo.rag.NotebookRepository
import com.vireo.ui.ScreenTopBar
import com.vireo.ui.VCard
import java.text.DateFormat
import java.util.Date

@Composable
fun NotebookListScreen(
    repo: NotebookRepository,
    onOpen: (Notebook) -> Unit,
    onBack: () -> Unit,
) {
    var items by remember { mutableStateOf(repo.list()) }
    var showNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Notebook?>(null) }
    var deleting by remember { mutableStateOf<Notebook?>(null) }
    val cs = MaterialTheme.colorScheme

    Scaffold(
        containerColor = cs.background,
        topBar = { ScreenTopBar("Notebooks", onBack, subtitle = "Ask questions about your own documents") },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { newName = ""; showNew = true },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text("New notebook") },
                containerColor = cs.primaryContainer, contentColor = cs.onPrimaryContainer,
            )
        },
    ) { pad ->
        if (items.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(32.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(64.dp)) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MenuBook, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(30.dp)) }
                }
                Text("No notebooks yet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
                Text(
                    "Create one, add a PDF, Word file, text file or web page, then ask questions. Answers cite the exact source.",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.id }) { nb ->
                    var menu by remember { mutableStateOf(false) }
                    val docCount = remember(nb.id) { repo.docs(nb.id).size }
                    Surface(
                        onClick = { onOpen(nb) },
                        shape = MaterialTheme.shapes.large,
                        color = cs.surfaceContainerLow,
                        border = androidx.compose.foundation.BorderStroke(1.dp, cs.outlineVariant),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = cs.primaryContainer, modifier = Modifier.size(42.dp)) {
                                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MenuBook, null, Modifier.size(22.dp), tint = cs.onPrimaryContainer) }
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(nb.name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                Text(
                                    "$docCount source${if (docCount == 1) "" else "s"}  ·  " +
                                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(nb.createdAt)),
                                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                                )
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Options", tint = cs.onSurfaceVariant) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; newName = nb.name; renaming = nb })
                                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = nb })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNew) {
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("New notebook") },
            text = {
                OutlinedTextField(newName, { newName = it }, singleLine = true, label = { Text("Name") },
                    placeholder = { Text("e.g. Operating Systems, Unit 3") }, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    val nb = repo.create(newName.ifBlank { "Untitled" })
                    items = repo.list(); showNew = false; onOpen(nb)
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancel") } },
        )
    }
    renaming?.let { nb ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename notebook") },
            text = { OutlinedTextField(newName, { newName = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { repo.rename(nb.id, newName.ifBlank { nb.name }); items = repo.list(); renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { nb ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${nb.name}”?") },
            text = { Text("Its sources and saved answers will be removed from this phone.") },
            confirmButton = { TextButton(onClick = { repo.delete(nb.id); items = repo.list(); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

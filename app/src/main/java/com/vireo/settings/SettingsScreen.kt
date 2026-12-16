package com.vireo.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vireo.chat.ChatViewModel
import com.vireo.thermal.ThermalTier
import com.vireo.ui.ScreenTopBar
import com.vireo.ui.SectionLabel
import com.vireo.ui.ThemeMode
import com.vireo.ui.VCard

@Composable
fun SettingsScreen(settings: AppSettings, chatVm: ChatViewModel, versionName: String, onBack: () -> Unit) {
    val chat by chatVm.state.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { ScreenTopBar("Settings", onBack) },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionLabel("Appearance")
            VCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Theme", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { m ->
                            FilterChip(
                                selected = settings.themeMode == m,
                                onClick = { settings.themeMode = m },
                                label = { Text(m.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                }
            }

            SectionLabel("Answers")
            VCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Response length", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Short" to 256, "Medium" to 512, "Long" to 1024).forEach { (l, v) ->
                                FilterChip(selected = settings.maxTokens == v, onClick = { settings.maxTokens = v }, label = { Text(l) })
                            }
                        }
                    }
                    Column {
                        Text("Creativity  ·  %.1f".format(settings.temperature), style = MaterialTheme.typography.titleSmall)
                        Slider(
                            value = settings.temperature, onValueChange = { settings.temperature = (it * 10).toInt() / 10f },
                            valueRange = 0f..1.2f,
                        )
                        Text(
                            "Lower is more precise, higher is more varied.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Assistant instructions", style = MaterialTheme.typography.titleSmall)
                        OutlinedTextField(
                            value = settings.systemPrompt, onValueChange = { settings.systemPrompt = it },
                            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                        )
                        TextButton(onClick = settings::resetSystemPrompt) { Text("Reset to default") }
                    }
                }
            }

            SectionLabel("Performance")
            VCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Context length", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2048, 4096).forEach { v ->
                                FilterChip(selected = settings.contextSize == v, onClick = { settings.contextSize = v }, label = { Text("$v tokens") })
                            }
                        }
                        Text("Longer remembers more of the chat but uses more memory.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("CPU threads", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (1..4).forEach { v ->
                                FilterChip(selected = settings.threads == v, onClick = { settings.threads = v }, label = { Text("$v") })
                            }
                        }
                        Text("2 is fastest and coolest on most phones. Changing this reloads the model.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Eco mode", style = MaterialTheme.typography.titleSmall)
                            Text("Slower replies, much cooler phone.", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = chat.ecoMode, onCheckedChange = chatVm::setEcoMode)
                    }
                }
            }

            SectionLabel("Notebooks")
            VCard {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Researcher step", style = MaterialTheme.typography.titleSmall)
                        Text("A first pass rewrites your question to search your notes better. Slower, often more accurate.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = settings.researcherStep, onCheckedChange = { settings.researcherStep = it })
                }
            }

            SectionLabel("Data")
            VCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Everything stays on this phone. Nothing is uploaded.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete all chats") }
                }
            }

            SectionLabel("Developer")
            VCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Force thermal state (for testing)", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf<Pair<String, ThermalTier?>>("Auto" to null, "Eco" to ThermalTier.ECO, "Pause" to ThermalTier.PAUSE).forEach { (l, t) ->
                            var sel by remember { mutableStateOf(chatVm.debugTier == t) }
                            FilterChip(
                                selected = chatVm.debugTier == t,
                                onClick = { chatVm.setDebugTier(t); sel = !sel },
                                label = { Text(l) },
                            )
                        }
                    }
                }
            }

            Text(
                "Vireo $versionName  ·  offline study assistant\nB.Tech CSE (AI & ML) major project, MGIT",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all chats?") },
            text = { Text("Every conversation will be removed from this phone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { chatVm.deleteAllChats(); confirmDelete = false }) { Text("Delete all") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

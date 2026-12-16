package com.vireo.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ModelRow(
    val model: CatalogModel,
    val installed: Boolean,
    val active: Boolean,
    val download: DownloadUiState?,
    val ramWarn: Boolean,
)

data class ModelsUiState(
    val rows: List<ModelRow> = emptyList(),
    val freeStorageMb: Long = 0,
    val totalRamMb: Int = 0,
    val importProgress: Float? = null,
)

/** State of the "add a custom model" flows (URL / Hugging Face / file). */
data class AddModelState(
    val working: Boolean = false,
    val error: String? = null,
    val hfQuery: String = "",
    val hfResults: List<HfRepo> = emptyList(),
    val hfLoading: Boolean = false,
    val hfRepo: HfRepo? = null,
    val hfFiles: List<HfFile> = emptyList(),
)

class ModelsViewModel(
    private val appContext: Context,
    private val repo: ModelCatalogRepo,
    private val installed: InstalledModels,
    private val totalRamMb: Int,
    private val filesDir: File,
    private val onActivated: (String) -> Unit,
) : ViewModel() {

    private val refresh = MutableStateFlow(0)
    private val importProgress = MutableStateFlow<Float?>(null)

    val state: StateFlow<ModelsUiState> =
        combine(repo.models, DownloadController.states, refresh, importProgress) { catalog, dl, _, imp ->
            val activeId = installed.active(catalog)?.id
            ModelsUiState(
                rows = catalog.map { m ->
                    val d = dl[m.id]
                    val onDisk = installed.isInstalled(m.id) || d?.phase == DownloadPhase.INSTALLED
                    ModelRow(m, onDisk, m.id == activeId, d, m.minRamMb > totalRamMb)
                },
                freeStorageMb = filesDir.usableSpace / (1024 * 1024),
                totalRamMb = totalRamMb,
                importProgress = imp,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelsUiState())

    private val _add = MutableStateFlow(AddModelState())
    val add: StateFlow<AddModelState> = _add.asStateFlow()

    fun download(m: CatalogModel) = DownloadController.start(m)
    fun cancelDownload(id: String) = DownloadController.cancel(id)
    fun dismissError(id: String) = DownloadController.clearState(id)

    fun delete(id: String) {
        installed.delete(id)
        DownloadController.clearState(id)
        repo.find(id)?.takeIf { it.custom }?.let { repo.removeCustom(id) }
        refresh.value++
    }

    fun activate(id: String) {
        if (!installed.isInstalled(id)) return
        installed.setActive(id)
        onActivated(id)
        refresh.value++
    }

    fun clearAddError() { _add.value = _add.value.copy(error = null) }

    // ---------------------------------------------------------------- custom: URL

    fun addFromUrl(rawUrl: String, nameOverride: String, role: String, sha: String, onDone: () -> Unit) {
        if (_add.value.working) return
        _add.value = _add.value.copy(working = true, error = null)
        viewModelScope.launch {
            runCatching {
                val info = HfApi.probe(rawUrl)
                require(info.fileName.endsWith(".gguf", true)) { "That link must point to a .gguf file" }
                val cleanSha = sha.trim().lowercase()
                require(cleanSha.isEmpty() || Regex("[0-9a-f]{64}").matches(cleanSha)) { "SHA-256 must be 64 hex characters" }
                buildCustom(
                    name = nameOverride.ifBlank { info.fileName.removeSuffix(".gguf") },
                    fileName = info.fileName, url = info.finalUrl, size = info.sizeBytes,
                    sha = cleanSha, role = role,
                )
            }.onSuccess { m ->
                repo.addCustom(m); DownloadController.start(m)
                _add.value = _add.value.copy(working = false)
                onDone()
            }.onFailure {
                _add.value = _add.value.copy(working = false, error = it.message ?: "Could not add that model")
            }
        }
    }

    private fun buildCustom(name: String, fileName: String, url: String, size: Long, sha: String, role: String): CatalogModel {
        val (params, quant) = HfApi.describe(fileName)
        return CatalogModel(
            id = HfApi.slug(name), name = name, family = "Custom", params = params, quant = quant,
            role = role, sizeBytes = size.coerceAtLeast(0), sha256 = sha, url = url,
            minRamMb = if (size > 0) (size * 1.3 / (1024 * 1024) + 600).toInt() else 0,
            contextMax = 0, license = "", notes = "Added by you. " + if (sha.isEmpty()) "Not hash-verified." else "SHA-256 verified.",
            tags = listOf("custom"), custom = true,
        )
    }

    // -------------------------------------------------------- custom: Hugging Face

    private var searchJob: Job? = null

    fun hfSearch(q: String) {
        _add.value = _add.value.copy(hfQuery = q, hfLoading = true, error = null, hfRepo = null, hfFiles = emptyList())
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            runCatching { HfApi.search(q) }
                .onSuccess { _add.value = _add.value.copy(hfResults = it, hfLoading = false) }
                .onFailure {
                    _add.value = _add.value.copy(hfLoading = false, error = "Search failed: ${it.message} (are you online?)")
                }
        }
    }

    fun hfOpen(r: HfRepo) {
        _add.value = _add.value.copy(hfRepo = r, hfFiles = emptyList(), hfLoading = true, error = null)
        viewModelScope.launch {
            runCatching { HfApi.files(r.id) }
                .onSuccess { _add.value = _add.value.copy(hfFiles = it, hfLoading = false) }
                .onFailure { _add.value = _add.value.copy(hfLoading = false, error = "Could not list files: ${it.message}") }
        }
    }

    fun hfBack() { _add.value = _add.value.copy(hfRepo = null, hfFiles = emptyList(), error = null) }

    fun hfAdd(repoId: String, f: HfFile) {
        val name = repoId.substringAfter('/') + " · " + f.fileName.removeSuffix(".gguf").takeLast(14)
        val m = buildCustom(
            name = name, fileName = f.fileName, url = HfApi.resolveUrl(repoId, f.path),
            size = f.size, sha = f.sha256.orEmpty(),
            role = if (HfApi.looksLikeEmbedding(f.fileName)) "embedding" else "chat",
        ).copy(notes = "From huggingface.co/$repoId. " + if (f.sha256 != null) "SHA-256 verified." else "Not hash-verified.")
        repo.addCustom(m)
        DownloadController.start(m)
    }

    // ------------------------------------------------------- custom: local file

    fun importFile(uri: Uri, onDone: () -> Unit) {
        if (importProgress.value != null) return
        importProgress.value = 0f
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val cr = appContext.contentResolver
                    var name = "model.gguf"; var size = -1L
                    cr.query(uri, null, null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) }
                            c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                        }
                    }
                    require(name.endsWith(".gguf", true)) { "Pick a .gguf model file" }
                    val m = buildCustom(
                        name = name.removeSuffix(".gguf"), fileName = name, url = "file://$name",
                        size = size, sha = "",
                        role = if (HfApi.looksLikeEmbedding(name)) "embedding" else "chat",
                    ).copy(notes = "Imported from this phone.")
                    val dest = installed.fileFor(m.id)
                    val part = File(dest.parentFile, dest.name + ".part")
                    cr.openInputStream(uri)!!.use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(1 shl 16); var done = 0L
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                out.write(buf, 0, n); done += n
                                if (size > 0) importProgress.value = (done.toFloat() / size).coerceIn(0f, 1f)
                            }
                        }
                    }
                    val ok = part.inputStream().use { s -> ByteArray(4).also { s.read(it) }.toString(Charsets.US_ASCII) == "GGUF" }
                    if (!ok) { part.delete(); error("That file is not a valid GGUF model") }
                    part.renameTo(dest)
                    repo.addCustom(m.copy(sizeBytes = dest.length()))
                }
            }.onSuccess { onDone() }
                .onFailure { _add.value = _add.value.copy(error = it.message ?: "Import failed") }
            importProgress.value = null
            refresh.value++
        }
    }
}

package com.vireo

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vireo.app.AppDeps
import com.vireo.app.VireoApp
import com.vireo.chat.ChatViewModel
import com.vireo.chat.ConversationRepository
import com.vireo.llm.LlmEngine
import com.vireo.llm.NativeLlm
import com.vireo.models.DownloadController
import com.vireo.models.InstalledModels
import com.vireo.models.ModelCatalogRepo
import com.vireo.rag.Embedder
import com.vireo.rag.NotebookRepository
import com.vireo.settings.AppSettings
import com.vireo.thermal.TelemetryLogger
import com.vireo.thermal.ThermalGovernor
import com.vireo.ui.VireoTheme
import com.vireo.ui.isDark

class MainActivity : ComponentActivity() {

    private val engine = LlmEngine()
    private val embedder = Embedder()
    private var vmRef: ChatViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i("Vireo", "ping -> " + runCatching { NativeLlm.ping() }.getOrElse { "FAIL ${it.message}" })

        DownloadController.init(this)
        val catalog = ModelCatalogRepo(this)
        val installed = InstalledModels(this)
        val convRepo = ConversationRepository(filesDir)
        val governor = ThermalGovernor(this)
        val telemetry = TelemetryLogger(filesDir)
        val settings = AppSettings(this)
        val prefs = getSharedPreferences("vireo", Context.MODE_PRIVATE)
        val deps = AppDeps(
            engine = engine, embedder = embedder, catalog = catalog, installed = installed,
            notebooks = NotebookRepository(filesDir), governor = governor, telemetry = telemetry,
            settings = settings,
            versionName = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "",
        )

        val chatFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ChatViewModel(
                    engine = engine,
                    repo = convRepo,
                    governor = governor,
                    telemetry = telemetry,
                    settings = settings,
                    initialActive = installed.active(catalog.models.value),
                    initialEcoMode = prefs.getBoolean("eco", false),
                    persistEcoMode = { prefs.edit().putBoolean("eco", it).apply() },
                ) as T
        }

        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { vmRef?.setForeground(true) }
            override fun onStop(owner: LifecycleOwner) { vmRef?.setForeground(false) }
        })

        setContent {
            val dark = isDark(settings.themeMode)
            // keep status / navigation bar icons readable for the in-app theme (may differ from the system's)
            androidx.compose.runtime.LaunchedEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                )
            }
            VireoTheme(settings.themeMode) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val chatVm: ChatViewModel = viewModel(factory = chatFactory)
                    vmRef = chatVm
                    VireoApp(deps, chatVm)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        engine.cancel()
    }
}

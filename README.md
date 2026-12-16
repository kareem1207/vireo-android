# Vireo — an offline, on‑device AI study assistant for Android

Vireo runs a large‑language model **entirely on the phone** — no internet, no cloud API, no
Android Studio. You download a small language model *inside the app*, then chat with it, plot
charts, or ask questions against your own PDFs, Word files and web pages, all with the network
off. Answers can be exported as **PDF or Word**. A built‑in thermal governor keeps the phone
from overheating during inference.

Built for a B.Tech (CSE‑AIML) major project (Stage‑I plus the Stage‑II feature set below). Target hardware is a mid‑range
2023 phone (realme narzo 60 5G, MediaTek Dimensity 700).

|  |  |
|---|---|
| **Release APK** | ~16 MB — the whole llama.cpp engine, *no model bundled* |
| **Runtime** | 100 % offline after a one‑time model download |
| **Models** | 15 curated GGUF models (0.3B–4B) + **any model you add** by link, Hugging Face search, or file; hash‑verified, resumable, deletable |
| **Speed** | ~6–7 tok/s (Llama‑3.2‑1B) / ~13–15 tok/s (Qwen2.5‑0.5B) on a Dimensity 700 |
| **Heat** | held ~36–37 °C across all testing; auto‑throttles then pauses under load |
| **Toolchain** | headless Gradle + Android NDK — **Android Studio never used** |

---

## Screenshots

Captured on the target phone (realme narzo 60 5G).

| Start | Chat | Chart | Models |
|---|---|---|---|
| <img src="docs/images/09-home.png" width="200"> | <img src="docs/images/10-chat-answer.png" width="200"> | <img src="docs/images/12-chart.png" width="200"> | <img src="docs/images/14-models.png" width="200"> |

| Hugging Face search | Notebook answers with citations | Chart from notes | Diagnostics |
|---|---|---|---|
| <img src="docs/images/15-add-model.png" width="200"> | <img src="docs/images/16-notebook.png" width="200"> | <img src="docs/images/17-notebook-chart.png" width="200"> | <img src="docs/images/18-diagnostics.png" width="200"> |

**Download:** the signed APK is on the [Releases page](https://github.com/kareem1207/vireo-android/releases/latest).

---

## What it does

| Feature | |
|---|---|
| **Chat** — a ChatGPT / Claude / Gemini‑style interface: navigation drawer with saved conversations, model picker chip, streamed Markdown answers (headings, lists, code blocks with copy, tables), a collapsible *Thought process* for reasoning models, copy / regenerate / export on every answer. | <img src="docs/images/10-chat-answer.png" width="240"> |
| **Charts** — say *“plot sales: Jan 10, Feb 25, Mar 18”* and a bar / line / pie chart is drawn instantly (no model needed for numbers you type). Or ask the model to chart something from the conversation. | <img src="docs/images/12-chart.png" width="240"> |
| **Export to PDF or Word** — any answer, a whole chat, or a whole notebook session (charts and sources included) via the system “save as” dialog. | |
| **Models** — curated catalog with filters (recommended, fast, quality, reasoning), real sizes, RAM warnings, resumable downloads that keep running in the background with a notification. | <img src="docs/images/14-models.png" width="240"> |
| **Bring your own model** — paste any `.gguf` link (Hugging Face page links work), **browse and search Hugging Face** from inside the app, or import a file already on the phone. | <img src="docs/images/15-add-model.png" width="240"> |
| **Notebooks (RAG)** — add PDF, Word (.docx), text, Markdown or a **web page**; then *Ask*, *Summarize*, *Quiz* or *Chart*. Citations are computed from the retrieved text (file + page/section), never parsed from the model. Optional *Researcher* step rewrites your question before searching. | <img src="docs/images/16-notebook.png" width="240"> |
| **Settings** — light / dark / system theme, answer length, creativity, context length, CPU threads, eco mode, custom assistant instructions. | |
| **Thermal governor** — reads the OS thermal signals and battery temperature; slows generation (eco) then pauses it (keeping the KV cache) and auto‑resumes when the phone cools. | <img src="docs/images/06-thermal-pause.png" width="240"> |
| **Diagnostics** — device RAM / storage, model + embedder state, a live thermal readout, an on‑device benchmark, and CSV export of the telemetry log. | <img src="docs/images/18-diagnostics.png" width="240"> |

---

## How it works (one picture)

```mermaid
flowchart TD
    subgraph UI["Jetpack Compose UI"]
        Chat[Chat screen]
        Models[Models screen]
        NB[Notebook screen]
        Diag[Diagnostics]
    end

    subgraph KT["Kotlin app logic"]
        CVM[ChatViewModel]
        MVM[ModelsViewModel]
        NVM[NotebookViewModel]
        GOV[ThermalGovernor]
        DL[DownloadController - OkHttp]
        RAG[RagPipeline]
        VS[VectorStore - cosine]
    end

    subgraph JNI["JNI bridge (vireo_llm.cpp)"]
        NL[NativeLlm]
    end

    subgraph NATIVE["llama.cpp (git submodule, built with the NDK)"]
        CHAT[chat context]
        EMB[embedding context]
    end

    Chat --> CVM --> NL
    Models --> MVM --> DL
    NB --> NVM --> RAG
    RAG --> VS
    RAG --> NL
    NVM --> NL
    GOV -. per-token pacing .-> NL
    NL --> CHAT
    NL --> EMB
    DL -->|"gguf + SHA-256"| Store[(internal storage)]
    CHAT -. reads .- Store
    EMB  -. reads .- Store
```

*Chat and the RAG embedder are two separate llama.cpp contexts that stay resident together
(they fit in RAM on an 8 GB phone). See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for
the data‑flow diagrams.*

---

## Quick start (no Android Studio)

You need the Android **command‑line tools**, **platform‑tools**, **NDK** and **CMake** — all
installable with `sdkmanager`, plus a JDK 17+. Full steps in
[`docs/BUILD.md`](docs/BUILD.md). Then:

```bash
git clone --recurse-submodules https://github.com/kareem1207/vireo-android
cd vireo-android

# point at your SDK
echo "sdk.dir=/absolute/path/to/Android/Sdk" > local.properties

./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

Open the app → **⋮ → Models** → download *Llama 3.2 1B Instruct* (~737 MB, one time) →
**Activate** → turn Wi‑Fi off → chat. For RAG, also download *EmbeddingGemma 300M*, then
**⋮ → Notebooks → New**, import a file, and ask.

---

## Repository layout

```
app/src/main/
  cpp/                      CMakeLists.txt + vireo_llm.cpp  (the JNI ↔ llama.cpp bridge)
  java/com/vireo/
    llm/                    NativeLlm, LlmEngine, TokenPacer          (inference)
    thermal/                ThermalGovernor, ThermalPacer, Telemetry  (heat control)
    models/                 ModelCatalog(+custom), HfApi, ModelDownloader, DownloadService, InstalledModels, Models UI
    rag/                    Embedder, DocExtractor (PDF/DOCX/TXT/MD/web), Chunker, VectorStore, RagPipeline
    notebook/               NotebookViewModel + Notebook UI
    chat/                   ChatViewModel, ConversationRepository, ChatScreen, ChatExport
    app/                    VireoApp (drawer + navigation shell)
    ui/                     Theme, Markdown engine + renderer, Composer, ChartImage, shared components
    viz/                    ChartSpec, ChartParser (typed numbers + model JSON), ChartRenderer (Canvas)
    export/                 Exporter (PDF via PdfDocument, DOCX via hand-built OOXML), save-as helper
    settings/               AppSettings + SettingsScreen
    diag/                   DiagnosticsScreen + Benchmark
  assets/model_catalog.json curated model list (id, size, SHA-256, URL, min RAM, licence)
third_party/llama.cpp/      git submodule, pinned
docs/                       ARCHITECTURE · METHODOLOGY · BUILD · RESULTS  (+ images/)
```

## Tech stack

Kotlin · Jetpack Compose (Material 3) · Coroutines/Flow · `minSdk 28`, `targetSdk 35`,
**arm64‑v8a only** · [llama.cpp](https://github.com/ggml-org/llama.cpp) via a ~250‑line JNI
layer · OkHttp (downloads) · PdfBox‑Android (PDF text) · no Room / no DI framework
(file‑backed persistence), hand‑written Markdown and chart renderers, PdfDocument + OOXML exporters. Toolchain: NDK r27, CMake 3.22.1, Gradle 8.10.2, AGP 8.7.3,
JDK 21. **No Android Studio.**

## Status

All six Stage‑I milestones are implemented and verified on the target device — see
[`docs/RESULTS.md`](docs/RESULTS.md) for the measurements and per‑feature evidence, and
[`docs/METHODOLOGY.md`](docs/METHODOLOGY.md) for the design decisions and the bugs found
along the way.

## Licence & credits

Project code: MIT (see `LICENSE`). Bundled/downloaded components keep their own licences —
llama.cpp (MIT), Qwen2.5 (Apache‑2.0), Llama 3.2 (Llama Community Licence), EmbeddingGemma
(Gemma Terms). Models are pulled from Hugging Face on the user's request; none are
redistributed in this repository.

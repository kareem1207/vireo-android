# Architecture

Vireo is a single‑Activity Jetpack Compose app. All state is held in `ViewModel`s;
persistence is plain files (JSON + a small binary vector file) — no Room, no DI framework.
The only native code is a ~250‑line JNI bridge over **llama.cpp**, which is a pinned git
submodule compiled by the Android **NDK** at build time.

## Component map

```mermaid
flowchart LR
    subgraph Compose["UI  (com.vireo.*.screen)"]
        A[ChatScreen]
        B[ModelsScreen]
        C[NotebookListScreen / NotebookScreen]
        D[DiagnosticsScreen]
    end

    subgraph VM["ViewModels / controllers"]
        CV[ChatViewModel]
        MV[ModelsViewModel]
        NV[NotebookViewModel]
        DLC[DownloadController - object, process scoped]
    end

    subgraph LLM["com.vireo.llm"]
        LE[LlmEngine - 1 worker thread]
        TP[TokenPacer]
        NLM[NativeLlm  - external fns]
    end

    subgraph THERM["com.vireo.thermal"]
        TG[ThermalGovernor]
        THP[ThermalPacer]
        TL[TelemetryLogger -> run.csv / bench.csv]
    end

    subgraph RAGP["com.vireo.rag"]
        EMB[Embedder - 1 worker thread]
        DX[DocExtractor - PdfBox]
        CK[Chunker]
        VSS[VectorStore - cosine + persist]
        RP[RagPipeline]
        NR[NotebookRepository]
    end

    subgraph MDL["com.vireo.models"]
        MC[ModelCatalog - assets json]
        IM[InstalledModels - filesDir/models]
        MD[ModelDownloader - OkHttp + SHA-256]
    end

    subgraph NAT["native: libvireo_llm.so"]
        VC[vireo_llm.cpp]
        LC[llama.cpp + ggml]
    end

    A --> CV --> LE --> NLM --> VC --> LC
    B --> MV --> DLC --> MD --> IM
    C --> NV --> RP
    RP --> EMB --> NLM
    RP --> VSS
    NV --> DX --> CK --> RP
    NV --> NR
    D --> TG
    CV --> TG
    NV --> TG
    TG --> THP -. paces .-> LE
    TP -. interface .- THP
    LE -->|per-token callback| THP
    TG --> TL
    MC --> MV
    IM --> CV
    IM --> EMB
```

### The JNI boundary

`NativeLlm` (Kotlin `object`) declares `external` functions; `vireo_llm.cpp` implements the
matching `Java_com_vireo_llm_NativeLlm_*` symbols. Symbols are linked **by name**, so R8
must not rename `NativeLlm` — `proguard-rules.pro` keeps it and the `GenerationCallback`
interface (whose `onToken` / `onDone` the C++ calls back by name).

| Native function | Purpose |
|---|---|
| `nativeLoadModel(path, nCtx, nThreads, nBatch, embeddings)` → handle | opens a llama.cpp model + context; `embeddings != 0` sets `cp.embeddings`, `pooling_type = MEAN`, `n_ubatch = n_batch` |
| `nativeGenerate(handle, roles[], contents[], params…, callback)` | applies the model's chat template to the message list, decodes the prompt **in `n_batch` chunks**, then samples + streams tokens via `callback.onToken`; ends with `callback.onDone(tokPerSec, n, promptEvalTokPerSec)` |
| `nativeEmbed(handle, text)` → `float[]` | tokenises, one `llama_decode`, mean‑pooled vector from `llama_get_embeddings_seq`, L2‑normalised |
| `nativeCancel(handle)` / `nativeFree(handle)` | atomic cancel flag / free context + model |

Two contexts exist at once: the **chat** model (`LlmEngine`, its own worker thread) and the
**embedding** model (`Embedder`, its own worker thread). On an 8 GB device a 0.8 GB chat
model + a 0.35 GB embedder coexist without OOM.

---

## Data flow — chat turn

```mermaid
sequenceDiagram
    participant U as User
    participant CS as ChatScreen
    participant VM as ChatViewModel
    participant GOV as ThermalGovernor
    participant PACE as ThermalPacer
    participant ENG as LlmEngine (worker thread)
    participant NAT as vireo_llm.cpp / llama.cpp

    U->>CS: type + Send
    CS->>VM: send(text)
    VM->>VM: append user msg + empty assistant msg; save history
    VM->>ENG: generate(system + last 8 msgs, params, pacer)
    ENG->>NAT: nativeGenerate(...)
    NAT->>NAT: apply chat template, tokenize, decode prompt in n_batch chunks
    loop each generated token
        NAT->>PACE: onToken(piece)  (runs on the native thread)
        PACE->>GOV: read snapshot.tier
        alt tier == ECO
            PACE-->>NAT: sleep 30 ms, then return true
        else tier == PAUSE
            PACE-->>NAT: spin (300 ms) until tier clears
        else NORMAL
            PACE-->>NAT: return true immediately
        end
        NAT-->>ENG: emit GenEvent.Token
        ENG-->>VM: Flow of GenEvent
        VM-->>CS: state.messages updated (Compose recomposes)
    end
    NAT->>VM: onDone(tok/s)
    VM->>VM: finalise message + stats; save history; telemetry row
```

## Data flow — notebook ingest & question

```mermaid
sequenceDiagram
    participant U as User
    participant NS as NotebookScreen
    participant NV as NotebookViewModel
    participant DX as DocExtractor (PdfBox)
    participant CK as Chunker
    participant EM as Embedder (embedding llama ctx)
    participant VS as VectorStore
    participant RP as RagPipeline
    participant CH as LlmEngine (chat llama ctx)

    rect rgb(245,245,255)
    note over U,VS: Import
    U->>NS: pick file (SAF)
    NS->>NV: importDocument(uri, name)
    NV->>DX: extract(uri) -> [Page(n, text)]
    NV->>CK: chunk(pages) -> [RawChunk(page, start, text)]
    loop each chunk
        NV->>EM: embedDocument("title: none | text: " + chunk)
        EM-->>NV: float[768]  (L2-normalised)
        NV->>VS: add(Chunk, vector)
    end
    NV->>VS: persist  (chunks.json + vecs.bin)
    end

    rect rgb(245,255,245)
    note over U,CH: Ask
    U->>NS: question
    NS->>NV: ask()
    NV->>RP: answer(store, question, thermalPacer)
    RP->>EM: embedQuery("task: search result | query: " + question)
    RP->>VS: search(qVec, k=4, minScore=0.2)  -> top chunks
    RP-->>NV: RagEvent.Sources(citations from the chunks)
    RP->>CH: generate(system + numbered context + question)
    loop tokens
        CH-->>RP: GenEvent.Token
        RP-->>NV: RagEvent.Token
        NV-->>NS: answer text grows
    end
    RP-->>NV: RagEvent.Done(tok/s)
    end
```

## Data flow — model download

```mermaid
sequenceDiagram
    participant U as User
    participant MS as ModelsScreen
    participant MV as ModelsViewModel
    participant DC as DownloadController (process-scoped)
    participant DL as ModelDownloader (OkHttp)
    participant FS as internal storage

    U->>MS: Download
    MS->>MV: download(catalogModel)
    MV->>DC: start(model)
    DC->>DL: download(model, dest)
    DL->>DL: GET url (Range header when resuming)
    loop stream
        DL->>FS: append to id.gguf.part
        DL-->>DC: Progress(bytes, total, B/s)
        DC-->>MS: LinearProgressIndicator + "MB / MB · MB/s"
    end
    DL->>DL: SHA-256(part) == catalog.sha256 ?
    alt match
        DL->>FS: rename .part to id.gguf
        DL-->>MS: Installed  (Activate / Delete)
    else mismatch
        DL->>FS: delete .part
        DL-->>MS: "checksum mismatch — try again"
    end
```

## Persistence (all under `filesDir/`)

| Path | Written by | Contents |
|---|---|---|
| `models/<id>.gguf` | `ModelDownloader` | downloaded, SHA‑256‑verified model weights |
| `chat_history.json` | `ChatRepository` | chat turns (role, text, stats) |
| `notebooks/notebooks.json` | `NotebookRepository` | notebook list |
| `notebooks/<id>.docs.json` | `NotebookRepository` | per‑document metadata (name, pages, chunk count) |
| `notebooks/<id>.chunks.json` | `VectorStore` | chunk text + `{docId, page, charStart}` |
| `notebooks/<id>.vecs.bin` | `VectorStore` | `int32 count`, `int32 dim`, then `count*dim` float32 |
| `telemetry/run.csv` | `TelemetryLogger` | `ts,event,gen_tok_s,status,headroom,battery_c,threads,tier,reason` |
| `telemetry/bench.csv` | `TelemetryLogger` | one row per benchmark run |

## Threading

- **Main / Compose** — UI + `ViewModel` state.
- **`vireo-llm`** — one dedicated thread; the chat `LlmEngine` never touches native code
  concurrently. `nativeGenerate` blocks this thread for the whole turn; the `ThermalPacer`
  running inside its per‑token callback is *why* blocking there throttles/pauses generation.
- **`vireo-embed`** — one dedicated thread for the embedding context.
- **`vireo-thermal`** — a `ScheduledExecutorService` polling thermal signals every 2 s.
- **`DownloadController` scope** — `SupervisorJob + Dispatchers.Default`, process‑lifetime.

---

## Stage-II additions

### UI shell and navigation

```mermaid
flowchart LR
    MA[MainActivity] --> APP[VireoApp - drawer + navigation]
    APP --> CS[ChatScreen]
    APP --> MS[ModelsScreen + add-model sheet]
    APP --> NS[Notebook list / NotebookScreen]
    APP --> SS[SettingsScreen]
    APP --> DS[DiagnosticsScreen]
    CS & NS --> COMP[ui.Composer]
    CS & NS --> MD[ui.MarkdownText]
    CS & NS --> CI[ui.ChartImage]
    CS & NS --> EXP[export.rememberExporter]
```

`VireoApp` owns one `ModalNavigationDrawer` (saved conversations + Notebooks / Models / Settings /
Diagnostics) and a screen enum; there is no navigation library. A shared `Notifier` composition
local lets any screen raise a snackbar (e.g. "Saved as PDF" with an *Open* action).

### Charts

`viz.ChartParser` has two entry points. `fromUserText` turns numbers the user typed
(`plot sales: Jan 10, Feb 25`) into a `ChartSpec` **without calling the model**. `fromModelText`
accepts the model's JSON (several shapes, fenced or bare, `<think>` stripped) and falls back to
`label: value` lines. `viz.ChartRenderer` draws bar / horizontal-bar / line / pie with
`android.graphics` into a Bitmap, so the on-screen chart, the PDF and the DOCX are the same image.

### Export

`export.Exporter` converts an `ExDoc` (headings, paragraphs, bullets, code, images) to:

* **PDF** — `PdfDocument` + `StaticLayout`; paragraphs are paginated line-by-line so spans (bold /
  italic / code) survive page breaks.
* **DOCX** — a hand-built OOXML zip (`document.xml`, `styles.xml`, relationships, PNG media).
  Verified by opening the output in Microsoft Word.

The Markdown parser in `ui.Markdown` is shared by the on-screen renderer and both exporters.

### Models

```mermaid
flowchart TD
    A[assets/model_catalog.json - 15 models] --> R[ModelCatalogRepo]
    C[filesDir/custom_models.json] --> R
    R --> VM[ModelsViewModel]
    U[Paste a link] -->|HEAD probe| VM
    H[Hugging Face browser - HfApi search + tree API] --> VM
    F[Import .gguf from phone] --> VM
    VM -->|start| DC[DownloadController]
    DC --> DL[ModelDownloader: resume, GGUF magic check, optional SHA-256]
    DC -->|while busy| SV[DownloadService - foreground, notification]
```

Custom models carry no catalog hash unless the Hugging Face tree API supplied one (its `lfs.oid`
is the file's SHA-256); every download is still checked for the `GGUF` magic bytes.

### Notebook sources and modes

`DocExtractor` reads PDF (PdfBox), **DOCX** (unzip + strip `word/document.xml`), TXT/MD and **web
pages** (OkHttp + `Html.fromHtml` after removing script/style/nav). `RagPipeline.run` supports four
modes — Ask, Summarize, Quiz, Chart — and an optional **Researcher** pass (a 40-token query
rewrite) before retrieval. Answers and sources are persisted per notebook (`<id>.qa.json`).

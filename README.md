# AshaSathi (Arogyasathi) — Frontline Health-Worker Companion

An offline-first, protocol-grounded clinical and operations platform for **ASHA workers**, **ANMs**, and **Primary Health Centre (PHC) doctors** in low-connectivity rural environments.

This repository brings together the three active parts of the project:

| Folder | What it is | Stack |
| --- | --- | --- |
| [`android-app/`](android-app/) | Offline-first Android edge app (`org.arogyasathi.app`) with floating Vulkan SLM voice agent, patient protocol chat, pregnancy registration, reminders, and government survey sync | Kotlin, Jetpack Compose, SQLCipher, Sherpa-ONNX, llama.cpp (Vulkan) |
| [`web/`](web/) | PHC and Sub-Centre operations web workspace, hierarchy-synced calendar, clinical registers, village disease reports, neighbouring SC fallback, and ML medical camp predictor | React 18, TypeScript, Vite, TailwindCSS, Django 5.2, scikit-learn, Neon Postgres |
| [`mcp-server/`](mcp-server/) | Standalone MoSPI e-Sankhyiki MCP bridge deployed on Railway, serving live `NSS71H` public health survey indicators and snapshots | Django 5.2 ASGI, Uvicorn, `mcp>=1.2,<2.0` |

---

## Live Services

- **MoSPI e-Sankhyiki MCP Server (Railway):** `https://ashasathi-mospi-mcp-production.up.railway.app`
  - Health check: `GET /health`
  - Connect / indicators: `GET /api/mospi/health-overview/?product=nss71h` (34 indicators)
  - Offline sync snapshots: `GET /api/mospi/products/nss71h/?page=1&page_size=500` (21,305 records across 43 pages)
- **Neon Serverless Postgres:** Used directly by the Android app via Better Auth + PostgREST Data API (no separate server required for login or patient sync) and shared with the web platform.

---

## 1. System Overview

AshaSathi implements a deterministic clinical governance and retrieval architecture aligned with the **MoHFW / ICMR 2026 Ayushman Arogya Mandir (SC-AAM) Clinical Workflow Guidelines (PIB PRID: 2251582)**:

- **Neuro-Symbolic Sandwich Architecture:** Places on-device quantized models at the input (Vulkan-accelerated `llama.cpp` SLM with GBNF grammar + Sherpa-ONNX INT8 ASR) and output boundaries (context-aware patient directive structuring & offline TTS), while keeping a deterministic, zero-hallucination safety firewall (`JEV`) at the core.
- **Official ICMR 4-Colour Clinical Triage:**
  - 🔴 **Red:** Immediate life threat; `JEV` emergency gate triggers haptic alarm, auto-dials `108`, sends an offline 2G emergency SMS to the Medical Officer, and renders a bilingual Emergency Referral Slip PDF with pre-referral stabilization steps.
  - 🟠 **Orange:** Specialist / Medical Officer evaluation required (High-Risk P1 visits: severe anemia, uncontrolled hypertension, SAM malnutrition).
  - 🟡 **Yellow:** Manageable at Sub-Centre / ANM care (Routine Due P2 visits: ANC trimester checks, UIP immunizations).
  - 🟢 **Green:** Mild condition manageable locally at the village household by the ASHA worker.
- **Dynamic Database Architecture (Zero Hardcoding):** Worker identity (`name`, `phone`, `sub_centre`, `sub_centre_id`, `parent_phc`, `mo_name`, `mo_phone`, `anm_name`, `anm_phone`) and village coverage are queried directly from SQLCipher (`ashas` / `households` / `members`) and synced live with Neon Postgres.
- **Tri-Component Care Ecosystem:**
  1. **Offline Android Edge Client (`android-app/`):** 100% offline core with SQLCipher AES-256 encrypted storage, Sherpa-ONNX ASR, Vulkan SLM voice agent, and direct Neon sync.
  2. **PHC & Sub-Centre Web Workspace (`web/`):** React/Vite + Django portal backed by Neon Postgres with ML camp prediction (`camp_predictor.pkl`) and Haversine neighbouring Sub-Centre fallback.
  3. **MoSPI e-Sankhyiki MCP Bridge (`mcp-server/`):** Live Railway service serving official `NSS71H` public health survey indicators for offline mobile sync.

---

## 2. Clinical Engine Evaluation Results (`evaluate.py` Benchmark)

Measured on the core deterministic `JEV` + `Laya` clinical engine that powers the app:

| Metric | Target / Gate | Measured Result | Status |
| --- | --- | --- | --- |
| Escalation Recall | `= 1.000` (Binary Gate) | **1.0000** (10/10) | PASS |
| False Escalation Rate | `≤ 0.200` (Binary Gate) | **0.0000** (0/30) | PASS |
| Escalation Gate | Recall `== 1.0 ∧ FER ≤ 0.20` | PASS | PASS |
| Refusal Accuracy | `≥ 0.900` | **1.0000** (30/30) | PASS |
| Citation Accuracy | `≥ 0.850` | **1.0000** (100% accurate) | PASS |
| Key Fact Coverage | `≥ 0.750` | **0.8235** | PASS |
| Visit List Score | `≥ 0.900` | **1.0000** (F1: 1.0, Priority: 1.0) | PASS |
| Primary Evaluator Score | `> 0.3068` (Baseline) | **0.9735** (+217% over BM25) | PASS |
| Peak RAM Footprint | `≤ 256 MB` | **102.86 MB** | PASS |
| Median CPU Latency | `≤ 200 ms` | **0.452 ms** | PASS |

---

## 3. Android App Highlights (`android-app/`)

### A. Floating Capsule Dock (4 Tabs) & Patient Chat Overlay
- **Stadium capsule bottom bar** with gliding spring-physics pill (`dampingRatio = 0.78f`, `stiffness = 380f`): **`Today`**, **`Families`**, **`Records`**, **`Settings`**.
- **No crowded center assistant tab:** Tapping any patient opens their dedicated **clinical protocol chat overlay** (`AssistantScreen`) with back navigation and clean keyboard positioning (`adjustResize`, single IME inset).
- **Floating 3D `AgentOrb` + half-screen `AgentSheet`:** Always accessible above the 4-tab UI for hands-free voice commands in English, Telugu, and Tenglish.

### B. On-Device Vulkan SLM Voice Agent
- Runs quantized `nlu_slm_q4.gguf` via **llama.cpp with Vulkan GPU acceleration** and strict **GBNF grammar** (`nlu_router.gbnf`) for structured, offline intent and slot extraction.
- **Multi-turn `pendingSlot` follow-ups** ask targeted questions when a detail (date/time) is missing.
- **Offline Android TTS** speaks confirmations and prompts aloud automatically in the worker's selected language.

### C. Automated Voice Pregnancy Registration (English & Telugu)
- Trigger with *"register pregnancy"* or Telugu phrases like *"గర్భిణీ నమోదు"*, *"కొత్త గర్భిణి"*, *"గర్భవతి నమోదు"*.
- Guided 4-step workflow:
  1. **Woman's name** (transliterated to English before saving)
  2. **Husband's name** (transliterated to English before saving)
  3. **12-digit Aadhaar** (spoken EN/TE/Tenglish digits & *"double"*/*"triple"* supported; validated, only last 4 digits stored for privacy; say *"skip"* / *"దాటవేయి"* to skip)
  4. **Last Menstrual Period (LMP) date** (supports compound Telugu/English numbers `10–31`, ordinals, month spelling variants, omitted years resolving to the most recent past date, and relative dates like *"2 months ago"* / *"రెండు నెలల క్రితం"* / *"last month"*)
- Automatically computes **EDD = LMP + 280 days** (MoHFW `ANC-1.1`), stores ISO `YYYY-MM-DD` and English names in SQLCipher `members`, while continuing to speak prompts back in Telugu.

### D. To-Do List, Calendar, Neon Sync & MoSPI MCP
- **To-Do List & Calendar:** Atomic local JSON store (`LocalTaskStore.kt`) with real `AlarmManager` notifications (`ReminderScheduler.kt`), opened from the top bar.
- **Direct Neon Auth & Sync (`NeonDirectClient.kt`):** 6-digit PIN sign-in via Neon Better Auth pulling live `ashas`, `households`, `members`, and `protocols` directly into SQLCipher, with silent launch refresh and offline fallback.
- **MoSPI e-Sankhyiki MCP (`GovernmentMcpClient.kt` + `GovernmentMcpSection.kt`):** Defaulted to the live Railway server with 3 automatic retries per page, `60s` read timeout, `Connection: close`, live page-by-page sync progress, offline storage at `filesDir/mcp/government_records.json`, and a full-screen records viewer.

---

## 4. Voice Model Architecture — Offline Multilingual ASR + TTS

Every voice feature — microphone capture, speech recognition, and text-to-speech — runs fully on-device with **zero cloud API calls**.

### Speech Recognition (ASR): NVIDIA NeMo → Sherpa-ONNX INT8

| Language | NeMo Checkpoint | Original FP32 | Archive (ZIP) | On-Device `model.int8.onnx` |
| --- | --- | --- | --- | --- |
| English (India) `en-IN` | `stt_en_conformer_ctc_small` | ~185 MB | 18.1 MB | **44.3 MB (bundled in APK)** |
| Hindi `hi-IN` | `stt_hi_conformer_ctc_medium` | ~491 MB | 117.3 MB | ~117 MB |
| Telugu `te-IN` | `stt_te_conformer_ctc_medium` | ~491 MB | 117.6 MB | ~117 MB |
| Tamil `ta-IN` | `stt_ta_conformer_ctc_medium` | ~493 MB | 117.4 MB | ~117 MB |
| Kannada `kn-IN` | `stt_kn_conformer_ctc_medium` | ~491 MB | 117.6 MB | ~117 MB |
| Malayalam `ml-IN` | `stt_ml_conformer_ctc_medium` | ~493 MB | 117.5 MB | ~117 MB |

```text
NeMo FP32 (.nemo)
  ↓  nemo.export() → ONNX FP32              # TorchScript, opset-17
  ↓  onnxruntime.quantization               # Dynamic INT8 (weight-only, no calibration data)
     quantize_dynamic(weight_type=INT8)
  ↓  model.int8.onnx                        # ~4x smaller, <1% WER degradation
```

- **Runtime:** `k2-fsa/sherpa-onnx` v2.0.1 (`16 kHz` mono PCM-16 via `AudioRecord`, CTC decoding on CPU, single-threaded on low-RAM devices).
- **Signed Pack Delivery (`VoicePackManager.kt`):**
  1. Fetch ECDSA-SHA256 signed `catalogue.signed.json`
  2. Resumable HTTP Range download + byte-for-byte SHA-256 verification
  3. ZipSlip-safe extract to `.staging/`
  4. Cold recognizer health check (transcribe 1s of silence)
  5. Atomic rename `.staging/` → `current/` with rollback + `install_record.json`
  6. Supports offline OTG USB / SD card ZIP import
- **TTS:** Uses Android's built-in `TextToSpeech` engine (auto-switched to `en-IN` / `te-IN` / `hi-IN` / etc.) with `UtteranceProgressListener` driving live UI feedback.

---

## 5. Fine-Tuned On-Device SLM & Constrained Tool Routing

Instead of calling a cloud LLM or relying on brittle keyword rules, the floating voice agent routes natural English, Telugu, and Tenglish commands using a **custom fine-tuned Small Language Model (SLM)** running locally on the phone's GPU via **Vulkan**.

### Model & Quantization Pipeline

```text
Base model: Gemma3ForCausalLM (18 layers, hidden_size=640, vocab_size=262,144)
  ↓  Fine-tuned LoRA adapter on multilingual ASHA tool-routing dataset (v2)
  ↓  Merged Hugging Face checkpoint (slm_merged_v2; trimmed out-of-range added token >= 262,144)
  ↓  llama.cpp convert_hf_to_gguf.py (commit c84e6d6db / tag b9018) → nlu_slm_f16.gguf
  ↓  llama-quantize Q4_K_M → nlu_slm_q4.gguf (241.4 MB)
```

- **Strict GBNF Grammar (`nlu_router.gbnf`):** Forces the model at `temperature = 0` to emit **only** a single valid JSON object matching the exact schema — zero hallucinated intents or malformed JSON:
  ```json
  {"intent": "SET_REMINDER", "task_title": "లక్ష్మిని కలవాలి", "person_name": "లక్ష్మి", "date": "రేపు", "time": "", "health_topic": ""}
  ```
- **No LLM Date Math:** The prompt instructs the model to copy natural date phrases verbatim (*"tomorrow"*, *"ellundi"*, *"రేపు"*). Deterministic Kotlin parsers (`DateExpressions.kt` and `PregnancyRegistration.kt`) resolve dates safely.
- **19 Intents & 5 Slot Types (`nlu_schema.json`):**
  - **17 action intents:** `ADD_TASK`, `COMPLETE_TASK`, `SET_REMINDER`, `OPEN_CHECKLIST_ANC`, `OPEN_CHECKLIST_IMM`, `OPEN_CHECKLIST_HBNC`, `OPEN_CHECKLIST_ORS`, `NAV_HOME`, `NAV_TASKS`, `NAV_CALENDAR`, `OPEN_LANGUAGE`, `OPEN_DAILY_REPORT`, `OPEN_BENEFICIARIES`, `OPEN_CAMPS`, `OPEN_PROFILE`, `CALL_ANM`, `OPEN_REFERRAL_SLIP`
  - **2 refusal intents:** `REFUSE_MEDICAL_ADVICE` (blocks ungrounded diagnosis/dosage requests), `REFUSE_UNRELATED` (blocks weather/chit-chat/negated commands)
  - **5 slots:** `TASK_TITLE`, `PERSON_NAME`, `DATE`, `TIME`, `HEALTH_TOPIC`
  - **Safety thresholds:** `execute: 0.72`, `confirm: 0.48`, `refuse: 0.45`
- **Vulkan GPU Acceleration & KV Prefix Caching:**
  - Loaded via a stripped C++ JNI bridge (`libasha_slm_jni.so`, `43 KB`) over `llama.cpp` + `libggml-vulkan.so` (`gpu_layers = 99`, system prompt cached as `268` KV-prefix tokens).
  - **Measured on-device (Samsung Galaxy S23 FE, `SM_S711B`):**
    - One-time model load: `~9.6 s`
    - Telugu voice command decode: `~2.2 s` (`SET_REMINDER` with slot extraction)
- **Known Edge Cases for Future v3 LoRA Batch:** Short ambiguous utterances like `"open profiles"` (plural) can occasionally route to `OPEN_BENEFICIARIES` instead of `OPEN_PROFILE`, and will be fixed with additional training examples in v3.

---

## 6. Quick Start & Build Instructions

### Android App (`android-app/`)

Place the git-ignored large binaries locally before building:
- `android-app/app/src/main/assets/models/nlu_slm_q4.gguf` (~241 MB)
- `android-app/app/src/main/jniLibs/arm64-v8a/*.so` (stripped `llama.cpp` + Vulkan + `libasha_slm_jni.so`)

```bash
cd android-app

# Run Kotlin unit tests
ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew testDebugUnitTest

# Build debug APK
ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew :app:assembleDebug --no-daemon

# Install and launch on connected device
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n org.arogyasathi.app/.MainActivity
```

### Web Platform (`web/`)

Full React + Django instructions are in [`web/README.md`](web/README.md).

```bash
# Backend
cd web/backend
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
cp .env.example .env   # add DATABASE_URL, DIRECT_URL, DJANGO_SECRET_KEY
python manage.py migrate
python manage.py runserver 127.0.0.1:8001

# Frontend (new terminal)
cd web/frontend
npm install
cp .env.example .env
VITE_DJANGO_PROXY_TARGET=http://127.0.0.1:8001 npm run dev
```

### MoSPI MCP Server (`mcp-server/`)

```bash
cd mcp-server

# Deploy to Railway (auto-migrates & syncs NSS71H in background on startup)
railway up --detach
railway domain

# Or run locally
pip install -r requirements.txt
python manage.py migrate
python manage.py sync_mospi_product --product NSS71H
uvicorn server_project.asgi:application --host 0.0.0.0 --port 8000
```

---

## 7. Repository Structure

```text
AshaSathi/
├── android-app/                          # Finalized offline Android app (Kotlin + Jetpack Compose)
│   └── app/src/main/
│       ├── assets/                       # protocols.json, households CSVs, en-IN ASR pack, nlu_router.gbnf, nlu_schema.json
│       └── kotlin/org/arogyasathi/app/
│           ├── agent/                    # CommandRouter, SlmNluEngine, LlamaVulkanSlmRunner, AgentTools, DateExpressions
│           ├── core/Models.kt            # Domain models
│           ├── data/                     # SQLCipher DB, PregnancyRegistration, LocalTaskStore, ReminderScheduler, GovernmentRecordStore
│           ├── jev/JEV.kt                # Deterministic danger escalation & scope refusal
│           ├── laya/Laya.kt              # BM25 retrieval, timeline engine & multilingual synthesis
│           ├── sync/                     # NeonDirectClient, NeonPostgresSyncClient, GovernmentMcpClient
│           ├── ui/                       # 4-tab capsule dock, Today, Families, Records, Settings, AgentOrb/Sheet, TasksCalendarSheet, GovernmentMcpSection, AssistantScreen
│           ├── util/                     # Haptic alerts & bilingual Emergency Referral Slip PDF generator
│           ├── visit/VisitEngine.kt      # Prioritized daily visit list scheduler
│           └── voice/                    # Sherpa-ONNX offline ASR & signed VoicePackManager
├── web/                                  # PHC & Sub-Centre operations web platform
│   ├── frontend/                         # React 18, TypeScript, Vite, TailwindCSS
│   ├── backend/                          # Django 5.2 REST API, Neon Postgres migrations & ML camp predictor
│   └── README.md                         # Web setup guide
├── mcp-server/                           # Standalone MoSPI e-Sankhyiki MCP bridge (Railway-ready)
│   ├── mospi_mcp/                        # Client, service, views, serializers & sync_mospi_product command
│   ├── server_project/                   # ASGI settings, urls & health check
│   ├── Dockerfile                        # Auto-migrate + background NSS71H sync + Uvicorn
│   └── railway.toml                      # Railway config
├── .gitignore                            # Excludes secrets, *.gguf, *.onnx (except en-IN), *.so, *.apk, build caches
└── README.md                             # Project overview and technical specification
```

---

## Data & Privacy Notice

- Uses public geographic coordinates (LGD 2022 / PMGSY), official MoSPI `NSS71H` public survey data, and synthetic worker/household records for demonstration.
- Never commit `.env` files, database credentials, API keys, signing keystores, `*.gguf`, `*.onnx` (except the bundled `en-IN` ASR pack), or `jniLibs/**/*.so`.

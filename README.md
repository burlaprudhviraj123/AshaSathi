# AshaSathi

Offline-first community healthcare platform connecting **ASHA workers**, **ANMs**, and **Primary Health Centre (PHC) doctors** across rural India.

This repository brings together the three parts of the project:

| Folder | What it is | Stack |
| --- | --- | --- |
| [`android-app/`](android-app/) | Field companion Android app (`org.arogyasathi.app`) with offline voice agent, local Vulkan SLM, pregnancy registration, reminders, patient protocol chat, and government survey sync | Kotlin, Jetpack Compose, SQLCipher, Sherpa-ONNX, llama.cpp (Vulkan) |
| [`web/`](web/) | PHC and Sub-Centre operations dashboard, hierarchy-synced calendar, clinical registers, village disease reports, neighbouring SC fallback, and ML medical camp predictor | React 18, TypeScript, Vite, TailwindCSS, Django 5.2, scikit-learn, Neon Postgres |
| [`mcp-server/`](mcp-server/) | Standalone MoSPI e-Sankhyiki MCP bridge deployed on Railway, serving live `NSS71H` public health survey indicators and snapshots | Django 5.2 ASGI, Uvicorn, official `mcp` client (`mcp<2.0`) |

---

## Live Services

- **MoSPI e-Sankhyiki MCP Server (Railway):** `https://ashasathi-mospi-mcp-production.up.railway.app`
  - Health check: `GET /health`
  - Connect / indicators: `GET /api/mospi/health-overview/?product=nss71h` (34 indicators)
  - Offline sync snapshots: `GET /api/mospi/products/nss71h/?page=1&page_size=500` (21,305 records across 43 pages)
- **Neon Serverless Postgres:** Used directly by the Android app via Better Auth + PostgREST Data API (no extra backend server required for login or patient sync) and shared with the web platform.

---

## Android App (`android-app/`)

### Key Features

- **4-tab field UI + patient chatbot overlay:** Clean bottom navigation (`Today`, `Families`, `Records`, `Settings`). Tapping any patient opens their dedicated clinical protocol chat overlay with back navigation and proper keyboard layout (`adjustResize`, no double IME padding).
- **Floating 3D Voice Agent (`AgentOrb` + `AgentSheet`):**
  - On-device **llama.cpp Vulkan SLM** (`nlu_slm_q4.gguf` + GBNF grammar `nlu_router.gbnf`) for fast, offline, structured intent and slot extraction in English, Telugu, and Tenglish.
  - Multi-turn follow-up handling (`pendingSlot`) when a detail like time or date is missing.
  - Offline Android **Text-to-Speech** voice replies.
  - **Sherpa-ONNX INT8 ASR** with bundled `en-IN` pack and on-demand `te-IN` regional pack.
- **Automated Voice Pregnancy Registration (English & Telugu):**
  - Trigger with phrases like *"register pregnancy"* or *"గర్భిణీ నమోదు"* / *"కొత్త గర్భిణి"*.
  - Guided 4-step voice flow: **woman's name → husband's name → 12-digit Aadhaar (validated, only last 4 digits stored) → Last Menstrual Period (LMP) date**.
  - Converts spoken English, Telugu, and Tenglish number words (including *"double"* / *"triple"*) into digits for Aadhaar and dates.
  - Understands full English/Telugu/Tenglish dates including compound numbers (`10–31`), ordinals, month spelling variants, omitted years (always resolves to the most recent past date), and relative past dates (*"2 months ago"*, *"రెండు నెలల క్రితం"*, *"last month"*).
  - Automatically transliterates Telugu names to **English** before saving to SQLCipher while continuing to speak prompts and confirmations in Telugu.
  - Computes **EDD = LMP + 280 days** (per MoHFW `ANC-1.1`) and saves directly to the encrypted `members` table.
- **To-Do List & Calendar:** Local atomic JSON task store (`LocalTaskStore.kt`) with real `AlarmManager` notifications (`ReminderScheduler.kt`), accessible from the top bar without crowding the 4-tab bottom bar.
- **Direct Neon Auth & Sync:** 6-digit PIN sign-in via Neon Better Auth (`NeonDirectClient.kt`), pulling live `ashas`, `households`, `members`, and `protocols` directly into encrypted local SQLCipher storage, with silent refresh on launch and offline fallback.
- **MoSPI e-Sankhyiki Government Health Data (MCP):** Dedicated card in **Settings → Government Health Data (MCP)** wired to the live Railway deployment by default. Includes automatic retries, `Connection: close` stability, live page-by-page sync progress, offline storage at `filesDir/mcp/government_records.json`, and a full-screen records viewer.

### Build Requirements

- Android Studio / JDK 17+
- Android SDK with `ANDROID_HOME` configured
- `arm64-v8a` device recommended (Vulkan SLM)

### Supplying Git-Ignored Large Binaries

The following large files are excluded from Git by `.gitignore` (GitHub 100 MB limit) and must be placed locally before building the Android APK:

- `android-app/app/src/main/assets/models/nlu_slm_q4.gguf` (quantized Q4_K_M SLM weights, ~241 MB)
- `android-app/app/src/main/jniLibs/arm64-v8a/*.so` (prebuilt stripped `llama.cpp` + Vulkan + `libasha_slm_jni.so` libraries)
- Optional regional ASR pack `te-IN` (`model.int8.onnx`, `tokens.txt`, `pack.json`) pushed to device `files/voice-packs/te-IN/current/`

### Build & Install

```bash
cd android-app
ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew :app:assembleDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n org.arogyasathi.app/.MainActivity
```

---

## Web Platform (`web/`)

Full-stack PHC and Sub-Centre operations dashboard built with **React 18 + TypeScript + Vite + TailwindCSS** (`web/frontend/`) and **Django 5.2 + PostgreSQL/Neon** (`web/backend/`).

Includes:
- PHC & Sub-Centre hierarchy (`/app/network`) with separate profiles and live availability for Doctors, ANMs, and ASHAs
- Neighbouring Sub-Centre fallback (3 nearest backups via Haversine distance when a village has no available worker)
- Connected household & clinical registers (`/app/registers`, `/app/villages`)
- Unified schedule calendar (`/app/calendar`) across Doctors, ANMs, ASHAs, and Medical Camps
- ML Medical Camp predictor (`YES` / `NO`) backed by `camp_predictor.pkl`
- Analytics, village disease reports, protocol book, inventory, and facility messaging

See [`web/README.md`](web/README.md) for full backend & frontend setup instructions.

### Quick Start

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

---

## MoSPI MCP Server (`mcp-server/`)

Standalone ASGI Django + Uvicorn service wrapping India's official `https://mcp.mospi.gov.in/` Streamable HTTP MCP server (`mcp>=1.2,<2.0`).

- On startup, the container runs database migrations and automatically triggers `python manage.py sync_mospi_product --product NSS71H` in the background to populate all **34 indicators / 21,305 records** into SQLite while serving `/health` immediately.
- Configured via `Dockerfile` and `railway.toml` for one-command Railway deploys.

### Deploy to Railway

```bash
cd mcp-server
railway up --detach
railway domain
```

### Run Locally

```bash
cd mcp-server
pip install -r requirements.txt
python manage.py migrate
python manage.py sync_mospi_product --product NSS71H
uvicorn server_project.asgi:application --host 0.0.0.0 --port 8000
```

---

## Data & Privacy Notice

- Uses public geographic coordinates (LGD 2022 / PMGSY), official MoSPI `NSS71H` public survey data, and synthetic worker/household records for demonstration.
- Never commit `.env` files, database credentials, API keys, signing keystores, `*.gguf`, `*.onnx` (except the bundled `en-IN` ASR model), or `jniLibs/**/*.so`.

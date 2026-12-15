# Smart Organizer

Android app that watches one inbox folder, uses **ML Kit OCR** plus a selected on-device model to decide what a file *means*, then files it into **your folders**.

A grocery list goes to `Grocery/`. An application letter goes to `Application/`. A resume PDF goes to `Resume/`. Folders are created under the inbox if they are missing. Sorted files and folder corrections are stored in a local Room database.

Pick **Gemma 4 E2B** (2.6 GB, can look at images), **Gemma 3 1B** (~557 MB, text after OCR), or **Qwen 3 0.6B** (~585 MB, text after OCR). Download the selected model once; after that, sorting stays offline.

## What it does

1. Choose a model in the app and **Download once**, or import a `.litertlm` file you already have.
2. Review or edit the **Folders** list (defaults include Grocery, Application, Letter, Resume, Ticket, …).
3. Pick an inbox folder with the system folder picker.
4. Start watching. A foreground service scans that folder every few seconds.
5. ML Kit reads text from images and PDFs. The selected model returns one of your folder names. Photos with no text fall back to `Photo` / `Screenshot` when using a text-only model. Low confidence goes to `Review`.
6. The app creates that folder inside the inbox and moves the file.
7. In **Recently sorted**, change a folder if the model was wrong — that moves the file and saves a **training example**.
8. **Export training JSONL** when you want data for an off-phone LoRA fine-tune of Gemma 4.

## Folders and training

- The classifier prompt is built from your folder list (name + optional hint).
- Tap a folder chip to remove it (`Other` stays). Add custom names anytime.
- Corrections export to app storage as JSONL (`Android/data/.../files/training/`). Use that dataset later for LoRA on a PC, then import a merged `.litertlm` if you build one.

## Requirements

- Android 8 (API 26) or later. About 6 GB RAM is realistic for Gemma 4 E2B; the 1B / 0.6B models fit mid-range phones.
- First-time internet only, for the selected model download (and the first ML Kit OCR pack if needed).
- If Hugging Face returns 401/403, accept the model license and paste an access token in the app.

## Open in Android Studio

Open this folder as a Gradle project. The Android SDK path is in `local.properties`.

You can also build from the command line:

```bash
./gradlew :app:assembleDebug
```

Install the debug APK and grant notification permission when asked, so the watch service can stay alive.

## Using the app

1. Select a model, then tap **Download once** (or **Import file**).
2. Confirm folders (or add Grocery / Application / your own).
3. Tap **Choose folder** and pick the parent inbox.
4. Tap **Start watching**.
5. Drop files into that inbox (not into the category subfolders). Wait a few seconds.
6. Fix mistakes under **Recently sorted**; export JSONL when you have enough corrections.

Do not pack model weights inside the APK. The app stores them under its private `files/models/` directory and reuses them on later launches. Stop watching before switching models.

## HTTP bridge (Cursor on Mac or another app)

The HTTP bridge is **off by default**. Turn it on in the app after the inbox folder and model are set up. Requests need `Authorization: Bearer <token>` from the **HTTP bridge** card. Grant notification permission so the bridge service can stay running.

| Method | Path | What it does |
|--------|------|----------------|
| `GET` | `/v1/health` | Liveness (no token) |
| `GET` | `/v1/inbox/status` | Inbox, pending files, model ready, watching |
| `GET` | `/v1/inbox/scan` | Same as status; errors if no folder is selected |
| `POST` | `/v1/inbox/organize` | Classify and move pending files. Body `{"maxFiles":0}` means all |
| `POST` | `/v1/watch/start` | Start the same watch loop as the in-app button |
| `POST` | `/v1/watch/stop` | Pause watching |

### Cursor on a Mac (USB)

Use **`adb forward`** (Mac → phone). Do not use `adb reverse`: that binds 8787 on the phone, which the bridge already uses.

```bash
adb forward tcp:8787 tcp:8787
export SMART_ORGANIZER_TOKEN='paste-token-from-the-app'
curl -s -H "Authorization: Bearer $SMART_ORGANIZER_TOKEN" \
  http://127.0.0.1:8787/v1/inbox/status
curl -s -X POST -H "Authorization: Bearer $SMART_ORGANIZER_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"maxFiles":0}' \
  http://127.0.0.1:8787/v1/inbox/organize
```

`scripts/smart-organizer-bridge.sh` wraps those calls (`status`, `scan`, `organize`, `watch-start`, `watch-stop`). Organize can take several minutes; the script uses a long timeout.

Leave **Allow Wi‑Fi clients** off unless you need a phone on the same network. Then use `http://<phone-ip>:8787` with the same token.

### Another app on the same phone

Keep the bridge on. Call `http://127.0.0.1:8787` with OkHttp (or similar), the bearer token, and a long read timeout on `organize`. The second app needs cleartext HTTP to localhost if it uses `http://`.

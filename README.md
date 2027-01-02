# Gallery Aide

Gallery Aide is an Android photo and video gallery with on-device AI search. It organizes local photos by date and folder, generates visual captions, extracts text from images, and combines text matching with semantic search.

The app downloads its AI model files during setup or imports them from local storage. Once models are installed, captioning, OCR, indexing, and search run on the device. No cloud inference service is required.

## Contents

- [Features](#features)
- [App screenshots](#app-screenshots)
- [Architecture](#architecture)
- [AI models](#ai-models)
- [Indexing pipeline](#indexing-pipeline)
- [Search](#search)
- [Power and memory](#power-and-memory)
- [Storage](#storage)
- [Getting started](#getting-started)
- [Build and test](#build-and-test)
- [Project layout](#project-layout)
- [Troubleshooting](#troubleshooting)
- [Release artifacts](#release-artifacts)

## Features

- Browse photos by date and albums by folder, open photos and swipe between them.
- Crop a photo and save a new image, share or delete selected photos, and view photo information.
- Play local videos, seek with a horizontal swipe, and adjust brightness and volume with vertical gestures.
- Load SRT or WebVTT subtitles and adjust their appearance.
- Search captions, notes, and recognized text with keyword and semantic matching.
- Index in the background with a progress notification and pause/resume controls.
- Review model and indexing storage usage in Settings.

Video playback depends on the device's supported codecs. An MKV container does not guarantee that every video or audio codec inside it can play.

## App screenshots

<table>
  <tr>
    <td align="center"><a href="docs/gallery1.PNG"><img src="docs/gallery1.PNG" alt="Photos grouped by date with indexing status and bottom navigation" width="220"></a><br><b>Photo gallery</b><br>Browse by date and view indexing progress.</td>
    <td align="center"><a href="docs/gallery2.PNG"><img src="docs/gallery2.PNG" alt="Search results for men and women" width="220"></a><br><b>Semantic search</b><br>Find photos using natural-language queries.</td>
    <td align="center"><a href="docs/gallery3.PNG"><img src="docs/gallery3.PNG" alt="Photo search with a different visual description" width="220"></a><br><b>Visual search</b><br>Search for objects and scene descriptions.</td>
  </tr>
  <tr>
    <td align="center"><a href="docs/gallery4.PNG"><img src="docs/gallery4.PNG" alt="Search results for text visible in screenshots" width="220"></a><br><b>Text search</b><br>Find words recognized in screenshots.</td>
    <td align="center"><a href="docs/gallery5.png"><img src="docs/gallery5.png" alt="Offline AI model setup sheet with download progress and Wi-Fi setting" width="220"></a><br><b>Offline AI setup</b><br>Manage models and download progress.</td>
    <td></td>
  </tr>
</table>

## Architecture

![Architecture showing the Compose UI, ViewModels, use cases, repositories, local storage, and background ML worker](docs/images/architecture.svg)

The project uses Kotlin, Jetpack Compose, Hilt, Room, WorkManager, and coroutines. The UI observes state from ViewModels. Use cases coordinate operations, while repositories own access to MediaStore and the local database.

The indexing worker uses the same local storage layer as the UI. SmolVLM runs through a C++ JNI bridge built with llama.cpp and mtmd. BGE runs through ONNX Runtime. Bundled ML Kit Latin text recognition handles OCR.

| Layer | Main responsibilities |
| --- | --- |
| `ui/` | Gallery, detail, video player, search, setup, and settings screens |
| `domain/` | Models, repository interfaces, gallery sync, and hybrid search |
| `data/` | MediaStore scanning, Room, model storage and downloads, preferences, repositories |
| `ml/` | Captioning, tokenization, embeddings, OCR, and vector math |
| `worker/` | Index scheduling, foreground processing, progress, and pause controls |
| `app/src/main/cpp/` | CMake configuration, JNI bridge, and llama.cpp submodule |

## AI models

![Image-to-caption, image-to-text, and text-to-vector paths feeding local search](docs/images/ai-pipeline.svg)

| Component | Purpose | Source |
| --- | --- | --- |
| SmolVLM-256M Instruct Q8_0 | Produces a description of the visible scene using the GGUF model and vision projector. | [GGUF model repository](https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF) |
| SmolVLM vision projector | Connects visual features to the language model during caption generation. | [Projector files](https://huggingface.co/ggml-org/SmolVLM-256M-Instruct-GGUF/tree/main) |
| BGE-small-en-v1.5 INT8 | Converts text into a 384-dimensional embedding for similarity search. The tokenizer converts text into token IDs. | [ONNX and tokenizer repository](https://huggingface.co/Xenova/bge-small-en-v1.5) |
| ML Kit Text Recognition | Extracts Latin-script text, including English and numbers, from screenshots and documents. The Android dependency bundles the recognizer. | [ML Kit Android documentation](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) |

Model URLs, filenames, approximate sizes, and pinned checksums are defined in `ModelManifest.kt`. Setup downloads missing files over HTTPS, supports partial downloads, and verifies files before marking them ready. Wi-Fi-only downloads are enabled by default. Local import is also available.

The model files are stored in the app's private files directory under `models/`. Downloading requires connectivity; subsequent inference is local. OCR accuracy depends on image quality and supported scripts. Latin recognition does not provide full support for Sinhala script.

## Indexing pipeline

1. **Discover** — MediaStore supplies photo IDs, content URIs, dates, names, and folder metadata. Gallery sync updates the local database.
2. **Schedule** — WorkManager queues indexing when it is not paused. Battery and optional charging constraints determine when work can run.
3. **Read text** — OCR processes downsampled images. Screenshot and messaging names receive priority, and other images are also eligible. Recognized text is normalized and capped before storage.
4. **Caption** — SmolVLM processes resized images in small batches when its model files are ready.
5. **Embed** — BGE embeds the caption, user notes, and a bounded portion of OCR text. The vector is stored as a BLOB alongside the photo record.
6. **Persist** — Room records indexing status and timestamps. SQLite FTS5 triggers keep the text index synchronized with captions, notes, and OCR text.
7. **Report** — The worker publishes progress to WorkManager and a foreground notification. Pause cancels scheduled indexing and persists the paused preference. Resume schedules it again.

OCR failures are handled per image and retried up to the configured limit. Captioning and embedding depend on installed models. Videos are browsed and played separately and are not captioned or embedded.

## Search

Search combines SQLite FTS5 with BGE vector similarity. FTS matches indexed text and uses BM25 for ranking. Normalized OCR phrase matches are placed first. Semantic search embeds the query and compares it against stored photo vectors.

The current hybrid ranking weights normalized lexical scores at 0.4 and semantic scores at 0.6. If the embedding model is unavailable, lexical search can still work. Search results are bounded, and the repository caches vectors in memory for repeated queries.

Example queries include `beach sunset`, a name from a screenshot, or a number visible in a document. OCR errors and model limitations can affect results.

## Power and memory

- WorkManager requires battery not low. Users can enable **Require charging** in Offline AI settings.
- The worker runs as foreground work with a visible notification while processing. Android can still stop or defer work due to system limits, battery restrictions, or user actions.
- Indexing uses batches of up to 10 photos. OCR uses smaller batches and downsampled images. Captioning uses images limited to 512 pixels on the longest side and OCR uses a 1600-pixel limit.
- The worker closes the vision engine before embedding a batch, then closes the embedding session. This limits simultaneous model memory usage at the cost of repeated initialization.
- Native vision inference and ONNX inference use a small thread count. Image decoding and inference run off the main thread.
- Indexed records are persisted so completed work can be reused. Work interrupted by process termination may need to be retried.

For long initial indexing sessions, enable charging-only indexing, connect a charger, and allow notifications. Actual time and power consumption vary with device, image count, and thermal conditions. No universal battery percentage or indexing speed is guaranteed.

## Storage

| Data | Location |
| --- | --- |
| Original photos and videos | Android MediaStore, referenced by content URI |
| Captions, notes, OCR text, vectors and index status | Room database `offline_gallery.db` |
| Full-text index | SQLite FTS5 table `photos_fts` |
| Downloaded models | App-private `files/models/` |
| User preferences and recent searches | Android DataStore |
| Cropped copies | MediaStore under `Pictures/Gallery Aide` on Android 10+, or a selected destination on older versions |

The database schema is exported under `app/schemas/`. Version 2 adds OCR fields and migrates the text index from version 1. Removing app data removes app-private models and database content. MediaStore originals and saved copies remain unless separately deleted.

Storage settings show estimates for caption, OCR, embedding, database, and model data. Database size includes SQLite overhead and indexes, so category estimates need not sum to the exact file size.

## Getting started

1. Install Android Studio, JDK 17, Android SDK 35, the configured NDK `30.0.16248370`, and CMake `4.1.2`.
2. Clone the repository with its native submodule.

   ```bash
   git clone --recurse-submodules https://github.com/PathumRathnayaka/Gallery-Aide.git
   cd Gallery-Aide
   ```

   For an existing clone, run `git submodule update --init --recursive`.
3. Open the project in Android Studio and let Gradle sync. Configure the SDK path in your local `local.properties` if needed.
4. Run on an ARM64 Android device or x86_64 emulator. The minimum Android version is API 26.
5. Grant photo/video access as needed. Open **Settings → Offline AI → Setup** and download the models. Allow notifications to see indexing progress.

The app targets Android API 35. Device permissions and available media may differ by Android version. Partial photo access limits which images the app can index.

## Build and test

Windows PowerShell

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:connectedDebugAndroidTest
```

macOS or Linux

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

The connected test task requires an attached device or running emulator. Debug APK output is normally `app/build/outputs/apk/debug/app-debug.apk`.

The native build compiles `smolvlm_jni` for `arm64-v8a` and `x86_64`. If CMake cannot find llama.cpp files, initialize the submodule and sync again. Model files are downloaded at runtime and are not required to compile the app.

## Project layout

```text
app/
  src/main/java/com/example/offlinegallery/
    data/          MediaStore, Room, model management, preferences
    domain/        Models, interfaces, use cases
    ml/            SmolVLM, BGE, OCR, vector utilities
    ui/            Compose screens and ViewModels
    worker/        WorkManager scheduling and indexing
  src/main/cpp/    JNI bridge and llama.cpp submodule
  src/test/        JVM tests
  src/androidTest/ Device and database tests
  schemas/         Exported Room schemas
docs/images/       Architecture and AI pipeline diagrams
gradle/            Version catalog and wrapper
```

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Model download waits | Check Wi-Fi-only setting, connectivity, free storage, and the download notification. |
| Verification fails | Retry the download and confirm the artifact matches the manifest. |
| Indexing appears paused | Check the pause setting, battery/charging constraints, and whether models are ready. |
| No progress notification | Allow notifications for Gallery Aide in Android settings. |
| Search misses text | Wait for OCR, check image clarity and supported script, and confirm the photo is accessible. |
| Native library missing | Rebuild with the NDK and initialized submodule, then install the matching ABI APK. |
| Video has audio but no picture | Check whether the device supports the video codec and profile inside the container. |

## Release artifacts

Keep generated APKs and AABs out of ordinary source commits. Publish distributable builds as GitHub Release assets. GitHub warns for files over 50 MiB and blocks ordinary Git files over 100 MiB. See [GitHub's file size guidance](https://docs.github.com/en/repositories/working-with-files/managing-large-files/about-large-files-on-github).

The ignore rules cover generated release outputs. Previously tracked files must be removed from the Git index once, and existing commits still retain their old copies. Avoid rewriting shared history without coordinating with collaborators.

## Diagram sources

The diagrams in `docs/images/` are original SVG illustrations of this project's architecture and indexing flow. Their editable source is included in the repository. Model links above point to the upstream distribution sources.

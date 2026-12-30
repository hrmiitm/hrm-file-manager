# AGENTS.md — HRM File Manager Development Guide

Welcome to the **HRM File Manager** codebase. This guide is written for autonomous AI coding agents and human engineers to ensure that any developer or agent can understand, modify, verify, and scale this project cleanly and reliably.

---

## 1. Project Overview & Core Capabilities

**HRM File Manager** is a high-performance Android file manager application modernized with **Material Design 3**, responsive dark/light theming, and an embedded **HTTP LAN File Sharing** server with real-time cross-device capabilities.

### Key Capabilities:
1. **Full-Featured Android File Manager**:
   - Browsing internal storage, SD cards, and USB OTG volumes.
   - Multi-select actions: Copy, Cut, Paste, Rename, Delete, Share, Compress to ZIP, Details with MD5/SHA-256 hash calculation.
   - Safe Recycle Bin (`.hrm_trash`) with manifest tracking and one-tap restore.
   - Storage Analytics with category breakdowns and MD5 duplicate file finder.
   - App Manager: lists installed user/system packages and extracts/backs up APKs to `Download/HRM_Backups/`.
   - In-app viewers: Image Viewer (zoom, pan, EXIF metadata) and Text Editor (edit, find, line counts, save).
2. **Dual-Mode HTTP LAN Sharing**:
   - **Quick Share (Port 2026)**: One-tap instant folder sharing serving lightweight, zero-dependency HTML directory listings with direct downloads and optional upload form.
   - **Web Manager (Port 2027)**: Rich Single-Page Application (SPA) on `0.0.0.0` exposing the full device filesystem for desktop/laptop browsers on the same Wi-Fi network. Supports drag-and-drop uploads, breadcrumbs, search, multi-selection, and in-browser previews.
   - Granular permission control: Read-Only vs Full Access, port selector, optional PIN authentication, and auto-stop timer.
3. **Cross-Platform Shared Clipboard**:
   - Bi-directional sync between Android phone and browser Web Manager.
   - Real-time 4-second auto-sync polling loop.
   - Enforced **500 KB large-clip safety threshold** with confirmation modals.
   - Persistent storage (`clipboard_history.json`) on disk.
4. **Action & Transfer Audit History**:
   - Real-time logging of file downloads, uploads, deletions, renames, ZIP operations, and clipboard syncs.
   - Dedicated screens in Android (`ActionHistoryScreen`) and Web Manager (`#activityModal`).
   - Persistent storage (`action_history.json`).

---

## 2. Technical Stack & Architecture

| Layer | Technologies & Libraries |
|---|---|
| **OS / Platform** | Android 8.0+ (API Level 26–35) |
| **Language** | Kotlin 2.0.21 |
| **UI Framework** | Jetpack Compose 1.7.5, Material 3 (1.3.1) |
| **Architecture** | Clean Architecture + MVVM (Repositories, StateFlow, Coroutines) |
| **Build System** | Gradle 8.10.2, Android Gradle Plugin (AGP) 8.7.2 |
| **Java Requirement** | OpenJDK 17 (e.g. `/home/kit/.jdks/jdk-17.0.21+9`) |
| **Embedded Server** | NanoHTTPD 2.3.1 (wrapped in an Android Foreground Service) |
| **QR Code Engine** | ZXing Core 3.5.3 |
| **Image Loading** | Coil Compose 2.7.0 |
| **Media Playback** | Media3 ExoPlayer 1.5.0 |
| **Archives** | Apache Commons Compress 1.27.1 + Java standard Zip APIs |

---

## 3. Directory Layout & File Organization

```
file-manager/
├── AGENTS.md                                # This agent & developer guide
├── README.md                                # Public project readme & documentation
├── .editorconfig                            # Code style and whitespace formatting rules
├── .gitignore                               # Standard Android, Gradle & build ignores
├── build.gradle.kts                         # Root Gradle build script
├── settings.gradle.kts                      # Project settings & repository declarations
├── gradle.properties                        # JVM args, AndroidX flags, JDK path
├── gradlew, gradlew.bat                     # Gradle wrapper scripts
├── gradle/
│   ├── libs.versions.toml                   # Gradle Version Catalog (dependencies & plugins)
│   └── wrapper/                             # Gradle wrapper jar & properties (Gradle 8.10.2)
└── app/
    ├── build.gradle.kts                     # App module configuration & dependencies
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml          # App permissions, activities, services
        │   ├── assets/
        │   │   └── webapp/                  # Embedded Web Manager SPA (100% self-contained)
        │   │       ├── index.html           # Desktop & mobile responsive layout
        │   │       ├── style.css            # Dark/light theme CSS tokens, no external fonts
        │   │       └── app.js               # File manager logic, clipboard sync, REST client
        │   ├── kotlin/com/hrm/filemanager/
        │   │   ├── HrmApplication.kt        # Application class & global repository singletons
        │   │   ├── data/
        │   │   │   ├── model/
        │   │   │   │   ├── FileItem.kt          # File metadata, categories, size formatting
        │   │   │   │   ├── OperationProgress.kt # Flow progress events for async tasks
        │   │   │   │   ├── ClipboardItem.kt     # Shared clipboard data model
        │   │   │   │   └── ActionLogItem.kt     # Action & transfer audit log model
        │   │   │   └── repository/
        │   │   │       ├── FileManagerRepository.kt     # SAF, directory queries, CRUD operations
        │   │   │       ├── ArchiveManager.kt            # ZIP compression & Zip Slip safe extract
        │   │   │       ├── RecycleBinManager.kt         # Soft-delete .hrm_trash & restore manifest
        │   │   │       ├── StorageAnalyticsRepository.kt # Storage category breakdown & duplicate hash
        │   │   │       ├── AppManagerRepository.kt      # Installed apps query & APK backup
        │   │   │       ├── ClipboardRepository.kt       # Persistent JSON clipboard history
        │   │   │       └── ActionLogRepository.kt       # Persistent JSON audit logging
        │   │   ├── server/
        │   │   │   ├── HrmHttpServer.kt             # NanoHTTPD server & REST API router
        │   │   │   ├── ShareForegroundService.kt    # Sticky foreground service, WiFi/Wake locks
        │   │   │   ├── ShareConfig.kt               # Server configuration (mode, port, PIN, timer)
        │   │   │   └── NetworkUtils.kt              # Local IP address & Wi-Fi state helpers
        │   │   └── ui/
        │   │       ├── MainActivity.kt              # Main entry, Navigation host, active share state
        │   │       ├── theme/                       # Color.kt, Theme.kt, Type.kt
        │   │       ├── components/                  # Breadcrumbs, file grids/rows, dialogs, QR sheets
        │   │       └── screens/                     # Home, Browser, Analytics, Apps, Trash, Viewers,
        │   │                                        # ClipboardScreen, ActionHistoryScreen
        │   └── res/                             # Android strings, launcher icons, xml configs
        └── test/kotlin/com/hrm/filemanager/
            ├── data/FileManagerDataTest.kt      # Repository tests (13 test cases)
            └── server/
                ├── HrmHttpServerTest.kt         # Server logic tests with mock sessions (10)
                └── HrmHttpServerWireTest.kt     # Tests over real HTTP: encoding, upload, PIN (11)
```

---

## 4. Environment Setup & Build Commands

### 4.1 Java Environment
**Important**: Android Gradle Plugin 8.7+ requires **Java 17 or Java 21**. It will reject Java 25 or older Java 11.
An Adoptium OpenJDK 17 installation is available on this environment:
```bash
export JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9
export PATH=$JAVA_HOME/bin:$PATH
```
This is also configured in `gradle.properties` (`org.gradle.java.home=/home/kit/.jdks/jdk-17.0.21+9`).

### 4.2 Essential Commands

| Task | Command |
|---|---|
| **Run All Unit Tests** | `JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew testDebugUnitTest` |
| **Build Debug APK** | `JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew assembleDebug` |
| **Validate Web JavaScript** | `node -c app/src/main/assets/webapp/app.js` |
| **Inspect Generated APK** | `ls -lh app/build/outputs/apk/debug/app-debug.apk` |

---

## 5. Critical Engineering Rules for Agents

When extending or maintaining this project, every agent **MUST** follow these rules:

### Rule 1: Zero External CDN Dependencies for Web Assets
The embedded HTTP server is designed to work in isolated local Wi-Fi or offline hotspot environments.
- **Never** add `<script src="https://cdn...">` or external web fonts (`fonts.googleapis.com`) in `index.html`.
- All CSS styles, SVG icons, and JavaScript functions must remain 100% bundled locally in `app/src/main/assets/webapp/`.

### Rule 2: Zip Slip Path Traversal Defense
When handling ZIP extractions in [`ArchiveManager.kt`](file:///home/kit/Documents/Sep2026/work/file-manager/app/src/main/kotlin/com/hrm/filemanager/data/repository/ArchiveManager.kt), always validate that the canonical destination path begins with the canonical target directory:
```kotlin
val targetFile = File(outputDir, entry.name)
val canonicalDest = targetFile.canonicalPath
if (!canonicalDest.startsWith(outputDir.canonicalPath + File.separator)) {
    throw SecurityException("Zip Slip path traversal attempt detected: ${entry.name}")
}
```

### Rule 3: Atomic Disk Persistence for Repositories
Metadata files (`clipboard_history.json`, `action_history.json`, `trash_manifest.json`) must be written atomically using temporary files:
1. Write updated JSON to `<filename>.json.tmp`.
2. Delete existing `<filename>.json`.
3. Rename `<filename>.json.tmp` to `<filename>.json`.
This prevents file corruption during unexpected app kills or system reboots.

### Rule 4: Large Payload Safeguards (> 500 KB)
To prevent network congestion on mobile Wi-Fi and UI freezing:
- The Web Manager checks `clip.sizeBytes > 500 * 1024` and displays `#largeClipModal` for confirmation before dispatching `POST /api/clipboard`.
- The Android `ClipboardScreen` checks `item.isLarge` and prompts the user before broadcasting large payloads.

### Rule 5: Android Background Sharing Reliability
When HTTP file sharing is running, [`ShareForegroundService.kt`](file:///home/kit/Documents/Sep2026/work/file-manager/app/src/main/kotlin/com/hrm/filemanager/server/ShareForegroundService.kt) maintains:
- A persistent Foreground Service notification with channel priority.
- A `PowerManager.WakeLock` (`PARTIAL_WAKE_LOCK`).
- A `WifiManager.WifiLock` (`WIFI_MODE_FULL_HIGH_PERF`).
Agents modifying the server or service lifecycle must ensure locks are acquired on start and safely released on stop.

### Rule 6: Composable Function Scoping
Remember that in Jetpack Compose Material 3:
- Getters like `MaterialTheme.colorScheme` are composable functions.
- Any helper function or lambda reading `MaterialTheme` colors directly must be annotated with `@Composable`.

### Rule 7: Test-Driven Integrity
Whenever modifying repositories (`FileManagerRepository`, `ArchiveManager`, `RecycleBinManager`, `StorageAnalyticsRepository`, `ClipboardRepository`, `ActionLogRepository`), run:
```bash
JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew testDebugUnitTest
```
Ensure all 34 tests pass without regressions before marking tasks complete.

---

## 6. HTTP Server REST API Specification

The embedded NanoHTTPD server in `HrmHttpServer.kt` handles the following endpoints:

| Method | Endpoint | Query / Body Params | Description |
|---|---|---|---|
| `GET` | `/` | — | Serves Web Manager SPA (`index.html`) or Quick Share listing |
| `GET` | `/api/info` | — | Returns JSON server info (version, mode, access level, folder, uptime) |
| `POST` | `/api/auth` | Body: `{ "pin": "..." }` | Validates session PIN when PIN protection is enabled |
| `GET` | `/api/ls` | `path=<absolute_path>` | Returns JSON array of file/folder metadata in directory |
| `GET` | `/api/download` | `path=<file_path>` | Downloads file with `Content-Disposition: attachment` |
| `GET` | `/api/preview` | `path=<file_path>` | Inline stream for images, video, audio, text with appropriate MIME |
| `GET` | `/api/zip` | `path=<dir_path>` | Streams live ZIP archive of the entire folder |
| `POST` | `/api/upload` | Multipart form (`path`, `files[]`) | Uploads files (requires `Full Access` permission) |
| `POST` | `/api/mkdir` | Body: `{ "path": "..." }` | Creates new directory |
| `DELETE`| `/api/delete` | `path=<file_or_dir_path>` | Deletes file or directory |
| `POST` | `/api/rename` | Body: `{ "from": "...", "to": "..." }`| Renames file or directory |
| `GET` | `/api/clipboard` | — | Retrieves JSON array of synchronized clipboard items |
| `POST` | `/api/clipboard` | Body: `{ "type", "content", "fileName", "sizeBytes" }` | Broadcasts new clip to device and LAN |
| `DELETE`| `/api/clipboard` | `id=<item_id>` or `all=true` | Deletes specific clip or clears entire clipboard history |
| `GET` | `/api/activity` | — | Retrieves JSON array of action & transfer audit logs |

---

## 7. How to Add New Features

### Adding a New Screen to Android App
1. Create screen composable in `app/src/main/kotlin/com/hrm/filemanager/ui/screens/YourScreen.kt`.
2. Add route string in `MainActivity.kt` inside `NavHost`.
3. Add entry point in `HomeScreen.kt` (Tools row) or context menus.
4. If the screen requires data persistence, create a repository under `data/repository/` and inject it in `HrmApplication.kt`.

### Adding a New Web Manager Feature
1. Add HTML markup to `app/src/main/assets/webapp/index.html`.
2. Add corresponding styles to `app/src/main/assets/webapp/style.css` using existing CSS variables (`--color-primary`, `--bg-surface`, etc.).
3. Add event handlers and API calls in `app/src/main/assets/webapp/app.js`.
4. Validate with `node -c app/src/main/assets/webapp/app.js`.
5. Build APK with `./gradlew assembleDebug` to bundle the updated assets.

---

## 8. Summary Checklist Before Submitting Code Changes

- [ ] `JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew testDebugUnitTest` runs with **BUILD SUCCESSFUL**.
- [ ] `JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew assembleDebug` compiles the APK cleanly.
- [ ] No external CDN links introduced to `app/src/main/assets/webapp/`.
- [ ] Any file/directory operations respect canonical path checks (Zip Slip & path traversal).
- [ ] Sensitive/temporary files are properly ignored in `.gitignore`.


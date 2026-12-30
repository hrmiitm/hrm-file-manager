# HRM File Manager 📁⚡

> **A powerful, modern Android File Manager with Material Design 3, embedded dual-mode HTTP LAN file sharing, real-time cross-device clipboard sync, and comprehensive audit history.**

[![Android](https://img.shields.io/badge/Platform-Android_8.0+-3DDC84.svg?style=flat&logo=android)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Language-Kotlin_2.0.21-7F52FF.svg?style=flat&logo=kotlin)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/UI-Jetpack_Compose_Material_3-4285F4.svg?style=flat&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Tests](https://img.shields.io/badge/Unit_Tests-34%2F34_Passing-brightgreen.svg?style=flat)](app/src/test/kotlin/com/hrm/filemanager/)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg?style=flat)](LICENSE)

---

## Screenshots

![Android app: home, images, analytics, active share, dark mode](docs/screenshots/android-app.png)

![Web Manager](docs/screenshots/web-pictures.jpg)

![Shared clipboard in the Web Manager](docs/screenshots/web-clipboard.jpg)

## 🌟 Key Features

### 1. Modern File Management
- **Material 3 Interface**: High-contrast dark and light themes, rounded elevation cards, Inter typography, and fluid state animations.
- **Storage Overview**: Visual progress bars showing used vs available space for Internal Storage and external SD Card / USB OTG drives.
- **Quick Categories**: Instant access to Images, Videos, Audio, Documents, APKs, Archives, Downloads, and Recent files.
- **Batch Operations**: Multi-selection bar for Copy, Cut, Paste, Delete, Rename, Share, and Compress to ZIP.
- **Recycle Bin**: Safe soft-delete system keeping deleted files in `.hrm_trash` with a manifest tracking original paths and timestamps.
- **Storage Analytics**: Space consumption breakdowns by category and MD5-based duplicate file identification.
- **App Manager**: Query installed applications and backup APKs directly to `/storage/emulated/0/Download/HRM_Backups/`.
- **In-App Viewers**:
  - Zoomable Image Viewer with EXIF metadata inspector.
  - Text & Code Editor with line counters, keyword search, and direct file editing.

---

### 2. Dual-Mode HTTP LAN Sharing Engine
No internet or cloud accounts required. HRM File Manager turns the phone into a high-speed local HTTP file server on your local Wi-Fi:

```
┌────────────────────────────────────────────────────────────────────────┐
│                        HRM HTTP SERVER (NanoHTTPD)                     │
├───────────────────────────────────┬────────────────────────────────────┤
│         QUICK SHARE (Port 8080)   │       WEB MANAGER (Port 8000)      │
│  - Instant 1-tap folder share     │  - Full-featured browser SPA       │
│  - Clean HTML directory listing   │  - Drag & drop multi-file upload   │
│  - One-click direct downloads     │  - In-browser previews & streaming │
│  - Optional upload form           │  - Cross-device shared clipboard   │
│  - Zero client setup needed       │  - Action & transfer audit logs    │
└───────────────────────────────────┴────────────────────────────────────┘
```

- **Permission Control**: Choose between **Read-Only** (download & preview only) or **Full Access** (upload, rename, delete, mkdir).
- **Security**: Optional 4–8 digit PIN authentication and configurable auto-stop timers (15m, 30m, 1h, or manual).
- **Reliability**: Runs in an Android Foreground Service with persistent notification, Wi-Fi high-performance lock, and partial wake lock to prevent sleep during background transfers.
- **Easy Connect**: Shows local IP address (`http://192.168.x.x:8000`) and generates an on-screen ZXing QR code for camera scanning.

---

### 3. Cross-Device Clipboard Sharing
- **Real-Time Bi-Directional Sync**: Share text, URLs, images, and files seamlessly between your Android phone and desktop browser.
- **Auto-Sync Polling**: Browser polls the server every 4 seconds, receiving phone clips without disturbing user drafts.
- **One-Tap Actions**:
  - `[Send to Device]`
  - `[Paste from System Clipboard]`
  - `[Copy Latest from Device]`
  - Global `Ctrl+V` paste capture on the web page.
- **Large-Clip Threshold Safeguard**: Clips exceeding **500 KB** prompt an explicit confirmation modal before sending to prevent Wi-Fi bandwidth exhaustion.
- **Local Persistence**: Stored on-disk in `clipboard_history.json`.

---

### 4. Action & Transfer Audit History
- Real-time tracking of all file downloads, uploads, deletions, renames, ZIP extractions, and clipboard transfers.
- Accessible on both the Android app (`ActionHistoryScreen`) and browser Web Manager (`#activityModal`).
- Stored on-disk in `action_history.json`.

---

## 🛠️ Project Structure

```
file-manager/
├── AGENTS.md                                # Developer & autonomous agent guide
├── README.md                                # Project documentation
├── .editorconfig                            # Formatting & indentation rules
├── .gitignore                               # Build and Android ignore patterns
├── gradle/libs.versions.toml                # Dependency version catalog
└── app/
    ├── src/main/assets/webapp/              # Web Manager SPA (HTML, CSS, JS)
    │   ├── index.html                       # Responsive desktop/mobile layout
    │   ├── style.css                        # Zero-CDN CSS3 token system
    │   └── app.js                           # SPA router, upload queue, clipboard sync
    └── src/main/kotlin/com/hrm/filemanager/
        ├── HrmApplication.kt                # Application entry & repository singletons
        ├── data/
        │   ├── model/                       # Data models (FileItem, ClipboardItem, etc.)
        │   └── repository/                  # Repositories (FileManager, Archive, Trash, etc.)
        ├── server/                          # NanoHTTPD, ForegroundService, NetworkUtils
        └── ui/                              # Compose screens, components, theme tokens
```

---

## ⚡ Building & Running

### Prerequisites
- **JDK 17** (Adoptium OpenJDK 17 or equivalent).
- **Android SDK** (API Level 35, Build Tools 35.0.0).

### Run Unit Tests
```bash
JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew testDebugUnitTest
```

### Build Debug APK
```bash
JAVA_HOME=/home/kit/.jdks/jdk-17.0.21+9 ./gradlew assembleDebug
```
The compiled APK will be located at:
```
app/build/outputs/apk/debug/app-debug.apk
```

---

## 📡 HTTP REST API

When the HTTP sharing server is running, LAN clients can communicate via the following REST endpoints:

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/` | Web Manager SPA or Quick Share listing |
| `GET` | `/api/info` | Server status, mode, and access privileges |
| `POST` | `/api/auth` | Validate PIN session (`{ "pin": "..." }`) |
| `GET` | `/api/ls?path=...` | Directory listing in JSON |
| `GET` | `/api/download?path=...` | Direct file download |
| `GET` | `/api/preview?path=...` | Inline media stream (images, video, text) |
| `GET` | `/api/zip?path=...` | Stream entire directory as a ZIP file |
| `POST` | `/api/upload` | Multipart file upload (Full Access mode) |
| `POST` | `/api/mkdir` | Create new directory |
| `DELETE`| `/api/delete?path=...`| Delete file or directory |
| `POST` | `/api/rename` | Rename file or directory |
| `GET` | `/api/clipboard` | Fetch synchronized clipboard items |
| `POST` | `/api/clipboard` | Broadcast new text/file clip |
| `DELETE`| `/api/clipboard` | Delete single clip or clear history |
| `GET` | `/api/activity` | Fetch action & transfer audit logs |

---

## 🛡️ Security & Defensive Coding

1. **Zip Slip Protection**: Strict canonical path validation during ZIP extractions rejects attempts to write outside the target directory.
2. **Path Traversal Defense**: All HTTP endpoints sanitize relative `../` file queries against device storage roots.
3. **Atomic File Persistence**: Storage files (`trash_manifest.json`, `clipboard_history.json`, `action_history.json`) write through temporary files before atomic rename to eliminate risk of corruption.
4. **Offline Isolation**: Web assets contain zero external CDN links; operations function fully in isolated LANs.

---

## 📄 License
This project is licensed under the Apache License 2.0.


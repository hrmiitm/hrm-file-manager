# HRM File Manager 📁⚡

> **A powerful, modern Android File Manager with Material Design 3, file sharing over Wi-Fi in the browser and over SFTP, live viewing and control of the phone from a laptop, access for AI agents (MCP), clipboard sync, and an audit history. One APK, nothing to install on the laptop.**

[![Android](https://img.shields.io/badge/Platform-Android_8.0+-3DDC84.svg?style=flat&logo=android)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Language-Kotlin_2.0.21-7F52FF.svg?style=flat&logo=kotlin)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/UI-Jetpack_Compose_Material_3-4285F4.svg?style=flat&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![Tests](https://img.shields.io/badge/Unit_Tests-193%2F193_Passing-brightgreen.svg?style=flat)](app/src/test/kotlin/com/hrm/filemanager/)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg?style=flat)](LICENSE)

---

## Watch it in one minute

[![Teaser: your phone and your laptop, working as one](docs/teaser.jpg)](docs/teaser.mp4)

Click the picture to play the video, with sound. Everything in it was recorded on a real phone.

| When you want to... | Use |
|---|---|
| watch a video from the phone on the big screen | **Web Manager** in any browser |
| take one picture out of a ZIP | **Web Manager**, which looks inside ZIPs |
| use the phone like an external drive in Dolphin or GNOME Files | **SFTP Share** |
| see and control a phone that is across the room | **Remote Control** |
| let an AI agent do something on the phone | **AI Agents (MCP)** |
| get a link, text or picture from the phone to the laptop | **Shared clipboard** and **Send to laptop** |

**Install:** download the APK from the [latest release](https://github.com/hrmiitm/hrm-file-manager/releases/latest) and open it on the phone. The laptop needs nothing.

## Screenshots

![Android app: home, images, analytics, active share, dark mode](docs/screenshots/android-app.png)

![Web Manager](docs/screenshots/web-pictures.jpg)

![Looking inside a ZIP](docs/screenshots/web-zip.jpg)

![Shared clipboard in the Web Manager](docs/screenshots/web-clipboard.jpg)

![The phone's screen in the browser, with taps and typing](docs/screenshots/web-phone-screen.jpg)

![Links, pictures and text sent from the phone](docs/screenshots/web-from-phone.jpg)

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
│         QUICK SHARE (Port 2026)   │       WEB MANAGER (Port 2027)      │
│  - Instant 1-tap folder share     │  - Full-featured browser SPA       │
│  - Clean HTML directory listing   │  - Drag & drop multi-file upload   │
│  - One-click direct downloads     │  - In-browser previews & streaming │
│  - Optional upload form           │  - Cross-device shared clipboard   │
│  - Zero client setup needed       │  - Action & transfer audit logs    │
└───────────────────────────────────┴────────────────────────────────────┘
```

- **Large Files**: Video and audio stream and can be skipped through at once, big text files load piece by piece, and uploads have no size limit.
- **ZIP Archives**: Look inside a ZIP, play or view a file in it, extract one item or everything, and compress a selection.
- **Several Devices**: Any number of laptops and phones on the same Wi-Fi can use a share at the same time.
- **Permission Control**: Choose between **Read-Only** (download & preview only) or **Full Access** (upload, rename, delete, mkdir).
- **Security**: Optional 4–8 digit PIN and auto-stop timers (15m, 30m, 1h, or manual). After 5 wrong PINs a device waits 30 seconds, doubling up to 15 minutes; signed-in browsers keep working.
- **Folders**: Drop whole folders onto the page to upload them. In Chrome and Edge, drag a file to the desktop to download it; folders arrive as a ZIP.
- **Reliability**: Runs in an Android Foreground Service with persistent notification, Wi-Fi high-performance lock, and partial wake lock to prevent sleep during background transfers.
- **Easy Connect**: Shows local IP address (`http://192.168.x.x:2027`) and generates an on-screen ZXing QR code for camera scanning.

---

### 3. Cross-Device Clipboard Sharing
- **Real-Time Bi-Directional Sync**: Share text, URLs, images, and files seamlessly between your Android phone and desktop browser.
- **Live Updates**: The phone tells open pages about new clips at once (`/api/events`); slower polling is the fallback.
- **Screenshots**: New phone screenshots appear on the open page with Copy image, Save and Open. On by default with Full Access.
- **Send to laptop**: Share text, links or files from any app with Android's Share menu, or add the "Send clipboard" tile to Quick Settings. Files are kept in `Download/HRM_Shared`.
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

### 5. SFTP Share: the Phone as a Folder in Dolphin (Port 8022)
- Tap **SFTP Share > Start Sharing**. In Dolphin press `Ctrl+L` and enter `sftp://hrm@PHONE_IP:8022/`; GNOME Files takes the same address under Network. Sign in with the password shown in the app, or add your public key.
- Encrypted, and nothing to install on Linux. Windows Explorer cannot open SFTP by itself: use the Web Manager there, or optionally WinSCP or SSHFS-Win.
- Full Access is the default so files can be copied both ways. Files deleted over SFTP do not go to the Recycle Bin; switch to Read-Only to prevent changes.

---

### 6. Phone Screen on the Laptop
- Start the Web Manager, turn on **Remote Control** on the phone, and open **Phone screen** in the web page. No USB debugging and no cable.
- Every new browser must be allowed on the phone. Video travels encrypted over WebRTC, straight between phone and laptop.
- Touch, scroll and typing need the app's accessibility service, turned on once in Android's settings. Viewing works without it.
- Android asks for permission each time screen capture starts, and newer versions end it when the phone locks. The app keeps the phone awake and can dim it; if it locks anyway, the page shows about 3 pictures a second and a keypad to unlock it. Banking apps and other protected screens stay black.

---

### 7. AI Agents (MCP)
- Lets Claude Code, Codex or any MCP client see and use the phone and work with its files. Off until you start it on the phone.
- **AI Agents > Add agent > Start**, then open the address shown on the laptop and copy one line. For example:
  ```bash
  claude mcp add -s user -t http phone http://PHONE_IP:2027/mcp --header "Authorization: Bearer TOKEN"
  ```
- Each agent has its own token, and there are separate switches for seeing the screen, controlling the phone and files. Stop ends everything at once. Files deleted by agents go to the Recycle Bin.
- **Know the limits**: the connection is not encrypted, so use a Wi-Fi you trust. Banking apps, password managers and installers are blocked when recognised; check the list. "Ask before risky taps" misses icons and other languages; choose "Before every action" when it matters.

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
    │   ├── app.js                           # SPA router, upload queue, clipboard sync
    │   └── remote.html, .js, .css           # Phone screen page
    └── src/main/kotlin/com/hrm/filemanager/
        ├── HrmApplication.kt                # Application entry & repository singletons
        ├── data/
        │   ├── model/                       # Data models (FileItem, ClipboardItem, etc.)
        │   └── repository/                  # Repositories (FileManager, Archive, Trash, etc.)
        ├── server/                          # NanoHTTPD, live events, ForegroundService, NetworkUtils
        │   └── sftp/                        # SFTP server (Apache MINA SSHD)
        ├── remote/                          # Screen capture, WebRTC, pairing
        ├── control/                         # Accessibility service: touch, typing, reading the screen
        ├── mcp/                             # MCP server for AI agents
        └── ui/                              # Compose screens, components, theme tokens
```

---

## ⚡ Building & Running

### Prerequisites
- **JDK 17** (Adoptium OpenJDK 17 or equivalent).
- **Android SDK** (API Level 35, Build Tools 35.0.0).

### Run Unit Tests
```bash
JAVA_HOME=~/.jdks/jdk-17.0.21+9 ./gradlew testDebugUnitTest
```

### Build Debug APK
```bash
JAVA_HOME=~/.jdks/jdk-17.0.21+9 ./gradlew assembleDebug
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
| `GET` | `/api/preview?path=...` | Inline stream with `Range` support, so media plays without a full download |
| `GET` | `/api/thumb?path=...` | Small image or video thumbnail |
| `GET` | `/api/archive?path=...&folder=...` | List a folder inside a ZIP |
| `GET` | `/api/archive/file?path=...&entry=...` | View, play or download one file inside a ZIP |
| `POST` | `/api/extract` | Extract a ZIP, or chosen entries, on the phone (Full Access mode) |
| `POST` | `/api/compress` | Pack files and folders into a ZIP on the phone (Full Access mode) |
| `GET` / `DELETE` | `/api/job?id=...` | Progress of extracting or compressing / cancel it |
| `GET` | `/api/zip?path=...` | Stream entire directory as a ZIP file |
| `POST` | `/api/upload?path=...&name=...` | Upload one file of any size as the raw body; a multipart form also works (Full Access mode) |
| `POST` | `/api/mkdir` | Create new directory |
| `DELETE`| `/api/delete?path=...`| Delete file or directory |
| `POST` | `/api/rename` | Rename file or directory |
| `GET` | `/api/clipboard` | Fetch synchronized clipboard items |
| `POST` | `/api/clipboard` | Broadcast new text/file clip |
| `DELETE`| `/api/clipboard` | Delete single clip or clear history |
| `GET` | `/api/activity` | Fetch action & transfer audit logs |
| `GET` | `/api/events` | Live updates (server-sent events) for clipboard, activity and screenshots |
| `GET` | `/api/shared?id=...` | A screenshot or file sent from the phone |
| | `/api/remote/*` | Pairing and WebRTC setup for the phone screen |
| `POST` | `/mcp` | MCP server for AI agents (Bearer token) |

---

## 🛡️ Security & Defensive Coding

1. **Zip Slip Protection**: Strict canonical path validation during ZIP extractions rejects attempts to write outside the target directory.
2. **Path Traversal Defense**: All HTTP endpoints sanitize relative `../` file queries against device storage roots.
3. **Atomic File Persistence**: Storage files (`trash_manifest.json`, `clipboard_history.json`, `action_history.json`) write through temporary files before atomic rename to eliminate risk of corruption.
4. **Sign-in Limits**: Wrong PINs, tokens and SFTP passwords are answered with growing waits. The PIN is never part of an address.
5. **Separate Keys**: The web PIN, the SFTP password, approved browsers for the phone screen and agent tokens are independent of each other.
6. **Offline Isolation**: Web assets contain zero external CDN links; operations function fully in isolated LANs.

---

## 📄 License
This project is licensed under the Apache License 2.0.


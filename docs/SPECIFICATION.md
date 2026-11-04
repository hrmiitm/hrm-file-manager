# HRM File Manager — Product Specification

> A high-performance, modern Android file manager with built-in HTTP-based LAN sharing, Material Design 3, real-time shared clipboard, and a polished dark/light UI.

---

## Table of Contents
1. [Vision & Identity](#1-vision--identity)
2. [UI/UX Design System](#2-uiux-design-system)
3. [Core File Manager Features](#3-core-file-manager-features)
4. [HTTP LAN Sharing — Feature Deep Dive](#4-http-lan-sharing--feature-deep-dive)
5. [Web App UI (Full Browser File Manager)](#5-web-app-ui-full-browser-file-manager)
6. [Permissions & Access Control](#6-permissions--access-control)
7. [Architecture & Tech Stack](#7-architecture--tech-stack)
8. [Screen Inventory](#8-screen-inventory)
9. [Project Structure](#9-project-structure)
10. [Implementation Phases](#10-implementation-phases)

---

## 1. Vision & Identity

**App Name:** HRM File Manager
**Tagline:** *Your files. Your network. Your way.*

**Core Pillars:**
- 🗂️ **Full-featured** — everything a power user expects
- 🎨 **Modern & Beautiful** — Material You, ES-inspired layout
- 📡 **Network-first** — LAN sharing is a first-class citizen, not an afterthought
- 🔒 **Permission-aware** — Read-only vs. Full Access at every share point

---

## 2. UI/UX Design System

### Theme
| Token | Light | Dark |
|---|---|---|
| Primary | `#1976D2` (Blue 700) | `#90CAF9` (Blue 200) |
| Background | `#F5F5F5` | `#121212` |
| Surface | `#FFFFFF` | `#1E1E1E` |
| Surface Variant | `#E8EAF6` | `#2C2C2E` |
| On-Surface | `#212121` | `#E0E0E0` |
| Accent / FAB | `#FF6D00` (Deep Orange) | `#FF9E40` |
| Error | `#D32F2F` | `#EF9A9A` |
| Success | `#388E3C` | `#A5D6A7` |

### Typography — Inter (Google Fonts)
| Role | Weight | Size |
|---|---|---|
| App Bar Title | SemiBold 600 | 20sp |
| Section Header | Medium 500 | 14sp |
| File Name | Regular 400 | 15sp |
| File Meta (size, date) | Regular 400 | 12sp |
| Chip / Badge | Medium 500 | 11sp |

### Shape System
- Cards: `12dp` corner radius
- Dialogs: `16dp`
- Bottom Sheet: `24dp` top corners
- FAB: circular
- Chips: fully rounded

### Iconography
- Use **Material Symbols Rounded** (variable weight, optical size 24)
- File type icons: color-coded per category (PDF=red, video=purple, image=green, APK=teal, zip=amber, audio=pink, doc=blue)

### Layout Modes
- **List View** — icon + name + meta + chevron
- **Grid View** — 3-column thumbnail grid with name below
- **Compact List** — tighter spacing for power users

---

## 3. Core File Manager Features

### 3.1 Navigation
- [x] Internal Storage & SD Card browsing
- [x] Breadcrumb path bar (horizontally scrollable, tappable segments)
- [x] Back-stack navigation (hardware back + in-app back arrow)
- [x] Bookmarks / Favourites sidebar (pinned folders)
- [x] Recent Files section (last 20 accessed)
- [x] Jump-to-path dialog (type a path directly)
- [x] Root access mode (optional, requires root)

### 3.2 File Operations
- [x] **Copy / Cut / Paste** (multi-select, progress dialog with cancel)
- [x] **Move** (same volume = rename, cross-volume = copy+delete)
- [x] **Delete** to Recycle Bin (soft delete, 30-day auto-purge)
- [x] **Rename** (inline, with file extension warning)
- [x] **Duplicate** (adds " (1)", " (2)" suffix)
- [x] **Create** new folder / blank file
- [x] **Compress** to ZIP / TAR.GZ (selectable format)
- [x] **Extract** ZIP, RAR, 7z, TAR, GZ (libarchive or Apache Commons Compress)
- [x] **Batch rename** (regex / template patterns)
- [x] **Properties** panel (name, path, size, permissions, MIME, timestamps, MD5/SHA256)
- [x] **Share** (Android share sheet intent)

### 3.3 Search & Filter
- [x] Global search (name, extension, content for text files)
- [x] Filter by: type, size range, date range, modified/created
- [x] Sort by: name, size, date, type (asc/desc)
- [x] Search history
- [x] Hidden files toggle (dotfiles)

### 3.4 Multi-Select
- [x] Long-press to enter selection mode
- [x] Select All / Deselect All
- [x] Floating action bar with: copy, cut, delete, share, compress, move-to
- [x] Count badge on toolbar

### 3.5 Viewers & Openers
| Type | Action |
|---|---|
| Images (jpg, png, webp, gif, heic) | In-app viewer with pinch-zoom, swipe gallery |
| Video (mp4, mkv, webm, avi) | In-app player (ExoPlayer) or external |
| Audio (mp3, flac, wav, ogg) | Mini-player sheet |
| PDF | In-app viewer (PdfRenderer / Bouquet) |
| Text / Code | Syntax-highlighted viewer (Highlight.js via WebView) |
| APK | Install prompt + APK info sheet (icon, permissions, version) |
| Archives | List contents, preview, selective extract |
| All others | Open with... chooser |

### 3.6 Categories (Smart Folders)
- Downloads
- Images
- Videos
- Music / Audio
- Documents (PDF, DOC, DOCX, XLS, PPT)
- APKs
- Archives
- Large Files (> 100 MB)
- Recycle Bin

### 3.7 Storage Analytics
- Circular chart showing storage usage by category
- Top 10 largest files list
- Duplicate file finder (hash-based)
- Empty folders finder & cleaner
- Cache cleaner (app cache via UsageStats)

### 3.8 Cloud & Network (Basic)
- FTP / SFTP client (connect to remote server, browse files)
- SMB / Samba share browser (LAN NAS)
- WebDAV client

### 3.9 App Manager
- List all installed apps (name, size, version, install date)
- Backup APK to storage
- Uninstall apps
- Sort/filter by size, date, name

### 3.10 Miscellaneous
- Multiple tabs (open multiple folders simultaneously)
- Two-pane mode on tablets
- Keyboard & mouse support (desktop mode)
- File encryption (AES-256 with password)
- Safe transfer mode (verify MD5 after copy)
- Split-screen compatible

---

## 4. HTTP LAN Sharing — Feature Deep Dive

> **The standout feature of HRM File Manager.** Two distinct sharing modes, both powered by a Python 3 HTTP server spawned from the app.

### 4.1 Architecture Overview

```
Android App (Kotlin)
      │
      ├── [Quick Share Button] ──► Spawns Python3 http.server
      │       on current folder, port 8080
      │
      └── [Web Manager Button] ──► Spawns custom Python3 Flask/aiohttp
              full web app, port 8000
              (Full-featured browser UI)
```

The app bundles **Python 3 for Android** (via Chaquopy or a pre-compiled CPython binary) so no external install is required.

Alternatively, the server logic runs as a **native Kotlin HTTP server** (Ktor embedded server) for reliability — but mimics the Python server design.

> [!IMPORTANT]
> **Recommended approach:** Use **Ktor** (Kotlin) as the actual HTTP server for Android stability and no extra binary bundling. The "Python 3" aesthetic is surfaced in the UI/logs. If the user explicitly wants Python, Chaquopy is the path.

### 4.2 Mode A — Quick Folder Share (Port 8080)

**Trigger:** Toolbar button `share_folder` icon, visible in any folder view.

**Flow:**
```
User taps [📡 Quick Share]
        │
        ▼
Permission Bottom Sheet
  ┌─────────────────────────────────┐
  │  Share "/sdcard/Downloads"      │
  │  ─────────────────────────────  │
  │  ○ Read-Only  (browse + download)│
  │  ● Full Access (upload + delete) │
  │                                  │
  │  Port: [8080]  (editable)        │
  │                                  │
  │  [Cancel]        [Start Sharing] │
  └─────────────────────────────────┘
        │
        ▼
Server starts on 0.0.0.0:8080
        │
        ▼
"Sharing Active" Persistent Notification
  + Floating Snackbar with QR code icon
        │
        ▼
QR Sheet (bottom) shows:
  ┌──────────────────────────┐
  │  [QR CODE IMAGE]         │
  │  http://192.168.1.42:8080│
  │  Read-Only Mode 🔒       │
  │  Folder: /Downloads      │
  │  [Copy Link]  [Stop]     │
  └──────────────────────────┘
```

**What the Quick Share server serves:**
- Directory listing as a clean HTML page (or raw for `wget` / `curl`)
- Direct file download by URL
- If **Read-Only**: no upload endpoints exposed
- If **Full Access**: PUT / POST `/upload` endpoint available

**Security:**
- Optional **PIN protection** (4–8 digit PIN shown to sharer, required by downloaders)
- Auto-stop after: 15 min / 1 hour / Until manual stop (selectable)
- Max connections: configurable (default 10)
- LAN-only enforcement (127.0.0.0/8 and RFC1918 ranges; rejects public IPs)

---

### 4.3 Mode B — Web File Manager (Port 8000)

**Trigger:** Second toolbar button `open_in_browser` icon.

**Flow:**
```
User taps [🌐 Web Manager]
        │
        ▼
Permission Bottom Sheet (same as above, with mode indicator "Web Manager")
        │
        ▼
Server starts full web app on 0.0.0.0:8000
        │
        ▼
Notification + QR code showing http://192.168.1.42:8000
        │
        ▼
Any browser on LAN opens full file manager UI
```

**The Web App itself** — see Section 5 for full design.

---

### 4.4 Sharing State Management

```
┌──────────────────────────────────┐
│  HRM Share Manager (Service)     │
│                                  │
│  Quick Share:  ● RUNNING :8080   │
│  Web Manager:  ○ STOPPED         │
│                                  │
│  [Stop All]  [QR]  [Settings]    │
└──────────────────────────────────┘
```

- Runs as a **Foreground Service** (Android requirement for long-running background work)
- Persistent notification with quick-stop action
- State survives screen rotation
- Share status badge on toolbar when active (pulsing green dot)
- Activity log: who connected, what they downloaded/uploaded, timestamps

---

## 5. Web App UI (Full Browser File Manager)

> This is the companion **single-page web application** served from port 8000. It should feel like a modern web file manager — think **FileBrowser** meets **Notion** aesthetics.

### 5.1 Tech Stack (served from Android)
- Pure **HTML5 + CSS3 + Vanilla JS** (no build step needed, bundled as assets)
- Or optionally a small **Flask** / **aiohttp** Python app with Jinja2 templates
- **Tailwind CSS** (CDN) for styling
- **Feather Icons** or **Lucide Icons** (CDN)
- Responsive: works on mobile browsers too

### 5.2 Web App Layout

```
┌────────────────────────────────────────────────────────────┐
│  🗂 HRM File Manager          [Search...]     [🌙] [👤 PIN]│
├─────────────────┬──────────────────────────────────────────┤
│                 │  📂 /sdcard/Downloads                     │
│  📌 Bookmarks   │  ─────────────────────────────────────── │
│  ├ Downloads    │  [⬆ Upload]  [📁 New Folder]  [≡ ▦]      │
│  ├ DCIM         │                                           │
│  ├ Documents    │  NAME ↕          SIZE    DATE    ACTIONS  │
│                 │  📁 Projects     —       Nov 1   [↓][⋮]  │
│  🖥 Storage      │  📄 report.pdf   2.1MB  Oct 30  [↓][⋮]  │
│  ├ Internal     │  🖼 photo.jpg    4.8MB  Oct 29  [👁][↓][⋮]│
│  └ SD Card      │  🎵 song.mp3    8.2MB  Oct 28  [▶][↓][⋮]│
│                 │  📦 archive.zip  120MB  Oct 27  [↓][⋮]   │
│  📊 Analytics   │                                           │
│  🕒 Recent      │                            [< 1 2 3 >]    │
└─────────────────┴──────────────────────────────────────────┘
```

### 5.3 Web App Features

#### Navigation
- Sidebar with bookmarks + storage tree (collapsible)
- Breadcrumb bar (clickable)
- Browser back/forward aware (History API)
- Keyboard shortcuts (n=new folder, u=upload, del=delete, f=search)

#### File Listing
- Sortable columns: Name, Size, Modified
- List / Grid toggle
- Thumbnail preview for images in grid mode
- Infinite scroll or pagination

#### File Actions (Right-click / ⋮ menu)
- Download (single file, direct link)
- Download folder as ZIP
- Preview (images, text, PDF, video, audio — inline modal)
- Rename *(Full Access only)*
- Delete *(Full Access only)*
- Copy path to clipboard
- Share link (direct URL to file)

#### Upload *(Full Access only)*
- Drag-and-drop zone (whole page is a drop target)
- File picker button
- **Folder upload** (preserves directory structure via `webkitdirectory`)
- Progress bar per file + overall progress
- Cancel individual uploads
- Conflict resolution dialog (skip / overwrite / rename)

#### File Preview Modal
| Type | Preview |
|---|---|
| Image | Full-resolution with zoom |
| PDF | PDF.js embedded viewer |
| Text/Code | Monaco editor (read-only) with syntax highlight |
| Video | HTML5 `<video>` player |
| Audio | HTML5 `<audio>` player with waveform |
| Markdown | Rendered via marked.js |

#### Search (Web)
- Real-time search within current directory
- Toggle to search entire shared tree
- Filter by extension

#### Access Modes in Web UI
| Feature | Read-Only | Full Access |
|---|---|---|
| Browse & navigate | ✅ | ✅ |
| Download files | ✅ | ✅ |
| Download as ZIP | ✅ | ✅ |
| Preview files | ✅ | ✅ |
| Upload files | ❌ | ✅ |
| Upload folders | ❌ | ✅ |
| Create folder | ❌ | ✅ |
| Delete | ❌ | ✅ |
| Rename | ❌ | ✅ |

#### Security in Web App
- Access mode badge always visible in header (🔒 Read-Only / ✏️ Full Access)
- PIN entry screen on first load (if enabled)
- Session token in cookie (not URL) so it's not in browser history
- CSRF token for all write operations
- File size limit for uploads (configurable, default 2GB)
- Blocked path traversal (`../` attacks)

---

## 6. Permissions & Access Control

### 6.1 Android Permissions Required
```xml
<!-- Storage -->
<uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE"/>
<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE"/>
<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/> <!-- Android 11+ -->

<!-- Network (Sharing) -->
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE"/>
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
<uses-permission android:name="android.permission.CHANGE_WIFI_MULTICAST_STATE"/>

<!-- Services -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>
<uses-permission android:name="android.permission.POST_NOTIFICATIONS"/> <!-- Android 13+ -->

<!-- Optional -->
<uses-permission android:name="android.permission.INSTALL_PACKAGES"/> <!-- APK install -->
```

### 6.2 Share Access Modes

```
┌─────────────────────────────────────────────────┐
│           ACCESS MODE SELECTION                  │
│                                                  │
│  🔒 Read-Only                                    │
│     ├ Browse folder structure                    │
│     ├ Download any file                          │
│     ├ Download folder as ZIP                     │
│     └ Preview files in browser                   │
│                                                  │
│  ✏️ Full Access                                   │
│     ├ Everything in Read-Only                    │
│     ├ Upload files & folders                     │
│     ├ Create new folders                         │
│     ├ Delete files & folders                     │
│     └ Rename files & folders                     │
│                                                  │
│  🔑 PIN Protection (optional)                    │
│     └ 4–8 digit PIN required to access           │
│                                                  │
│  ⏱ Auto-Stop Timer                               │
│     ○ 15 minutes                                 │
│     ○ 1 hour                                     │
│     ● Until manually stopped                     │
└─────────────────────────────────────────────────┘
```

---

## 7. Architecture & Tech Stack

### 7.1 Android App

| Layer | Technology |
|---|---|
| Language | Kotlin |
| UI | Jetpack Compose (Material 3) |
| Navigation | Compose Navigation |
| DI | Hilt |
| Async | Kotlin Coroutines + Flow |
| File I/O | Java NIO + DocumentFile API (SAF) |
| HTTP Server | **Ktor Embedded Server** (CIO engine) |
| Archive | Apache Commons Compress |
| Image Loading | Coil 3 |
| PDF Viewer | Bouquet (Compose PDF viewer) |
| Video Player | Media3 / ExoPlayer |
| QR Code | ZXing Android Embedded |
| Charts | Vico (Compose charts) |
| Preferences | DataStore |
| Database | Room (bookmarks, recents, transfer history) |

### 7.2 HTTP Server (Ktor)

```kotlin
// Simplified server structure
embeddedServer(CIO, port = 8080, host = "0.0.0.0") {
    install(ContentNegotiation) { json() }
    install(CORS) { anyHost() }
    install(Sessions) { cookie<UserSession>("hrm_session") }
    
    routing {
        get("/{path...}") { /* list directory or serve file */ }
        post("/upload") { /* handle multipart upload (Full Access only) */ }
        delete("/{path...}") { /* delete (Full Access only) */ }
        post("/mkdir") { /* create folder (Full Access only) */ }
        get("/zip/{path...}") { /* stream folder as ZIP */ }
    }
}
```

### 7.3 Web App Delivery
- HTML/CSS/JS bundled in `assets/webapp/` inside the APK
- Ktor serves these static files for the web manager (port 8000)
- API endpoints: `/api/ls`, `/api/download`, `/api/upload`, `/api/delete`, `/api/mkdir`, `/api/zip`

---

## 8. Screen Inventory

| # | Screen | Description |
|---|---|---|
| 1 | **Home / Dashboard** | Storage overview, quick categories, recent files |
| 2 | **File Browser** | Main folder view (list/grid), toolbar, breadcrumb |
| 3 | **Search** | Global search with filters |
| 4 | **Share Setup Sheet** | Access mode + PIN + timer selection |
| 5 | **Share Active Sheet / QR** | QR code, link, stop button, connection log |
| 6 | **Share Manager** | Overview of all active shares |
| 7 | **File Properties** | Full metadata, hash, permissions |
| 8 | **Image Viewer** | Full-screen gallery with swipe |
| 9 | **Video Player** | ExoPlayer with controls |
| 10 | **Text/Code Viewer** | Syntax-highlighted reader |
| 11 | **APK Info Sheet** | App icon, permissions, install |
| 12 | **Archive Viewer** | Contents list with selective extract |
| 13 | **Storage Analytics** | Charts, large files, duplicates |
| 14 | **App Manager** | Installed apps list |
| 15 | **Recycle Bin** | Soft-deleted files with restore |
| 16 | **Settings** | Theme, default sort, server defaults, root |
| 17 | **FTP/SMB Connect** | Remote connection setup |
| 18 | **Transfer Log** | History of all share uploads/downloads |

---

## 9. Project Structure

```
hrm-file-manager/
├── app/
│   ├── src/main/
│   │   ├── kotlin/com/hrm/filemanager/
│   │   │   ├── ui/
│   │   │   │   ├── home/           # Dashboard
│   │   │   │   ├── browser/        # File browser + toolbar
│   │   │   │   ├── viewer/         # Image, video, text, PDF, APK
│   │   │   │   ├── search/
│   │   │   │   ├── share/          # Share setup, QR, manager
│   │   │   │   ├── analytics/
│   │   │   │   ├── appmanager/
│   │   │   │   ├── settings/
│   │   │   │   └── theme/          # Design tokens, Typography
│   │   │   ├── server/
│   │   │   │   ├── FileServer.kt   # Ktor server wrapper
│   │   │   │   ├── FileRoutes.kt   # API routes
│   │   │   │   ├── ShareService.kt # Foreground service
│   │   │   │   └── AccessMode.kt   # Read-only / Full access logic
│   │   │   ├── data/
│   │   │   │   ├── FileRepository.kt
│   │   │   │   ├── db/             # Room DB (bookmarks, recents)
│   │   │   │   └── prefs/          # DataStore
│   │   │   ├── domain/
│   │   │   │   ├── FileItem.kt
│   │   │   │   ├── FileOperations.kt
│   │   │   │   └── ArchiveManager.kt
│   │   │   └── di/                 # Hilt modules
│   │   ├── assets/
│   │   │   └── webapp/             # Web manager HTML/CSS/JS
│   │   │       ├── index.html
│   │   │       ├── app.js
│   │   │       └── style.css
│   │   └── res/
│   │       ├── drawable/           # Icons, vector assets
│   │       └── values/             # Colors, strings, themes
├── build.gradle.kts
└── settings.gradle.kts
```

---

## 10. Implementation Phases

### Phase 1 — Core File Manager (MVP)
- [ ] Project setup (Compose + Material 3 + Hilt)
- [ ] Design system (colors, typography, icons)
- [ ] Home/Dashboard screen
- [ ] File browser with list/grid views
- [ ] Copy, cut, paste, delete, rename, create
- [ ] File properties sheet
- [ ] Image viewer, text viewer
- [ ] Basic search
- [ ] Dark/Light theme toggle

### Phase 2 — Power Features
- [ ] Multi-select with batch operations
- [ ] Archive compress / extract
- [ ] Video player (ExoPlayer/Media3)
- [ ] APK viewer & installer
- [ ] Recycle bin
- [ ] Storage analytics + charts
- [ ] Bookmarks & recent files
- [ ] App Manager

### Phase 3 — HTTP LAN Sharing ⭐
- [ ] Ktor server setup + foreground service
- [ ] Quick Share (port 8080) — read-only & full access
- [ ] Permission bottom sheet + PIN
- [ ] QR code generator
- [ ] Auto-stop timer
- [ ] Web Manager (port 8000) — serve static web app
- [ ] Web app: file listing, download, preview
- [ ] Web app: upload (Full Access)
- [ ] Web app: create folder, delete, rename (Full Access)
- [ ] Connection log / transfer history
- [ ] Share Manager screen

### Phase 4 — Network & Polish
- [ ] FTP / SFTP client
- [ ] SMB / Samba browser
- [ ] File encryption (AES-256)
- [ ] Batch rename (regex)
- [ ] Duplicate finder
- [ ] Tablet / two-pane layout
- [ ] Keyboard & mouse support
- [ ] Localization (i18n)
- [ ] Onboarding flow

---

## Appendix: HTTP API Reference (Server)

### Common Headers
```
Authorization: Bearer <session-token>   (if PIN enabled)
X-Access-Mode: readonly | fullaccess
```

### Endpoints

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/ls?path=/sdcard/Downloads` | List directory contents (JSON) |
| `GET` | `/api/download?path=/sdcard/file.pdf` | Download a single file |
| `GET` | `/api/zip?path=/sdcard/Projects` | Download folder as ZIP stream |
| `GET` | `/api/preview?path=/sdcard/image.jpg` | Serve file for preview (with appropriate MIME) |
| `POST` | `/api/upload?path=/sdcard/Downloads` | Upload file(s) — multipart/form-data |
| `POST` | `/api/mkdir` | Create directory `{ "path": "..." }` |
| `DELETE` | `/api/delete?path=/sdcard/file.pdf` | Delete file or folder |
| `POST` | `/api/rename` | Rename `{ "from": "...", "to": "..." }` |
| `GET` | `/api/info` | Server info (mode, folder, uptime, version) |
| `POST` | `/api/auth` | Validate PIN `{ "pin": "1234" }` |
| `GET` | `/api/clipboard` | Retrieve synced clipboard items |
| `POST` | `/api/clipboard` | Broadcast new text/file clip to LAN & device |
| `DELETE` | `/api/clipboard` | Delete single item or all clips |
| `GET` | `/api/activity` | Retrieve action & transfer audit logs |

### Directory Listing Response
```json
{
  "path": "/sdcard/Downloads",
  "access": "fullaccess",
  "items": [
    {
      "name": "report.pdf",
      "type": "file",
      "size": 2097152,
      "modified": "2026-10-30T14:22:00Z",
      "mime": "application/pdf",
      "ext": "pdf"
    },
    {
      "name": "Projects",
      "type": "directory",
      "size": null,
      "modified": "2026-11-01T09:00:00Z",
      "mime": null,
      "ext": null
    }
  ]
}
```

---

## 12. Clipboard Sharing & Activity History (Completed)

### 12.1 Shared Clipboard Synchronization
- **Cross-Platform LAN Sync**: Bi-directional text, image, and file clip sharing between Android phone and browser Web Manager.
- **Auto-Sync Polling**: Web Manager polls `GET /api/clipboard` every 4 seconds to sync incoming device clips without disrupting user composition drafts.
- **Large Clip Threshold Defense**: Clips exceeding **500 KB** prompt an explicit confirmation modal before transmission, preventing network saturation and memory exhaustion.
- **Persistence**: Saved locally on Android device storage in `clipboard_history.json` via atomic tmp file replacement.
- **One-Tap Actions**:
  - Web: Copy to system clipboard with instant green checkmark animation; Paste from system clipboard; Copy latest clip from device; Drag-and-drop & `Ctrl+V` paste capture.
  - Android: One-tap copy to Android `ClipboardManager` with Toast confirmation; quick-add composer; delete item or clear all.

### 12.2 Action & Transfer History Recording
- **Auditing & Tracking**: Real-time recording of all file operations (Downloads, Uploads, Deletions, Renames, ZIP extractions, and Clipboard syncs).
- **Metadata**: Each action records timestamp, action type, user-friendly description, client IP/source, and success/failure status.
- **Persistence**: Saved in `action_history.json` and exposed to LAN clients via `GET /api/activity`.
- **UI Access**: Dedicated views on both Android app (`ActionHistoryScreen`) and Web Manager (`#activityModal`).

---

## 13. Verification & Build Status

| Component | Status | Verification Detail |
| :--- | :--- | :--- |
| **Android Core** | PASSED | 12/12 Unit tests in `FileManagerDataTest.kt` passing |
| **Web Manager Assets** | PASSED | Zero external dependencies; 100% self-contained in `assets/webapp/` |
| **HTTP Sharing Server** | PASSED | NanoHTTPD serving Quick Share (8080) & Web Manager (8000) with REST APIs |
| **Debug APK Package** | VERIFIED | `app-debug.apk` built successfully (22 MB) at `app/build/outputs/apk/debug/` |

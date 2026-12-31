/**
 * HRM File Manager - Modern Web Management Interface
 * Single Page Application (SPA) Controller
 * 
 * Features:
 * - State Management (Directory navigation, selection, view mode, sorting, search filter)
 * - REST API Client with 401 interception; the sign-in is a session cookie (/api/ls, /api/info, /api/upload, etc.)
 * - Drag-and-Drop file and folder uploads with recursive folder entry parsing
 * - Real-time upload progress with speed (KB/s, MB/s) and ETA estimation
 * - Responsive UI with Light/Dark theme switching, mobile drawer navigation
 * - Universal File Previewer (Zoomable Images, HTML5 Audio & Video, Code/Text with line numbers & syntax highlight, Markdown renderer, PDF viewer)
 * - Read-Only vs Full-Access mode enforcement
 * - Toast notification system and keyboard shortcuts
 */

(function () {
  'use strict';

  // =========================================================================
  // SVG Icons Catalog (Zero external dependencies)
  // =========================================================================
  const ICONS = {
    folder: '<svg class="svg-icon file-icon color-amber" viewBox="0 0 24 24"><path d="M3 7v10a2 2 0 002 2h14a2 2 0 002-2V9a2 2 0 00-2-2h-6l-2-2H5a2 2 0 00-2 2z" fill="currentColor" fill-opacity="0.25" stroke="currentColor" stroke-width="2" stroke-linejoin="round"/></svg>',
    folderZip: '<svg class="svg-icon file-icon color-purple" viewBox="0 0 24 24"><path d="M3 7v10a2 2 0 002 2h14a2 2 0 002-2V9a2 2 0 00-2-2h-6l-2-2H5a2 2 0 00-2 2z" fill="currentColor" fill-opacity="0.2" stroke="currentColor" stroke-width="2"/><path d="M10 9v2m0 2v2m0 2v2" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    image: '<svg class="svg-icon file-icon color-emerald" viewBox="0 0 24 24"><rect x="3" y="3" width="18" height="18" rx="3" stroke="currentColor" stroke-width="2"/><circle cx="8.5" cy="8.5" r="1.5" fill="currentColor"/><path d="M21 15l-5-5L5 21" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    video: '<svg class="svg-icon file-icon color-indigo" viewBox="0 0 24 24"><path d="M15 10l4.553-2.276A1 1 0 0121 8.618v6.764a1 1 0 01-1.447.894L15 14M5 18h8a2 2 0 002-2V8a2 2 0 00-2-2H5a2 2 0 00-2 2v8a2 2 0 002 2z" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    audio: '<svg class="svg-icon file-icon color-purple" viewBox="0 0 24 24"><path d="M9 18V5l12-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zm12-2a3 3 0 11-6 0 3 3 0 016 0z" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    pdf: '<svg class="svg-icon file-icon color-rose" viewBox="0 0 24 24"><path d="M7 21h10a2 2 0 002-2V9l-5-5H7a2 2 0 00-2 2v13a2 2 0 002 2z" stroke="currentColor" stroke-width="2"/><path d="M14 4v5h5M9 13h6M9 17h3" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    code: '<svg class="svg-icon file-icon color-blue" viewBox="0 0 24 24"><path d="M10 20l4-16m4 4l4 4-4 4M6 16l-4-4 4-4" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    archive: '<svg class="svg-icon file-icon color-rose" viewBox="0 0 24 24"><path d="M5 8h14M5 8a2 2 0 110-4h14a2 2 0 110 4M5 8v10a2 2 0 002 2h10a2 2 0 002-2V8m-9 4h4" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    apk: '<svg class="svg-icon file-icon color-emerald" viewBox="0 0 24 24"><path d="M4 10a8 8 0 0116 0v8a2 2 0 01-2 2H6a2 2 0 01-2-2v-8zM7 4l2 3M17 4l-2 3M9 13h.01M15 13h.01" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    document: '<svg class="svg-icon file-icon color-amber" viewBox="0 0 24 24"><path d="M9 12h6m-6 4h6m2 5H7a2 2 0 01-2-2V5a2 2 0 012-2h5.586a1 1 0 01.707.293l5.414 5.414a1 1 0 01.293.707V19a2 2 0 01-2 2z" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    file: '<svg class="svg-icon file-icon" viewBox="0 0 24 24"><path d="M7 21h10a2 2 0 002-2V9l-5-5H7a2 2 0 00-2 2v13a2 2 0 002 2z" stroke="currentColor" stroke-width="2"/><path d="M14 4v5h5" stroke="currentColor" stroke-width="2"/></svg>',
    download: '<svg class="svg-icon" viewBox="0 0 24 24"><path d="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-4l-4 4m0 0l-4-4m4 4V4" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    trash: '<svg class="svg-icon" viewBox="0 0 24 24"><path d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    edit: '<svg class="svg-icon" viewBox="0 0 24 24"><path d="M11 5H6a2 2 0 00-2 2v11a2 2 0 002 2h11a2 2 0 002-2v-5m-1.414-9.414a2 2 0 112.828 2.828L11.828 15H9v-2.828l8.586-8.586z" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    info: '<svg class="svg-icon" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="2"/><path d="M12 8h.01M12 12v4" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>',
    check: '<svg class="svg-icon" viewBox="0 0 24 24"><path d="M5 13l4 4L19 7" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    more: '<svg class="svg-icon" viewBox="0 0 24 24"><circle cx="12" cy="12" r="1.5" fill="currentColor"/><circle cx="12" cy="5" r="1.5" fill="currentColor"/><circle cx="12" cy="19" r="1.5" fill="currentColor"/></svg>'
  };

  // =========================================================================
  // Application State
  // =========================================================================
  const state = {
    rootPath: '', // Dynamic root path initialized from /api/info
    currentPath: '',
    parentPath: null,
    files: [],
    filteredFiles: [],
    selectedFiles: new Set(), // Set of item paths
    viewMode: localStorage.getItem('hrm_view_mode') || 'table', // 'table' | 'grid'
    theme: localStorage.getItem('hrm_theme') || (window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark'),
    sortColumn: localStorage.getItem('hrm_sort_col') || 'name', // 'name' | 'size' | 'date' | 'type'
    sortDirection: localStorage.getItem('hrm_sort_dir') || 'asc',
    searchQuery: '',
    categoryFilter: 'all',
    isReadOnly: false,
    pinRequired: false,
    isAuthenticated: true,
    serverInfo: null,
    activeModal: null,
    uploadController: null,
    draggingOut: false,   // A file is being dragged from this page to the desktop
    // Preview state
    previewFile: null,
    previewZoom: 1.0,
    previewPan: { x: 0, y: 0 },
    previewDragging: false,
    previewDragStart: { x: 0, y: 0 },
    previewIsMdRaw: false,
    previewList: [],      // Files that Previous / Next step through
    previewToken: 0,      // Changes with every preview, so late results are dropped
    showHidden: localStorage.getItem('hrm_show_hidden') === '1',
    loadToken: 0,
    jobRunning: false,
    archive: null,        // Open ZIP: { file, folder, items }
    // Clipboard state
    clipboardHistory: [],
    clipboardFilter: 'all',
    clipboardSearch: '',
    clipboardDraftMedia: null,
    seenClips: null,      // Ids of the clips already shown, null before the first load
    clipEtag: null,
    pendingLargeClip: null,
    // Activity state
    activityLogs: [],
    activityFilter: 'all'
  };

  // =========================================================================
  // DOM Elements Cache
  // =========================================================================
  const dom = {
    body: document.body,
    themeToggleBtn: document.getElementById('themeToggleBtn'),
    iconSun: document.querySelector('.icon-sun'),
    iconMoon: document.querySelector('.icon-moon'),
    sidebar: document.getElementById('sidebar'),
    sidebarBackdrop: document.getElementById('sidebarBackdrop'),
    sidebarToggleBtn: document.getElementById('sidebarToggleBtn'),
    sidebarCloseBtn: document.getElementById('sidebarCloseBtn'),
    searchInput: document.getElementById('searchInput'),
    searchClearBtn: document.getElementById('searchClearBtn'),
    accessBadge: document.getElementById('accessBadge'),
    authBadge: document.getElementById('authBadge'),
    authBadgeText: document.getElementById('authBadgeText'),
    viewListBtn: document.getElementById('viewListBtn'),
    viewGridBtn: document.getElementById('viewGridBtn'),
    goUpBtn: document.getElementById('goUpBtn'),
    refreshBtn: document.getElementById('refreshBtn'),
    breadcrumbList: document.getElementById('breadcrumbList'),
    copyPathBtn: document.getElementById('copyPathBtn'),
    sortSelect: document.getElementById('sortSelect'),
    btnUploadFile: document.getElementById('btnUploadFile'),
    btnUploadFolder: document.getElementById('btnUploadFolder'),
    btnNewFolder: document.getElementById('btnNewFolder'),
    btnDownloadFolderZip: document.getElementById('btnDownloadFolderZip'),
    btnSelectAll: document.getElementById('btnSelectAll'),
    fileInput: document.getElementById('fileInput'),
    folderInput: document.getElementById('folderInput'),
    dropZoneOverlay: document.getElementById('dropZoneOverlay'),
    loadingState: document.getElementById('loadingState'),
    emptyState: document.getElementById('emptyState'),
    emptyStateTitle: document.getElementById('emptyStateTitle'),
    emptyStateDesc: document.getElementById('emptyStateDesc'),
    listViewContainer: document.getElementById('listViewContainer'),
    gridViewContainer: document.getElementById('gridViewContainer'),
    fileTable: document.getElementById('fileTable'),
    fileTableBody: document.getElementById('fileTableBody'),
    masterCheckbox: document.getElementById('masterCheckbox'),
    selectionBar: document.getElementById('selectionBar'),
    selectionCountText: document.getElementById('selectionCountText'),
    selectionSizeText: document.getElementById('selectionSizeText'),
    btnBatchDownload: document.getElementById('btnBatchDownload'),
    btnBatchDelete: document.getElementById('btnBatchDelete'),
    btnBatchCompress: document.getElementById('btnBatchCompress'),
    btnBatchRename: document.getElementById('btnBatchRename'),
    showHiddenToggle: document.getElementById('showHiddenToggle'),
    btnPreviewPrev: document.getElementById('btnPreviewPrev'),
    btnPreviewNext: document.getElementById('btnPreviewNext'),
    btnPreviewOpenTab: document.getElementById('btnPreviewOpenTab'),
    archiveTitle: document.getElementById('archiveTitle'),
    archiveSubtitle: document.getElementById('archiveSubtitle'),
    archivePath: document.getElementById('archivePath'),
    archiveList: document.getElementById('archiveList'),
    btnArchiveDownload: document.getElementById('btnArchiveDownload'),
    btnArchiveExtract: document.getElementById('btnArchiveExtract'),
    btnArchiveExtractLabel: document.getElementById('btnArchiveExtractLabel'),
    compressNameInput: document.getElementById('compressNameInput'),
    compressSummary: document.getElementById('compressSummary'),
    btnSubmitCompress: document.getElementById('btnSubmitCompress'),
    jobTitle: document.getElementById('jobTitle'),
    jobCurrent: document.getElementById('jobCurrent'),
    jobBar: document.getElementById('jobBar'),
    jobPercent: document.getElementById('jobPercent'),
    jobSize: document.getElementById('jobSize'),
    btnCancelJob: document.getElementById('btnCancelJob'),
    btnClearSelection: document.getElementById('btnClearSelection'),
    statusItemCount: document.getElementById('statusItemCount'),
    statusFolderSize: document.getElementById('statusFolderSize'),
    statusFilteredCount: document.getElementById('statusFilteredCount'),
    statusPermissionBadge: document.getElementById('statusPermissionBadge'),
    serverDeviceName: document.getElementById('serverDeviceName'),
    internalDriveBar: document.getElementById('internalDriveBar'),
    internalDriveText: document.getElementById('internalDriveText'),
    navInternalStorage: document.getElementById('navInternalStorage'),
    toastContainer: document.getElementById('toastContainer'),
    // Modals
    pinModal: document.getElementById('pinModal'),
    pinInput: document.getElementById('pinInput'),
    pinToggleVisBtn: document.getElementById('pinToggleVisBtn'),
    pinErrorMsg: document.getElementById('pinErrorMsg'),
    pinSubmitBtn: document.getElementById('pinSubmitBtn'),
    uploadModal: document.getElementById('uploadModal'),
    uploadModalTitle: document.getElementById('uploadModalTitle'),
    uploadModalSubtitle: document.getElementById('uploadModalSubtitle'),
    uploadProgressBar: document.getElementById('uploadProgressBar'),
    uploadTotalPercent: document.getElementById('uploadTotalPercent'),
    uploadTotalSpeed: document.getElementById('uploadTotalSpeed'),
    uploadTotalEta: document.getElementById('uploadTotalEta'),
    uploadProcessedCount: document.getElementById('uploadProcessedCount'),
    uploadProcessedSize: document.getElementById('uploadProcessedSize'),
    uploadFileList: document.getElementById('uploadFileList'),
    btnCancelUpload: document.getElementById('btnCancelUpload'),
    newFolderModal: document.getElementById('newFolderModal'),
    newFolderNameInput: document.getElementById('newFolderNameInput'),
    newFolderError: document.getElementById('newFolderError'),
    btnSubmitNewFolder: document.getElementById('btnSubmitNewFolder'),
    renameModal: document.getElementById('renameModal'),
    renameInput: document.getElementById('renameInput'),
    renameError: document.getElementById('renameError'),
    btnSubmitRename: document.getElementById('btnSubmitRename'),
    deleteModal: document.getElementById('deleteModal'),
    deleteModalMessage: document.getElementById('deleteModalMessage'),
    deleteItemsList: document.getElementById('deleteItemsList'),
    btnConfirmDelete: document.getElementById('btnConfirmDelete'),
    propertiesModal: document.getElementById('propertiesModal'),
    propIconWrap: document.getElementById('propIconWrap'),
    propName: document.getElementById('propName'),
    propType: document.getElementById('propType'),
    propPath: document.getElementById('propPath'),
    propSize: document.getElementById('propSize'),
    propMime: document.getElementById('propMime'),
    propModified: document.getElementById('propModified'),
    propDirectLink: document.getElementById('propDirectLink'),
    btnCopyDirectLink: document.getElementById('btnCopyDirectLink'),
    btnDownloadFromProps: document.getElementById('btnDownloadFromProps'),
    previewModal: document.getElementById('previewModal'),
    previewFileIcon: document.getElementById('previewFileIcon'),
    previewTitle: document.getElementById('previewTitle'),
    previewSubtitle: document.getElementById('previewSubtitle'),
    previewBody: document.getElementById('previewBody'),
    imageZoomControls: document.getElementById('imageZoomControls'),
    btnZoomIn: document.getElementById('btnZoomIn'),
    btnZoomOut: document.getElementById('btnZoomOut'),
    btnZoomReset: document.getElementById('btnZoomReset'),
    zoomPercent: document.getElementById('zoomPercent'),
    btnToggleMdRaw: document.getElementById('btnToggleMdRaw'),
    btnCopyTextContent: document.getElementById('btnCopyTextContent'),
    btnPreviewDownload: document.getElementById('btnPreviewDownload'),
    // Header & Sidebar Clipboard / Activity triggers
    headerClipboardBtn: document.getElementById('headerClipboardBtn'),
    headerActivityBtn: document.getElementById('headerActivityBtn'),
    clipboardBadgeCount: document.getElementById('clipboardBadgeCount'),
    sidebarClipboardBtn: document.getElementById('sidebarClipboardBtn'),
    sidebarClipboardCount: document.getElementById('sidebarClipboardCount'),
    sidebarActivityBtn: document.getElementById('sidebarActivityBtn'),
    headerRemoteBtn: document.getElementById('headerRemoteBtn'),
    sidebarRemoteBtn: document.getElementById('sidebarRemoteBtn'),
    serverStatusDot: document.getElementById('serverStatusDot'),
    serverIpBadge: document.getElementById('serverIpBadge'),
    propLinkNote: document.getElementById('propLinkNote'),
    // Clipboard Modal & Elements
    clipboardModal: document.getElementById('clipboardModal'),
    clipComposerCard: document.getElementById('clipComposerCard'),
    clipTextInput: document.getElementById('clipTextInput'),
    clipMediaPreview: document.getElementById('clipMediaPreview'),
    clipImageThumb: document.getElementById('clipImageThumb'),
    clipMediaIcon: document.getElementById('clipMediaIcon'),
    clipMediaFileName: document.getElementById('clipMediaFileName'),
    clipMediaTypeBadge: document.getElementById('clipMediaTypeBadge'),
    clipMediaSizeBadge: document.getElementById('clipMediaSizeBadge'),
    clipMediaDimBadge: document.getElementById('clipMediaDimBadge'),
    clipMediaRemoveBtn: document.getElementById('clipMediaRemoveBtn'),
    clipSizeCounter: document.getElementById('clipSizeCounter'),
    clipLargeWarning: document.getElementById('clipLargeWarning'),
    btnClipSend: document.getElementById('btnClipSend'),
    btnClipPasteSys: document.getElementById('btnClipPasteSys'),
    btnClipCopyLatest: document.getElementById('btnClipCopyLatest'),
    btnClipClear: document.getElementById('btnClipClear'),
    clipHistoryList: document.getElementById('clipHistoryList'),
    clipHistoryEmpty: document.getElementById('clipHistoryEmpty'),
    clipHistoryCountPill: document.getElementById('clipHistoryCountPill'),
    clipHistorySearch: document.getElementById('clipHistorySearch'),
    btnClipRefresh: document.getElementById('btnClipRefresh'),
    btnClipClearAll: document.getElementById('btnClipClearAll'),
    // Large Clip Modal
    largeClipModal: document.getElementById('largeClipModal'),
    largeClipSize: document.getElementById('largeClipSize'),
    btnCancelLargeClip: document.getElementById('btnCancelLargeClip'),
    btnConfirmLargeClip: document.getElementById('btnConfirmLargeClip'),
    // Activity Modal & Elements
    activityModal: document.getElementById('activityModal'),
    activityList: document.getElementById('activityList'),
    activityEmpty: document.getElementById('activityEmpty'),
    btnActivityRefresh: document.getElementById('btnActivityRefresh'),
    btnActivityClear: document.getElementById('btnActivityClear'),
    viewViewport: document.getElementById('viewViewport')
  };

  // =========================================================================
  // Utility Functions
  // =========================================================================

  /**
   * Format bytes into human readable format (KB, MB, GB, etc.)
   */
  function formatBytes(bytes, decimals = 1) {
    if (bytes === undefined || bytes === null || isNaN(bytes)) return '0 B';
    if (bytes === 0) return '0 B';
    const k = 1024;
    const dm = decimals < 0 ? 0 : decimals;
    const sizes = ['B', 'KB', 'MB', 'GB', 'TB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return parseFloat((bytes / Math.pow(k, i)).toFixed(dm)) + ' ' + sizes[i];
  }

  /**
   * Format timestamp into friendly relative or absolute date
   */
  function formatDate(timestamp) {
    if (!timestamp) return '--';
    const date = new Date(timestamp);
    if (isNaN(date.getTime())) return '--';
    const now = new Date();
    const diffMs = now - date;
    const diffSec = Math.floor(diffMs / 1000);
    const diffMin = Math.floor(diffSec / 60);
    const diffHour = Math.floor(diffMin / 60);
    const diffDays = Math.floor(diffHour / 24);

    if (diffSec < 60) return 'Just now';
    if (diffMin < 60) return `${diffMin}m ago`;
    if (diffHour < 24) return `${diffHour}h ago`;
    if (diffDays === 1) return 'Yesterday';
    if (diffDays < 7) return `${diffDays}d ago`;

    // Format like: Nov 4, 2026 14:30
    return date.toLocaleDateString(undefined, {
      month: 'short',
      day: 'numeric',
      year: date.getFullYear() !== now.getFullYear() ? 'numeric' : undefined,
      hour: '2-digit',
      minute: '2-digit'
    });
  }

  /**
   * Get file extension from file name
   */
  function getExtension(filename) {
    if (!filename) return '';
    const lastDot = filename.lastIndexOf('.');
    if (lastDot === -1 || lastDot === 0) return '';
    return filename.substring(lastDot + 1).toLowerCase();
  }

  /**
   * Categorize file based on extension and mime type
   */
  const EXTENSIONS = {
    image: ['jpg', 'jpeg', 'png', 'gif', 'webp', 'svg', 'bmp', 'ico', 'avif', 'heic', 'heif'],
    // Before video: Android reports TypeScript's .ts as a video type.
    document: ['txt', 'log', 'md', 'markdown', 'json', 'xml', 'csv', 'tsv', 'yaml', 'yml', 'ini', 'conf', 'toml', 'properties',
      'srt', 'vtt', 'js', 'mjs', 'ts', 'jsx', 'tsx', 'html', 'htm', 'css', 'scss', 'py', 'java', 'kt', 'kts', 'gradle', 'c', 'cpp',
      'h', 'hpp', 'cs', 'go', 'rs', 'rb', 'swift', 'dart', 'lua', 'sh', 'bat', 'ps1', 'sql', 'php'],
    video: ['mp4', 'webm', 'mkv', 'mov', 'avi', 'm4v', '3gp'],
    audio: ['mp3', 'wav', 'ogg', 'm4a', 'aac', 'flac', 'opus', 'wma'],
    pdf: ['pdf'],
    archive: ['zip', 'rar', '7z', 'tar', 'gz', 'bz2', 'xz', 'tgz'],
    apk: ['apk']
  };
  const OFFICE_EXTENSIONS = ['doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx', 'odt', 'ods', 'odp', 'rtf', 'epub'];
  const CODE_EXTENSIONS = EXTENSIONS.document.filter(e => !['txt', 'log', 'md', 'markdown', 'csv', 'tsv', 'srt', 'vtt'].includes(e));

  function getCategory(file) {
    if (file.isDirectory) return 'folder';
    const ext = (file.extension || getExtension(file.name)).toLowerCase();
    for (const category of Object.keys(EXTENSIONS)) {
      if (EXTENSIONS[category].includes(ext)) return category;
    }
    const mime = (file.mime || '').toLowerCase();
    if (mime.startsWith('image/')) return 'image';
    if (mime.startsWith('video/')) return 'video';
    if (mime.startsWith('audio/')) return 'audio';
    if (mime.startsWith('text/')) return 'document';
    return 'other';
  }

  function matchesCategory(file, category) {
    const actual = getCategory(file);
    if (category !== 'document') return actual === category;
    return actual === 'document' || actual === 'pdf' || OFFICE_EXTENSIONS.includes((file.extension || '').toLowerCase());
  }

  /**
   * Copy text to this computer's clipboard. Browsers only offer navigator.clipboard on https or
   * localhost, and the phone is reached over plain http, so the older way is the usual one here.
   * Returns whether it worked.
   */
  async function copyText(text) {
    if (window.isSecureContext && navigator.clipboard) {
      try {
        await navigator.clipboard.writeText(text);
        return true;
      } catch (_) { /* Try the older way */ }
    }
    const focused = document.activeElement;
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.cssText = 'position:fixed;top:0;left:-9999px';
    document.body.appendChild(ta);
    ta.select();
    let ok = false;
    try { ok = document.execCommand('copy'); } catch (_) { /* Reported below */ }
    ta.remove();
    if (focused && focused.focus) focused.focus();
    return ok;
  }

  async function copyWithToast(text, message) {
    const ok = await copyText(text);
    showToast(ok ? message : 'Your browser blocked copying. Select the text and press Ctrl+C.', ok ? 'success' : 'error', 2500);
    return ok;
  }

  const sleep = (ms) => new Promise(resolve => setTimeout(resolve, ms));

  /**
   * Return appropriate SVG icon for a file object
   */
  function getFileIcon(file) {
    if (file.isDirectory) return ICONS.folder;
    const cat = getCategory(file);
    const ext = (file.extension || getExtension(file.name)).toLowerCase();

    if (cat === 'image') return ICONS.image;
    if (cat === 'video') return ICONS.video;
    if (cat === 'audio') return ICONS.audio;
    if (cat === 'pdf') return ICONS.pdf;
    if (cat === 'archive') return ICONS.archive;
    if (cat === 'apk') return ICONS.apk;
    if (CODE_EXTENSIONS.includes(ext)) {
      return ICONS.code;
    }
    if (cat === 'document') return ICONS.document;
    return ICONS.file;
  }

  /**
   * Escape HTML for safe rendering
   */
  function escapeHtml(text) {
    if (!text) return '';
    return String(text)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#039;');
  }

  /**
   * Toast notification display
   */
  function showToast(message, type = 'info', duration = 3500) {
    const toast = document.createElement('div');
    toast.className = `toast toast-${type}`;

    let iconSvg = ICONS.info;
    if (type === 'success') iconSvg = ICONS.check;
    if (type === 'error') iconSvg = ICONS.info;
    if (type === 'warning') iconSvg = ICONS.info;

    toast.innerHTML = `
      <div class="toast-icon">${iconSvg}</div>
      <div class="toast-content">${escapeHtml(message)}</div>
      <button class="toast-close" aria-label="Close notification">&times;</button>
    `;

    const closeBtn = toast.querySelector('.toast-close');
    const dismiss = () => {
      toast.classList.add('toast-hiding');
      setTimeout(() => toast.remove(), 200);
    };

    closeBtn.addEventListener('click', dismiss);
    dom.toastContainer.appendChild(toast);

    if (duration > 0) {
      setTimeout(dismiss, duration);
    }
  }

  // =========================================================================
  // API Client Module
  // =========================================================================
  const api = {
    /**
     * Build base request headers
     */
    getHeaders(contentType = 'application/json') {
      const headers = {};
      if (contentType) {
        headers['Content-Type'] = contentType;
      }
      return headers;
    },

    /**
     * Standard Fetch wrapper with error handling and 401 interception
     */
    async request(url, options = {}) {
      const headers = { ...this.getHeaders(options.contentType), ...(options.headers || {}) };
      delete options.contentType;

      try {
        const response = await fetch(url, { ...options, headers });

        // Handle 401 Unauthorized -> Prompt PIN
        if (response.status === 401) {
          state.pinRequired = true; // The share may have been restarted with a PIN
          state.isAuthenticated = false;
          updateAuthUi();
          openModal('pinModal');
          throw new Error('Authentication required');
        }

        if (!response.ok) {
          const body = await response.text();
          let message = body;
          try { message = JSON.parse(body).error || body; } catch (_) { /* Plain text */ }
          const error = new Error(message || `The phone answered with error ${response.status}`);
          error.status = response.status;
          throw error;
        }

        return response;
      } catch (err) {
        if (err.message !== 'Authentication required') {
          console.error(`API Error [${url}]:`, err);
        }
        throw err;
      }
    },

    /**
     * GET /api/info - Retrieve server status, drives, read-only mode, and PIN requirement
     */
    async getInfo() {
      try {
        const res = await this.request('/api/info');
        if (res.ok) {
          const data = await res.json();
          state.serverInfo = data;

          if (data.rootPath) {
            state.rootPath = data.rootPath;
          } else if (data.currentPath) {
            state.rootPath = data.currentPath;
          }

          syncPermissions(data);

          if (data.pinRequired !== undefined) {
            state.pinRequired = !!data.pinRequired;
          }
          if (data.authenticated !== undefined) {
            state.isAuthenticated = !!data.authenticated;
          }

          updateServerUi(data);
          updateAuthUi();
          return data;
        }
      } catch (e) {
        // Fallback default state if /api/info is unavailable
        console.warn('Could not fetch /api/info, using defaults', e);
      }
      return null;
    },

    /**
     * POST /api/auth - Sign in with the PIN. The phone answers with a session cookie, which the
     * browser then sends by itself, also for pictures, videos and downloads.
     * Returns null, or { error, retryAfter } if it did not work.
     */
    async auth(pin) {
      let answer = {};
      try {
        const res = await fetch('/api/auth', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ pin })
        });
        answer = await res.json().catch(() => ({}));
        if (!res.ok) return { error: answer.error || 'Wrong PIN. Please try again.', retryAfter: answer.retryAfter || 0 };
      } catch (e) {
        return { error: 'Could not reach the phone', retryAfter: 0 };
      }
      state.isAuthenticated = true;
      closeModal('pinModal');
      showToast('Access unlocked successfully', 'success');
      updateAuthUi();
      await this.getInfo();
      loadDirectory(folderFromAddress() || state.currentPath || state.rootPath || '/');
      syncNow();
      return null;
    },

    /**
     * GET /api/ls?path=... - List directory contents
     */
    async list(path) {
      const res = await this.request(`/api/ls?path=${encodeURIComponent(path)}`);
      if (!res.ok) {
        const errText = await res.text();
        throw new Error(errText || 'Failed to list directory');
      }
      const data = await res.json();
      return data;
    },

    /**
     * POST /api/mkdir - Create a new directory
     */
    async mkdir(parentPath, folderName) {
      const cleanName = folderName.trim();
      const res = await this.request('/api/mkdir', {
        method: 'POST',
        body: JSON.stringify({
          path: parentPath,
          name: cleanName
        })
      });
      if (!res.ok) {
        const err = await res.text();
        throw new Error(err || 'Failed to create folder');
      }
      return true;
    },

    /**
     * POST /api/rename - Rename file or folder
     */
    async rename(oldPath, newName) {
      const cleanName = newName.trim();
      const res = await this.request('/api/rename', {
        method: 'POST',
        body: JSON.stringify({
          path: oldPath,
          newName: cleanName
        })
      });
      if (!res.ok) {
        const err = await res.text();
        throw new Error(err || 'Failed to rename item');
      }
      return true;
    },

    /**
     * DELETE /api/delete - Delete single or multiple items
     */
    async delete(paths) {
      const errors = [];
      for (const p of paths) {
        try {
          await this.request(`/api/delete?path=${encodeURIComponent(p)}`, { method: 'DELETE' });
        } catch (e) {
          errors.push(e.message);
        }
      }
      if (errors.length > 0) {
        throw new Error(paths.length === 1 ? errors[0] : `${errors.length} of ${paths.length} items: ${errors[0]}`);
      }
      return true;
    },

    /**
     * Get download URL for a file
     */
    getDownloadUrl(filePath) {
      return this.fileUrl({ path: filePath }, 'download');
    },

    /**
     * Address of a file, also for one inside a ZIP. "preview" streams, so media starts at once
     * and only the parts being played are transferred.
     */
    fileUrl(file, use = 'preview') {
      if (file.url) return file.url;
      let url;
      if (file.archive) {
        url = `/api/archive/file?path=${encodeURIComponent(file.archive)}&entry=${encodeURIComponent(file.entry)}`;
        if (use === 'download') url += '&download=1';
      } else {
        url = `/api/${use}?path=${encodeURIComponent(file.path)}`;
        if (use === 'thumb') url += `&v=${file.modified}-${file.size}`;
      }
      return url;
    },

    /**
     * Get ZIP download URL for directory or batch files
     */
    getZipUrl(path, paths = null) {
      let url = `/api/zip?path=${encodeURIComponent(path)}`;
      if (paths && paths.length > 0) {
        url = `/api/zip?paths=${encodeURIComponent(JSON.stringify(paths))}`;
      }
      return url;
    },

    /**
     * Read part of a file, so that opening a huge log does not load all of it
     */
    async fetchBytes(file, start, count) {
      const res = await this.request(this.fileUrl(file), {
        contentType: null,
        headers: { Range: `bytes=${start}-${start + count - 1}` }
      });
      return new Uint8Array(await res.arrayBuffer());
    },

    // ---- ZIP archives ----
    async listArchive(path, folder) {
      const res = await this.request(`/api/archive?path=${encodeURIComponent(path)}&folder=${encodeURIComponent(folder)}`);
      return (await res.json()).items;
    },
    async startJob(url, body) {
      const res = await this.request(url, { method: 'POST', body: JSON.stringify(body) });
      return (await res.json()).job;
    },
    async getJob(id) {
      return (await this.request(`/api/job?id=${encodeURIComponent(id)}`)).json();
    },
    async cancelJob(id) {
      await this.request(`/api/job?id=${encodeURIComponent(id)}`, { method: 'DELETE' });
    },

    /**
     * GET /api/clipboard - Retrieve shared clipboard history
     */
    async getClipboard() {
      const res = await this.request('/api/clipboard');
      return { items: await res.json(), etag: res.headers.get('ETag') };
    },

    /**
     * POST /api/clipboard - Share text, URL, image, or file to device clipboard
     */
    async sendClipboard(item) {
      const res = await this.request('/api/clipboard', { method: 'POST', body: JSON.stringify(item) });
      return res.json();
    },

    /**
     * DELETE /api/clipboard - Delete a clip or clear all history
     */
    async deleteClipboard(id = null, clearAll = false) {
      const url = clearAll ? '/api/clipboard?all=true' : `/api/clipboard?id=${encodeURIComponent(id)}`;
      const res = await this.request(url, { method: 'DELETE' });
      return res.json();
    },

    /**
     * GET /api/activity - Retrieve action logs
     */
    async getActivity() {
      return (await this.request('/api/activity')).json();
    },

    async clearActivity() {
      await this.request('/api/activity', { method: 'DELETE' });
    }
  };


  // =========================================================================
  // UI Update Helpers & Permission Synchronization
  // =========================================================================

  /**
   * Determine isReadOnly reliably from various API formats
   */
  function syncPermissions(data) {
    if (!data) return;
    if (data.canWrite !== undefined && data.canWrite !== null) {
      state.isReadOnly = !data.canWrite;
    } else if (data.isReadOnly !== undefined && data.isReadOnly !== null) {
      state.isReadOnly = !!data.isReadOnly;
    } else if (data.readOnly !== undefined && data.readOnly !== null) {
      state.isReadOnly = !!data.readOnly;
    } else if (typeof data.accessMode === 'string' && data.accessMode.trim()) {
      const mode = data.accessMode.toUpperCase();
      state.isReadOnly = mode.includes('RO') || mode.includes('READ');
    }
  }

  function updateServerUi(info) {
    const currentInfo = info || state.serverInfo;

    // Device Name
    if (currentInfo && currentInfo.deviceName) {
      dom.serverDeviceName.textContent = currentInfo.deviceName;
      document.getElementById('serverVersionBadge').textContent = 'v' + currentInfo.version;
    }

    const hasRemote = !!(currentInfo && currentInfo.remoteAvailable);
    dom.headerRemoteBtn.classList.toggle('hidden', !hasRemote);
    dom.sidebarRemoteBtn.classList.toggle('hidden', !hasRemote);

    // Storage info
    if (currentInfo && currentInfo.storage) {
      const total = currentInfo.storage.total || 0;
      const free = currentInfo.storage.free || 0;
      const used = total - free;
      const percent = total > 0 ? Math.min(100, Math.round((used / total) * 100)) : 0;

      dom.internalDriveBar.style.width = `${percent}%`;
      dom.internalDriveText.textContent = `${formatBytes(free)} free of ${formatBytes(total)}`;
    }

    // Access Mode badge & write action groups
    const writeElements = document.querySelectorAll('.write-action-group');
    if (state.isReadOnly) {
      dom.accessBadge.className = 'badge badge-access badge-ro';
      const label = dom.accessBadge.querySelector('.badge-label');
      if (label) label.textContent = 'Read-Only';
      dom.accessBadge.title = 'Access Mode: Read-Only (Write actions disabled)';
      if (dom.statusPermissionBadge) dom.statusPermissionBadge.textContent = 'Read-Only';

      // Disable write action buttons
      writeElements.forEach(el => {
        el.classList.add('disabled');
        el.setAttribute('aria-disabled', 'true');
        if (el.tagName === 'BUTTON') {
          el.disabled = true;
        }
        el.querySelectorAll('button').forEach(btn => {
          btn.disabled = true;
          btn.classList.add('disabled');
          btn.setAttribute('aria-disabled', 'true');
        });
      });
    } else {
      dom.accessBadge.className = 'badge badge-access badge-full';
      const label = dom.accessBadge.querySelector('.badge-label');
      if (label) label.textContent = 'Full Access';
      dom.accessBadge.title = 'Access Mode: Full Read/Write Access';
      if (dom.statusPermissionBadge) dom.statusPermissionBadge.textContent = 'Full Access';

      // Enable write action buttons
      writeElements.forEach(el => {
        el.classList.remove('disabled');
        el.removeAttribute('aria-disabled');
        if (el.tagName === 'BUTTON') {
          el.disabled = false;
        }
        el.querySelectorAll('button').forEach(btn => {
          btn.disabled = false;
          btn.classList.remove('disabled');
          btn.removeAttribute('aria-disabled');
        });
      });
    }
  }

  function updateAuthUi() {
    // Without a PIN there is nothing to lock or unlock.
    dom.authBadge.classList.toggle('hidden', !state.pinRequired);
    if (!state.pinRequired || state.isAuthenticated) {
      dom.authBadge.classList.remove('locked');
      dom.authBadgeText.textContent = 'Unlocked';
      dom.authBadge.title = 'PIN Authentication: Unlocked';
    } else {
      dom.authBadge.classList.add('locked');
      dom.authBadgeText.textContent = 'Locked';
      dom.authBadge.title = 'PIN Authentication: Locked (Click to enter PIN)';
    }
  }

  function setTheme(theme) {
    state.theme = theme;
    localStorage.setItem('hrm_theme', theme);
    if (theme === 'light') {
      dom.body.classList.remove('theme-dark');
      dom.body.classList.add('theme-light');
      dom.iconSun.classList.add('hidden');
      dom.iconMoon.classList.remove('hidden');
    } else {
      dom.body.classList.remove('theme-light');
      dom.body.classList.add('theme-dark');
      dom.iconSun.classList.remove('hidden');
      dom.iconMoon.classList.add('hidden');
    }
  }

  function setViewMode(mode) {
    state.viewMode = mode;
    localStorage.setItem('hrm_view_mode', mode);
    if (mode === 'grid') {
      dom.viewGridBtn.classList.add('active');
      dom.viewListBtn.classList.remove('active');
      dom.listViewContainer.classList.add('hidden');
      dom.gridViewContainer.classList.remove('hidden');
    } else {
      dom.viewListBtn.classList.add('active');
      dom.viewGridBtn.classList.remove('active');
      dom.listViewContainer.classList.remove('hidden');
      dom.gridViewContainer.classList.add('hidden');
    }
  }

  // =========================================================================
  // Directory Loader & Navigation
  // =========================================================================

  /**
   * Load directory items from server and update UI
   */
  async function loadDirectory(path, { fromHistory = false } = {}) {
    const token = ++state.loadToken;
    if (path !== state.currentPath && state.searchQuery) {
      // A filter typed for one folder would make the next one look empty.
      state.searchQuery = '';
      dom.searchInput.value = '';
      dom.searchClearBtn.classList.add('hidden');
    }
    showLoading(true);
    state.selectedFiles.clear();
    updateSelectionBar();
    hideErrorState();

    try {
      const data = await api.list(path);
      if (token !== state.loadToken) return; // Another folder was opened meanwhile

      // Normalize response
      state.currentPath = data.absolutePath || data.path || path;
      if (data.isRoot || (state.rootPath && state.currentPath === state.rootPath)) {
        state.parentPath = null;
      } else if (data.parent !== undefined && data.parent !== null) {
        state.parentPath = data.parent;
      } else {
        state.parentPath = getParentDirectory(state.currentPath);
      }

      syncPermissions(data);
      updateServerUi(state.serverInfo);

      let rawFiles = [];
      if (Array.isArray(data.files)) {
        rawFiles = data.files;
      } else if (Array.isArray(data.items)) {
        rawFiles = data.items;
      } else if (Array.isArray(data)) {
        rawFiles = data;
      }

      // Normalize items with fully-resolved absolute paths
      state.files = rawFiles.map(item => {
        const isDir = Boolean(item.isDirectory || item.isDir || item.type === 'directory' || item.type === 'dir');
        const itemName = item.name || item.filename || '';
        const itemPath = (item.path && item.path.startsWith('/'))
          ? item.path
          : (state.currentPath.endsWith('/') ? `${state.currentPath}${itemName}` : `${state.currentPath}/${itemName}`);
        return {
          name: itemName,
          path: itemPath,
          isDirectory: isDir,
          size: isDir ? (item.size || 0) : Number(item.size || 0),
          modified: item.modified || item.mtime || item.lastModified || 0,
          mime: item.mime || item.mimeType || '',
          extension: item.extension || getExtension(itemName),
          itemCount: item.itemCount || 0
        };
      });

      // Give every folder its own address, so the browser's Back button and bookmarks work.
      const hash = '#' + state.currentPath.split('/').map(encodeURIComponent).join('/');
      if (hash !== window.location.hash) {
        history[fromHistory || !window.location.hash ? 'replaceState' : 'pushState'](null, '', hash);
      }

      renderBreadcrumbs();
      renderSidebarActive();
      applyFilterAndSort();

    } catch (err) {
      if (token !== state.loadToken) return;
      if (err.message !== 'Authentication required') {
        showToast(`Failed to open folder: ${err.message}`, 'error');
        showErrorState(err.message, path);
      }
    } finally {
      if (token === state.loadToken) showLoading(false);
    }
  }

  function getParentDirectory(path) {
    if (!path) return null;
    const clean = path.replace(/\/+$/, '');
    const rootClean = state.rootPath ? state.rootPath.replace(/\/+$/, '') : '';
    if (!clean || clean === '/' || (rootClean && clean === rootClean)) {
      return null;
    }
    const idx = clean.lastIndexOf('/');
    if (idx <= 0) return '/';
    const parent = clean.substring(0, idx);
    if (rootClean && clean.startsWith(rootClean) && parent.length < rootClean.length) {
      return rootClean;
    }
    return parent;
  }

  function showLoading(show) {
    if (show) {
      dom.loadingState.classList.remove('hidden');
      dom.emptyState.classList.add('hidden');
      hideErrorState();
      dom.fileTableBody.innerHTML = '';
      dom.gridViewContainer.innerHTML = '';
    } else {
      dom.loadingState.classList.add('hidden');
    }
  }

  function showErrorState(message, retryPath) {
    dom.loadingState.classList.add('hidden');
    dom.emptyState.classList.add('hidden');
    dom.listViewContainer.classList.add('hidden');
    dom.gridViewContainer.classList.add('hidden');

    let errorContainer = document.getElementById('errorState');
    if (!errorContainer) {
      errorContainer = document.createElement('div');
      errorContainer.id = 'errorState';
      errorContainer.className = 'state-container';
      const viewport = dom.viewViewport || document.getElementById('viewViewport') || dom.listViewContainer.parentElement;
      viewport.appendChild(errorContainer);
    }
    errorContainer.classList.remove('hidden');
    errorContainer.innerHTML = `
      <div class="state-icon color-rose">
        <svg class="svg-icon" viewBox="0 0 24 24" style="width:3rem;height:3rem;"><circle cx="12" cy="12" r="10" stroke="currentColor" stroke-width="2"/><path d="M12 8v4m0 4h.01" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
      </div>
      <h3 class="state-title" style="margin-top:1rem;">Failed to Load Directory</h3>
      <p class="state-desc" style="max-width:460px;margin:0.5rem auto 1.5rem auto;color:var(--text-muted);">${escapeHtml(message || 'An error occurred while loading this folder.')}</p>
      <div style="display:flex;gap:0.75rem;justify-content:center;flex-wrap:wrap;">
        <button id="btnRetryLoad" class="btn btn-primary">
          <svg class="svg-icon" viewBox="0 0 24 24" style="width:1.1rem;height:1.1rem;"><path d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>
          <span>Retry</span>
        </button>
        ${state.rootPath && state.currentPath !== state.rootPath ? `
          <button id="btnGoHomeFromError" class="btn btn-secondary">
            <span>Go to Home</span>
          </button>
        ` : ''}
      </div>
    `;

    const retryBtn = errorContainer.querySelector('#btnRetryLoad');
    if (retryBtn) {
      retryBtn.addEventListener('click', () => {
        errorContainer.classList.add('hidden');
        loadDirectory(retryPath);
      });
    }

    const homeBtn = errorContainer.querySelector('#btnGoHomeFromError');
    if (homeBtn) {
      homeBtn.addEventListener('click', () => {
        errorContainer.classList.add('hidden');
        loadDirectory(state.rootPath || '/');
      });
    }
  }

  function hideErrorState() {
    const errorContainer = document.getElementById('errorState');
    if (errorContainer) {
      errorContainer.classList.add('hidden');
    }
  }

  /**
   * Render interactive breadcrumbs bar
   */
  function renderBreadcrumbs() {
    dom.breadcrumbList.innerHTML = '';

    const rootPath = state.rootPath ? state.rootPath.replace(/\/+$/, '') : '';
    const currentPath = state.currentPath ? state.currentPath.replace(/\/+$/, '') : '';

    const homeSvg = `<svg class="svg-icon breadcrumb-icon" viewBox="0 0 24 24" style="width:1rem;height:1rem;margin-right:0.35rem;vertical-align:text-bottom;"><path d="M3 12l2-2m0 0l7-7 7 7M5 10v10a1 1 0 001 1h3m10-11l2 2m-2-2v10a1 1 0 01-1 1h-3m-6 0a1 1 0 001-1v-4a1 1 0 011-1h2a1 1 0 011 1v4a1 1 0 001 1m-6 0h6" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>`;

    const isUnderRoot = rootPath && (currentPath === rootPath || currentPath.startsWith(rootPath + '/'));

    if (isUnderRoot) {
      const isAtRoot = currentPath === rootPath;
      const rootLi = document.createElement('li');
      rootLi.className = 'breadcrumb-item' + (isAtRoot ? ' active' : '');
      rootLi.innerHTML = `<a href="#" data-path="${escapeHtml(state.rootPath || '/')}">${homeSvg}<span>Home</span></a>`;
      rootLi.querySelector('a').addEventListener('click', (e) => {
        e.preventDefault();
        loadDirectory(state.rootPath || '/');
      });
      dom.breadcrumbList.appendChild(rootLi);

      const relativePart = currentPath.slice(rootPath.length).replace(/^\/+/, '');
      if (relativePart) {
        const segments = relativePart.split('/').filter(Boolean);
        let accumulatedPath = rootPath;

        segments.forEach((seg, index) => {
          accumulatedPath += '/' + seg;
          const isLast = index === segments.length - 1;
          const li = document.createElement('li');
          li.className = 'breadcrumb-item' + (isLast ? ' active' : '');

          const targetPath = accumulatedPath;
          li.innerHTML = `<a href="#" data-path="${escapeHtml(targetPath)}">${escapeHtml(seg)}</a>`;
          li.querySelector('a').addEventListener('click', (e) => {
            e.preventDefault();
            loadDirectory(targetPath);
          });
          dom.breadcrumbList.appendChild(li);
        });
      }
    } else {
      const segments = currentPath.split('/').filter(Boolean);
      const isAtRoot = segments.length === 0;

      const rootLi = document.createElement('li');
      rootLi.className = 'breadcrumb-item' + (isAtRoot ? ' active' : '');
      rootLi.innerHTML = `<a href="#" data-path="/">${homeSvg}<span>Root</span></a>`;
      rootLi.querySelector('a').addEventListener('click', (e) => {
        e.preventDefault();
        loadDirectory('/');
      });
      dom.breadcrumbList.appendChild(rootLi);

      let accumulatedPath = '';
      segments.forEach((seg, index) => {
        accumulatedPath += '/' + seg;
        const isLast = index === segments.length - 1;
        const li = document.createElement('li');
        li.className = 'breadcrumb-item' + (isLast ? ' active' : '');

        let displayLabel = seg;
        if (accumulatedPath === '/storage/emulated/0') displayLabel = 'Internal Storage';

        const targetPath = accumulatedPath;
        li.innerHTML = `<a href="#" data-path="${escapeHtml(targetPath)}">${escapeHtml(displayLabel)}</a>`;
        li.querySelector('a').addEventListener('click', (e) => {
          e.preventDefault();
          loadDirectory(targetPath);
        });
        dom.breadcrumbList.appendChild(li);
      });
    }

    // Scroll breadcrumbs to end
    const container = document.getElementById('breadcrumbBar');
    if (container) {
      container.scrollLeft = container.scrollWidth;
    }

    // Up button status
    if (state.parentPath && state.currentPath !== state.rootPath && state.currentPath !== '/') {
      dom.goUpBtn.removeAttribute('disabled');
      dom.goUpBtn.classList.remove('disabled');
    } else {
      dom.goUpBtn.setAttribute('disabled', 'true');
      dom.goUpBtn.classList.add('disabled');
    }
  }

  /**
   * Highlight active sidebar item
   */
  function renderSidebarActive() {
    const items = dom.sidebar.querySelectorAll('.nav-item');
    items.forEach(el => {
      const itemPath = el.getAttribute('data-path');
      if (itemPath && (itemPath === state.currentPath || (itemPath === state.rootPath && state.currentPath === state.rootPath))) {
        el.classList.add('active');
      } else {
        el.classList.remove('active');
      }
    });
  }

  // =========================================================================
  // Filtering & Sorting
  // =========================================================================

  function applyFilterAndSort() {
    let result = state.files.filter(file => state.showHidden || !file.name.startsWith('.'));

    // Category filter
    if (state.categoryFilter && state.categoryFilter !== 'all') {
      result = result.filter(file => {
        return !file.isDirectory && matchesCategory(file, state.categoryFilter);
      });
    }

    // Instant client-side search query
    if (state.searchQuery.trim()) {
      const q = state.searchQuery.toLowerCase();
      result = result.filter(file => file.name.toLowerCase().includes(q));
    }

    // Sorting: Always keep directories at top
    result.sort((a, b) => {
      if (a.isDirectory && !b.isDirectory) return -1;
      if (!a.isDirectory && b.isDirectory) return 1;

      let comp = 0;
      switch (state.sortColumn) {
        case 'size':
          comp = a.size - b.size;
          break;
        case 'date':
          comp = a.modified - b.modified;
          break;
        case 'type':
          const extA = a.extension || '';
          const extB = b.extension || '';
          comp = extA.localeCompare(extB);
          break;
        case 'name':
        default:
          comp = a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' });
          break;
      }
      return state.sortDirection === 'desc' ? -comp : comp;
    });

    state.filteredFiles = result;
    renderFileViews();
    updateStatusBar();
  }

  // =========================================================================
  // Views Rendering (Table & Grid)
  // =========================================================================

  function renderFileViews() {
    hideErrorState();
    const files = state.filteredFiles;

    // Handle Empty State
    if (files.length === 0) {
      dom.emptyState.classList.remove('hidden');
      let actionsEl = dom.emptyState.querySelector('.state-actions');
      if (!actionsEl) {
        actionsEl = document.createElement('div');
        actionsEl.className = 'state-actions write-action-group';
        dom.emptyState.appendChild(actionsEl);
      }

      if (state.searchQuery.trim() || state.categoryFilter !== 'all') {
        dom.emptyStateTitle.textContent = 'No Matching Results';
        dom.emptyStateDesc.textContent = 'No items found matching filter criteria.';
        actionsEl.classList.add('hidden');
      } else {
        dom.emptyStateTitle.textContent = 'This folder is empty';
        dom.emptyStateDesc.textContent = 'No files or folders found here.';

        if (state.isReadOnly) {
          actionsEl.classList.add('hidden');
        } else {
          actionsEl.classList.remove('hidden');
          actionsEl.innerHTML = `
            <button id="emptyUploadBtn" class="btn btn-primary" title="Upload files to this folder">
              <svg class="svg-icon" viewBox="0 0 24 24" style="width:1.1rem;height:1.1rem;margin-right:0.35rem;"><path d="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-8l-4-4m0 0L8 8m4-4v12" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>
              <span>+ Upload Files</span>
            </button>
            <button id="emptyNewFolderBtn" class="btn btn-secondary" title="Create a new folder here">
              <svg class="svg-icon" viewBox="0 0 24 24" style="width:1.1rem;height:1.1rem;margin-right:0.35rem;"><path d="M9 13h6m-3-3v6m-7 4h14a2 2 0 002-2V9a2 2 0 00-2-2h-6l-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
              <span>+ New Folder</span>
            </button>
          `;
          const upBtn = actionsEl.querySelector('#emptyUploadBtn');
          if (upBtn) upBtn.addEventListener('click', () => dom.fileInput && dom.fileInput.click());
          const newFoldBtn = actionsEl.querySelector('#emptyNewFolderBtn');
          if (newFoldBtn) newFoldBtn.addEventListener('click', () => promptNewFolder());
        }
      }
      dom.fileTableBody.innerHTML = '';
      dom.gridViewContainer.innerHTML = '';
      dom.masterCheckbox.checked = false;
      return;
    }

    dom.emptyState.classList.add('hidden');
    setViewMode(state.viewMode);

    // Only build the view that is on screen; folders can hold thousands of files.
    dom.fileTableBody.innerHTML = '';
    dom.gridViewContainer.innerHTML = '';
    if (state.viewMode === 'grid') renderGrid(files);
    else renderTable(files);
    updateMasterCheckbox();
  }

  function renderTable(files) {
    const tableFrag = document.createDocumentFragment();

    files.forEach(file => {
      const isSelected = state.selectedFiles.has(file.path);
      const tr = document.createElement('tr');
      tr.className = isSelected ? 'selected' : '';
      tr.setAttribute('data-path', file.path);
      tr.draggable = canDragOut;

      const ext = file.isDirectory ? 'DIR' : (file.extension || 'FILE').toUpperCase();

      tr.innerHTML = `
        <td class="col-checkbox" onclick="event.stopPropagation()">
          <input type="checkbox" class="row-checkbox" ${isSelected ? 'checked' : ''} data-path="${escapeHtml(file.path)}">
        </td>
        <td class="col-name">
          <div class="file-name-cell">
            ${getFileIcon(file)}
            <span class="file-name-text" title="${escapeHtml(file.name)}">${escapeHtml(file.name)}</span>
          </div>
        </td>
        <td class="col-size">${file.isDirectory ? '--' : formatBytes(file.size)}</td>
        <td class="col-date">${formatDate(file.modified)}</td>
        <td class="col-type"><span class="type-badge">${escapeHtml(ext)}</span></td>
        <td class="col-actions" onclick="event.stopPropagation()">
          <div class="row-actions">
            ${file.isDirectory ? `
              <button class="btn-icon btn-sm action-btn-zip" title="Download folder as ZIP">
                ${ICONS.download}
              </button>
            ` : `
              <button class="btn-icon btn-sm action-btn-download" title="Download file">
                ${ICONS.download}
              </button>
            `}
            <button class="btn-icon btn-sm action-btn-rename write-action-group ${state.isReadOnly ? 'disabled' : ''}" title="Rename">
              ${ICONS.edit}
            </button>
            <button class="btn-icon btn-sm action-btn-props" title="Properties">
              ${ICONS.info}
            </button>
            <button class="btn-icon btn-sm action-btn-delete write-action-group ${state.isReadOnly ? 'disabled' : ''}" title="Delete">
              ${ICONS.trash}
            </button>
          </div>
        </td>
      `;

      // Row Click / Double-Click
      tr.addEventListener('click', (e) => {
        if (e.target.closest('.col-checkbox') || e.target.closest('.col-actions')) return;
        if (e.ctrlKey || e.metaKey) {
          toggleSelectFile(file.path);
        } else {
          handleFileOpen(file);
        }
      });

      // Row Checkbox
      const chk = tr.querySelector('.row-checkbox');
      chk.addEventListener('change', () => toggleSelectFile(file.path));

      // Row Action Buttons
      const btnDownload = tr.querySelector('.action-btn-download');
      if (btnDownload) {
        btnDownload.addEventListener('click', () => triggerDownload(file.path));
      }

      const btnZip = tr.querySelector('.action-btn-zip');
      if (btnZip) {
        btnZip.addEventListener('click', () => triggerDownloadZip(file.path));
      }

      const btnRename = tr.querySelector('.action-btn-rename');
      if (btnRename) {
        btnRename.addEventListener('click', () => promptRename(file));
      }

      const btnProps = tr.querySelector('.action-btn-props');
      if (btnProps) {
        btnProps.addEventListener('click', () => openPropertiesModal(file));
      }

      const btnDelete = tr.querySelector('.action-btn-delete');
      if (btnDelete) {
        btnDelete.addEventListener('click', () => promptDelete([file]));
      }

      tableFrag.appendChild(tr);
    });
    dom.fileTableBody.appendChild(tableFrag);
  }

  function renderGrid(files) {
    const gridFrag = document.createDocumentFragment();

    files.forEach(file => {
      const isSelected = state.selectedFiles.has(file.path);
      const card = document.createElement('div');
      card.className = `grid-card ${isSelected ? 'selected' : ''}`;
      card.setAttribute('data-path', file.path);
      card.draggable = canDragOut;

      // The phone makes small thumbnails, so a folder of photos does not load every original.
      const cat = getCategory(file);
      const hasThumb = cat === 'image' || cat === 'video';
      const thumbUrl = api.fileUrl(file, (file.extension || '').toLowerCase() === 'svg' ? 'preview' : 'thumb');
      const thumbContent = hasThumb
        ? `<img src="${thumbUrl}" loading="lazy" decoding="async" draggable="false" class="grid-thumbnail-img" alt="">${cat === 'video' ? '<span class="grid-play-badge">&#9654;</span>' : ''}`
        : getFileIcon(file);

      card.innerHTML = `
        <div class="grid-card-checkbox" onclick="event.stopPropagation()">
          <input type="checkbox" class="grid-checkbox" ${isSelected ? 'checked' : ''} data-path="${escapeHtml(file.path)}">
        </div>
        <button class="btn-icon btn-sm grid-card-menu-btn" title="More options" onclick="event.stopPropagation()">
          ${ICONS.more}
        </button>
        <div class="grid-thumb-wrapper">
          ${thumbContent}
        </div>
        <div class="grid-card-name" title="${escapeHtml(file.name)}">${escapeHtml(file.name)}</div>
        <div class="grid-card-meta">${file.isDirectory ? 'Folder' : formatBytes(file.size)}</div>
      `;

      const thumb = card.querySelector('.grid-thumbnail-img');
      if (thumb) {
        thumb.addEventListener('error', () => { thumb.parentElement.innerHTML = getFileIcon(file); });
      }

      // Card click
      card.addEventListener('click', (e) => {
        if (e.target.closest('.grid-card-checkbox') || e.target.closest('.grid-card-menu-btn')) return;
        if (e.ctrlKey || e.metaKey) {
          toggleSelectFile(file.path);
        } else {
          handleFileOpen(file);
        }
      });

      // Card checkbox
      const chk = card.querySelector('.grid-checkbox');
      chk.addEventListener('change', () => toggleSelectFile(file.path));

      // Card Menu Button
      const menuBtn = card.querySelector('.grid-card-menu-btn');
      menuBtn.addEventListener('click', () => openPropertiesModal(file));

      gridFrag.appendChild(card);
    });
    dom.gridViewContainer.appendChild(gridFrag);
  }

  function handleFileOpen(file) {
    if (file.isDirectory) {
      loadDirectory(file.path);
    } else if ((file.extension || '').toLowerCase() === 'zip') {
      openArchive(file);
    } else {
      openPreviewModal(file, { list: state.filteredFiles.filter(f => !f.isDirectory && getExtension(f.name) !== 'zip') });
    }
  }

  // =========================================================================
  // ZIP Archives: look inside, play, extract and create, all on the phone
  // =========================================================================

  async function openArchive(file, folder = '') {
    const sameArchive = state.archive && state.archive.file.path === file.path && state.activeModal === 'archiveModal';
    state.archive = { file, folder, items: [] };
    dom.archiveTitle.textContent = file.name;
    dom.archiveSubtitle.textContent = `${formatBytes(file.size)} ZIP archive`;
    dom.archiveList.innerHTML = '<div class="spinner"></div>';
    dom.btnArchiveExtract.disabled = true;
    dom.btnArchiveExtractLabel.textContent = folder ? 'Extract this folder' : 'Extract all';
    renderArchivePath();
    if (!sameArchive) openModal('archiveModal');

    const current = state.archive;
    try {
      current.items = await api.listArchive(file.path, folder);
      if (state.archive !== current) return;
      renderArchiveItems();
      dom.btnArchiveExtract.disabled = state.isReadOnly || current.items.length === 0;
    } catch (e) {
      if (state.archive !== current) return;
      dom.archiveList.innerHTML = `<p class="archive-message">${escapeHtml(e.message)}</p>`;
    }
  }

  function renderArchivePath() {
    const { file, folder } = state.archive;
    const parts = folder ? folder.split('/') : [];
    dom.archivePath.innerHTML = '';
    [file.name, ...parts].forEach((name, i) => {
      if (i > 0) dom.archivePath.append(' / ');
      const link = document.createElement('button');
      link.type = 'button';
      link.textContent = name;
      link.disabled = i === parts.length;
      link.addEventListener('click', () => openArchive(file, parts.slice(0, i).join('/')));
      dom.archivePath.appendChild(link);
    });
  }

  function renderArchiveItems() {
    const { file, items } = state.archive;
    dom.archiveList.innerHTML = items.length ? '' : '<p class="archive-message">This folder is empty.</p>';
    const entries = items.map(item => ({
      ...item,
      extension: item.isDirectory ? '' : getExtension(item.name),
      mime: item.mime || '',
      archive: file.path,
      entry: item.path
    }));
    const viewable = entries.filter(e => !e.isDirectory);

    entries.forEach(entry => {
      const row = document.createElement('div');
      row.className = 'archive-row';
      row.innerHTML = `
        <button type="button" class="archive-open" title="${entry.isDirectory ? 'Open folder' : 'View without extracting'}">
          ${getFileIcon(entry)}
          <span class="archive-name">${escapeHtml(entry.name)}</span>
          <span class="archive-size">${entry.isDirectory ? `${entry.itemCount} item${entry.itemCount === 1 ? '' : 's'}` : formatBytes(entry.size)}</span>
        </button>
        ${entry.isDirectory ? '' : `<button type="button" class="btn-icon btn-sm archive-download" title="Download to this computer">${ICONS.download}</button>`}
        ${state.isReadOnly ? '' : '<button type="button" class="btn btn-sm btn-secondary archive-extract" title="Extract next to the ZIP on the phone">Extract</button>'}
      `;
      row.querySelector('.archive-open').addEventListener('click', () => {
        if (entry.isDirectory) openArchive(file, entry.entry);
        else openPreviewModal(entry, { list: viewable, stack: true });
      });
      const download = row.querySelector('.archive-download');
      if (download) download.addEventListener('click', () => triggerDownload(entry));
      const extract = row.querySelector('.archive-extract');
      if (extract) extract.addEventListener('click', () => extractFromArchive([entry.entry]));
      dom.archiveList.appendChild(row);
    });
  }

  async function extractFromArchive(entries) {
    const { file } = state.archive;
    const what = entries ? entries[0].split('/').pop() : file.name;
    const done = await runJob(`Extracting ${what}`, () => api.startJob('/api/extract', { path: file.path, entries: entries || undefined }),
      name => `Extracted to "${name}"`);
    if (done && !entries) closeModal('archiveModal');
  }

  function promptCompress(files) {
    const only = files.length === 1 ? files[0] : null;
    const folderName = state.currentPath === state.rootPath ? 'archive' : state.currentPath.split('/').pop();
    dom.compressNameInput.value = only ? (only.isDirectory ? only.name : only.name.replace(/\.[^.]+$/, '')) : folderName;
    dom.compressSummary.textContent = only ? only.name : `${files.length} selected items`;
    dom.btnSubmitCompress.onclick = async () => {
      const name = dom.compressNameInput.value.trim() || 'archive';
      closeModal('compressModal');
      clearSelection();
      await runJob(`Creating ${name.replace(/\.zip$/i, '')}.zip`, () => api.startJob('/api/compress', { paths: files.map(f => f.path), name }),
        created => `Created "${created}"`);
    };
    openModal('compressModal');
    setTimeout(() => dom.compressNameInput.select(), 100);
  }

  /** Follows work the phone does in the background. Returns whether it finished. */
  async function runJob(title, start, doneMessage) {
    let id = null;
    let cancelled = false;
    dom.jobTitle.textContent = title;
    dom.jobCurrent.textContent = 'Starting...';
    dom.jobBar.style.width = '0%';
    dom.jobPercent.textContent = '0%';
    dom.jobSize.textContent = '';
    dom.btnCancelJob.disabled = false;
    dom.btnCancelJob.onclick = () => {
      cancelled = true;
      dom.btnCancelJob.disabled = true;
      if (id) api.cancelJob(id).catch(() => {});
    };
    openModal('jobModal', { stack: true });
    state.jobRunning = true;
    let finished = false;
    try {
      id = await start();
      if (cancelled) await api.cancelJob(id);
      let misses = 0;
      for (;;) {
        await sleep(300);
        let job;
        try {
          job = await api.getJob(id);
          misses = 0;
        } catch (e) {
          if (++misses >= 10) throw new Error('Lost the connection to the phone');
          continue;
        }
        const percent = job.total > 0 ? Math.floor(job.done / job.total * 100) : 0;
        dom.jobBar.style.width = `${percent}%`;
        dom.jobPercent.textContent = `${percent}%`;
        dom.jobSize.textContent = `${formatBytes(job.done)} / ${formatBytes(job.total)}`;
        if (job.current) dom.jobCurrent.textContent = job.current;
        if (job.state === 'failed') throw new Error(job.message);
        if (job.state === 'cancelled') { showToast('Cancelled', 'info'); break; }
        if (job.state === 'done') { finished = true; showToast(doneMessage(job.message), 'success'); break; }
      }
    } catch (e) {
      showToast(e.message, 'error', 6000);
    }
    state.jobRunning = false;
    closeModal('jobModal');
    loadDirectory(state.currentPath);
    return finished;
  }

  // =========================================================================
  // Multi-Selection Logic
  // =========================================================================

  function toggleSelectFile(filePath) {
    if (state.selectedFiles.has(filePath)) {
      state.selectedFiles.delete(filePath);
    } else {
      state.selectedFiles.add(filePath);
    }
    updateSelectionBar();
    syncCheckboxes();
  }

  function selectAllFiles() {
    const allSelected = state.filteredFiles.length > 0 && state.selectedFiles.size === state.filteredFiles.length;
    if (allSelected) {
      state.selectedFiles.clear();
    } else {
      state.filteredFiles.forEach(f => state.selectedFiles.add(f.path));
    }
    updateSelectionBar();
    syncCheckboxes();
  }

  function clearSelection() {
    state.selectedFiles.clear();
    updateSelectionBar();
    syncCheckboxes();
  }

  function syncCheckboxes() {
    // Table rows
    dom.fileTableBody.querySelectorAll('tr').forEach(tr => {
      const p = tr.getAttribute('data-path');
      const isSel = state.selectedFiles.has(p);
      tr.classList.toggle('selected', isSel);
      const chk = tr.querySelector('.row-checkbox');
      if (chk) chk.checked = isSel;
    });

    // Grid cards
    dom.gridViewContainer.querySelectorAll('.grid-card').forEach(card => {
      const p = card.getAttribute('data-path');
      const isSel = state.selectedFiles.has(p);
      card.classList.toggle('selected', isSel);
      const chk = card.querySelector('.grid-checkbox');
      if (chk) chk.checked = isSel;
    });

    updateMasterCheckbox();
  }

  function updateMasterCheckbox() {
    if (state.filteredFiles.length === 0) {
      dom.masterCheckbox.checked = false;
      dom.masterCheckbox.indeterminate = false;
      return;
    }
    const count = state.selectedFiles.size;
    if (count === 0) {
      dom.masterCheckbox.checked = false;
      dom.masterCheckbox.indeterminate = false;
    } else if (count === state.filteredFiles.length) {
      dom.masterCheckbox.checked = true;
      dom.masterCheckbox.indeterminate = false;
    } else {
      dom.masterCheckbox.checked = false;
      dom.masterCheckbox.indeterminate = true;
    }
  }

  function updateSelectionBar() {
    const count = state.selectedFiles.size;
    if (count > 0) {
      dom.selectionBar.classList.remove('hidden');
      dom.btnBatchRename.classList.toggle('hidden', count !== 1);
      dom.selectionCountText.textContent = `${count} item${count > 1 ? 's' : ''} selected`;

      // Calculate total size of selected files
      let totalBytes = 0;
      state.files.forEach(f => {
        if (state.selectedFiles.has(f.path) && !f.isDirectory) {
          totalBytes += f.size;
        }
      });
      dom.selectionSizeText.textContent = totalBytes > 0 ? `(${formatBytes(totalBytes)})` : '';
    } else {
      dom.selectionBar.classList.add('hidden');
    }
  }

  function updateStatusBar() {
    const totalCount = state.files.length;
    const filterCount = state.filteredFiles.length;
    let foldersCount = 0;
    let filesCount = 0;
    let totalBytes = 0;

    let hiddenCount = 0;
    state.files.forEach(f => {
      if (f.name.startsWith('.') && !state.showHidden) hiddenCount++;
      else if (f.isDirectory) foldersCount++;
      else {
        filesCount++;
        totalBytes += f.size;
      }
    });

    const plural = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`;
    dom.statusItemCount.textContent = `${plural(foldersCount, 'folder')}, ${plural(filesCount, 'file')}` +
      (hiddenCount ? ` (${hiddenCount} hidden)` : '');
    dom.statusFolderSize.textContent = formatBytes(totalBytes);

    if (state.searchQuery.trim() || state.categoryFilter !== 'all') {
      dom.statusFilteredCount.classList.remove('hidden');
      dom.statusFilteredCount.textContent = `Showing ${filterCount} of ${totalCount - hiddenCount}`;
    } else {
      dom.statusFilteredCount.classList.add('hidden');
    }
  }

  // =========================================================================
  // Drag and Drop & Upload Manager
  // =========================================================================

  function initDragAndDrop() {
    let dragCounter = 0;

    window.addEventListener('dragenter', (e) => {
      e.preventDefault();
      if (state.draggingOut) return;
      dragCounter++;
      if (e.dataTransfer && e.dataTransfer.types && e.dataTransfer.types.includes('Files')) {
        dom.dropZoneOverlay.classList.add('active');
      }
    });

    window.addEventListener('dragleave', (e) => {
      e.preventDefault();
      dragCounter--;
      if (dragCounter <= 0) {
        dragCounter = 0;
        dom.dropZoneOverlay.classList.remove('active');
      }
    });

    window.addEventListener('dragover', (e) => {
      if (state.draggingOut) return; // The file is already on the phone, so it cannot be dropped here.
      e.preventDefault();
      if (e.dataTransfer) {
        e.dataTransfer.dropEffect = state.isReadOnly ? 'none' : 'copy';
      }
    });

    window.addEventListener('drop', (e) => {
      e.preventDefault();
      dragCounter = 0;
      dom.dropZoneOverlay.classList.remove('active');
      if (state.draggingOut || !e.dataTransfer) return;

      // The browser only hands these out during the event itself, so collect them before any waiting.
      const items = Array.from(e.dataTransfer.items || []).filter(item => item.kind === 'file');
      const entries = items.map(item => item.webkitGetAsEntry && item.webkitGetAsEntry());
      const looseFiles = Array.from(e.dataTransfer.files).map(f => ({ file: f, path: f.name }));
      if (looseFiles.length === 0 && items.length === 0) return;

      if (state.isReadOnly) {
        showToast('Upload rejected: Server is in Read-Only mode', 'warning');
      } else if (entries.some(entry => entry && entry.isDirectory)) {
        uploadDropped(entries.filter(Boolean));
      } else {
        startUpload(looseFiles);
      }
    });
  }

  /**
   * Chrome and Edge download a file that is dragged to the desktop. Others would only drop a link,
   * so there the Download button stays the way to do it. On a phone it would block long presses.
   */
  const canDragOut = /Chrome\//.test(navigator.userAgent) && !/Android/.test(navigator.userAgent);

  function initDragOut() {
    if (!canDragOut) return;
    const onStart = (e) => {
      const row = e.target.closest && e.target.closest('[data-path]');
      const file = row && state.files.find(f => f.path === row.getAttribute('data-path'));
      if (!file) return;

      const group = state.selectedFiles.has(file.path) ? state.files.filter(f => state.selectedFiles.has(f.path)) : [file];
      let name = file.name;
      let url = api.getDownloadUrl(file.path);
      if (group.length > 1) {
        name = `${group.length} files.zip`;
        url = api.getZipUrl(state.currentPath, group.map(f => f.path));
      } else if (file.isDirectory) {
        name = `${file.name}.zip`;
        url = api.getZipUrl(file.path);
      }
      if (url.length > 7000) {
        // The phone cannot take a longer address.
        e.preventDefault();
        showToast('Too many items to drag at once. Create a ZIP first.', 'warning');
        return;
      }
      const mime = name.endsWith('.zip') ? 'application/zip' : (file.mime || 'application/octet-stream');
      url = window.location.origin + url;
      state.draggingOut = true;
      // On the row itself: if the list is redrawn meanwhile, the event no longer reaches the window.
      row.addEventListener('dragend', () => { state.draggingOut = false; }, { once: true });
      e.dataTransfer.effectAllowed = 'copy';
      e.dataTransfer.setData('DownloadURL', `${mime}:${name.replace(/[:/\\]/g, '_')}:${url}`);
      e.dataTransfer.setData('text/uri-list', url);
    };
    for (const view of [dom.fileTableBody, dom.gridViewContainer]) {
      view.addEventListener('dragstart', onStart);
    }
  }

  /** Reads dropped folders with everything in them, then uploads. */
  async function uploadDropped(entries) {
    if (isBusy()) {
      showToast('Wait for the current transfer to finish first', 'warning');
      return;
    }
    const scan = { cancelled: false };
    state.uploadController = { abort() { scan.cancelled = true; } };
    showUploadDialog('Reading folder...', '');

    const found = await readEntries(entries, scan, count => {
      dom.uploadModalSubtitle.textContent = `${count.toLocaleString()} files found`;
    });
    state.uploadController = null;
    if (scan.cancelled) {
      closeModal('uploadModal');
      showToast('Upload cancelled', 'warning');
      return;
    }
    startUpload(found.files, found);
  }

  /** Lists the files, the empty folders and what could not be read, each with its path from the drop. */
  async function readEntries(entries, scan, onProgress) {
    const files = [];
    const folders = [];
    const unreadable = [];
    const queue = entries.map(entry => ({ entry, path: entry.name }));

    const readFile = (entry) => new Promise((resolve, reject) => entry.file(resolve, reject));
    const readFolder = async (entry) => {
      const reader = entry.createReader();
      const children = [];
      for (;;) {
        // Chromium returns at most 100 entries per call, and an empty list at the end.
        const part = await new Promise((resolve, reject) => reader.readEntries(resolve, reject));
        if (part.length === 0) return children;
        children.push(...part);
      }
    };

    let next = 0;
    while (next < queue.length && !scan.cancelled) {
      const batch = queue.slice(next, next + 50);
      next += batch.length; // The queue grows while the batch is read
      await Promise.all(batch.map(async ({ entry, path }) => {
        try {
          if (entry.isFile) {
            files.push({ file: await readFile(entry), path });
          } else {
            const children = await readFolder(entry);
            if (children.length === 0) folders.push(path);
            children.forEach(child => queue.push({ entry: child, path: `${path}/${child.name}` }));
          }
        } catch (_) {
          unreadable.push(path);
        }
      }));
      onProgress(files.length);
    }
    return { files, folders, unreadable };
  }

  function showUploadDialog(title, subtitle) {
    openModal('uploadModal');
    dom.uploadModalTitle.textContent = title;
    dom.uploadModalSubtitle.textContent = subtitle;
    dom.uploadProgressBar.style.width = '0%';
    dom.uploadTotalPercent.textContent = '0%';
    dom.uploadTotalSpeed.textContent = '';
    dom.uploadTotalEta.textContent = '';
    dom.uploadProcessedCount.textContent = '';
    dom.uploadProcessedSize.textContent = '';
    dom.uploadFileList.innerHTML = '';
    dom.btnCancelUpload.textContent = 'Cancel upload';
  }

  const PARALLEL_UPLOADS = 3; // Browsers allow 6 connections to one address, and the page needs some itself.
  const MAX_UPLOAD_ROWS = 100;

  /**
   * Uploads files with one request each, sent as they are: any size works, and one failure does not
   * lose the rest. `folders` are empty folders to create, `unreadable` what the browser could not open.
   */
  async function startUpload(files, { folders = [], unreadable = [] } = {}) {
    if (state.isReadOnly) {
      showToast('Cannot upload: Read-Only mode is enabled', 'warning');
      return;
    }
    if (files.length + folders.length + unreadable.length === 0) return;
    if (isBusy()) {
      showToast('Wait for the current transfer to finish first', 'warning');
      return;
    }

    const destination = state.currentPath;
    const count = (n, word) => `${n.toLocaleString()} ${word}${n === 1 ? '' : 's'}`;
    const what = files.length ? count(files.length, 'file') : count(folders.length, 'folder');
    const totalBytes = files.reduce((sum, item) => sum + item.file.size, 0);
    showUploadDialog(`Uploading ${what}`, `To ${destination}`);

    const active = new Map(); // Running request -> bytes sent
    const upload = { cancelled: false, lost: false };
    state.uploadController = {
      abort() {
        upload.cancelled = true;
        active.forEach((_, xhr) => xhr.abort());
      }
    };

    // Thousands of rows would make the page slow, so finished ones make room for new ones.
    const addRow = (path) => {
      if (dom.uploadFileList.children.length >= MAX_UPLOAD_ROWS) {
        const done = dom.uploadFileList.querySelector('.is-done');
        if (done) done.parentElement.remove();
      }
      const row = document.createElement('div');
      row.className = 'upload-item-row';
      row.innerHTML = `
        <div class="upload-item-name" title="${escapeHtml(path)}">${escapeHtml(path)}</div>
        <div class="upload-item-status">Uploading...</div>
      `;
      dom.uploadFileList.appendChild(row);
      return row.lastElementChild;
    };
    const finishRow = (status, text, ok) => {
      status.textContent = text;
      status.classList.add(ok ? 'is-done' : 'is-failed');
    };

    let finishedBytes = 0;
    let succeeded = 0;
    let failed = 0;
    let shownAt = 0;
    let speed = 0;
    let lastBytes = 0;
    let lastTime = Date.now();
    const showProgress = (force) => {
      const now = Date.now();
      if (!force && now - shownAt < 100) return;
      shownAt = now;
      let bytes = finishedBytes;
      active.forEach(sent => { bytes += sent; });
      const ratio = totalBytes > 0 ? bytes / totalBytes : (succeeded + failed) / Math.max(1, files.length);
      const percent = Math.min(100, Math.floor(ratio * 100));
      dom.uploadProgressBar.style.width = `${percent}%`;
      dom.uploadTotalPercent.textContent = `${percent}%`;
      dom.uploadProcessedCount.textContent = `${(succeeded + failed).toLocaleString()} / ${count(files.length, 'file')}`;
      dom.uploadProcessedSize.textContent = `${formatBytes(bytes)} / ${formatBytes(totalBytes)}`;
      dom.uploadFileList.scrollTop = dom.uploadFileList.scrollHeight;
      if (now - lastTime >= 700) {
        const latest = (bytes - lastBytes) / ((now - lastTime) / 1000);
        speed = speed ? speed * 0.6 + latest * 0.4 : latest;
        lastBytes = bytes;
        lastTime = now;
        const eta = speed > 0 ? Math.round((totalBytes - bytes) / speed) : 0;
        dom.uploadTotalSpeed.textContent = `${formatBytes(speed)}/s`;
        dom.uploadTotalEta.textContent = eta < 60 ? `${eta}s left` : `${Math.round(eta / 60)} min left`;
      }
    };

    const send = (item) => new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      active.set(xhr, 0);
      xhr.upload.addEventListener('progress', e => { active.set(xhr, e.loaded); showProgress(); });
      const fail = (message, isLost) => reject(Object.assign(new Error(message), { isLost }));
      xhr.addEventListener('load', () => {
        active.delete(xhr); // Its bytes count as finished from here on
        let body = {};
        try { body = JSON.parse(xhr.responseText); } catch (_) { /* No details */ }
        if (xhr.status === 200) resolve(body);
        else fail(body.error || `Error ${xhr.status}`, xhr.status === 401);
      });
      xhr.addEventListener('error', () => fail('Connection lost', true));
      xhr.addEventListener('abort', () => fail('Cancelled', false));
      xhr.addEventListener('loadend', () => active.delete(xhr));
      xhr.open('POST', `/api/upload?path=${encodeURIComponent(destination)}&name=${encodeURIComponent(item.path)}`);
      xhr.setRequestHeader('Content-Type', 'application/octet-stream');
      xhr.send(item.file);
    });

    let next = 0;
    let lostInARow = 0;
    const work = async () => {
      while (next < files.length && !upload.cancelled && !upload.lost) {
        const item = files[next++];
        const status = addRow(item.path);
        try {
          const saved = await send(item);
          succeeded++;
          lostInARow = 0;
          const renamed = saved.name && saved.name !== item.path.split('/').pop();
          finishRow(status, renamed ? `Saved as ${saved.name}` : 'Done', true);
        } catch (e) {
          if (upload.cancelled) return;
          failed++;
          finishRow(status, e.message, false);
          // Do not try thousands of files when the phone is gone.
          if (e.isLost && ++lostInARow >= 5) upload.lost = true;
        }
        finishedBytes += item.file.size;
        showProgress();
      }
    };

    unreadable.forEach(path => finishRow(addRow(path), 'Could not be read', false));
    showProgress(true);
    await Promise.all(Array.from({ length: PARALLEL_UPLOADS }, work));
    let foldersMade = 0;
    for (const path of folders) {
      if (upload.cancelled || upload.lost) break;
      try {
        await api.request('/api/mkdir', { method: 'POST', body: JSON.stringify({ path: `${destination}/${path}` }) });
        foldersMade++;
      } catch (e) {
        finishRow(addRow(path), e.message, false);
      }
    }
    state.uploadController = null;
    showProgress(true);
    loadDirectory(state.currentPath);

    const missing = files.length - succeeded + folders.length - foldersMade + unreadable.length;
    if (upload.cancelled) {
      showToast(succeeded ? `Upload cancelled after ${succeeded} of ${count(files.length, 'file')}` : 'Upload cancelled', 'warning');
      closeModal('uploadModal');
    } else if (missing) {
      // Keep the list open, so it is clear what is missing.
      dom.uploadModalTitle.textContent = upload.lost
        ? `Connection lost: ${missing.toLocaleString()} not uploaded`
        : `${missing.toLocaleString()} of ${(files.length + folders.length + unreadable.length).toLocaleString()} items failed`;
      dom.btnCancelUpload.textContent = 'Close';
    } else {
      dom.uploadProgressBar.style.width = '100%';
      showToast(files.length ? `Uploaded ${what}` : `Created ${what}`, 'success');
      await sleep(600);
      if (!state.uploadController) closeModal('uploadModal');
    }
  }

  // =========================================================================
  // Actions: Download, ZIP, Delete, Rename, New Folder
  // =========================================================================

  function triggerDownload(file) {
    if (typeof file === 'string') file = { path: file };
    startDownload(api.fileUrl(file, 'download'), file.url ? file.name : '');
  }

  function startDownload(url, name = '') {
    const a = document.createElement('a');
    a.href = url;
    a.download = name;
    document.body.appendChild(a);
    a.click();
    a.remove();
  }

  function triggerDownloadZip(path, paths = null) {
    startDownload(api.getZipUrl(path, paths));
  }

  function promptDelete(items) {
    if (state.isReadOnly) {
      showToast('Action disallowed: Server is in Read-Only mode', 'warning');
      return;
    }
    if (!items || items.length === 0) return;

    dom.deleteItemsList.innerHTML = '';
    items.forEach(item => {
      const li = document.createElement('li');
      li.textContent = item.name || item.path;
      dom.deleteItemsList.appendChild(li);
    });

    dom.deleteModalMessage.textContent = items.length === 1
      ? `Are you sure you want to permanently delete "${items[0].name}"?`
      : `Are you sure you want to permanently delete these ${items.length} items?`;

    dom.btnConfirmDelete.onclick = async () => {
      try {
        dom.btnConfirmDelete.setAttribute('disabled', 'true');
        const paths = items.map(i => i.path);
        await api.delete(paths);
        showToast(`Deleted ${items.length} item${items.length > 1 ? 's' : ''}`, 'success');
        closeModal();
        loadDirectory(state.currentPath);
      } catch (err) {
        showToast(`Delete failed: ${err.message}`, 'error');
      } finally {
        dom.btnConfirmDelete.removeAttribute('disabled');
      }
    };

    openModal('deleteModal');
  }

  function promptRename(file) {
    if (state.isReadOnly) {
      showToast('Action disallowed: Server is in Read-Only mode', 'warning');
      return;
    }
    dom.renameInput.value = file.name;
    dom.renameError.classList.add('hidden');

    dom.btnSubmitRename.onclick = async () => {
      const newName = dom.renameInput.value.trim();
      if (!newName || newName === file.name) {
        closeModal();
        return;
      }
      try {
        dom.btnSubmitRename.setAttribute('disabled', 'true');
        await api.rename(file.path, newName);
        showToast('Item renamed successfully', 'success');
        closeModal();
        loadDirectory(state.currentPath);
      } catch (err) {
        dom.renameError.textContent = err.message || 'Rename failed';
        dom.renameError.classList.remove('hidden');
      } finally {
        dom.btnSubmitRename.removeAttribute('disabled');
      }
    };

    openModal('renameModal');

    // Select filename without extension
    setTimeout(() => {
      dom.renameInput.focus();
      const dot = file.name.lastIndexOf('.');
      if (dot > 0 && !file.isDirectory) {
        dom.renameInput.setSelectionRange(0, dot);
      } else {
        dom.renameInput.select();
      }
    }, 100);
  }

  function promptNewFolder() {
    if (state.isReadOnly) {
      showToast('Action disallowed: Server is in Read-Only mode', 'warning');
      return;
    }
    dom.newFolderNameInput.value = '';
    dom.newFolderError.classList.add('hidden');

    dom.btnSubmitNewFolder.onclick = async () => {
      const name = dom.newFolderNameInput.value.trim();
      if (!name) {
        dom.newFolderError.textContent = 'Please enter a folder name';
        dom.newFolderError.classList.remove('hidden');
        return;
      }
      try {
        dom.btnSubmitNewFolder.setAttribute('disabled', 'true');
        await api.mkdir(state.currentPath, name);
        showToast(`Folder "${name}" created`, 'success');
        closeModal();
        loadDirectory(state.currentPath);
      } catch (err) {
        dom.newFolderError.textContent = err.message || 'Folder creation failed';
        dom.newFolderError.classList.remove('hidden');
      } finally {
        dom.btnSubmitNewFolder.removeAttribute('disabled');
      }
    };

    openModal('newFolderModal');
    setTimeout(() => dom.newFolderNameInput.focus(), 100);
  }

  function openPropertiesModal(file) {
    dom.propName.textContent = file.name;
    dom.propType.textContent = file.isDirectory ? 'Directory' : (file.extension ? file.extension.toUpperCase() + ' File' : 'File');
    dom.propPath.textContent = file.path;
    dom.propSize.textContent = file.isDirectory ? '--' : `${formatBytes(file.size)} (${file.size.toLocaleString()} bytes)`;
    dom.propMime.textContent = file.mime || (file.isDirectory ? 'inode/directory' : 'application/octet-stream');
    dom.propModified.textContent = file.modified ? new Date(file.modified).toLocaleString() : '--';

    const directUrl = window.location.origin + api.getDownloadUrl(file.path);
    dom.propDirectLink.value = directUrl;
    dom.propLinkNote.classList.toggle('hidden', !state.pinRequired);

    dom.propIconWrap.innerHTML = getFileIcon(file);

    dom.btnCopyDirectLink.onclick = () => {
      copyWithToast(directUrl, 'Link copied');
    };

    dom.btnDownloadFromProps.onclick = () => {
      if (file.isDirectory) {
        triggerDownloadZip(file.path);
      } else {
        triggerDownload(file.path);
      }
    };

    openModal('propertiesModal');
  }

  // =========================================================================
  // Universal File Preview Modal (Image, Audio, Video, Code, Markdown, PDF)
  // =========================================================================

  function openPreviewModal(file, { list = [file], stack = false } = {}) {
    state.previewList = list;
    openModal('previewModal', { stack });
    showPreview(file);
  }

  function stepPreview(step) {
    const index = state.previewList.indexOf(state.previewFile);
    const next = state.previewList[index + step];
    if (next) showPreview(next);
  }

  async function showPreview(file) {
    const token = ++state.previewToken;
    clearPreview();
    state.previewFile = file;
    state.previewZoom = 1.0;
    state.previewPan = { x: 0, y: 0 };
    state.previewIsMdRaw = false;

    const cat = getCategory(file);
    const ext = (file.extension || getExtension(file.name)).toLowerCase();
    const index = state.previewList.indexOf(file);
    const position = state.previewList.length > 1 ? `${index + 1} of ${state.previewList.length} • ` : '';
    dom.previewTitle.textContent = file.name;
    dom.previewSubtitle.textContent = `${position}${formatBytes(file.size)}${file.archive ? ' • inside ZIP' : ''}`;
    dom.previewFileIcon.innerHTML = getFileIcon(file);

    dom.imageZoomControls.classList.add('hidden');
    dom.btnToggleMdRaw.classList.add('hidden');
    dom.btnCopyTextContent.classList.add('hidden');
    dom.btnPreviewPrev.classList.toggle('hidden', state.previewList.length < 2);
    dom.btnPreviewNext.classList.toggle('hidden', state.previewList.length < 2);
    dom.btnPreviewPrev.disabled = index <= 0;
    dom.btnPreviewNext.disabled = index === state.previewList.length - 1;
    dom.btnPreviewOpenTab.classList.toggle('hidden', !!file.url || cat === 'other' || cat === 'apk' || cat === 'archive');
    dom.btnPreviewOpenTab.href = file.url ? '#' : api.fileUrl(file);
    dom.btnPreviewDownload.onclick = () => triggerDownload(file);

    dom.previewBody.innerHTML = '<div class="spinner"></div>';
    try {
      if (cat === 'image') renderImagePreview(file);
      else if (cat === 'audio') renderAudioPreview(file);
      else if (cat === 'video') renderVideoPreview(file);
      else if (cat === 'pdf') renderPdfPreview(file);
      else if (ext === 'md' || ext === 'markdown') await renderMarkdownPreview(file, token);
      else if (cat === 'document') await renderCodePreview(file, ext, token);
      else renderFallbackPreview(file);
    } catch (e) {
      if (token === state.previewToken) renderFallbackPreview(file, e.message || 'Could not load this file');
    }
  }

  /** Stops playing and downloading whatever the preview shows. */
  function clearPreview() {
    dom.previewBody.querySelectorAll('audio, video').forEach(m => {
      m.onerror = null;
      m.pause();
      m.removeAttribute('src');
      m.load();
    });
    dom.previewBody.innerHTML = '';
  }

  /**
   * Render Interactive Zoomable Image Preview
   */
  function renderImagePreview(file) {
    dom.imageZoomControls.classList.remove('hidden');
    updateZoomDisplay();

    dom.previewBody.innerHTML = `
      <div class="preview-image-viewport">
        <img src="${escapeHtml(api.fileUrl(file))}" alt="${escapeHtml(file.name)}" draggable="false">
      </div>
    `;
    const viewport = dom.previewBody.querySelector('.preview-image-viewport');
    const img = viewport.querySelector('img');

    img.onerror = () => {
      // Formats such as HEIC do not open in every browser, but the phone can make a small JPEG-like copy.
      const canUseThumb = !file.archive && !file.url;
      img.onerror = () => renderFallbackPreview(file, 'This browser cannot show this image format.');
      if (canUseThumb) img.src = api.fileUrl(file, 'thumb');
      else img.onerror();
    };

    const setZoom = (zoom) => {
      state.previewZoom = Math.max(0.2, Math.min(6, zoom));
      updateZoomDisplay();
      updateTransform();
    };
    const updateTransform = () => {
      img.style.transform = `translate(${state.previewPan.x}px, ${state.previewPan.y}px) scale(${state.previewZoom})`;
    };

    dom.btnZoomIn.onclick = () => setZoom(state.previewZoom + 0.25);
    dom.btnZoomOut.onclick = () => setZoom(state.previewZoom - 0.25);
    dom.btnZoomReset.onclick = () => {
      state.previewPan = { x: 0, y: 0 };
      setZoom(1);
    };
    viewport.addEventListener('wheel', (e) => {
      e.preventDefault();
      setZoom(state.previewZoom + (e.deltaY < 0 ? 0.15 : -0.15));
    }, { passive: false });

    // Drag to pan
    let start = null;
    viewport.addEventListener('pointerdown', (e) => {
      start = { x: e.clientX - state.previewPan.x, y: e.clientY - state.previewPan.y };
      viewport.setPointerCapture(e.pointerId);
      viewport.classList.add('is-dragging');
    });
    viewport.addEventListener('pointermove', (e) => {
      if (!start) return;
      state.previewPan = { x: e.clientX - start.x, y: e.clientY - start.y };
      updateTransform();
    });
    ['pointerup', 'pointercancel'].forEach(name => viewport.addEventListener(name, () => {
      start = null;
      viewport.classList.remove('is-dragging');
    }));
  }

  function updateZoomDisplay() {
    dom.zoomPercent.textContent = `${Math.round(state.previewZoom * 100)}%`;
  }

  /** A video that was compressed inside its ZIP has to be unpacked up to the chosen moment. */
  function archiveMediaNote(file) {
    return file.archive && !file.stored
      ? '<p class="preview-note">This file is compressed inside the ZIP, so skipping ahead can be slow. Extract it for smooth playback.</p>'
      : '';
  }

  /**
   * Render Audio Player (streams while playing)
   */
  function renderAudioPreview(file) {
    dom.previewBody.innerHTML = `
      <div class="preview-audio-container">
        <div class="audio-disk-art">${ICONS.audio}</div>
        <div class="audio-meta-name">${escapeHtml(file.name)}</div>
        <audio class="audio-player-element" controls autoplay preload="metadata" src="${escapeHtml(api.fileUrl(file))}"></audio>
        ${archiveMediaNote(file)}
      </div>
    `;
    const audio = dom.previewBody.querySelector('audio');
    const disk = dom.previewBody.querySelector('.audio-disk-art');
    audio.onerror = () => renderFallbackPreview(file, 'This browser cannot play this audio format. Download it to play it in another app.');
    audio.addEventListener('play', () => disk.classList.add('playing'));
    audio.addEventListener('pause', () => disk.classList.remove('playing'));
  }

  /**
   * Render HTML5 Video Player (streams while playing)
   */
  function renderVideoPreview(file) {
    dom.previewBody.innerHTML = `
      <div class="preview-video-container">
        <video controls autoplay playsinline preload="metadata" src="${escapeHtml(api.fileUrl(file))}"></video>
        ${archiveMediaNote(file)}
      </div>
    `;
    dom.previewBody.querySelector('video').onerror = () =>
      renderFallbackPreview(file, 'This browser cannot play this video format. Download it to play it in another app.');
  }

  /**
   * Render PDF Viewer
   */
  function renderPdfPreview(file) {
    dom.previewBody.innerHTML = `
      <iframe class="pdf-viewer-frame" src="${escapeHtml(api.fileUrl(file))}" title="${escapeHtml(file.name)}"></iframe>
    `;
  }

  /** Reads a text file piece by piece, so that a huge log opens as fast as a small note. */
  const TEXT_CHUNK_BYTES = 512 * 1024;
  function createTextReader(file) {
    let offset = 0;
    let decoder = null;
    return {
      get offset() { return offset; },
      get done() { return offset >= file.size; },
      async next() {
        if (this.done) return '';
        const bytes = await api.fetchBytes(file, offset, TEXT_CHUNK_BYTES);
        if (!decoder) {
          const encoding = bytes[0] === 0xFF && bytes[1] === 0xFE ? 'utf-16le' : bytes[0] === 0xFE && bytes[1] === 0xFF ? 'utf-16be' : 'utf-8';
          decoder = new TextDecoder(encoding);
        }
        offset = bytes.length ? offset + bytes.length : file.size;
        return decoder.decode(bytes, { stream: !this.done });
      }
    };
  }

  function setupCopyButton(getText, isPartial) {
    dom.btnCopyTextContent.classList.remove('hidden');
    dom.btnCopyTextContent.onclick = () =>
      copyWithToast(getText(), isPartial() ? 'Copied the part that is loaded' : 'Text copied');
  }

  /**
   * Render Code / Text with Syntax Highlighting and Line Numbers
   */
  async function renderCodePreview(file, ext, token) {
    const reader = createTextReader(file);
    let text = '';
    let lineNumber = 0;
    let rest = ''; // A line cut off by the end of a chunk

    dom.previewBody.innerHTML = `
      <div class="text-preview">
        <div class="code-viewer-container">
          <div class="code-gutter"></div>
          <div class="code-content-wrap"></div>
        </div>
        <div class="text-preview-more hidden">
          <span></span>
          <button type="button" class="btn btn-sm btn-secondary">Load more</button>
        </div>
      </div>
    `;
    const gutter = dom.previewBody.querySelector('.code-gutter');
    const content = dom.previewBody.querySelector('.code-content-wrap');
    const more = dom.previewBody.querySelector('.text-preview-more');
    const moreButton = more.querySelector('button');

    const load = async () => {
      const chunk = await reader.next();
      if (token !== state.previewToken) return;
      text += chunk;
      const lines = (rest + chunk).split('\n');
      rest = reader.done ? '' : lines.pop();
      let gutterHtml = '';
      let contentHtml = '';
      for (const line of lines) {
        gutterHtml += `<span class="code-gutter-line">${++lineNumber}</span>`;
        contentHtml += `<span class="code-line">${highlightCodeSyntax(line.replace(/\r$/, ''), ext) || '&nbsp;'}</span>`;
      }
      gutter.insertAdjacentHTML('beforeend', gutterHtml);
      content.insertAdjacentHTML('beforeend', contentHtml);
      more.classList.toggle('hidden', reader.done);
      more.querySelector('span').textContent = `Showing the first ${formatBytes(reader.offset)} of ${formatBytes(file.size)}`;
    };
    moreButton.onclick = async () => {
      moreButton.disabled = true;
      try { await load(); } catch (e) { showToast(e.message, 'error'); }
      moreButton.disabled = false;
    };

    await load();
    if (token === state.previewToken) setupCopyButton(() => text, () => !reader.done);
  }

  /**
   * Render Markdown with Rendered / Raw toggle
   */
  async function renderMarkdownPreview(file, token) {
    const reader = createTextReader(file);
    const text = await reader.next();
    if (token !== state.previewToken) return;

    const render = async () => {
      dom.btnToggleMdRaw.textContent = state.previewIsMdRaw ? 'Preview' : 'Source';
      if (state.previewIsMdRaw) {
        await renderCodePreview(file, 'md', token);
        return;
      }
      dom.previewBody.innerHTML = `
        <div class="markdown-preview-container prose">
          ${parseMarkdown(text)}
          ${reader.done ? '' : `<p class="preview-note">Showing the first ${formatBytes(reader.offset)}. Use Source to read the rest.</p>`}
        </div>
      `;
      setupCopyButton(() => text, () => !reader.done);
    };
    dom.btnToggleMdRaw.classList.remove('hidden');
    dom.btnToggleMdRaw.onclick = () => {
      state.previewIsMdRaw = !state.previewIsMdRaw;
      render().catch(e => showToast(e.message, 'error'));
    };
    await render();
  }

  /**
   * Render Unsupported File Fallback
   */
  function renderFallbackPreview(file, reason = 'There is no preview for this type of file.') {
    clearPreview();
    dom.imageZoomControls.classList.add('hidden');
    const canReadAsText = !file.url && getCategory(file) === 'other';
    dom.previewBody.innerHTML = `
      <div class="preview-fallback-container">
        <div class="preview-fallback-icon">${getFileIcon(file)}</div>
        <div class="preview-fallback-title">${escapeHtml(file.name)}</div>
        <div class="preview-fallback-sub">${escapeHtml(reason)}</div>
        <div class="preview-fallback-actions">
          <button type="button" class="btn btn-primary fallback-download">${ICONS.download}<span>Download (${formatBytes(file.size)})</span></button>
          ${canReadAsText ? '<button type="button" class="btn btn-secondary fallback-text">Open as text</button>' : ''}
        </div>
      </div>
    `;
    dom.previewBody.querySelector('.fallback-download').onclick = () => triggerDownload(file);
    const asText = dom.previewBody.querySelector('.fallback-text');
    if (asText) {
      asText.onclick = () => renderCodePreview(file, 'txt', state.previewToken)
        .catch(e => renderFallbackPreview(file, e.message));
    }
  }

  // =========================================================================
  // Pure Vanilla Syntax Highlighter & Markdown Parser
  // =========================================================================

  /**
   * Lightweight pure Vanilla regex syntax highlighter
   */
  function highlightCodeSyntax(line, ext) {
    // Very long lines (minified files) would take seconds to color.
    if (!CODE_EXTENSIONS.includes(ext) || line.length > 5000) return escapeHtml(line);
    if (/^\s*(\/\/|#|--)/.test(line)) return `<span class="token-comment">${escapeHtml(line)}</span>`;

    // One pass over the raw text, so the markup added for one token is never colored as another.
    const tokens = /("(?:[^"\\]|\\.)*"|'(?:[^'\\]|\\.)*'|`[^`]*`)|\b(const|let|var|function|return|if|else|for|while|switch|case|break|continue|import|export|from|default|class|extends|new|this|async|await|try|catch|finally|throw|typeof|instanceof|void|null|undefined|true|false|public|private|protected|static|final|override|fun|val|package|interface|def|elif|None|True|False)\b|\b(\d+(?:\.\d+)?)\b/g;
    let html = '';
    let last = 0;
    for (const m of line.matchAll(tokens)) {
      const kind = m[1] ? 'string' : m[2] ? 'keyword' : 'number';
      html += `${escapeHtml(line.slice(last, m.index))}<span class="token-${kind}">${escapeHtml(m[0])}</span>`;
      last = m.index + m[0].length;
    }
    return html + escapeHtml(line.slice(last));
  }

  /**
   * Lightweight pure Vanilla Markdown to HTML parser
   */
  function parseMarkdown(md) {
    if (!md) return '';

    let html = escapeHtml(md);

    // Code blocks ```code```
    html = html.replace(/```([\s\S]*?)```/g, (match, p1) => {
      return `<pre><code>${p1.trim()}</code></pre>`;
    });

    // Inline code `code`
    html = html.replace(/`([^`]+)`/g, '<code>$1</code>');

    // Headings
    html = html.replace(/^### (.*$)/gim, '<h3>$1</h3>');
    html = html.replace(/^## (.*$)/gim, '<h2>$1</h2>');
    html = html.replace(/^# (.*$)/gim, '<h1>$1</h1>');

    // Blockquotes
    html = html.replace(/^\&gt;\s?(.*$)/gim, '<blockquote>$1</blockquote>');

    // Bold & Italic
    html = html.replace(/\*\*(.*?)\*\*/g, '<strong>$1</strong>');
    html = html.replace(/\*(.*?)\*/g, '<em>$1</em>');

    // Horizontal Rule
    html = html.replace(/^---$/gim, '<hr>');

    // Unordered Lists
    html = html.replace(/^\s*[-*]\s(.*)$/gim, '<ul><li>$1</li></ul>');
    html = html.replace(/<\/ul>\s?<ul>/g, '');

    // Links [text](url)
    html = html.replace(/\[([^\]]+)\]\((https?:[^)\s]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');

    // Paragraphs
    html = html.split('\n\n').map(p => {
      if (p.startsWith('<h') || p.startsWith('<pre') || p.startsWith('<ul') || p.startsWith('<blockquote') || p.startsWith('<hr')) {
        return p;
      }
      return `<p>${p.replace(/\n/g, '<br>')}</p>`;
    }).join('\n');

    return html;
  }

  // =========================================================================
  // Modal Management (Supports Stacked Modals)
  // =========================================================================

  const modalStack = [];

  /** Uploads and ZIP work must stay visible until they are done. */
  function isBusy() {
    return !!state.uploadController || state.jobRunning;
  }

  function canClose(modalId) {
    if (modalId === 'pinModal') return !state.pinRequired || state.isAuthenticated;
    if (modalId === 'uploadModal') return !state.uploadController;
    if (modalId === 'jobModal') return !state.jobRunning;
    return true;
  }

  function openModal(modalId, options = {}) {
    const modal = document.getElementById(modalId);
    if (!modal) return;
    if (!options.stack) {
      if (isBusy() && !['uploadModal', 'pinModal'].includes(modalId)) return;
      while (modalStack.length > 0) {
        closeModal();
      }
    }
    modal.classList.remove('hidden');
    if (!modalStack.includes(modalId)) {
      modalStack.push(modalId);
    }
    modal.style.zIndex = 1000 + modalStack.length;
    state.activeModal = modalId;
  }

  function closeModal(specificModalId = null) {
    let targetId = null;
    if (typeof specificModalId === 'string') {
      targetId = specificModalId;
      const idx = modalStack.indexOf(targetId);
      if (idx !== -1) modalStack.splice(idx, 1);
    } else {
      targetId = modalStack.pop() || state.activeModal;
    }
    if (targetId) {
      const modal = document.getElementById(targetId);
      if (modal) {
        modal.classList.add('hidden');
        if (targetId === 'previewModal') {
          state.previewToken++;
          clearPreview();
        }
      }
      state.activeModal = modalStack[modalStack.length - 1] || null;
    }
  }

  // =========================================================================
  // Shared Clipboard & Activity History Controllers
  // =========================================================================

  function isUrl(str) {
    if (!str || typeof str !== 'string') return false;
    const trimmed = str.trim();
    if (!/^https?:\/\//i.test(trimmed)) return false;
    try {
      new URL(trimmed);
      return true;
    } catch (_) {
      return false;
    }
  }

  function updateDraftSizeCounter() {
    let sizeBytes = 0;
    let label = '0 chars • 0 B';
    const LARGE_THRESHOLD = 500 * 1024; // 500 KB

    if (state.clipboardDraftMedia) {
      sizeBytes = state.clipboardDraftMedia.sizeBytes || 0;
      label = `${state.clipboardDraftMedia.type}: ${formatBytes(sizeBytes)}`;
    } else if (dom.clipTextInput) {
      const text = dom.clipTextInput.value;
      const chars = text.length;
      sizeBytes = new Blob([text]).size;
      label = `${chars} chars • ${formatBytes(sizeBytes)}`;
    }

    if (dom.clipSizeCounter) {
      dom.clipSizeCounter.textContent = label;
    }

    const isLarge = sizeBytes > LARGE_THRESHOLD;
    if (dom.clipLargeWarning) {
      dom.clipLargeWarning.classList.toggle('hidden', !isLarge);
    }
  }

  function setDraftMedia(file, forcedType = null) {
    if (!file) return;
    if (file.size > 7 * 1024 * 1024) {
      showToast(`${file.name || 'This file'} is too large for the clipboard (7 MB at most). Use Upload instead.`, 'warning', 6000);
      return;
    }
    const isImage = file.type.startsWith('image/') || /\.(png|jpe?g|gif|webp|bmp|svg|avif)$/i.test(file.name);
    const type = forcedType || (isImage ? 'IMAGE' : 'FILE');
    const reader = new FileReader();

    reader.onload = (e) => {
      const base64Data = e.target.result;
      const sizeBytes = file.size || new Blob([base64Data]).size;

      state.clipboardDraftMedia = {
        file: file,
        type: type,
        content: base64Data,
        sizeBytes: sizeBytes,
        fileName: file.name || `clip_${Date.now()}.${isImage ? 'png' : 'bin'}`
      };

      if (isImage) {
        if (dom.clipImageThumb) {
          dom.clipImageThumb.src = base64Data;
          dom.clipImageThumb.classList.remove('hidden');
        }
        if (dom.clipMediaIcon) dom.clipMediaIcon.classList.add('hidden');

        // Read dimensions
        const img = new Image();
        img.onload = () => {
          if (dom.clipMediaDimBadge) {
            dom.clipMediaDimBadge.textContent = `${img.naturalWidth}×${img.naturalHeight}px`;
          }
        };
        img.src = base64Data;
      } else {
        if (dom.clipImageThumb) dom.clipImageThumb.classList.add('hidden');
        if (dom.clipMediaIcon) dom.clipMediaIcon.classList.remove('hidden');
        if (dom.clipMediaDimBadge) dom.clipMediaDimBadge.textContent = '';
      }

      if (dom.clipMediaFileName) dom.clipMediaFileName.textContent = state.clipboardDraftMedia.fileName;
      if (dom.clipMediaTypeBadge) {
        dom.clipMediaTypeBadge.textContent = type;
        dom.clipMediaTypeBadge.className = `badge-clip-type badge-clip-${type.toLowerCase()}`;
      }
      if (dom.clipMediaSizeBadge) dom.clipMediaSizeBadge.textContent = formatBytes(sizeBytes);
      if (dom.clipMediaPreview) dom.clipMediaPreview.classList.remove('hidden');

      updateDraftSizeCounter();
    };

    reader.readAsDataURL(file);
  }

  function clearClipComposer() {
    if (dom.clipTextInput) dom.clipTextInput.value = '';
    state.clipboardDraftMedia = null;
    if (dom.clipMediaPreview) dom.clipMediaPreview.classList.add('hidden');
    if (dom.clipImageThumb) dom.clipImageThumb.src = '';
    if (dom.clipMediaDimBadge) dom.clipMediaDimBadge.textContent = '';
    updateDraftSizeCounter();
  }

  async function handleSendClipboard() {
    if (state.isReadOnly) {
      showToast('Clipboard sharing disabled: Server is in Read-Only mode', 'warning');
      return;
    }

    let clip = null;
    const LARGE_THRESHOLD = 500 * 1024; // 500 KB

    if (state.clipboardDraftMedia) {
      clip = {
        type: state.clipboardDraftMedia.type,
        content: state.clipboardDraftMedia.content,
        sizeBytes: state.clipboardDraftMedia.sizeBytes,
        fileName: state.clipboardDraftMedia.fileName
      };
    } else if (dom.clipTextInput) {
      const text = dom.clipTextInput.value.trim();
      if (!text) {
        showToast('Please type text or paste an image/file to share', 'warning');
        dom.clipTextInput.focus();
        return;
      }
      const type = isUrl(text) ? 'URL' : 'TEXT';
      const sizeBytes = new Blob([text]).size;
      clip = {
        type: type,
        content: text,
        sizeBytes: sizeBytes,
        fileName: null
      };
    }

    if (!clip) return;

    // Check Large Size Threshold (> 500 KB)
    if (clip.sizeBytes > LARGE_THRESHOLD) {
      state.pendingLargeClip = clip;
      const sizeMb = (clip.sizeBytes / (1024 * 1024)).toFixed(2) + ' MB';
      if (dom.largeClipSize) dom.largeClipSize.textContent = `${sizeMb} (${formatBytes(clip.sizeBytes)})`;
      openModal('largeClipModal', { stack: true });
      return;
    }

    await executeSendClip(clip);
  }

  async function executeSendClip(clip) {
    const btn = dom.btnClipSend;
    const originalText = btn ? btn.innerHTML : '';
    if (btn) {
      btn.disabled = true;
      btn.innerHTML = `<span class="spinner-sm"></span><span>Pushing to Phone...</span>`;
    }

    try {
      const res = await api.sendClipboard(clip);
      if (res && res.success) {
        showToast(clip.type === 'FILE' ? 'Sent to the phone. Save it there from Clipboard.' : 'Copied to the phone', 'success');
        clearClipComposer();
        await fetchAndRenderClipboard();
      } else {
        showToast('Failed to push clipboard item to phone', 'error');
      }
    } catch (err) {
      showToast('Error sharing clipboard item: ' + err.message, 'error');
    } finally {
      if (btn) {
        btn.disabled = false;
        btn.innerHTML = originalText;
      }
    }
  }

  async function pasteFromSystemClipboard() {
    try {
      if (navigator.clipboard && navigator.clipboard.readText) {
        const text = await navigator.clipboard.readText();
        if (text) {
          dom.clipTextInput.value = text;
          updateDraftSizeCounter();
          showToast('Pasted from system clipboard', 'info');
          return;
        }
      }
      showToast('Clipboard is empty or permission denied. Press Ctrl+V to paste', 'info');
    } catch (e) {
      showToast('Clipboard access denied. Please press Ctrl+V directly to paste', 'info');
    }
  }

  async function copyLatestFromDevice() {
    if (!state.clipboardHistory || state.clipboardHistory.length === 0) {
      await fetchAndRenderClipboard(true);
    }

    const texts = state.clipboardHistory.filter(it => it.type === 'TEXT' || it.type === 'URL');
    const latest = texts.find(it => it.source === 'device') || texts[0];
    if (!latest) {
      showToast('No text from the phone yet', 'warning');
      return;
    }
    await copyWithToast(latest.content, 'Copied to this computer');
  }



  async function fetchAndRenderClipboard(silent = false) {
    let data;
    try {
      data = await api.getClipboard();
    } catch (e) {
      if (!silent) showToast(`Could not load the clipboard: ${e.message}`, 'error');
      return;
    }
    const changed = !data.etag || data.etag !== state.clipEtag;
    state.clipEtag = data.etag;
    state.clipboardHistory = data.items;

    if (state.seenClips) {
      const fresh = data.items.filter(it => it.source === 'device' && !state.seenClips.has(it.id));
      if (fresh.length > 3) showToast(`${fresh.length} new items from the phone. Open Clipboard to see them.`, 'info', 6000);
      else fresh.reverse().forEach(showClipCard);
    }
    state.seenClips = state.seenClips || new Set();
    data.items.forEach(it => state.seenClips.add(it.id));

    // Redrawing every few seconds would undo text selections and scrolling in the list.
    if (changed || !silent) {
      updateClipboardBadges(data.items.length);
      if (state.activeModal === 'clipboardModal') renderClipboardHistory();
    }
  }

  function updateClipboardBadges(count) {
    if (dom.clipboardBadgeCount) {
      dom.clipboardBadgeCount.textContent = count > 99 ? '99+' : count;
      dom.clipboardBadgeCount.classList.toggle('hidden', count <= 0);
    }
    if (dom.sidebarClipboardCount) {
      dom.sidebarClipboardCount.textContent = count > 99 ? '99+' : count;
      dom.sidebarClipboardCount.classList.toggle('hidden', count <= 0);
    }
    if (dom.clipHistoryCountPill) {
      dom.clipHistoryCountPill.textContent = `${count} ${count === 1 ? 'item' : 'items'}`;
    }
  }

  /**
   * Whether this browser can copy a picture by script. Over plain http the usual way is missing, but
   * Chrome and Edge copy the picture of a page that shows nothing else. Elsewhere people have to
   * right-click it.
   */
  const canCopyImages = (window.isSecureContext && !!window.ClipboardItem) || /Chrome\//.test(navigator.userAgent);
  const COPYABLE_IMAGES = ['image/png', 'image/jpeg', 'image/webp', 'image/gif', 'image/bmp'];

  function canCopyClip(type) {
    return type === 'TEXT' || type === 'URL' || (type === 'IMAGE' && canCopyImages);
  }

  /** Shows the picture that is being copied. A click only counts for frames that exist at that moment. */
  let copyFrame = null;

  function initImageCopy() {
    if (!canCopyImages || window.isSecureContext) return;
    copyFrame = document.createElement('iframe');
    copyFrame.className = 'copy-frame';
    copyFrame.tabIndex = -1;
    copyFrame.setAttribute('aria-hidden', 'true');
    document.body.appendChild(copyFrame);
  }

  async function copyImage(url) {
    const blob = await (await fetch(url)).blob();
    // Anything else, such as SVG, could run scripts in the frame below.
    if (!COPYABLE_IMAGES.includes(blob.type)) throw new Error('This kind of picture cannot be copied');
    const blobUrl = URL.createObjectURL(blob);
    try {
      if (window.isSecureContext && window.ClipboardItem) {
        const img = new Image();
        img.src = blobUrl;
        await img.decode();
        const canvas = document.createElement('canvas');
        canvas.width = img.naturalWidth;
        canvas.height = img.naturalHeight;
        canvas.getContext('2d').drawImage(img, 0, 0);
        const png = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'));
        await navigator.clipboard.write([new ClipboardItem({ 'image/png': png })]);
        return;
      }
      const loaded = new Promise(resolve => { copyFrame.onload = resolve; });
      copyFrame.src = blobUrl;
      await loaded;
      const focused = document.activeElement;
      copyFrame.contentWindow.focus(); // Chrome only copies from the focused frame
      const ok = copyFrame.contentDocument.execCommand('copy');
      if (focused && focused.focus) focused.focus();
      copyFrame.onload = null;
      copyFrame.src = 'about:blank';
      if (!ok) throw new Error('The browser refused');
    } finally {
      URL.revokeObjectURL(blobUrl);
    }
  }

  async function copyImageWithToast(url) {
    try {
      await copyImage(url);
      showToast('Image copied', 'success', 2000);
      return true;
    } catch (_) {
      showToast('Could not copy it. Right-click the picture and choose "Copy image".', 'error');
      return false;
    }
  }

  // =========================================================================
  // Cards for things that arrive from the phone
  // =========================================================================

  /** Actions: { label, run } or { label, href } for a link that opens in a new tab. */
  function showPhoneCard({ title, name, image = '', actions, duration }) {
    const old = dom.toastContainer.querySelectorAll('.phone-card');
    if (old.length >= 3) old[0].remove();

    const card = document.createElement('div');
    card.className = 'toast phone-card';
    card.innerHTML = `
      ${image ? `<img class="phone-card-image" src="${escapeHtml(image)}" alt="${escapeHtml(name)}">` : ''}
      <div class="phone-card-body">
        <div class="phone-card-title">${escapeHtml(title)}</div>
        <div class="phone-card-name">${escapeHtml(name)}</div>
        <div class="phone-card-actions"></div>
      </div>
      <button class="toast-close" aria-label="Close">&times;</button>
    `;
    const bar = card.querySelector('.phone-card-actions');
    actions.forEach(({ label, run, href }) => {
      const button = document.createElement(href ? 'a' : 'button');
      button.className = 'btn btn-sm btn-secondary';
      button.textContent = label;
      if (href) Object.assign(button, { href, target: '_blank', rel: 'noopener noreferrer' });
      else button.addEventListener('click', run);
      bar.appendChild(button);
    });
    if (image && !canCopyImages) {
      const hint = document.createElement('span');
      hint.className = 'phone-card-hint';
      hint.textContent = 'To copy: right-click the picture → Copy image';
      bar.appendChild(hint);
    }

    let timer = null;
    const startTimer = () => { timer = setTimeout(() => card.remove(), duration); };
    card.addEventListener('mouseenter', () => clearTimeout(timer));
    card.addEventListener('mouseleave', startTimer);
    card.querySelector('.toast-close').addEventListener('click', () => card.remove());
    dom.toastContainer.appendChild(card);
    startTimer();
  }

  /** Copy, Save and Open for a file on the phone. `file` has a name, a size and an address. */
  function fileActions(file, isImage) {
    const category = getCategory(file);
    const actions = [];
    if (isImage && canCopyImages) actions.push({ label: 'Copy image', run: () => copyImageWithToast(file.url) });
    actions.push({ label: 'Save', run: () => saveShared(file) });
    if (!file.isFolder && !['other', 'apk', 'archive'].includes(category)) {
      actions.push({ label: 'Open', run: () => openPreviewModal(file, { stack: true }) });
    }
    return actions;
  }

  function saveShared(file) {
    startDownload(file.url.startsWith('/') ? `${file.url}&download=1` : file.url, file.isFolder ? `${file.name}.zip` : file.name);
  }

  function clipAsFile(item) {
    const name = item.fileName || (item.type === 'IMAGE' ? 'image.png' : 'file.bin');
    return {
      name, path: name, extension: getExtension(name) || (item.type === 'IMAGE' ? 'png' : ''),
      size: item.sizeBytes, mime: '', url: item.fileUrl || item.content, isFolder: !!item.isFolder
    };
  }

  function showClipCard(item) {
    if (item.type === 'IMAGE' || item.type === 'FILE') {
      const file = clipAsFile(item);
      const isImage = item.type === 'IMAGE';
      showPhoneCard({
        title: isImage ? 'Picture from phone' : 'File from phone',
        name: `${file.name} (${formatBytes(file.size)})`,
        image: isImage ? file.url : '',
        actions: fileActions(file, isImage),
        duration: 20000
      });
      return;
    }
    const actions = [{ label: 'Copy', run: () => copyWithToast(item.content, 'Copied to this computer') }];
    if (item.type === 'URL' && isUrl(item.content)) actions.push({ label: 'Open', href: item.content });
    showPhoneCard({
      title: item.type === 'URL' ? 'Link from phone' : 'Text from phone',
      name: item.content.slice(0, 200), actions, duration: 10000
    });
  }

  function showScreenshotCard({ id, name, size }) {
    if (live.shots.has(id)) return; // Reported by both the stream and the fallback
    live.shots.add(id);
    const file = { name, path: name, extension: getExtension(name), size, mime: '', url: `/api/shared?id=${encodeURIComponent(id)}` };
    showPhoneCard({ title: 'New screenshot', name, image: file.url, actions: fileActions(file, true), duration: 30000 });
  }

  // =========================================================================
  // Live updates: the phone reports news at once, asking for it is the fallback
  // =========================================================================

  const live = { source: null, connected: false, lastId: '', lastNews: 0, lastSync: 0, checks: 0, clipTimer: null, shots: new Set() };

  const news = {
    clipboard() {
      clearTimeout(live.clipTimer); // Several clips may arrive together
      live.clipTimer = setTimeout(() => fetchAndRenderClipboard(true), 60);
    },
    activity() {
      if (state.activeModal === 'activityModal') fetchAndRenderActivity();
    },
    screenshot: showScreenshotCard,
    info: () => api.getInfo()
  };

  function canSync() {
    return !document.hidden && (!state.pinRequired || state.isAuthenticated);
  }

  function connectLive() {
    if (live.source || !canSync()) return;
    const source = new EventSource(`/api/events?since=${live.lastId}`);
    live.source = source;
    source.onopen = () => {
      live.connected = true;
      live.lastNews = Date.now();
      live.checks = 0;
      setLinkState(true);
      syncClipboard(); // For whatever changed while there was no connection
    };
    source.onerror = () => {
      live.connected = false;
      // The browser connects again by itself, except after a refusal.
      if (source.readyState === EventSource.CLOSED) disconnectLive();
    };
    for (const type of ['hello', 'ping', ...Object.keys(news)]) {
      source.addEventListener(type, (e) => {
        live.lastNews = Date.now();
        if (e.lastEventId) live.lastId = e.lastEventId;
        if (news[type]) news[type](JSON.parse(e.data));
      });
    }
  }

  function disconnectLive() {
    if (live.source) live.source.close();
    live.source = null;
    live.connected = false;
  }

  async function pollNews() {
    try {
      const res = await fetch(`/api/events?poll=1&since=${live.lastId}`);
      setLinkState(true);
      if (res.status === 401) return syncClipboard(); // Asks for the PIN
      if (!res.ok) return;
      const { last, events } = await res.json();
      live.lastId = last;
      events.filter(e => e.type === 'screenshot' || e.type === 'info').forEach(e => news[e.type](e.data));
      news.activity();
    } catch (_) {
      setLinkState(false);
      return;
    }
    syncClipboard();
  }

  function syncClipboard() {
    live.lastSync = Date.now();
    return fetchAndRenderClipboard(true);
  }

  /** Runs every few seconds. With a working stream it has almost nothing to do. */
  function syncNow() {
    if (!canSync()) {
      // A browser allows 6 connections to the phone for all tabs together, so hidden ones give theirs up.
      disconnectLive();
      live.checks = 0;
      return;
    }
    if (live.connected && Date.now() - live.lastNews > 40000) disconnectLive(); // Died without a word
    connectLive();
    if (!live.connected && live.checks++ > 0) pollNews();
    else if (Date.now() - live.lastSync > 60000) syncClipboard();
  }

  function setLinkState(isOnline) {
    dom.serverStatusDot.classList.toggle('online', isOnline);
    dom.serverStatusDot.classList.toggle('offline', !isOnline);
    dom.serverIpBadge.textContent = isOnline ? 'LAN Connected' : 'Not connected';
  }

  function renderClipboardHistory() {
    const container = dom.clipHistoryList;
    if (!container) return;

    let items = state.clipboardHistory || [];

    // Filter by type
    if (state.clipboardFilter && state.clipboardFilter !== 'all') {
      items = items.filter(it => it.type === state.clipboardFilter);
    }

    // Filter by search
    if (state.clipboardSearch) {
      const q = state.clipboardSearch.toLowerCase();
      items = items.filter(it => {
        return (it.content && it.content.toLowerCase().includes(q)) ||
               (it.fileName && it.fileName.toLowerCase().includes(q)) ||
               (it.type && it.type.toLowerCase().includes(q)) ||
               (it.source && it.source.toLowerCase().includes(q));
      });
    }

    if (items.length === 0) {
      container.innerHTML = '';
      if (dom.clipHistoryEmpty) dom.clipHistoryEmpty.classList.remove('hidden');
      return;
    }

    if (dom.clipHistoryEmpty) dom.clipHistoryEmpty.classList.add('hidden');

    container.innerHTML = items.map((item, index) => {
      const isLatest = index === 0;
      const sizeStr = item.formattedSize || formatBytes(item.sizeBytes || 0);
      const timeStr = item.formattedDate || formatDate(item.timestamp);
      const isDevice = (item.source || 'device').toLowerCase() === 'device';
      const sourceBadgeHtml = isDevice
        ? `<span class="badge-source badge-source-device" title="Created on Android device">📱 Device</span>`
        : `<span class="badge-source badge-source-web" title="Created in Web Browser">💻 Web Browser</span>`;
      
      const largeBadgeHtml = item.isLarge
        ? `<span class="badge-clip-large" title="Large item exceeding 500 KB">⚠️ Large</span>`
        : '';

      const type = (item.type || 'TEXT').toUpperCase();
      let typeBadgeClass = 'badge-clip-text';
      if (type === 'URL') typeBadgeClass = 'badge-clip-url';
      if (type === 'IMAGE') typeBadgeClass = 'badge-clip-image';
      if (type === 'FILE') typeBadgeClass = 'badge-clip-file';

      const typeBadgeHtml = `<span class="badge-clip-type ${typeBadgeClass}">${type}</span>`;

      // Content rendering based on type
      let contentHtml = '';
      if (type === 'URL' && isUrl(item.content)) {
        const urlSafe = escapeHtml(item.content);
        contentHtml = `
          <a href="${urlSafe}" target="_blank" rel="noopener noreferrer" class="clip-content-url" title="Open URL in new tab">
            <svg class="svg-icon" viewBox="0 0 24 24"><path d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>
            <span>${urlSafe}</span>
          </a>
        `;
      } else if (type === 'IMAGE') {
        const src = item.fileUrl ? escapeHtml(`${item.fileUrl}&thumb=1`)
          : item.content.startsWith('data:image/') ? escapeHtml(item.content) : '';
        const name = escapeHtml(item.fileName || 'image.png');
        contentHtml = `
          <div class="clip-content-image">
            <img src="${src}" alt="${name}" class="clip-img-thumb" data-id="${item.id}" title="Click to view full image">
            <div class="clip-media-meta">
              <span class="clip-file-name">${name}</span>
              <span class="badge-clip-size">${sizeStr}</span>
            </div>
          </div>
        `;
      } else if (type === 'FILE') {
        const name = escapeHtml(item.fileName || 'file');
        contentHtml = `
          <div class="clip-content-file">
            <svg class="svg-icon file-icon" viewBox="0 0 24 24"><path d="M7 21h10a2 2 0 002-2V9l-5-5H7a2 2 0 00-2 2v13a2 2 0 002 2z" stroke="currentColor" stroke-width="2"/><path d="M14 4v5h5" stroke="currentColor" stroke-width="2"/></svg>
            <span class="clip-file-name">${name}</span>
            <span class="badge-clip-size">${sizeStr}</span>
          </div>
        `;
      } else {
        // Text
        const textSafe = escapeHtml(item.content.length > 3000 ? item.content.slice(0, 3000) + '…' : item.content);
        contentHtml = `<div class="clip-content-text">${textSafe}</div>`;
      }

      return `
        <div class="clip-item-card ${isLatest ? 'is-latest' : ''}" data-id="${item.id}">
          <div class="clip-item-top">
            <div class="clip-item-meta-left">
              ${typeBadgeHtml}
              ${sourceBadgeHtml}
              ${largeBadgeHtml}
            </div>
            <div class="clip-item-meta-right">
              <span class="badge-clip-size">${sizeStr}</span>
              <span>&bull;</span>
              <span title="${new Date(item.timestamp).toLocaleString()}">${timeStr}</span>
            </div>
          </div>

          <div class="clip-item-body">
            ${contentHtml}
          </div>

          <div class="clip-item-bottom">
            <div class="clip-item-bottom-left">
              ${type === 'TEXT' ? `${item.content.length} chars` : ''}
            </div>
            <div class="clip-item-bottom-right">
              ${type === 'IMAGE' || type === 'FILE' ? `
                <button type="button" class="btn btn-sm btn-secondary btn-clip-download" data-id="${item.id}" title="Download file">
                  <svg class="svg-icon" viewBox="0 0 24 24"><path d="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-4l-4 4m0 0l-4-4m4 4V4" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
                  <span>Download</span>
                </button>
              ` : ''}
              <button type="button" class="btn btn-sm btn-secondary btn-clip-copy ${canCopyClip(type) ? '' : 'hidden'}" data-id="${item.id}" title="Copy to clipboard">
                <svg class="svg-icon" viewBox="0 0 24 24"><path d="M8 7v8a2 2 0 002 2h6M8 7V5a2 2 0 012-2h4.586a1 1 0 01.707.293l4.414 4.414a1 1 0 01.293.707V15a2 2 0 01-2 2h-2M8 7H6a2 2 0 00-2 2v10a2 2 0 002 2h8a2 2 0 002-2v-2" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>
                <span>Copy</span>
              </button>
              <button type="button" class="btn-icon btn-sm btn-danger-soft btn-clip-delete write-action-group" data-id="${item.id}" title="Delete clip">
                <svg class="svg-icon" viewBox="0 0 24 24"><path d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
              </button>
            </div>
          </div>
        </div>
      `;
    }).join('');

    // Bind item card buttons
    container.querySelectorAll('.btn-clip-copy').forEach(btn => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-id');
        const item = state.clipboardHistory.find(it => it.id === id);
        if (!item) return;

        if (item.type === 'IMAGE') {
          if (!await copyImageWithToast(item.fileUrl || item.content)) return;
        } else if (!await copyWithToast(item.content, 'Copied to this computer')) {
          return;
        }

        const origHtml = btn.innerHTML;
        btn.classList.add('btn-copied');
        btn.innerHTML = '<span>✓ Copied</span>';

        setTimeout(() => {
          btn.classList.remove('btn-copied');
          btn.innerHTML = origHtml;
        }, 2000);
      });
    });

    container.querySelectorAll('.btn-clip-delete').forEach(btn => {
      btn.addEventListener('click', async () => {
        const id = btn.getAttribute('data-id');
        if (!id) return;
        try {
          await api.deleteClipboard(id);
          await fetchAndRenderClipboard();
        } catch (e) {
          showToast(`Could not delete: ${e.message}`, 'error');
        }
      });
    });

    container.querySelectorAll('.btn-clip-download').forEach(btn => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-id');
        const item = state.clipboardHistory.find(it => it.id === id);
        if (!item) return;

        saveShared(clipAsFile(item));
      });
    });

    container.querySelectorAll('.clip-img-thumb').forEach(img => {
      img.addEventListener('click', () => {
        const id = img.getAttribute('data-id');
        const item = state.clipboardHistory.find(it => it.id === id);
        if (!item) return;

        openPreviewModal(clipAsFile(item), { stack: true });
      });
    });
  }

  function initClipboardDragAndDrop() {
    const card = dom.clipComposerCard;
    const wrapper = card ? card.querySelector('.clip-textarea-wrapper') : null;
    if (!card || !wrapper) return;

    ['dragenter', 'dragover'].forEach(name => {
      card.addEventListener(name, (e) => {
        e.preventDefault();
        e.stopPropagation();
        wrapper.classList.add('drag-over');
      });
    });

    ['dragleave', 'drop'].forEach(name => {
      card.addEventListener(name, (e) => {
        e.preventDefault();
        e.stopPropagation();
        wrapper.classList.remove('drag-over');
      });
    });

    card.addEventListener('drop', (e) => {
      const dt = e.dataTransfer;
      if (!dt) return;

      if (dt.files && dt.files.length > 0) {
        const file = dt.files[0];
        setDraftMedia(file);
      } else {
        const text = dt.getData('text');
        if (text) {
          dom.clipTextInput.value = text;
          updateDraftSizeCounter();
        }
      }
    });
  }

  function initGlobalPasteListener() {
    window.addEventListener('paste', (e) => {
      const clipboardData = e.clipboardData;
      if (!clipboardData) return;

      const items = clipboardData.items;
      if (!items) return;

      // 1. Look for images/files first
      for (let i = 0; i < items.length; i++) {
        const item = items[i];
        if (item.type.indexOf('image') !== -1) {
          e.preventDefault();
          const file = item.getAsFile();
          if (file) {
            openModal('clipboardModal');
            setDraftMedia(file, 'IMAGE');
            return;
          }
        } else if (item.kind === 'file') {
          e.preventDefault();
          const file = item.getAsFile();
          if (file) {
            openModal('clipboardModal');
            setDraftMedia(file, 'FILE');
            return;
          }
        }
      }

      // 2. Plain text handling
      const isInput = ['INPUT', 'TEXTAREA'].includes(document.activeElement.tagName);
      if (isInput) {
        if (document.activeElement === dom.clipTextInput) {
          setTimeout(updateDraftSizeCounter, 10);
        }
        return; // Allow native paste into active input
      }

      // If user pasted text on the page outside any input, populate clipboard composer!
      const text = clipboardData.getData('text');
      if (text && text.trim().length > 0) {
        openModal('clipboardModal');
        dom.clipTextInput.value = text;
        updateDraftSizeCounter();
      }
    });
  }

  async function fetchAndRenderActivity() {
    const container = dom.activityList;
    if (!container) return;

    try {
      const logs = await api.getActivity();
      state.activityLogs = Array.isArray(logs) ? logs : [];

      let list = state.activityLogs;

      // Filter by actionType
      if (state.activityFilter && state.activityFilter !== 'all') {
        if (state.activityFilter === 'OTHER') {
          const mainTypes = ['UPLOAD', 'DOWNLOAD', 'DELETE', 'CLIPBOARD_SYNC'];
          list = list.filter(l => !mainTypes.includes((l.actionType || '').toUpperCase()));
        } else {
          list = list.filter(l => (l.actionType || '').toUpperCase() === state.activityFilter);
        }
      }

      if (list.length === 0) {
        container.innerHTML = '';
        if (dom.activityEmpty) dom.activityEmpty.classList.remove('hidden');
        return;
      }

      if (dom.activityEmpty) dom.activityEmpty.classList.add('hidden');

      container.innerHTML = list.map(item => {
        const actionType = (item.actionType || 'OTHER').toUpperCase();
        const success = item.success !== false;
        const timeStr = item.formattedDate || formatDate(item.timestamp);
        
        let typeBadgeClass = 'badge-act-other';
        let iconSvg = ICONS.info;

        if (actionType.includes('UPLOAD')) {
          typeBadgeClass = 'badge-act-upload';
          iconSvg = '<svg class="svg-icon color-emerald" viewBox="0 0 24 24"><path d="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-8l-4-4m0 0L8 8m4-4v12" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';
        } else if (actionType.includes('DOWNLOAD')) {
          typeBadgeClass = 'badge-act-download';
          iconSvg = '<svg class="svg-icon color-blue" viewBox="0 0 24 24"><path d="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-4l-4 4m0 0l-4-4m4 4V4" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';
        } else if (actionType.includes('DELETE')) {
          typeBadgeClass = 'badge-act-delete';
          iconSvg = '<svg class="svg-icon color-rose" viewBox="0 0 24 24"><path d="M19 7l-.867 12.142A2 2 0 0116.138 21H7.862a2 2 0 01-1.995-1.858L5 7m5 4v6m4-6v6m1-10V4a1 1 0 00-1-1h-4a1 1 0 00-1 1v3M4 7h16" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';
        } else if (actionType.includes('CLIPBOARD')) {
          typeBadgeClass = 'badge-act-clipboard';
          iconSvg = '<svg class="svg-icon color-purple" viewBox="0 0 24 24"><path d="M9 5H7a2 2 0 00-2 2v12a2 2 0 002 2h10a2 2 0 002-2V7a2 2 0 00-2-2h-2M9 5a2 2 0 002 2h2a2 2 0 002-2M9 5a2 2 0 012-2h2a2 2 0 012 2" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';
        } else if (actionType.includes('RENAME')) {
          typeBadgeClass = 'badge-act-rename';
          iconSvg = '<svg class="svg-icon color-amber" viewBox="0 0 24 24"><path d="M11 5H6a2 2 0 00-2 2v11a2 2 0 002 2h11a2 2 0 002-2v-5m-1.414-9.414a2 2 0 112.828 2.828L11.828 15H9v-2.828l8.586-8.586z" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';
        } else if (actionType.includes('MKDIR') || actionType.includes('FOLDER')) {
          typeBadgeClass = 'badge-act-mkdir';
          iconSvg = '<svg class="svg-icon color-indigo" viewBox="0 0 24 24"><path d="M9 13h6m-3-3v6m-7 4h14a2 2 0 002-2V9a2 2 0 00-2-2h-6l-2-2H5a2 2 0 00-2 2v10a2 2 0 002 2z" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>';
        }

        return `
          <div class="activity-item">
            <div class="activity-item-icon">
              ${iconSvg}
            </div>
            <div class="activity-item-content">
              <div class="activity-item-title-row">
                <span class="activity-item-title">${escapeHtml(item.description || actionType)}</span>
                <span class="activity-item-time" title="${new Date(item.timestamp).toLocaleString()}">${timeStr}</span>
              </div>
              ${item.details ? `<div class="activity-item-desc mono">${escapeHtml(item.details)}</div>` : ''}
              <div class="activity-item-badges">
                <span class="badge-act ${typeBadgeClass}">${actionType}</span>
                <span class="badge-act-status ${success ? 'success' : 'failed'}">${success ? 'Success' : 'Failed'}</span>
              </div>
            </div>
          </div>
        `;
      }).join('');
    } catch (e) {
      console.warn('Failed to load activity log', e);
    }
  }

  // =========================================================================
  // Event Listeners & Initialization
  // =========================================================================

  function bindEvents() {
    // Theme toggle
    dom.themeToggleBtn.addEventListener('click', () => {
      setTheme(state.theme === 'dark' ? 'light' : 'dark');
    });

    // Mobile Sidebar Drawer
    dom.sidebarToggleBtn.addEventListener('click', () => {
      dom.sidebar.classList.add('open');
      dom.sidebarBackdrop.classList.add('active');
    });

    const closeSidebar = () => {
      dom.sidebar.classList.remove('open');
      dom.sidebarBackdrop.classList.remove('active');
    };
    dom.sidebarCloseBtn.addEventListener('click', closeSidebar);
    dom.sidebarBackdrop.addEventListener('click', closeSidebar);

    // Sidebar Bookmarks Navigation
    dom.sidebar.querySelectorAll('.nav-item').forEach(el => {
      el.addEventListener('click', (e) => {
        const path = el.getAttribute('data-path');
        if (path) {
          e.preventDefault();
          loadDirectory(path);
          closeSidebar();
        }
      });
    });

    // Category Filter Pills
    document.querySelectorAll('.cat-pill').forEach(pill => {
      pill.addEventListener('click', () => {
        document.querySelectorAll('.cat-pill').forEach(p => p.classList.remove('active'));
        pill.classList.add('active');
        state.categoryFilter = pill.getAttribute('data-category');
        applyFilterAndSort();
      });
    });

    // Search input instant filter
    dom.searchInput.addEventListener('input', () => {
      state.searchQuery = dom.searchInput.value;
      dom.searchClearBtn.classList.toggle('hidden', !state.searchQuery);
      applyFilterAndSort();
    });

    dom.searchClearBtn.addEventListener('click', () => {
      dom.searchInput.value = '';
      state.searchQuery = '';
      dom.searchClearBtn.classList.add('hidden');
      applyFilterAndSort();
      dom.searchInput.focus();
    });

    // View Switch buttons
    dom.viewListBtn.addEventListener('click', () => { setViewMode('table'); renderFileViews(); });
    dom.viewGridBtn.addEventListener('click', () => { setViewMode('grid'); renderFileViews(); });

    dom.showHiddenToggle.checked = state.showHidden;
    dom.showHiddenToggle.addEventListener('change', () => {
      state.showHidden = dom.showHiddenToggle.checked;
      localStorage.setItem('hrm_show_hidden', state.showHidden ? '1' : '0');
      clearSelection();
      applyFilterAndSort();
    });

    // Navigation Buttons
    dom.goUpBtn.addEventListener('click', () => {
      if (state.parentPath) loadDirectory(state.parentPath);
    });

    dom.refreshBtn.addEventListener('click', () => {
      loadDirectory(state.currentPath);
      api.getInfo();
    });

    dom.copyPathBtn.addEventListener('click', () => {
      copyWithToast(state.currentPath, 'Path copied');
    });

    // Sort Dropdown
    dom.sortSelect.addEventListener('change', () => {
      const val = dom.sortSelect.value;
      const [col, dir] = val.split('-');
      state.sortColumn = col;
      state.sortDirection = dir;
      localStorage.setItem('hrm_sort_col', col);
      localStorage.setItem('hrm_sort_dir', dir);
      updateSortHeaders();
      applyFilterAndSort();
    });

    // Table Header Sort Clicks
    dom.fileTable.querySelectorAll('th.sortable').forEach(th => {
      th.addEventListener('click', () => {
        const col = th.getAttribute('data-sort');
        if (state.sortColumn === col) {
          state.sortDirection = state.sortDirection === 'asc' ? 'desc' : 'asc';
        } else {
          state.sortColumn = col;
          state.sortDirection = 'asc';
        }
        localStorage.setItem('hrm_sort_col', state.sortColumn);
        localStorage.setItem('hrm_sort_dir', state.sortDirection);
        dom.sortSelect.value = `${state.sortColumn}-${state.sortDirection}`;
        updateSortHeaders();
        applyFilterAndSort();
      });
    });

    // Action Toolbar Write Buttons
    dom.btnUploadFile.addEventListener('click', () => {
      if (state.isReadOnly) {
        showToast('Upload disabled: Server is in Read-Only mode', 'warning');
        return;
      }
      dom.fileInput.click();
    });

    dom.fileInput.addEventListener('change', () => {
      if (dom.fileInput.files.length > 0) {
        const list = Array.from(dom.fileInput.files).map(f => ({ file: f, path: f.name }));
        startUpload(list);
        dom.fileInput.value = '';
      }
    });

    dom.btnUploadFolder.addEventListener('click', () => {
      if (state.isReadOnly) {
        showToast('Upload disabled: Server is in Read-Only mode', 'warning');
        return;
      }
      dom.folderInput.click();
    });

    dom.folderInput.addEventListener('change', () => {
      if (dom.folderInput.files.length > 0) {
        const list = Array.from(dom.folderInput.files).map(f => ({
          file: f,
          path: f.webkitRelativePath || f.name
        }));
        startUpload(list);
        dom.folderInput.value = '';
      }
    });

    dom.btnNewFolder.addEventListener('click', promptNewFolder);

    dom.btnDownloadFolderZip.addEventListener('click', () => {
      triggerDownloadZip(state.currentPath);
    });

    dom.btnSelectAll.addEventListener('click', selectAllFiles);
    dom.masterCheckbox.addEventListener('change', selectAllFiles);

    // Batch Actions Bar
    dom.btnClearSelection.addEventListener('click', clearSelection);

    dom.btnBatchDownload.addEventListener('click', () => {
      if (state.selectedFiles.size > 0) {
        const items = selectedItems();
        // A single file does not need to be packed into a ZIP first.
        if (items.length === 1 && !items[0].isDirectory) triggerDownload(items[0]);
        else triggerDownloadZip(state.currentPath, items.map(f => f.path));
      }
    });

    const selectedItems = () => state.files.filter(f => state.selectedFiles.has(f.path));
    dom.btnBatchCompress.addEventListener('click', () => promptCompress(selectedItems()));
    dom.btnBatchRename.addEventListener('click', () => promptRename(selectedItems()[0]));
    dom.btnArchiveExtract.addEventListener('click', () => extractFromArchive(state.archive.folder ? [state.archive.folder] : null));
    dom.btnArchiveDownload.addEventListener('click', () => triggerDownload(state.archive.file));
    dom.btnPreviewPrev.addEventListener('click', () => stepPreview(-1));
    dom.btnPreviewNext.addEventListener('click', () => stepPreview(1));

    dom.btnBatchDelete.addEventListener('click', () => {
      if (state.selectedFiles.size > 0) {
        const items = state.files.filter(f => state.selectedFiles.has(f.path));
        promptDelete(items);
      }
    });

    // Upload Modal Cancel
    dom.btnCancelUpload.addEventListener('click', () => {
      if (state.uploadController) state.uploadController.abort();
      else closeModal('uploadModal');
    });

    // PIN Authentication
    dom.authBadge.addEventListener('click', () => {
      openModal('pinModal');
      dom.pinInput.focus();
    });

    dom.pinToggleVisBtn.addEventListener('click', () => {
      dom.pinInput.type = dom.pinInput.type === 'password' ? 'text' : 'password';
    });

    dom.pinSubmitBtn.addEventListener('click', async () => {
      const pin = dom.pinInput.value.trim();
      if (!pin || dom.pinSubmitBtn.disabled) return;
      dom.pinSubmitBtn.disabled = true;
      const problem = await api.auth(pin);
      dom.pinInput.value = '';
      dom.pinSubmitBtn.disabled = false;
      if (!problem) {
        dom.pinErrorMsg.classList.add('hidden');
        return;
      }
      dom.pinErrorMsg.textContent = problem.error;
      dom.pinErrorMsg.classList.remove('hidden');
      dom.pinInput.classList.add('shake');
      setTimeout(() => dom.pinInput.classList.remove('shake'), 400);
      if (problem.retryAfter) countDownPinWait(problem.retryAfter);
    });

    const countDownPinWait = (seconds) => {
      const end = Date.now() + seconds * 1000;
      const tick = () => {
        const left = Math.ceil((end - Date.now()) / 1000);
        dom.pinSubmitBtn.disabled = left > 0;
        dom.pinErrorMsg.classList.remove('hidden');
        dom.pinErrorMsg.textContent = left > 0
          ? `Too many wrong PINs. Try again in ${left < 60 ? `${left} s` : `${Math.ceil(left / 60)} min`}.`
          : 'You can try again now.';
        if (left > 0) setTimeout(tick, 500);
      };
      tick();
    };

    // PIN Keypad clicks
    document.querySelectorAll('.btn-key').forEach(btn => {
      btn.addEventListener('click', () => {
        const key = btn.getAttribute('data-key');
        if (key === 'clear') {
          dom.pinInput.value = '';
        } else if (key === 'backspace') {
          dom.pinInput.value = dom.pinInput.value.slice(0, -1);
        } else {
          dom.pinInput.value += key;
        }
        dom.pinErrorMsg.classList.add('hidden');
      });
    });

    // Modal Close Buttons
    document.querySelectorAll('.modal-close-btn').forEach(btn => {
      btn.addEventListener('click', () => closeModal());
    });

    // Click outside modal card to close
    document.querySelectorAll('.modal-overlay').forEach(modal => {
      modal.addEventListener('click', (e) => {
        if (e.target === modal) {
          if (canClose(modal.id)) closeModal(modal.id);
        }
      });
    });

    // Header & Sidebar Clipboard / Activity Navigation
    if (dom.headerClipboardBtn) {
      dom.headerClipboardBtn.addEventListener('click', () => {
        openModal('clipboardModal');
        fetchAndRenderClipboard();
      });
    }

    if (dom.headerActivityBtn) {
      dom.headerActivityBtn.addEventListener('click', () => {
        openModal('activityModal');
        fetchAndRenderActivity();
      });
    }

    if (dom.sidebarClipboardBtn) {
      dom.sidebarClipboardBtn.addEventListener('click', (e) => {
        e.preventDefault();
        closeSidebar();
        openModal('clipboardModal');
        fetchAndRenderClipboard();
      });
    }

    if (dom.sidebarActivityBtn) {
      dom.sidebarActivityBtn.addEventListener('click', (e) => {
        e.preventDefault();
        closeSidebar();
        openModal('activityModal');
        fetchAndRenderActivity();
      });
    }

    // Clipboard Composer Events
    if (dom.clipTextInput) {
      dom.clipTextInput.addEventListener('input', updateDraftSizeCounter);
    }

    if (dom.clipMediaRemoveBtn) {
      dom.clipMediaRemoveBtn.addEventListener('click', () => {
        state.clipboardDraftMedia = null;
        if (dom.clipMediaPreview) dom.clipMediaPreview.classList.add('hidden');
        if (dom.clipImageThumb) dom.clipImageThumb.src = '';
        if (dom.clipMediaDimBadge) dom.clipMediaDimBadge.textContent = '';
        updateDraftSizeCounter();
      });
    }

    if (dom.btnClipSend) {
      dom.btnClipSend.addEventListener('click', handleSendClipboard);
    }

    if (dom.btnClipPasteSys) {
      dom.btnClipPasteSys.addEventListener('click', pasteFromSystemClipboard);
    }

    if (dom.btnClipCopyLatest) {
      dom.btnClipCopyLatest.addEventListener('click', copyLatestFromDevice);
    }

    if (dom.btnClipClear) {
      dom.btnClipClear.addEventListener('click', clearClipComposer);
    }

    if (dom.btnClipRefresh) {
      dom.btnClipRefresh.addEventListener('click', () => {
        fetchAndRenderClipboard();
        showToast('Clipboard synced', 'info', 1500);
      });
    }

    if (dom.btnClipClearAll) {
      dom.btnClipClearAll.addEventListener('click', async () => {
        if (state.isReadOnly) {
          showToast('Clear clipboard disabled: Server is in Read-Only mode', 'warning');
          return;
        }
        if (confirm('Are you sure you want to clear all shared clipboard history?')) {
          try {
            await api.deleteClipboard(null, true);
            await fetchAndRenderClipboard();
            showToast('Clipboard history cleared', 'info');
          } catch (e) {
            showToast(`Could not clear: ${e.message}`, 'error');
          }
        }
      });
    }

    if (dom.clipHistorySearch) {
      dom.clipHistorySearch.addEventListener('input', () => {
        state.clipboardSearch = dom.clipHistorySearch.value.trim();
        renderClipboardHistory();
      });
    }

    // Type filter pills
    const clipTypePills = document.querySelectorAll('.clip-type-pill');
    clipTypePills.forEach(pill => {
      pill.addEventListener('click', () => {
        clipTypePills.forEach(p => p.classList.remove('active'));
        pill.classList.add('active');
        state.clipboardFilter = pill.getAttribute('data-type');
        renderClipboardHistory();
      });
    });

    // Large Clip Confirmation Buttons
    if (dom.btnConfirmLargeClip) {
      dom.btnConfirmLargeClip.addEventListener('click', async () => {
        closeModal('largeClipModal');
        if (state.pendingLargeClip) {
          const clip = state.pendingLargeClip;
          state.pendingLargeClip = null;
          await executeSendClip(clip);
        }
      });
    }

    if (dom.btnCancelLargeClip) {
      dom.btnCancelLargeClip.addEventListener('click', () => {
        closeModal('largeClipModal');
        state.pendingLargeClip = null;
      });
    }

    // Activity Log Modal Controls
    if (dom.btnActivityRefresh) {
      dom.btnActivityRefresh.addEventListener('click', () => {
        fetchAndRenderActivity();
        showToast('Activity history refreshed', 'info', 1500);
      });
    }

    if (dom.btnActivityClear) {
      dom.btnActivityClear.addEventListener('click', () => {
        if (!confirm('Clear the activity history on the phone?')) return;
        api.clearActivity()
          .then(fetchAndRenderActivity)
          .catch(e => showToast(`Could not clear: ${e.message}`, 'error'));
      });
    }

    const actPills = document.querySelectorAll('.act-pill');
    actPills.forEach(pill => {
      pill.addEventListener('click', () => {
        actPills.forEach(p => p.classList.remove('active'));
        pill.classList.add('active');
        state.activityFilter = pill.getAttribute('data-type');
        fetchAndRenderActivity();
      });
    });

    // Keyboard Shortcuts
    window.addEventListener('keydown', (e) => {
      // Escape closes modals or clears selection
      if (e.key === 'Escape') {
        if (state.activeModal) {
          if (canClose(state.activeModal)) closeModal();
        } else if (state.selectedFiles.size > 0) {
          clearSelection();
        }
        return;
      }

      // Check if inside an input field
      const isInput = ['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement.tagName);
      if (isInput) {
        if (e.key === 'Enter' && state.activeModal === 'pinModal') {
          dom.pinSubmitBtn.click();
        }
        return;
      }

      if (state.activeModal) {
        // Arrow keys belong to a focused player, where they skip in the video.
        const inPlayer = ['VIDEO', 'AUDIO'].includes(document.activeElement.tagName);
        if (state.activeModal === 'previewModal' && !inPlayer) {
          if (e.key === 'ArrowLeft') stepPreview(-1);
          if (e.key === 'ArrowRight') stepPreview(1);
        }
        return; // The shortcuts below act on the file list behind the dialog
      }

      // Ctrl+A / Cmd+A Select All
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'a') {
        e.preventDefault();
        selectAllFiles();
        return;
      }

      // Ctrl+F Focus Search
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        dom.searchInput.focus();
        dom.searchInput.select();
        return;
      }

      // Backspace / Alt+Up Navigate to parent
      if ((e.key === 'Backspace' || (e.altKey && e.key === 'ArrowUp')) && state.parentPath) {
        e.preventDefault();
        loadDirectory(state.parentPath);
        return;
      }

      // Delete key triggers delete
      if (e.key === 'Delete' && state.selectedFiles.size > 0) {
        e.preventDefault();
        const items = state.files.filter(f => state.selectedFiles.has(f.path));
        promptDelete(items);
        return;
      }

      // F2 triggers rename for single selected file
      if (e.key === 'F2' && state.selectedFiles.size === 1) {
        e.preventDefault();
        const selPath = Array.from(state.selectedFiles)[0];
        const file = state.files.find(f => f.path === selPath);
        if (file) promptRename(file);
        return;
      }
    });
  }

  function updateSortHeaders() {
    dom.fileTable.querySelectorAll('th.sortable').forEach(th => {
      th.classList.remove('sort-asc', 'sort-desc');
      if (th.getAttribute('data-sort') === state.sortColumn) {
        th.classList.add(state.sortDirection === 'asc' ? 'sort-asc' : 'sort-desc');
      }
    });
  }

  // =========================================================================
  // Application Startup
  // =========================================================================

  async function init() {
    // 1. Initialize Themes & Layout Settings
    setTheme(state.theme);
    setViewMode(state.viewMode);
    dom.sortSelect.value = `${state.sortColumn}-${state.sortDirection}`;
    updateSortHeaders();

    // 2. Bind DOM Events & Clipboard Handlers
    bindEvents();
    initDragAndDrop();
    initDragOut();
    initImageCopy();
    initClipboardDragAndDrop();
    initGlobalPasteListener();

    // 3. Fetch Server Info (Read-only mode, Auth status, Storage, dynamic root) FIRST
    const data = await api.getInfo();
    if (data) {
      state.rootPath = data.rootPath || data.currentPath || state.rootPath || '/';
      state.currentPath = data.currentPath || data.rootPath || state.currentPath || state.rootPath || '/';
    } else {
      state.rootPath = state.rootPath || '/';
      state.currentPath = state.currentPath || state.rootPath || '/';
    }

    if (dom.navInternalStorage && state.rootPath) {
      dom.navInternalStorage.setAttribute('data-path', state.rootPath);
    }

    // The shortcuts point into the phone's main storage, which may not be what is shared.
    if (!/^\/storage\/emulated\/\d+$/.test(state.rootPath)) {
      document.getElementById('bookmarksGroup').classList.add('hidden');
    } else {
      dom.sidebar.querySelectorAll('#bookmarksGroup [data-path]').forEach(el => {
        el.setAttribute('data-path', el.getAttribute('data-path').replace('/storage/emulated/0', state.rootPath));
      });
    }

    // 4. Initial Directory Load: the folder in the address, or the top of the share
    if (state.pinRequired && !state.isAuthenticated) {
      openModal('pinModal');
      dom.pinInput.focus();
    } else {
      await loadDirectory(folderFromAddress() || state.currentPath, { fromHistory: true });
    }
    window.addEventListener('popstate', () => {
      if (isBusy()) return;
      while (modalStack.length > 0 && canClose(state.activeModal)) closeModal();
      const folder = folderFromAddress() || state.rootPath;
      if (folder !== state.currentPath) loadDirectory(folder, { fromHistory: true });
    });
    window.addEventListener('beforeunload', (e) => {
      if (state.uploadController) e.preventDefault();
    });

    // 5. Keep the clipboard in sync while this tab is visible
    if (!(navigator.clipboard && navigator.clipboard.readText)) dom.btnClipPasteSys.classList.add('hidden');
    syncNow();
    setInterval(syncNow, 5000);
    document.addEventListener('visibilitychange', syncNow);
  }

  function folderFromAddress() {
    try {
      return decodeURIComponent(window.location.hash.slice(1));
    } catch (_) {
      return '';
    }
  }

  // Run on DOM ready
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }

})();

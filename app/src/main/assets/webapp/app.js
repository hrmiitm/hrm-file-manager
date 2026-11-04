/**
 * HRM File Manager - Modern Web Management Interface
 * Single Page Application (SPA) Controller
 * 
 * Features:
 * - State Management (Directory navigation, selection, view mode, sorting, search filter)
 * - REST API Client with Auth headers & 401 interception (/api/ls, /api/info, /api/upload, etc.)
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
    authToken: sessionStorage.getItem('hrm_pin') || '',
    serverInfo: null,
    activeModal: null,
    uploadController: null,
    // Preview state
    previewFile: null,
    previewZoom: 1.0,
    previewPan: { x: 0, y: 0 },
    previewDragging: false,
    previewDragStart: { x: 0, y: 0 },
    previewIsMdRaw: false,
    previewRawText: '',
    // Clipboard state
    clipboardHistory: [],
    clipboardFilter: 'all',
    clipboardSearch: '',
    clipboardDraftMedia: null,
    lastClipId: null,
    clipboardPollTimer: null,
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
  function getCategory(file) {
    if (file.isDirectory) return 'folder';
    const ext = (file.extension || getExtension(file.name)).toLowerCase();
    const mime = (file.mime || '').toLowerCase();

    if (['jpg', 'jpeg', 'png', 'gif', 'webp', 'svg', 'bmp', 'ico', 'avif'].includes(ext) || mime.startsWith('image/')) {
      return 'image';
    }
    if (['mp4', 'webm', 'mkv', 'mov', 'avi', 'm4v', '3gp'].includes(ext) || mime.startsWith('video/')) {
      return 'video';
    }
    if (['mp3', 'wav', 'ogg', 'm4a', 'aac', 'flac', 'opus', 'wma'].includes(ext) || mime.startsWith('audio/')) {
      return 'audio';
    }
    if (ext === 'pdf' || mime === 'application/pdf') {
      return 'pdf';
    }
    if (['zip', 'rar', '7z', 'tar', 'gz', 'bz2', 'xz', 'tgz'].includes(ext) || mime.includes('zip') || mime.includes('compressed')) {
      return 'archive';
    }
    if (ext === 'apk' || mime === 'application/vnd.android.package-archive') {
      return 'apk';
    }
    if (['txt', 'log', 'md', 'markdown', 'json', 'xml', 'csv', 'yaml', 'yml', 'ini', 'conf', 'js', 'ts', 'jsx', 'tsx', 'html', 'css', 'py', 'java', 'kt', 'c', 'cpp', 'h', 'sh', 'sql', 'php'].includes(ext) || mime.startsWith('text/')) {
      return 'document';
    }
    return 'other';
  }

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
    if (['js', 'ts', 'html', 'css', 'py', 'java', 'kt', 'c', 'cpp', 'json', 'sh'].includes(ext)) {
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
    if (type === 'error') iconSvg = ICONS.trash;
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
     * Build base request headers including Authentication PIN token
     */
    getHeaders(contentType = 'application/json') {
      const headers = {};
      if (contentType) {
        headers['Content-Type'] = contentType;
      }
      if (state.authToken) {
        headers['X-PIN'] = state.authToken;
        headers['Authorization'] = `Bearer ${state.authToken}`;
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
          state.isAuthenticated = false;
          openModal('pinModal');
          throw new Error('Authentication required');
        }

        // Handle 403 Forbidden -> Read-Only or permission error
        if (response.status === 403) {
          showToast('Action forbidden: Read-Only access mode active', 'warning');
          throw new Error('Action forbidden: Read-Only');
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
     * POST /api/auth - Authenticate using PIN
     */
    async auth(pin) {
      try {
        const res = await fetch('/api/auth', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'X-PIN': pin,
            'Authorization': `Bearer ${pin}`
          },
          body: JSON.stringify({ pin: pin })
        });

        if (res.ok) {
          state.authToken = pin;
          sessionStorage.setItem('hrm_pin', pin);
          state.isAuthenticated = true;
          closeModal();
          showToast('Access unlocked successfully', 'success');
          updateAuthUi();
          const info = await this.getInfo();
          if (info) {
            state.rootPath = info.rootPath || info.currentPath || state.rootPath || '/';
            state.currentPath = info.currentPath || info.rootPath || state.currentPath || '/';
          }
          loadDirectory(state.currentPath || state.rootPath || '/');
          return true;
        } else {
          return false;
        }
      } catch (e) {
        return false;
      }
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
      if (!Array.isArray(paths)) paths = [paths];
      if (paths.length === 0) return true;

      // When multiple paths, attempt batch API first, fallback to sequential
      if (paths.length > 1) {
        try {
          const res = await this.request('/api/delete', {
            method: 'DELETE',
            body: JSON.stringify({ paths: paths })
          });
          if (res.ok) return true;
        } catch (_) {
          // Fallback to sequential deletion below
        }
      }

      let lastError = null;
      let successCount = 0;
      for (const p of paths) {
        try {
          const res = await this.request(`/api/delete?path=${encodeURIComponent(p)}`, {
            method: 'DELETE'
          });
          if (res.ok) {
            successCount++;
          } else {
            const err = await res.text();
            lastError = err || `Failed to delete ${p}`;
          }
        } catch (e) {
          lastError = e.message;
        }
      }

      if (lastError && successCount === 0) {
        throw new Error(lastError);
      }
      return true;
    },

    /**
     * Get download URL for a file
     */
    getDownloadUrl(filePath) {
      let url = `/api/download?path=${encodeURIComponent(filePath)}`;
      if (state.authToken) {
        url += `&pin=${encodeURIComponent(state.authToken)}`;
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
      if (state.authToken) {
        url += `&pin=${encodeURIComponent(state.authToken)}`;
      }
      return url;
    },

    /**
     * Fetch text or code content for preview
     */
    async fetchTextContent(filePath) {
      // Try /api/preview first, fallback to /api/download
      try {
        const res = await this.request(`/api/preview?path=${encodeURIComponent(filePath)}`);
        if (res.ok) return await res.text();
      } catch (e) {
        // Fallback
      }
      const res = await this.request(`/api/download?path=${encodeURIComponent(filePath)}`);
      if (!res.ok) throw new Error('Failed to load text content');
      return await res.text();
    },

    /**
     * GET /api/clipboard - Retrieve shared clipboard history
     */
    async getClipboard() {
      try {
        const res = await this.request('/api/clipboard');
        if (res.ok) {
          const data = await res.json();
          if (Array.isArray(data)) {
            localStorage.setItem('hrm_clipboard_cache', JSON.stringify(data));
            return data;
          }
        }
      } catch (e) {
        // Fallback to cache if server is offline or doesn't support endpoint yet
      }
      try {
        return JSON.parse(localStorage.getItem('hrm_clipboard_cache') || '[]');
      } catch (_) {
        return [];
      }
    },

    /**
     * POST /api/clipboard - Share text, URL, image, or file to device clipboard
     */
    async sendClipboard(item) {
      try {
        const res = await this.request('/api/clipboard', {
          method: 'POST',
          body: JSON.stringify(item)
        });
        if (res.ok) {
          const data = await res.json();
          this.logLocalActivity('CLIPBOARD_SYNC', `Shared ${item.type.toLowerCase()} to device`, item.type === 'TEXT' ? item.content.slice(0, 50) : (item.fileName || 'Media clip'), true);
          return data;
        }
      } catch (e) {
        // Fallback to local storage in offline mode
      }
      // Create local item fallback
      const cached = JSON.parse(localStorage.getItem('hrm_clipboard_cache') || '[]');
      const localItem = {
        id: 'web_' + Date.now() + '_' + Math.random().toString(36).substring(2, 7),
        type: item.type || 'TEXT',
        content: item.content,
        sizeBytes: item.sizeBytes || new Blob([item.content]).size,
        timestamp: Date.now(),
        source: 'web',
        fileName: item.fileName || null,
        formattedSize: formatBytes(item.sizeBytes || new Blob([item.content]).size),
        formattedDate: formatDate(Date.now()),
        isLarge: (item.sizeBytes || 0) > 500 * 1024
      };
      cached.unshift(localItem);
      localStorage.setItem('hrm_clipboard_cache', JSON.stringify(cached.slice(0, 100)));
      this.logLocalActivity('CLIPBOARD_SYNC', `Shared ${localItem.type.toLowerCase()} to device (offline)`, localItem.fileName || localItem.content.slice(0, 50), true);
      return { success: true, id: localItem.id, formattedSize: localItem.formattedSize };
    },

    /**
     * DELETE /api/clipboard - Delete a clip or clear all history
     */
    async deleteClipboard(id = null, clearAll = false) {
      try {
        const url = clearAll ? '/api/clipboard?all=true' : `/api/clipboard?id=${encodeURIComponent(id)}`;
        const res = await this.request(url, { method: 'DELETE' });
        if (res.ok) {
          const data = await res.json();
          let cached = JSON.parse(localStorage.getItem('hrm_clipboard_cache') || '[]');
          if (clearAll) {
            cached = [];
          } else if (id) {
            cached = cached.filter(it => it.id !== id);
          }
          localStorage.setItem('hrm_clipboard_cache', JSON.stringify(cached));
          return data;
        }
      } catch (e) {
        // Fallback
      }
      let cached = JSON.parse(localStorage.getItem('hrm_clipboard_cache') || '[]');
      if (clearAll) {
        cached = [];
      } else if (id) {
        cached = cached.filter(it => it.id !== id);
      }
      localStorage.setItem('hrm_clipboard_cache', JSON.stringify(cached));
      return { success: true };
    },

    /**
     * GET /api/activity - Retrieve action logs
     */
    async getActivity() {
      try {
        const res = await this.request('/api/activity');
        if (res.ok) {
          const data = await res.json();
          if (Array.isArray(data)) {
            localStorage.setItem('hrm_activity_cache', JSON.stringify(data));
            return data;
          }
        }
      } catch (e) {
        // Fallback
      }
      try {
        return JSON.parse(localStorage.getItem('hrm_activity_cache') || '[]');
      } catch (_) {
        return [];
      }
    },

    /**
     * Log an action locally for offline / fallback viewer
     */
    logLocalActivity(actionType, description, details = '', success = true) {
      try {
        const cached = JSON.parse(localStorage.getItem('hrm_activity_cache') || '[]');
        cached.unshift({
          id: 'log_' + Date.now() + '_' + Math.random().toString(36).substring(2, 6),
          actionType,
          description,
          details,
          timestamp: Date.now(),
          formattedDate: formatDate(Date.now()),
          success
        });
        localStorage.setItem('hrm_activity_cache', JSON.stringify(cached.slice(0, 150)));
      } catch (_) {}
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
    }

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
  async function loadDirectory(path) {
    showLoading(true);
    state.selectedFiles.clear();
    updateSelectionBar();
    hideErrorState();

    try {
      const data = await api.list(path);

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

      renderBreadcrumbs();
      renderSidebarActive();
      applyFilterAndSort();

    } catch (err) {
      if (err.message !== 'Authentication required') {
        showToast(`Failed to open folder: ${err.message}`, 'error');
        showErrorState(err.message, path);
      }
    } finally {
      showLoading(false);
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
    let result = [...state.files];

    // Category filter
    if (state.categoryFilter && state.categoryFilter !== 'all') {
      result = result.filter(file => {
        if (file.isDirectory) return false;
        return getCategory(file) === state.categoryFilter;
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

    // 1. Render Table Rows
    dom.fileTableBody.innerHTML = '';
    const tableFrag = document.createDocumentFragment();

    files.forEach(file => {
      const isSelected = state.selectedFiles.has(file.path);
      const tr = document.createElement('tr');
      tr.className = isSelected ? 'selected' : '';
      tr.setAttribute('data-path', file.path);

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

    // 2. Render Grid Cards
    dom.gridViewContainer.innerHTML = '';
    const gridFrag = document.createDocumentFragment();

    files.forEach(file => {
      const isSelected = state.selectedFiles.has(file.path);
      const card = document.createElement('div');
      card.className = `grid-card ${isSelected ? 'selected' : ''}`;
      card.setAttribute('data-path', file.path);

      const isImg = getCategory(file) === 'image';
      const thumbContent = isImg
        ? `<img src="${api.getDownloadUrl(file.path)}" loading="lazy" class="grid-thumbnail-img" alt="${escapeHtml(file.name)}" onerror="this.onerror=null; this.parentElement.innerHTML='${getFileIcon(file).replace(/"/g, '&quot;')}';">`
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

    // Update master checkbox
    updateMasterCheckbox();
  }

  function handleFileOpen(file) {
    if (file.isDirectory) {
      loadDirectory(file.path);
    } else {
      openPreviewModal(file);
    }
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

    state.files.forEach(f => {
      if (f.isDirectory) foldersCount++;
      else {
        filesCount++;
        totalBytes += f.size;
      }
    });

    dom.statusItemCount.textContent = `${totalCount} items (${foldersCount} folders, ${filesCount} files)`;
    dom.statusFolderSize.textContent = formatBytes(totalBytes);

    if (state.searchQuery.trim() || state.categoryFilter !== 'all') {
      dom.statusFilteredCount.classList.remove('hidden');
      dom.statusFilteredCount.textContent = `Showing ${filterCount} of ${totalCount}`;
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
      e.preventDefault();
      if (e.dataTransfer) {
        e.dataTransfer.dropEffect = state.isReadOnly ? 'none' : 'copy';
      }
    });

    window.addEventListener('drop', async (e) => {
      e.preventDefault();
      dragCounter = 0;
      dom.dropZoneOverlay.classList.remove('active');

      if (state.isReadOnly) {
        showToast('Upload rejected: Server is in Read-Only mode', 'warning');
        return;
      }

      if (!e.dataTransfer) return;

      const items = e.dataTransfer.items;
      if (items && items.length > 0) {
        // Collect files recursively via webkitGetAsEntry
        const filesToUpload = [];
        const queue = [];

        for (let i = 0; i < items.length; i++) {
          const entry = items[i].webkitGetAsEntry ? items[i].webkitGetAsEntry() : null;
          if (entry) {
            queue.push(traverseEntry(entry, ''));
          } else {
            const f = items[i].getAsFile();
            if (f) filesToUpload.push({ file: f, path: f.name });
          }
        }

        if (queue.length > 0) {
          const results = await Promise.all(queue);
          results.flat().forEach(item => {
            if (item) filesToUpload.push(item);
          });
        }

        if (filesToUpload.length > 0) {
          startUpload(filesToUpload);
        }
      } else if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
        const list = Array.from(e.dataTransfer.files).map(f => ({ file: f, path: f.name }));
        startUpload(list);
      }
    });
  }

  /**
   * Traverse directory entries recursively
   */
  async function traverseEntry(entry, path) {
    if (entry.isFile) {
      return new Promise((resolve) => {
        entry.file((file) => {
          resolve([{ file, path: path ? `${path}/${file.name}` : file.name }]);
        }, () => resolve([]));
      });
    } else if (entry.isDirectory) {
      const dirReader = entry.createReader();
      const entries = [];

      const readEntries = () => {
        return new Promise((resolve) => {
          dirReader.readEntries(async (results) => {
            if (!results.length) {
              resolve(entries);
            } else {
              for (const child of results) {
                const subEntries = await traverseEntry(child, path ? `${path}/${entry.name}` : entry.name);
                entries.push(...subEntries);
              }
              resolve(readEntries());
            }
          }, () => resolve(entries));
        });
      };

      return await readEntries();
    }
    return [];
  }

  /**
   * Upload File List with Progress Tracking & Cancellation
   */
  function startUpload(fileObjects) {
    if (state.isReadOnly) {
      showToast('Cannot upload: Read-Only mode is enabled', 'warning');
      return;
    }
    if (!fileObjects || fileObjects.length === 0) return;

    openModal('uploadModal');

    const totalFiles = fileObjects.length;
    let totalBytes = 0;
    fileObjects.forEach(item => {
      totalBytes += item.file.size;
    });

    dom.uploadModalTitle.textContent = `Uploading ${totalFiles} File${totalFiles > 1 ? 's' : ''}`;
    dom.uploadModalSubtitle.textContent = `Destination: ${state.currentPath}`;
    dom.uploadProgressBar.style.width = '0%';
    dom.uploadTotalPercent.textContent = '0%';
    dom.uploadTotalSpeed.textContent = 'Calculating...';
    dom.uploadTotalEta.textContent = 'ETA: --';
    dom.uploadProcessedCount.textContent = `0 / ${totalFiles} files`;
    dom.uploadProcessedSize.textContent = `0 B / ${formatBytes(totalBytes)}`;

    // Populate file queue list UI
    dom.uploadFileList.innerHTML = '';
    const rows = fileObjects.map((item, idx) => {
      const row = document.createElement('div');
      row.className = 'upload-item-row';
      row.innerHTML = `
        <div class="upload-item-name" title="${escapeHtml(item.path)}">${escapeHtml(item.path)}</div>
        <div class="upload-item-status" id="uploadStatus_${idx}">Pending (${formatBytes(item.file.size)})</div>
      `;
      dom.uploadFileList.appendChild(row);
      return row;
    });

    const formData = new FormData();
    fileObjects.forEach(item => {
      // Pass relativePath if folder upload
      formData.append('file', item.file, item.path);
    });

    const xhr = new XMLHttpRequest();
    state.uploadController = xhr;

    const startTime = Date.now();
    let lastLoaded = 0;
    let lastTime = startTime;

    xhr.upload.addEventListener('progress', (e) => {
      if (e.lengthComputable) {
        const percent = Math.round((e.loaded / e.total) * 100);
        dom.uploadProgressBar.style.width = `${percent}%`;
        dom.uploadTotalPercent.textContent = `${percent}%`;
        dom.uploadProcessedSize.textContent = `${formatBytes(e.loaded)} / ${formatBytes(e.total)}`;

        // Calculate upload speed
        const now = Date.now();
        const timeDiff = (now - lastTime) / 1000;
        if (timeDiff >= 0.5) {
          const bytesDiff = e.loaded - lastLoaded;
          const speedBytesPerSec = bytesDiff / timeDiff;
          dom.uploadTotalSpeed.textContent = `${formatBytes(speedBytesPerSec)}/s`;

          // ETA
          const remainingBytes = e.total - e.loaded;
          if (speedBytesPerSec > 0) {
            const etaSec = Math.round(remainingBytes / speedBytesPerSec);
            dom.uploadTotalEta.textContent = etaSec < 60 ? `ETA: ${etaSec}s` : `ETA: ${Math.round(etaSec / 60)}m`;
          }
          lastLoaded = e.loaded;
          lastTime = now;
        }
      }
    });

    xhr.addEventListener('load', () => {
      state.uploadController = null;
      if (xhr.status >= 200 && xhr.status < 300) {
        dom.uploadProgressBar.style.width = '100%';
        dom.uploadTotalPercent.textContent = '100%';
        dom.uploadProcessedCount.textContent = `${totalFiles} / ${totalFiles} files`;
        showToast(`Successfully uploaded ${totalFiles} item${totalFiles > 1 ? 's' : ''}`, 'success');
        setTimeout(() => {
          closeModal();
          loadDirectory(state.currentPath);
        }, 700);
      } else {
        showToast(`Upload failed (${xhr.status}): ${xhr.statusText || 'Server error'}`, 'error');
        dom.uploadModalTitle.textContent = 'Upload Failed';
      }
    });

    xhr.addEventListener('error', () => {
      state.uploadController = null;
      showToast('Network error during file upload', 'error');
      dom.uploadModalTitle.textContent = 'Upload Failed';
    });

    xhr.addEventListener('abort', () => {
      state.uploadController = null;
      showToast('Upload was cancelled', 'warning');
      closeModal();
    });

    const uploadUrl = `/api/upload?path=${encodeURIComponent(state.currentPath)}`;
    xhr.open('POST', uploadUrl, true);
    if (state.authToken) {
      xhr.setRequestHeader('X-PIN', state.authToken);
      xhr.setRequestHeader('Authorization', `Bearer ${state.authToken}`);
    }
    xhr.send(formData);
  }

  // =========================================================================
  // Actions: Download, ZIP, Delete, Rename, New Folder
  // =========================================================================

  function triggerDownload(filePath) {
    const url = api.getDownloadUrl(filePath);
    const a = document.createElement('a');
    a.href = url;
    a.download = '';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  }

  function triggerDownloadZip(path, paths = null) {
    const url = api.getZipUrl(path, paths);
    const a = document.createElement('a');
    a.href = url;
    a.download = '';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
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

    dom.propIconWrap.innerHTML = getFileIcon(file);

    dom.btnCopyDirectLink.onclick = () => {
      navigator.clipboard.writeText(directUrl).then(() => {
        showToast('Direct URL copied to clipboard', 'success');
      });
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

  async function openPreviewModal(file) {
    state.previewFile = file;
    state.previewZoom = 1.0;
    state.previewPan = { x: 0, y: 0 };
    state.previewIsMdRaw = false;

    dom.previewTitle.textContent = file.name;
    dom.previewSubtitle.textContent = `${formatBytes(file.size)} • ${file.mime || file.extension.toUpperCase()}`;
    dom.previewFileIcon.innerHTML = getFileIcon(file);

    // Reset controls visibility
    dom.imageZoomControls.classList.add('hidden');
    dom.btnToggleMdRaw.classList.add('hidden');
    dom.btnCopyTextContent.classList.add('hidden');

    dom.btnPreviewDownload.onclick = () => triggerDownload(file.path);

    const cat = getCategory(file);
    const ext = (file.extension || getExtension(file.name)).toLowerCase();

    dom.previewBody.innerHTML = '<div class="spinner"></div>';
    openModal('previewModal');

    try {
      if (cat === 'image') {
        renderImagePreview(file);
      } else if (cat === 'audio') {
        renderAudioPreview(file);
      } else if (cat === 'video') {
        renderVideoPreview(file);
      } else if (ext === 'md' || ext === 'markdown') {
        await renderMarkdownPreview(file);
      } else if (cat === 'pdf') {
        renderPdfPreview(file);
      } else if (cat === 'document' || ['txt', 'log', 'json', 'xml', 'js', 'ts', 'html', 'css', 'py', 'java', 'kt', 'c', 'cpp', 'sh', 'sql', 'php'].includes(ext)) {
        await renderCodePreview(file, ext);
      } else {
        renderFallbackPreview(file);
      }
    } catch (e) {
      dom.previewBody.innerHTML = `
        <div class="state-container">
          <h3 class="state-title">Preview Not Available</h3>
          <p class="state-desc">${escapeHtml(e.message || 'Could not load preview for this file')}</p>
          <button class="btn btn-primary" onclick="triggerDownload('${file.path}')">Download File</button>
        </div>
      `;
    }
  }

  /**
   * Render Interactive Zoomable Image Preview
   */
  function renderImagePreview(file) {
    dom.imageZoomControls.classList.remove('hidden');
    updateZoomDisplay();

    const imgUrl = api.getDownloadUrl(file.path);
    dom.previewBody.innerHTML = `
      <div class="preview-image-viewport" id="imageViewport">
        <img id="previewImg" src="${imgUrl}" alt="${escapeHtml(file.name)}" draggable="false">
      </div>
    `;

    const viewport = document.getElementById('imageViewport');
    const img = document.getElementById('previewImg');

    const updateTransform = () => {
      img.style.transform = `translate(${state.previewPan.x}px, ${state.previewPan.y}px) scale(${state.previewZoom})`;
    };

    // Zoom buttons
    dom.btnZoomIn.onclick = () => {
      state.previewZoom = Math.min(5.0, state.previewZoom + 0.25);
      updateZoomDisplay();
      updateTransform();
    };

    dom.btnZoomOut.onclick = () => {
      state.previewZoom = Math.max(0.25, state.previewZoom - 0.25);
      updateZoomDisplay();
      updateTransform();
    };

    dom.btnZoomReset.onclick = () => {
      state.previewZoom = 1.0;
      state.previewPan = { x: 0, y: 0 };
      updateZoomDisplay();
      updateTransform();
    };

    // Mouse wheel zoom
    viewport.addEventListener('wheel', (e) => {
      e.preventDefault();
      const delta = e.deltaY < 0 ? 0.15 : -0.15;
      state.previewZoom = Math.max(0.2, Math.min(6.0, state.previewZoom + delta));
      updateZoomDisplay();
      updateTransform();
    }, { passive: false });

    // Drag to pan
    let isDragging = false;
    let startX = 0, startY = 0;

    viewport.addEventListener('mousedown', (e) => {
      isDragging = true;
      viewport.classList.add('is-dragging');
      startX = e.clientX - state.previewPan.x;
      startY = e.clientY - state.previewPan.y;
    });

    window.addEventListener('mousemove', (e) => {
      if (!isDragging) return;
      state.previewPan.x = e.clientX - startX;
      state.previewPan.y = e.clientY - startY;
      updateTransform();
    });

    window.addEventListener('mouseup', () => {
      isDragging = false;
      viewport.classList.remove('is-dragging');
    });
  }

  function updateZoomDisplay() {
    dom.zoomPercent.textContent = `${Math.round(state.previewZoom * 100)}%`;
  }

  /**
   * Render Audio Player
   */
  function renderAudioPreview(file) {
    const audioUrl = api.getDownloadUrl(file.path);
    dom.previewBody.innerHTML = `
      <div class="preview-audio-container">
        <div class="audio-disk-art" id="audioDisk">
          ${ICONS.audio}
        </div>
        <div class="audio-meta-name">${escapeHtml(file.name)}</div>
        <audio id="audioEl" class="audio-player-element" controls autoplay src="${audioUrl}"></audio>
      </div>
    `;

    const audioEl = document.getElementById('audioEl');
    const disk = document.getElementById('audioDisk');
    if (audioEl && disk) {
      audioEl.addEventListener('play', () => disk.classList.add('playing'));
      audioEl.addEventListener('pause', () => disk.classList.remove('playing'));
      audioEl.addEventListener('ended', () => disk.classList.remove('playing'));
    }
  }

  /**
   * Render HTML5 Video Player
   */
  function renderVideoPreview(file) {
    const videoUrl = api.getDownloadUrl(file.path);
    dom.previewBody.innerHTML = `
      <div class="preview-video-container">
        <video controls autoplay playsinline src="${videoUrl}">
          Your browser does not support HTML5 video playback.
        </video>
      </div>
    `;
  }

  /**
   * Render PDF Viewer
   */
  function renderPdfPreview(file) {
    const pdfUrl = api.getDownloadUrl(file.path);
    dom.previewBody.innerHTML = `
      <iframe class="pdf-viewer-frame" src="${pdfUrl}" title="${escapeHtml(file.name)}"></iframe>
    `;
  }

  /**
   * Render Code / Text with Syntax Highlighting and Line Numbers
   */
  async function renderCodePreview(file, ext) {
    dom.btnCopyTextContent.classList.remove('hidden');
    const text = await api.fetchTextContent(file.path);
    state.previewRawText = text;

    dom.btnCopyTextContent.onclick = () => {
      navigator.clipboard.writeText(text).then(() => {
        showToast('File content copied to clipboard', 'success');
      });
    };

    const lines = text.split('\n');
    let gutterHtml = '';
    let contentHtml = '';

    for (let i = 0; i < lines.length; i++) {
      gutterHtml += `<span class="code-gutter-line">${i + 1}</span>`;
      const highlighted = highlightCodeSyntax(escapeHtml(lines[i]), ext);
      contentHtml += `<span class="code-line">${highlighted || '&nbsp;'}</span>`;
    }

    dom.previewBody.innerHTML = `
      <div class="code-viewer-container">
        <div class="code-gutter">${gutterHtml}</div>
        <div class="code-content-wrap">${contentHtml}</div>
      </div>
    `;
  }

  /**
   * Render Markdown with Rendered / Raw toggle
   */
  async function renderMarkdownPreview(file) {
    dom.btnToggleMdRaw.classList.remove('hidden');
    dom.btnCopyTextContent.classList.remove('hidden');

    const text = await api.fetchTextContent(file.path);
    state.previewRawText = text;

    dom.btnCopyTextContent.onclick = () => {
      navigator.clipboard.writeText(text).then(() => {
        showToast('Markdown source copied to clipboard', 'success');
      });
    };

    const render = () => {
      if (state.previewIsMdRaw) {
        dom.btnToggleMdRaw.textContent = 'Preview';
        renderCodePreview(file, 'md');
      } else {
        dom.btnToggleMdRaw.textContent = 'Source';
        const parsedHtml = parseMarkdown(text);
        dom.previewBody.innerHTML = `
          <div class="markdown-preview-container prose">
            ${parsedHtml}
          </div>
        `;
      }
    };

    dom.btnToggleMdRaw.onclick = () => {
      state.previewIsMdRaw = !state.previewIsMdRaw;
      render();
    };

    render();
  }

  /**
   * Render Unsupported File Fallback
   */
  function renderFallbackPreview(file) {
    dom.previewBody.innerHTML = `
      <div class="preview-fallback-container">
        <div class="preview-fallback-icon">${getFileIcon(file)}</div>
        <div class="preview-fallback-title">${escapeHtml(file.name)}</div>
        <div class="preview-fallback-sub">${formatBytes(file.size)} • ${file.mime || 'Binary File'}</div>
        <button class="btn btn-primary" onclick="triggerDownload('${file.path}')">
          ${ICONS.download}
          <span>Download File</span>
        </button>
      </div>
    `;
  }

  // =========================================================================
  // Pure Vanilla Syntax Highlighter & Markdown Parser
  // =========================================================================

  /**
   * Lightweight pure Vanilla regex syntax highlighter
   */
  function highlightCodeSyntax(escapedLine, ext) {
    if (!escapedLine) return '';

    // Comment highlight
    if (escapedLine.trim().startsWith('//') || escapedLine.trim().startsWith('#') || escapedLine.trim().startsWith('--')) {
      return `<span class="token-comment">${escapedLine}</span>`;
    }

    let res = escapedLine;

    // Strings
    res = res.replace(/(&quot;.*?&quot;|&#039;.*?&#039;|`.*?`)/g, '<span class="token-string">$1</span>');

    // Keywords
    const keywords = /\b(const|let|var|function|return|if|else|for|while|switch|case|break|continue|import|export|from|default|class|extends|new|this|async|await|try|catch|finally|throw|typeof|instanceof|void|null|undefined|true|false|public|private|protected|static|final|override|fun|val|package|interface)\b/g;
    res = res.replace(keywords, '<span class="token-keyword">$1</span>');

    // Numbers
    res = res.replace(/\b(\d+(\.\d+)?)\b/g, '<span class="token-number">$1</span>');

    return res;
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
    html = html.replace(/\[([^\]]+)\]\(([^)]+)\)/g, '<a href="$2" target="_blank" rel="noopener">$1</a>');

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

  function openModal(modalId, options = {}) {
    const modal = document.getElementById(modalId);
    if (!modal) return;
    if (!options.stack) {
      while (modalStack.length > 0) {
        closeModal();
      }
    }
    modal.classList.remove('hidden');
    if (!modalStack.includes(modalId)) {
      modalStack.push(modalId);
    }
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
        // Stop audio/video playing on close
        const media = modal.querySelectorAll('audio, video');
        media.forEach(m => {
          m.pause();
          m.src = '';
        });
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
        showToast(`✓ Pushed to phone clipboard!`, 'success');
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

    const latest = state.clipboardHistory.find(it => it.source === 'device') || state.clipboardHistory[0];
    if (!latest) {
      showToast('No phone clipboard items found yet', 'warning');
      return;
    }

    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(latest.content);
      } else {
        fallbackCopyText(latest.content);
      }
      showToast('✓ Copied to PC Clipboard', 'success');
    } catch (e) {
      fallbackCopyText(latest.content);
      showToast('✓ Copied to PC Clipboard', 'success');
    }
  }

  function fallbackCopyText(text) {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.left = '-9999px';
    ta.setAttribute('readonly', '');
    document.body.appendChild(ta);
    ta.select();
    try {
      document.execCommand('copy');
    } catch (_) {}
    document.body.removeChild(ta);
  }

  async function fetchAndRenderClipboard(silent = false) {
    try {
      const items = await api.getClipboard();
      if (!Array.isArray(items)) return;

      const previousFirstId = state.lastClipId;
      state.clipboardHistory = items;

      if (items.length > 0) {
        const latest = items[0];
        if (previousFirstId && latest.id !== previousFirstId && latest.source === 'device' && !silent) {
          const previewSnippet = latest.type === 'TEXT' ? latest.content.slice(0, 40) : (latest.fileName || latest.type);
          showToast(`Phone shared new ${latest.type.toLowerCase()}: "${previewSnippet}"`, 'info', 3000);
        }
        state.lastClipId = latest.id;
      }

      updateClipboardBadges(items.length);

      const clipModal = document.getElementById('clipboardModal');
      if (clipModal && !clipModal.classList.contains('hidden')) {
        renderClipboardHistory();
      }
    } catch (e) {
      console.warn('Failed to fetch clipboard history', e);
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
      if (type === 'URL') {
        const urlSafe = escapeHtml(item.content);
        contentHtml = `
          <a href="${urlSafe}" target="_blank" rel="noopener noreferrer" class="clip-content-url" title="Open URL in new tab">
            <svg class="svg-icon" viewBox="0 0 24 24"><path d="M10 6H6a2 2 0 00-2 2v10a2 2 0 002 2h10a2 2 0 002-2v-4M14 4h6m0 0v6m0-6L10 14" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>
            <span>${urlSafe}</span>
          </a>
        `;
      } else if (type === 'IMAGE') {
        const src = item.content.startsWith('data:') ? item.content : item.content;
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
        const textSafe = escapeHtml(item.content);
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
              ${item.fileName ? escapeHtml(item.fileName) : (type === 'TEXT' ? `${item.content.length} chars` : '')}
            </div>
            <div class="clip-item-bottom-right">
              ${type === 'IMAGE' || type === 'FILE' ? `
                <button type="button" class="btn btn-sm btn-secondary btn-clip-download" data-id="${item.id}" title="Download file">
                  <svg class="svg-icon" viewBox="0 0 24 24"><path d="M4 16v1a3 3 0 003 3h10a3 3 0 003-3v-1m-4-4l-4 4m0 0l-4-4m4 4V4" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>
                  <span>Download</span>
                </button>
              ` : ''}
              <button type="button" class="btn btn-sm btn-secondary btn-clip-copy" data-id="${item.id}" title="Copy to clipboard">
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

        try {
          if (navigator.clipboard && navigator.clipboard.writeText) {
            await navigator.clipboard.writeText(item.content);
          } else {
            fallbackCopyText(item.content);
          }
        } catch (_) {
          fallbackCopyText(item.content);
        }

        const origHtml = btn.innerHTML;
        btn.classList.add('btn-copied');
        btn.innerHTML = `<span>✓ Copied</span>`;
        showToast('✓ Copied to PC Clipboard', 'success', 2000);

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
        const res = await api.deleteClipboard(id);
        if (res && res.success) {
          showToast('Clip deleted', 'info');
          await fetchAndRenderClipboard();
        }
      });
    });

    container.querySelectorAll('.btn-clip-download').forEach(btn => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-id');
        const item = state.clipboardHistory.find(it => it.id === id);
        if (!item) return;

        const a = document.createElement('a');
        a.href = item.content;
        a.download = item.fileName || `clip_${item.id}.${item.type === 'IMAGE' ? 'png' : 'bin'}`;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
      });
    });

    container.querySelectorAll('.clip-img-thumb').forEach(img => {
      img.addEventListener('click', () => {
        const id = img.getAttribute('data-id');
        const item = state.clipboardHistory.find(it => it.id === id);
        if (!item) return;

        const w = window.open('');
        if (w) {
          w.document.write(`<title>${escapeHtml(item.fileName || 'Image')}</title><img src="${item.content}" style="max-width:100%;height:auto;margin:auto;display:block;">`);
        }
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
        showToast(`Loaded ${file.name} into clipboard composer`, 'info');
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
            showToast('Image pasted into clipboard composer', 'info');
            return;
          }
        } else if (item.kind === 'file') {
          e.preventDefault();
          const file = item.getAsFile();
          if (file) {
            openModal('clipboardModal');
            setDraftMedia(file, 'FILE');
            showToast(`File "${file.name}" pasted into clipboard composer`, 'info');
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
        showToast('Text pasted into clipboard composer', 'info');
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
        e.preventDefault();
        const path = el.getAttribute('data-path');
        if (path) {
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
    dom.viewListBtn.addEventListener('click', () => setViewMode('table'));
    dom.viewGridBtn.addEventListener('click', () => setViewMode('grid'));

    // Navigation Buttons
    dom.goUpBtn.addEventListener('click', () => {
      if (state.parentPath) loadDirectory(state.parentPath);
    });

    dom.refreshBtn.addEventListener('click', () => {
      loadDirectory(state.currentPath);
      api.getInfo();
    });

    dom.copyPathBtn.addEventListener('click', () => {
      navigator.clipboard.writeText(state.currentPath).then(() => {
        showToast('Path copied to clipboard', 'info');
      });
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
        const paths = Array.from(state.selectedFiles);
        triggerDownloadZip(state.currentPath, paths);
      }
    });

    dom.btnBatchDelete.addEventListener('click', () => {
      if (state.selectedFiles.size > 0) {
        const items = state.files.filter(f => state.selectedFiles.has(f.path));
        promptDelete(items);
      }
    });

    // Upload Modal Cancel
    dom.btnCancelUpload.addEventListener('click', () => {
      if (state.uploadController) {
        state.uploadController.abort();
      }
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
      if (!pin) return;
      const success = await api.auth(pin);
      if (!success) {
        dom.pinErrorMsg.classList.remove('hidden');
        dom.pinInput.classList.add('shake');
        setTimeout(() => dom.pinInput.classList.remove('shake'), 400);
      }
    });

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
          // Do not close PIN modal if PIN is required
          if (modal.id === 'pinModal' && state.pinRequired && !state.isAuthenticated) {
            return;
          }
          closeModal(modal.id);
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
          await api.deleteClipboard(null, true);
          await fetchAndRenderClipboard();
          showToast('Clipboard history cleared', 'info');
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
        if (confirm('Are you sure you want to clear local activity records?')) {
          localStorage.removeItem('hrm_activity_cache');
          state.activityLogs = [];
          fetchAndRenderActivity();
          showToast('Activity records cleared', 'info');
        }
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
          if (state.activeModal === 'pinModal' && state.pinRequired && !state.isAuthenticated) {
            return;
          }
          closeModal();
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

    // 4. Initial Directory Load
    await loadDirectory(state.currentPath);

    // 5. Initial Clipboard Sync & Auto-polling (Every 2.5 seconds for real-time sync)
    fetchAndRenderClipboard(true);
    state.clipboardPollTimer = setInterval(() => {
      fetchAndRenderClipboard(true);
    }, 2500);
  }

  // Run on DOM ready
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }

  // Expose global methods for inline handlers
  window.triggerDownload = triggerDownload;
  window.loadDirectory = loadDirectory;

})();

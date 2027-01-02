#![cfg_attr(all(not(test), target_os = "windows"), windows_subsystem = "windows")]

mod i18n;
mod lan_server;
mod models;
mod mpv_engine;
mod peer_client;
mod security;
mod tmdb;
mod updater;

use crate::lan_server::{build_lan_router, run_udp_discovery_responder, AppState};
use crate::models::{
    clamp_subtitle_scale, data_dir, default_compiled_tmdb_key, extract_drive_label,
    find_sibling_subtitles, is_video_extension, normalize_preferred_audio_lang,
    normalize_preferred_subtitle_lang, stable_id_for_path, LocalUiMediaItem, MediaItem,
    ProgressRecord, RemotePeerConfig, ServerConfig, SubtitleDirIndex, UpdateCheckResult,
    BRIDGE_PATCH_REV, BRIDGE_VERSION, OFFICIAL_GITHUB_REPO,
};
use crate::mpv_engine::{
    download_and_install_engine, find_installed_engine_dll, get_engine_status, preload_engine_api,
    EngineLoadError, MpvPlayer, PlayerCallbackEvent,
};
use crate::peer_client::{
    build_peers_ui_payload, cleanup_peer_subtitles_dir, discover_lan_peers,
    download_peer_subtitles, fetch_peer_library, generate_peer_id, make_peer_item_id,
    normalize_peer_url, parse_peer_item_id, ping_and_auth_peer, push_peer_progress,
    request_peer_stream_url, PeerMediaItem, StreamTokenError, MAX_REMOTE_PEERS,
};
use crate::security::{
    dpapi_protect_base64, generate_random_pin_6, generate_random_secret_32, hash_pin_argon2,
    is_dangerous_reparse_point, is_deleted_on_online_drive, is_reparse_point_or_symlink,
    is_safe_video_file_cached, open_external_https_url, probe_drive_root_cached, unix_now_secs,
    validate_safe_local_path, DriveProbe,
};
use crate::tmdb::{
    expand_common_abbreviations, extract_ancestor_folders, fetch_movie_by_id,
    fetch_tmdb_auto_cached, fetch_tv_by_id, fetch_tv_by_id_cached, normalize_for_match,
    parse_media_query_with_ancestors, search_tmdb_multi, strip_extension, TmdbBatchCache,
};
use crate::updater::{check_github_update, cleanup_old_binary_if_present, download_and_apply_update};
use serde::Deserialize;
use std::collections::{HashMap, HashSet};
use std::net::{SocketAddr, UdpSocket};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy},
    window::{Fullscreen, WindowBuilder},
};
#[cfg(target_os = "windows")]
use tao::platform::windows::{WindowBuilderExtWindows, WindowExtWindows};
use wry::{http::Response as WryResponse, DragDropEvent, WebContext, WebViewBuilder};

const UI_HTML: &str = include_str!("ui.html");
const APP_JS: &str = include_str!("app.js");
const PLAYER_HTML: &str = include_str!("player.html");
const PLAYER_JS: &str = include_str!("player.js");

const MAX_SCAN_DEPTH: usize = 16;
const MAX_IMPORT_FILES: usize = 2000;

#[derive(Debug)]
struct PlaybackOpenRequest {
    generation: u64,
    item_id: String,
    video_path: String,
    start_secs: Option<f64>,
    external_subtitles: Vec<String>,
    preferred_audio_lang: String,
    preferred_subtitle_lang: String,
    subtitle_scale: f64,
    media_payload_json: String,
}

#[derive(Debug)]
enum UiEvent {
    PushJson(String),
    PushPlayerJson(String),
    OpenPlayback(PlaybackOpenRequest),
    ClosePlayback,
    ExternalSubtitlePicked(String, PathBuf),
    PlayerCmd(PlayerIpcCommand),
    SyncPlayerGeometry,
    TrayRestore,
    TrayRescan,
    TrayCheckUpdate,
    TrayQuit,
    ExitAfterUpdate,
}

#[derive(Debug, Deserialize)]
#[serde(tag = "cmd", rename_all = "snake_case")]
enum IpcCommand {
    Init,
    PickFiles,
    PickFolder,
    Rescan,
    RemoveWatchedFolder { path: String },
    ClearLibrary,
    CheckItem { id: String },
    OpenItemFolder { id: String },
    OpenSelfFolder,
    DismissPortableTip,
    RemoveItem { id: String },
    MarkWatched { id: String },
    ResetProgress { id: String },
    RegeneratePin,
    RevokeAllSessions,
    SetCompactHeader { compact: bool },
    SaveSettings {
        #[serde(rename = "serverName", default)]
        server_name: String,
        #[serde(rename = "newPin", default)]
        new_pin: String,
        #[serde(rename = "newTmdb", default)]
        new_tmdb: String,
        #[serde(rename = "tmdbEnabled", default)]
        tmdb_enabled: Option<bool>,
        #[serde(rename = "preferredAudioLang", default)]
        preferred_audio_lang: Option<String>,
        #[serde(rename = "preferredSubtitleLang", default)]
        preferred_subtitle_lang: Option<String>,
        #[serde(rename = "uiLanguage", default)]
        ui_language: Option<String>,
        #[serde(rename = "autoPlayNextEpisode", default)]
        auto_play_next_episode: Option<bool>,
        #[serde(rename = "autoScanFolders", default)]
        auto_scan_folders: Option<bool>,
        #[serde(rename = "minimizeToTray", default)]
        minimize_to_tray: Option<bool>,
        #[serde(rename = "launchAtStartup", default)]
        launch_at_startup: Option<bool>,
    },
    SearchTmdb { query: String },
    ApplyTmdb {
        id: String,
        #[serde(rename = "tmdbId")]
        tmdb_id: i64,
        #[serde(rename = "mediaType")]
        media_type: String,
        season: Option<i32>,
        episode: Option<i32>,
    },
    ApplyTmdbSeries {
        ids: Vec<String>,
        #[serde(rename = "tmdbId")]
        tmdb_id: i64,
    },
    RefreshMissingTmdb,
    RefreshAllTmdb,
    CheckUpdate,
    InstallUpdate,
    OpenExternalUrl { url: String },
    CheckEngineStatus,
    InstallEngine {
        #[serde(rename = "pendingItemId", default)]
        pending_item_id: Option<String>,
    },
    PlayItem {
        id: String,
        #[serde(rename = "startFromBeginning", default)]
        start_from_beginning: bool,
    },
    DiscoverPeers,
    ConnectPeer {
        url: String,
        pin: String,
        #[serde(default)]
        name: Option<String>,
        #[serde(rename = "expectedServerId", default)]
        expected_server_id: Option<String>,
    },
    RefreshPeers,
    RefreshPeer {
        #[serde(rename = "peerId")]
        peer_id: String,
    },
    TogglePeerVisible {
        #[serde(rename = "peerId")]
        peer_id: String,
        visible: bool,
    },
    RenamePeer {
        #[serde(rename = "peerId")]
        peer_id: String,
        name: String,
    },
    UpdatePeer {
        #[serde(rename = "peerId")]
        peer_id: String,
        url: String,
        #[serde(default)]
        pin: Option<String>,
    },
    RemovePeer {
        #[serde(rename = "peerId")]
        peer_id: String,
    },
    QuitApp,
}

#[derive(Debug, Deserialize)]
#[serde(tag = "cmd", rename_all = "snake_case")]
enum PlayerIpcCommand {
    Ready,
    TogglePause,
    SetPause { paused: bool },
    SeekAbsolute { secs: f64 },
    SeekRelative { delta: f64 },
    SetVolume { volume: f64 },
    ToggleMute,
    SetSpeed { speed: f64 },
    SetAudioTrack { id: i64 },
    SetSubtitleTrack { id: Option<i64> },
    ToggleSubtitles,
    PickExternalSubtitle,
    AdjustSubDelay {
        #[serde(rename = "deltaSecs")]
        delta_secs: f64,
    },
    ResetSubDelay,
    SetSubScale { scale: f64 },
    SkipIntro,
    JumpChapter { secs: f64 },
    SetAutoPlayNext { enabled: bool },
    SetAspectMode { mode: String },
    ToggleFullscreen,
    DragWindow,
    MinimizeWindow,
    SwitchItem { id: String },
    ClosePlayer,
}

fn is_allowed_webview_url(url: &str) -> bool {
    url == "zakiev://localhost"
        || url == "zakiev://localhost/"
        || url.starts_with("zakiev://localhost/")
        || url == "http://zakiev.localhost"
        || url == "http://zakiev.localhost/"
        || url.starts_with("http://zakiev.localhost/")
}

fn is_allowed_player_webview_url(url: &str) -> bool {
    url == "zakiev-player://localhost"
        || url == "zakiev-player://localhost/"
        || url.starts_with("zakiev-player://localhost/")
        || url == "http://zakiev-player.localhost"
        || url == "http://zakiev-player.localhost/"
        || url.starts_with("http://zakiev-player.localhost/")
}

fn push_event(proxy: &EventLoopProxy<UiEvent>, value: serde_json::Value) {
    if let Ok(json_str) = serde_json::to_string(&value) {
        let _ = proxy.send_event(UiEvent::PushJson(json_str));
    }
}

fn push_player_event(proxy: &EventLoopProxy<UiEvent>, value: serde_json::Value) {
    if let Ok(json_str) = serde_json::to_string(&value) {
        let _ = proxy.send_event(UiEvent::PushPlayerJson(json_str));
    }
}

#[derive(Debug, Clone, Copy)]
struct SavedPlacement {
    x: i32,
    y: i32,
    width: u32,
    height: u32,
    maximized: bool,
}

#[cfg(target_os = "windows")]
mod win_instance {
    use super::SavedPlacement;
    use std::ptr;
    use std::time::Duration;
    use windows_sys::Win32::Foundation::{
        CloseHandle, GetLastError, ERROR_ALREADY_EXISTS, HANDLE, HWND, RECT,
    };
    use windows_sys::Win32::Graphics::Gdi::{MonitorFromRect, MONITOR_DEFAULTTONULL};
    use windows_sys::Win32::System::LibraryLoader::{
        GetModuleHandleW, SetDefaultDllDirectories, LOAD_LIBRARY_SEARCH_SYSTEM32,
    };
    use windows_sys::Win32::System::Threading::{
        CreateMutexW, OpenProcess, WaitForSingleObject, PROCESS_SYNCHRONIZE,
    };
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        DispatchMessageW, FindWindowW, GetSystemMetrics, GetWindowPlacement, LoadImageW,
        PeekMessageW, PostMessageW, RegisterWindowMessageW, SendMessageW, SetWindowPlacement,
        ShowWindow, TranslateMessage, ICON_BIG, ICON_SMALL, IMAGE_ICON, LR_DEFAULTCOLOR, LR_SHARED,
        MSG, PM_REMOVE, SM_CXICON, SM_CXSMICON, SM_CYICON, SM_CYSMICON, SW_HIDE, SW_RESTORE,
        SW_SHOWMAXIMIZED, SW_SHOWMINIMIZED, SW_SHOWNORMAL, WINDOWPLACEMENT, WM_SETICON,
        WPF_RESTORETOMAXIMIZED,
    };

    fn to_wide(s: &str) -> Vec<u16> {
        s.encode_utf16().chain(std::iter::once(0)).collect()
    }

    /// Hardens Windows DLL search order for all dynamically loaded DLLs to System32 (`SEC-H2`).
    pub fn harden_dll_search_order() {
        unsafe {
            let _ = SetDefaultDllDirectories(LOAD_LIBRARY_SEARCH_SYSTEM32);
        }
    }

    /// Waits up to 10s for the previous Zakiev Bridge process to finish flushing state & releasing sockets
    /// when launched by the self-updater with `--wait-pid <pid>` (`CRASH-B2`).
    pub fn wait_for_previous_pid_if_requested() {
        let mut args = std::env::args().skip(1);
        let mut target_pid: Option<u32> = None;
        while let Some(arg) = args.next() {
            if arg == "--wait-pid" {
                if let Some(pid_str) = args.next() {
                    target_pid = pid_str.parse::<u32>().ok();
                }
                break;
            }
        }
        let Some(pid) = target_pid else {
            return;
        };
        if pid == 0 || pid == std::process::id() {
            return;
        }
        unsafe {
            let h = OpenProcess(PROCESS_SYNCHRONIZE, 0, pid);
            if !h.is_null() {
                let _ = WaitForSingleObject(h, 10_000);
                let _ = CloseHandle(h);
            }
        }
    }

    pub struct SingleInstanceGuard {
        handle: HANDLE,
    }

    impl SingleInstanceGuard {
        /// Acquires the single-instance Windows Mutex. If another instance is already running,
        /// signals it to restore its window from the System Tray and returns `None`.
        pub fn acquire(is_update_restart: bool) -> Option<Self> {
            let mutex_name = to_wide("Local\\ZakievBridge_SingleInstance");
            let max_attempts = if is_update_restart { 40 } else { 1 };
            for attempt in 0..max_attempts {
                let h = unsafe { CreateMutexW(ptr::null(), 0, mutex_name.as_ptr()) };
                if h.is_null() {
                    return Some(Self {
                        handle: ptr::null_mut(),
                    });
                }
                let err = unsafe { GetLastError() };
                if err != ERROR_ALREADY_EXISTS {
                    return Some(Self { handle: h });
                }
                unsafe {
                    let _ = CloseHandle(h);
                }
                if attempt + 1 < max_attempts {
                    std::thread::sleep(Duration::from_millis(150));
                }
            }

            // Another instance is alive -> ask it to come to the foreground
            let class_name = to_wide("ZakievTrayMsgClass");
            let msg_name = to_wide("ZakievBridgeRestoreWindow");
            unsafe {
                let existing_hwnd = FindWindowW(class_name.as_ptr(), ptr::null());
                if !existing_hwnd.is_null() {
                    let restore_msg = RegisterWindowMessageW(msg_name.as_ptr());
                    if restore_msg != 0 {
                        let _ = PostMessageW(existing_hwnd, restore_msg, 0, 0);
                    }
                }
            }
            None
        }

        pub fn release(&mut self) {
            if !self.handle.is_null() {
                unsafe {
                    let _ = CloseHandle(self.handle);
                }
                self.handle = ptr::null_mut();
            }
        }
    }

    impl Drop for SingleInstanceGuard {
        fn drop(&mut self) {
            self.release();
        }
    }

    pub fn capture_window_placement(hwnd: isize) -> Option<SavedPlacement> {
        if hwnd == 0 {
            return None;
        }
        let mut wp: WINDOWPLACEMENT = unsafe { std::mem::zeroed() };
        wp.length = std::mem::size_of::<WINDOWPLACEMENT>() as u32;
        let ok = unsafe { GetWindowPlacement(hwnd as HWND, &mut wp) };
        if ok == 0 {
            return None;
        }
        let rc = wp.rcNormalPosition;
        let w = rc.right - rc.left;
        let h = rc.bottom - rc.top;
        if w < 640 || h < 420 || w > 16384 || h > 16384 {
            return None;
        }
        let maximized = wp.showCmd == SW_SHOWMAXIMIZED as u32
            || (wp.showCmd == SW_SHOWMINIMIZED as u32
                && (wp.flags & WPF_RESTORETOMAXIMIZED) != 0);
        Some(SavedPlacement {
            x: rc.left,
            y: rc.top,
            width: w as u32,
            height: h as u32,
            maximized,
        })
    }

    pub fn apply_window_placement(
        hwnd: isize,
        saved: Option<SavedPlacement>,
        want_maximized_default: bool,
        show: bool,
    ) {
        if hwnd == 0 {
            return;
        }
        if let Some(p) = saved {
            if p.width >= 640 && p.height >= 420 {
                let rc = RECT {
                    left: p.x,
                    top: p.y,
                    right: p.x.saturating_add(p.width as i32),
                    bottom: p.y.saturating_add(p.height as i32),
                };
                // Guard against disconnected secondary monitors
                let mon = unsafe { MonitorFromRect(&rc, MONITOR_DEFAULTTONULL) };
                if !mon.is_null() {
                    let mut wp: WINDOWPLACEMENT = unsafe { std::mem::zeroed() };
                    wp.length = std::mem::size_of::<WINDOWPLACEMENT>() as u32;
                    wp.rcNormalPosition = rc;
                    wp.showCmd = if !show {
                        SW_HIDE as u32
                    } else if p.maximized {
                        SW_SHOWMAXIMIZED as u32
                    } else {
                        SW_SHOWNORMAL as u32
                    };
                    unsafe {
                        let _ = SetWindowPlacement(hwnd as HWND, &wp);
                    }
                    return;
                }
            }
        }
        if show {
            let cmd = if want_maximized_default {
                SW_SHOWMAXIMIZED
            } else {
                SW_SHOWNORMAL
            };
            unsafe {
                let _ = ShowWindow(hwnd as HWND, cmd);
            }
        }
    }

    pub fn is_hwnd_maximized(hwnd: isize) -> bool {
        if hwnd == 0 {
            return false;
        }
        let mut wp: WINDOWPLACEMENT = unsafe { std::mem::zeroed() };
        wp.length = std::mem::size_of::<WINDOWPLACEMENT>() as u32;
        if unsafe { GetWindowPlacement(hwnd as HWND, &mut wp) } == 0 {
            return false;
        }
        wp.showCmd == SW_SHOWMAXIMIZED as u32
    }

    pub fn restore_if_maximized(hwnd: isize) {
        if is_hwnd_maximized(hwnd) {
            unsafe {
                let _ = ShowWindow(hwnd as HWND, SW_RESTORE);
            }
        }
    }

    /// Applies the embedded Win32 `.ico` resource (ID 1) to a top-level window's
    /// title bar (`ICON_SMALL`) and taskbar / Alt+Tab switcher (`ICON_BIG`).
    pub fn apply_window_icon(hwnd: isize) {
        if hwnd == 0 {
            return;
        }
        unsafe {
            let hinstance = GetModuleHandleW(ptr::null());
            let sm_w = GetSystemMetrics(SM_CXSMICON).max(16);
            let sm_h = GetSystemMetrics(SM_CYSMICON).max(16);
            let small_icon = LoadImageW(
                hinstance,
                1 as *const u16,
                IMAGE_ICON,
                sm_w,
                sm_h,
                LR_DEFAULTCOLOR | LR_SHARED,
            );
            if !small_icon.is_null() {
                let _ = SendMessageW(
                    hwnd as HWND,
                    WM_SETICON,
                    ICON_SMALL as usize,
                    small_icon as isize,
                );
            }
            let big_w = GetSystemMetrics(SM_CXICON).max(32);
            let big_h = GetSystemMetrics(SM_CYICON).max(32);
            let big_icon = LoadImageW(
                hinstance,
                1 as *const u16,
                IMAGE_ICON,
                big_w,
                big_h,
                LR_DEFAULTCOLOR | LR_SHARED,
            );
            if !big_icon.is_null() {
                let _ = SendMessageW(
                    hwnd as HWND,
                    WM_SETICON,
                    ICON_BIG as usize,
                    big_icon as isize,
                );
            }
        }
    }

    pub fn pump_pending_messages() {
        unsafe {
            let mut msg: MSG = std::mem::zeroed();
            while PeekMessageW(&mut msg, ptr::null_mut(), 0, 0, PM_REMOVE) != 0 {
                TranslateMessage(&msg);
                DispatchMessageW(&msg);
            }
        }
    }
}

#[cfg(not(target_os = "windows"))]
mod win_instance {
    use super::SavedPlacement;

    pub fn harden_dll_search_order() {}
    pub fn wait_for_previous_pid_if_requested() {}

    pub struct SingleInstanceGuard;
    impl SingleInstanceGuard {
        pub fn acquire(_is_update_restart: bool) -> Option<Self> {
            Some(Self)
        }
        pub fn release(&mut self) {}
    }

    pub fn capture_window_placement(_hwnd: isize) -> Option<SavedPlacement> {
        None
    }
    pub fn apply_window_placement(
        _hwnd: isize,
        _saved: Option<SavedPlacement>,
        _want_maximized_default: bool,
        _show: bool,
    ) {
    }
    pub fn apply_window_icon(_hwnd: isize) {}
    pub fn is_hwnd_maximized(_hwnd: isize) -> bool {
        false
    }
    pub fn restore_if_maximized(_hwnd: isize) {}
    pub fn pump_pending_messages() {}
}

/// Drops `MpvPlayer` on a helper thread while pumping Win32 messages on the UI thread for up to 2.5s
/// so libmpv's D3D11 VO `DestroyWindow` cannot deadlock the main thread (`CRASH-B1`).
/// Returns `true` if libmpv terminated cleanly, `false` if timed out (`WIN-02`).
fn drop_mpv_player_safely(player: MpvPlayer) -> bool {
    let done = Arc::new(AtomicBool::new(false));
    let done_bg = done.clone();
    std::thread::spawn(move || {
        player.stop();
        drop(player);
        done_bg.store(true, Ordering::Release);
    });
    let deadline = std::time::Instant::now() + Duration::from_millis(2500);
    while !done.load(Ordering::Acquire) && std::time::Instant::now() < deadline {
        win_instance::pump_pending_messages();
        std::thread::sleep(Duration::from_millis(12));
    }
    done.load(Ordering::Acquire)
}

fn persist_active_playback_sync(
    player: &MpvPlayer,
    current_playing_id: &Arc<std::sync::Mutex<Option<String>>>,
    state: &Arc<AppState>,
    rt: &Arc<tokio::runtime::Runtime>,
) {
    let fallback_id = current_playing_id.lock().ok().and_then(|mut g| g.take());
    // Prefer the exact item_id confirmed by MPV_EVENT_FILE_LOADED (`MPV-01`)
    let active_id = player.loaded_item_id().or(fallback_id);
    if let Some(item_id) = active_id {
        if player.is_file_ready() {
            let snap = player.current_snapshot();
            if snap.duration_secs > 1.0 {
                let pos_ms = (snap.position_secs.max(0.0) * 1000.0) as u64;
                let dur_ms = (snap.duration_secs.max(0.0) * 1000.0) as u64;
                if let Some((peer_id, remote_id)) = parse_peer_item_id(&item_id) {
                    let pid = peer_id.to_string();
                    let rid = remote_id.to_string();
                    let st = state.clone();
                    rt.block_on(async move {
                        let _ = tokio::time::timeout(
                            Duration::from_millis(1500),
                            record_peer_progress_and_sync(&st, &pid, &rid, pos_ms, dur_ms, true),
                        )
                        .await;
                    });
                    return;
                }
                let rec = ProgressRecord {
                    position_ms: pos_ms,
                    duration_ms: dur_ms,
                    updated_at: unix_now_secs(),
                };
                rt.block_on(async {
                    {
                        let mut map = state.progress.write().await;
                        map.insert(item_id.clone(), rec.clone());
                    }
                    state.invalidate_library_cache();
                    if let Ok(mut pending) = state.progress_pending_ui.lock() {
                        pending.insert(item_id, rec);
                    }
                    state.progress_ui_notify.notify_one();
                    state.progress_dirty.store(true, Ordering::Release);
                });
            }
        }
    }
}

/// Updates cached progress for a remote peer item and pushes it to the source PC's `POST /api/progress/:id`.
/// NEVER writes remote peer progress into local `state.progress` or `progress.json`.
async fn record_peer_progress_and_sync(
    state: &Arc<AppState>,
    peer_id: &str,
    remote_id: &str,
    position_ms: u64,
    duration_ms: u64,
    force_network: bool,
) -> Result<(), String> {
    let composite_id = make_peer_item_id(peer_id, remote_id);
    let is_reset = position_ms == 0;
    let rec = ProgressRecord {
        position_ms: if is_reset { 0 } else { position_ms },
        duration_ms: if is_reset { 0 } else { duration_ms },
        updated_at: unix_now_secs(),
    };

    {
        let mut rt_map = state.peer_runtime.write().await;
        if let Some(peer_rt) = rt_map.get_mut(peer_id) {
            if let Some(it) = peer_rt.items.iter_mut().find(|i| i.id == remote_id) {
                it.progress = if is_reset { None } else { Some(rec.clone()) };
            }
        }
    }
    if let Ok(mut pending) = state.progress_pending_ui.lock() {
        pending.insert(composite_id.clone(), rec);
    }
    state.progress_ui_notify.notify_one();

    let should_send = if force_network {
        if let Ok(mut sent) = state.peer_progress_last_sent.lock() {
            sent.insert(composite_id.clone(), std::time::Instant::now());
        }
        true
    } else if let Ok(mut sent) = state.peer_progress_last_sent.lock() {
        let now = std::time::Instant::now();
        let due = sent
            .get(&composite_id)
            .map(|t| now.duration_since(*t) >= Duration::from_secs(10))
            .unwrap_or(true);
        if due {
            sent.insert(composite_id.clone(), now);
        }
        due
    } else {
        false
    };

    if !should_send {
        return Ok(());
    }

    let peer_cfg = state
        .config
        .read()
        .await
        .remote_peers
        .iter()
        .find(|p| p.id == peer_id)
        .cloned();
    let Some(peer_cfg) = peer_cfg else {
        return Err("Peer introuvable".to_string());
    };
    push_peer_progress(
        &state.peer_http_client,
        &peer_cfg,
        remote_id,
        position_ms,
        duration_ms,
        &state.server_id,
    )
    .await
}

/// Sorts and deduplicates merged multi-PC series playlist entries sharing the same `(season, episode)`
/// (`P1-2`), preferring the active playing copy > available copy > local copy.
fn deduplicate_series_playlist(
    mut entries: Vec<(i32, i32, String, serde_json::Value)>,
    active_id: &str,
) -> Vec<serde_json::Value> {
    entries.sort_by(|a, b| a.0.cmp(&b.0).then(a.1.cmp(&b.1)).then(a.2.cmp(&b.2)));
    let rank = |v: &serde_json::Value| -> u8 {
        let id = v.get("id").and_then(|x| x.as_str()).unwrap_or("");
        let is_active = id == active_id;
        let is_avail = v.get("isAvailable").and_then(|x| x.as_bool()).unwrap_or(false);
        let is_local = !id.starts_with("peer:");
        (if is_active { 4 } else { 0 })
            + (if is_avail { 2 } else { 0 })
            + (if is_local { 1 } else { 0 })
    };
    let mut out: Vec<(i32, i32, serde_json::Value)> = Vec::with_capacity(entries.len());
    for (sn, en, _, val) in entries {
        if en > 0 {
            if let Some(last) = out.last_mut() {
                if last.0 == sn && last.1 == en {
                    if rank(&val) > rank(&last.2) {
                        last.2 = val;
                    }
                    continue;
                }
            }
        }
        out.push((sn, en, val));
    }
    out.into_iter().map(|(_, _, v)| v).collect()
}

async fn build_peers_update_payload(state: &AppState) -> serde_json::Value {
    let configs = state.config.read().await.remote_peers.clone();
    let runtime = state.peer_runtime.read().await;
    let (peers, peer_items) = build_peers_ui_payload(&configs, &runtime);
    serde_json::json!({
        "type": "peers_update",
        "peers": peers,
        "peerItems": peer_items,
    })
}

async fn refresh_all_peers_state(state: &Arc<AppState>) {
    let configs = state.config.read().await.remote_peers.clone();
    if configs.is_empty() {
        state.peer_runtime.write().await.clear();
        return;
    }
    let client = state.peer_http_client.clone();
    let self_sid = state.server_id.clone();
    let futs = configs.into_iter().map(|cfg| {
        let c = client.clone();
        let sid = self_sid.clone();
        async move {
            let pid = cfg.id.clone();
            let rt = fetch_peer_library(&c, &cfg, &sid).await;
            (pid, rt)
        }
    });
    let results = futures_util::future::join_all(futs).await;
    let mut rt_map = state.peer_runtime.write().await;
    for (pid, rt) in results {
        rt_map.insert(pid, rt);
    }
}

async fn refresh_single_peer_state(state: &Arc<AppState>, peer_id: &str) {
    let cfg_opt = state
        .config
        .read()
        .await
        .remote_peers
        .iter()
        .find(|p| p.id == peer_id)
        .cloned();
    let Some(cfg) = cfg_opt else {
        return;
    };
    let rt = fetch_peer_library(&state.peer_http_client, &cfg, &state.server_id).await;
    state.peer_runtime.write().await.insert(cfg.id, rt);
}

fn save_placement_to_config_sync(
    placement: Option<SavedPlacement>,
    state: &Arc<AppState>,
    rt: &Arc<tokio::runtime::Runtime>,
) {
    let Some(p) = placement else {
        return;
    };
    rt.block_on(async {
        let changed = {
            let mut cfg = state.config.write().await;
            let same = cfg.window_x == Some(p.x)
                && cfg.window_y == Some(p.y)
                && cfg.window_width == Some(p.width)
                && cfg.window_height == Some(p.height)
                && cfg.window_maximized == p.maximized;
            if !same {
                cfg.window_x = Some(p.x);
                cfg.window_y = Some(p.y);
                cfg.window_width = Some(p.width);
                cfg.window_height = Some(p.height);
                cfg.window_maximized = p.maximized;
                true
            } else {
                false
            }
        };
        if changed {
            let _ = state.save_config().await;
        }
    });
}

#[cfg(target_os = "windows")]
mod win_video_host {
    use std::ptr;
    use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, RECT, WPARAM};
    use windows_sys::Win32::Graphics::Gdi::{ClientToScreen, GetStockObject, BLACK_BRUSH, HBRUSH};
    use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        CreateWindowExW, DefWindowProcW, DestroyWindow, GetClientRect, GetWindowLongPtrW,
        IsWindowVisible, RegisterClassW, SetForegroundWindow, SetWindowLongPtrW, SetWindowPos,
        ShowWindow, GWL_EXSTYLE, SWP_FRAMECHANGED, SWP_NOACTIVATE, SWP_NOMOVE, SWP_NOSIZE,
        SWP_NOZORDER, SWP_SHOWWINDOW, SW_HIDE, WNDCLASSW, WS_CHILD, WS_CLIPCHILDREN,
        WS_CLIPSIBLINGS, WS_EX_APPWINDOW, WS_EX_TOOLWINDOW,
    };

    unsafe extern "system" fn video_host_wnd_proc(
        hwnd: HWND,
        msg: u32,
        wparam: WPARAM,
        lparam: LPARAM,
    ) -> LRESULT {
        DefWindowProcW(hwnd, msg, wparam, lparam)
    }

    pub fn create_video_host_hwnd(parent_hwnd: isize) -> isize {
        unsafe {
            let hinstance = GetModuleHandleW(ptr::null());
            let class_name: Vec<u16> = "ZakievVideoHostClass\0".encode_utf16().collect();
            let wc = WNDCLASSW {
                style: 0,
                lpfnWndProc: Some(video_host_wnd_proc),
                cbClsExtra: 0,
                cbWndExtra: 0,
                hInstance: hinstance,
                hIcon: ptr::null_mut(),
                hCursor: ptr::null_mut(),
                hbrBackground: GetStockObject(BLACK_BRUSH) as HBRUSH,
                lpszMenuName: ptr::null(),
                lpszClassName: class_name.as_ptr(),
            };
            let _ = RegisterClassW(&wc);

            let hwnd = CreateWindowExW(
                0,
                class_name.as_ptr(),
                ptr::null(),
                WS_CHILD | WS_CLIPCHILDREN | WS_CLIPSIBLINGS,
                0,
                0,
                100,
                100,
                parent_hwnd as HWND,
                ptr::null_mut(),
                hinstance,
                ptr::null(),
            );
            hwnd as isize
        }
    }

    pub fn sync_video_and_overlay(
        main_hwnd: isize,
        video_hwnd: isize,
        overlay_hwnd: isize,
        active: bool,
        is_minimized: bool,
    ) {
        unsafe {
            let main_visible = main_hwnd != 0 && IsWindowVisible(main_hwnd as HWND) != 0;
            if !active || is_minimized || !main_visible {
                ShowWindow(overlay_hwnd as HWND, SW_HIDE);
                if !active && video_hwnd != 0 {
                    ShowWindow(video_hwnd as HWND, SW_HIDE);
                }
                return;
            }
            let mut rc = RECT {
                left: 0,
                top: 0,
                right: 0,
                bottom: 0,
            };
            if GetClientRect(main_hwnd as HWND, &mut rc) == 0 {
                return;
            }
            let w = (rc.right - rc.left).max(0);
            let h = (rc.bottom - rc.top).max(0);
            if w == 0 || h == 0 {
                ShowWindow(overlay_hwnd as HWND, SW_HIDE);
                return;
            }
            let mut top_left = POINT { x: rc.left, y: rc.top };
            ClientToScreen(main_hwnd as HWND, &mut top_left);

            if video_hwnd != 0 {
                SetWindowPos(
                    video_hwnd as HWND,
                    ptr::null_mut(),
                    0,
                    0,
                    w,
                    h,
                    SWP_NOZORDER | SWP_NOACTIVATE | SWP_SHOWWINDOW,
                );
            }
            SetWindowPos(
                overlay_hwnd as HWND,
                ptr::null_mut(),
                top_left.x,
                top_left.y,
                w,
                h,
                SWP_NOZORDER | SWP_NOACTIVATE | SWP_SHOWWINDOW,
            );
        }
    }

    pub fn mark_overlay_tool_window(overlay_hwnd: isize) {
        if overlay_hwnd == 0 {
            return;
        }
        unsafe {
            let hwnd = overlay_hwnd as HWND;
            let ex = GetWindowLongPtrW(hwnd, GWL_EXSTYLE);
            let new_ex = (ex | (WS_EX_TOOLWINDOW as isize)) & !(WS_EX_APPWINDOW as isize);
            if new_ex != ex {
                SetWindowLongPtrW(hwnd, GWL_EXSTYLE, new_ex);
                SetWindowPos(
                    hwnd,
                    ptr::null_mut(),
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED,
                );
            }
        }
    }

    pub fn focus_overlay(overlay_hwnd: isize) {
        if overlay_hwnd != 0 {
            unsafe {
                let _ = SetForegroundWindow(overlay_hwnd as HWND);
            }
        }
    }

    pub fn destroy_hwnd(hwnd: isize) {
        if hwnd != 0 {
            unsafe {
                let _ = DestroyWindow(hwnd as HWND);
            }
        }
    }
}

#[cfg(not(target_os = "windows"))]
mod win_video_host {
    pub fn create_video_host_hwnd(_parent_hwnd: isize) -> isize {
        0
    }
    pub fn sync_video_and_overlay(
        _main_hwnd: isize,
        _video_hwnd: isize,
        _overlay_hwnd: isize,
        _active: bool,
        _is_minimized: bool,
    ) {
    }
    pub fn mark_overlay_tool_window(_overlay_hwnd: isize) {}
    pub fn focus_overlay(_overlay_hwnd: isize) {}
    pub fn destroy_hwnd(_hwnd: isize) {}
}

#[cfg(target_os = "windows")]
mod win_autostart {
    use std::ptr;
    use windows_sys::Win32::Foundation::{ERROR_FILE_NOT_FOUND, ERROR_SUCCESS};
    use windows_sys::Win32::System::Registry::{
        RegCloseKey, RegDeleteValueW, RegOpenKeyExW, RegQueryValueExW, RegSetValueExW, HKEY,
        HKEY_CURRENT_USER, KEY_QUERY_VALUE, KEY_SET_VALUE, REG_SZ,
    };

    const RUN_SUBKEY: &str = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    const VALUE_NAME: &str = "ZakievBridge";

    fn to_wide(s: &str) -> Vec<u16> {
        s.encode_utf16().chain(std::iter::once(0)).collect()
    }

    pub fn set_startup_enabled(enabled: bool) -> Result<(), String> {
        let subkey_w = to_wide(RUN_SUBKEY);
        let val_w = to_wide(VALUE_NAME);
        let mut hkey: HKEY = ptr::null_mut();
        let rc = unsafe {
            RegOpenKeyExW(
                HKEY_CURRENT_USER,
                subkey_w.as_ptr(),
                0,
                KEY_SET_VALUE,
                &mut hkey,
            )
        };
        if rc != ERROR_SUCCESS {
            return Err(crate::i18n::pick6(
                "Impossible d'accéder au registre Windows de démarrage.",
                "Unable to access Windows startup registry key.",
                "No se pudo acceder al registro de inicio de Windows.",
                "Não foi possível acessar o registro de inicialização do Windows.",
                "Zugriff auf den Windows-Autostart-Registrierungsschlüssel fehlgeschlagen.",
                "Impossibile accedere al registro di avvio di Windows.",
            )
            .to_string());
        }

        let res = if enabled {
            let exe = std::env::current_exe().map_err(|_| "current_exe unavailable".to_string())?;
            let cmd = format!("\"{}\" --minimized", exe.to_string_lossy());
            let data_w = to_wide(&cmd);
            let set_rc = unsafe {
                RegSetValueExW(
                    hkey,
                    val_w.as_ptr(),
                    0,
                    REG_SZ,
                    data_w.as_ptr() as *const u8,
                    (data_w.len() * 2) as u32,
                )
            };
            if set_rc == ERROR_SUCCESS {
                Ok(())
            } else {
                Err(crate::i18n::pick6(
                    "Impossible d'activer le lancement au démarrage de Windows.",
                    "Failed to enable Launch with Windows.",
                    "No se pudo activar el inicio con Windows.",
                    "Falha ao ativar a inicialização com o Windows.",
                    "Autostart mit Windows konnte nicht aktiviert werden.",
                    "Impossibile attivare l'avvio con Windows.",
                )
                .to_string())
            }
        } else {
            let del_rc = unsafe { RegDeleteValueW(hkey, val_w.as_ptr()) };
            if del_rc == ERROR_SUCCESS || del_rc == ERROR_FILE_NOT_FOUND {
                Ok(())
            } else {
                Err(crate::i18n::pick6(
                    "Impossible de désactiver le lancement au démarrage de Windows.",
                    "Failed to disable Launch with Windows.",
                    "No se pudo desactivar el inicio con Windows.",
                    "Falha ao desativar a inicialização com o Windows.",
                    "Autostart mit Windows konnte nicht deaktiviert werden.",
                    "Impossibile disattivare l'avvio con Windows.",
                )
                .to_string())
            }
        };

        unsafe {
            RegCloseKey(hkey);
        }
        res
    }

    pub fn is_startup_enabled() -> bool {
        let subkey_w = to_wide(RUN_SUBKEY);
        let val_w = to_wide(VALUE_NAME);
        let mut hkey: HKEY = ptr::null_mut();
        let rc = unsafe {
            RegOpenKeyExW(
                HKEY_CURRENT_USER,
                subkey_w.as_ptr(),
                0,
                KEY_QUERY_VALUE,
                &mut hkey,
            )
        };
        if rc != ERROR_SUCCESS {
            return false;
        }
        let mut reg_type: u32 = 0;
        let mut size: u32 = 0;
        let q = unsafe {
            RegQueryValueExW(
                hkey,
                val_w.as_ptr(),
                ptr::null_mut(),
                &mut reg_type,
                ptr::null_mut(),
                &mut size,
            )
        };
        unsafe {
            RegCloseKey(hkey);
        }
        q == ERROR_SUCCESS && size > 2
    }
}

#[cfg(not(target_os = "windows"))]
mod win_autostart {
    pub fn set_startup_enabled(_enabled: bool) -> Result<(), String> {
        Ok(())
    }
    pub fn is_startup_enabled() -> bool {
        false
    }
}

#[cfg(target_os = "windows")]
mod win_tray {
    use super::UiEvent;
    use std::ptr;
    use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
    use std::sync::OnceLock;
    use tao::event_loop::EventLoopProxy;
    use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, WPARAM};
    use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
    use windows_sys::Win32::UI::Shell::{
        Shell_NotifyIconW, NIF_ICON, NIF_INFO, NIF_MESSAGE, NIF_TIP, NIIF_INFO, NIM_ADD,
        NIM_DELETE, NIM_MODIFY, NOTIFYICONDATAW,
    };
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        AppendMenuW, CreatePopupMenu, CreateWindowExW, DefWindowProcW, DestroyMenu, DestroyWindow,
        GetCursorPos, LoadIconW, LoadImageW, PostMessageW, RegisterClassW, RegisterWindowMessageW,
        SetForegroundWindow, TrackPopupMenu, HICON, IDI_APPLICATION, IMAGE_ICON, LR_DEFAULTCOLOR,
        LR_SHARED, MF_SEPARATOR, MF_STRING, TPM_BOTTOMALIGN, TPM_NONOTIFY, TPM_RETURNCMD,
        TPM_RIGHTALIGN, WM_APP, WM_CONTEXTMENU, WM_LBUTTONDBLCLK, WM_LBUTTONUP, WM_NULL,
        WM_RBUTTONUP, WNDCLASSW,
    };

    const TRAY_UID: u32 = 1;
    const WM_TRAY_ICON: u32 = WM_APP + 101;
    const MENU_OPEN: usize = 1001;
    const MENU_QUIT: usize = 1002;
    const MENU_RESCAN: usize = 1003;
    const MENU_CHECK_UPDATE: usize = 1004;

    static TRAY_PROXY: OnceLock<EventLoopProxy<UiEvent>> = OnceLock::new();
    static TASKBAR_CREATED_MSG: AtomicU32 = AtomicU32::new(0);
    static RESTORE_WINDOW_MSG: AtomicU32 = AtomicU32::new(0);
    static BALLOON_SHOWN_ONCE: AtomicBool = AtomicBool::new(false);

    fn to_wide(s: &str) -> Vec<u16> {
        s.encode_utf16().chain(std::iter::once(0)).collect()
    }

    fn copy_wide_slice(dst: &mut [u16], text: &str) {
        dst.fill(0);
        if dst.is_empty() {
            return;
        }
        let max_chars = dst.len() - 1;
        for (i, unit) in text.encode_utf16().take(max_chars).enumerate() {
            dst[i] = unit;
        }
    }

    unsafe fn load_app_tray_icon() -> HICON {
        let hinstance = GetModuleHandleW(ptr::null());
        let icon = LoadImageW(
            hinstance,
            1 as *const u16,
            IMAGE_ICON,
            16,
            16,
            LR_DEFAULTCOLOR | LR_SHARED,
        );
        if !icon.is_null() {
            icon as HICON
        } else {
            LoadIconW(ptr::null_mut(), IDI_APPLICATION)
        }
    }

    unsafe fn add_icon(hwnd: HWND) {
        let mut nid: NOTIFYICONDATAW = std::mem::zeroed();
        nid.cbSize = std::mem::size_of::<NOTIFYICONDATAW>() as u32;
        nid.hWnd = hwnd;
        nid.uID = TRAY_UID;
        nid.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP;
        nid.uCallbackMessage = WM_TRAY_ICON;
        nid.hIcon = load_app_tray_icon();
        copy_wide_slice(&mut nid.szTip, "Zakiev Bridge");
        Shell_NotifyIconW(NIM_ADD, &nid);
    }

    unsafe extern "system" fn tray_wnd_proc(
        hwnd: HWND,
        msg: u32,
        wparam: WPARAM,
        lparam: LPARAM,
    ) -> LRESULT {
        let taskbar_msg = TASKBAR_CREATED_MSG.load(Ordering::Relaxed);
        if taskbar_msg != 0 && msg == taskbar_msg {
            add_icon(hwnd);
            return 0;
        }
        let restore_msg = RESTORE_WINDOW_MSG.load(Ordering::Relaxed);
        if restore_msg != 0 && msg == restore_msg {
            if let Some(px) = TRAY_PROXY.get() {
                let _ = px.send_event(UiEvent::TrayRestore);
            }
            return 0;
        }

        if msg == WM_TRAY_ICON {
            let ev = (lparam & 0xFFFF) as u32;
            match ev {
                WM_LBUTTONUP | WM_LBUTTONDBLCLK => {
                    if let Some(px) = TRAY_PROXY.get() {
                        let _ = px.send_event(UiEvent::TrayRestore);
                    }
                    return 0;
                }
                WM_RBUTTONUP | WM_CONTEXTMENU => {
                    let mut pt = POINT { x: 0, y: 0 };
                    GetCursorPos(&mut pt);
                    SetForegroundWindow(hwnd);
                    let hmenu = CreatePopupMenu();
                    if !hmenu.is_null() {
                        let open_txt = to_wide(crate::i18n::pick6(
                            "Ouvrir Zakiev Bridge",
                            "Open Zakiev Bridge",
                            "Abrir Zakiev Bridge",
                            "Abrir Zakiev Bridge",
                            "Zakiev Bridge öffnen",
                            "Apri Zakiev Bridge",
                        ));
                        let rescan_txt = to_wide(crate::i18n::pick6(
                            "Rescanner la bibliothèque",
                            "Rescan library",
                            "Reescanear biblioteca",
                            "Reescanear biblioteca",
                            "Bibliothek neu scannen",
                            "Riscansiona libreria",
                        ));
                        let update_txt = to_wide(crate::i18n::pick6(
                            "Vérifier les mises à jour",
                            "Check for updates",
                            "Buscar actualizaciones",
                            "Verificar atualizações",
                            "Nach Updates suchen",
                            "Verifica aggiornamenti",
                        ));
                        let quit_txt = to_wide(crate::i18n::pick6(
                            "Quitter Zakiev Bridge",
                            "Quit Zakiev Bridge",
                            "Salir de Zakiev Bridge",
                            "Sair do Zakiev Bridge",
                            "Zakiev Bridge beenden",
                            "Esci da Zakiev Bridge",
                        ));
                        AppendMenuW(hmenu, MF_STRING, MENU_OPEN, open_txt.as_ptr());
                        AppendMenuW(hmenu, MF_SEPARATOR, 0, ptr::null());
                        AppendMenuW(hmenu, MF_STRING, MENU_RESCAN, rescan_txt.as_ptr());
                        AppendMenuW(hmenu, MF_STRING, MENU_CHECK_UPDATE, update_txt.as_ptr());
                        AppendMenuW(hmenu, MF_SEPARATOR, 0, ptr::null());
                        AppendMenuW(hmenu, MF_STRING, MENU_QUIT, quit_txt.as_ptr());

                        let cmd = TrackPopupMenu(
                            hmenu,
                            TPM_RIGHTALIGN | TPM_BOTTOMALIGN | TPM_RETURNCMD | TPM_NONOTIFY,
                            pt.x,
                            pt.y,
                            0,
                            hwnd,
                            ptr::null(),
                        );
                        DestroyMenu(hmenu);
                        PostMessageW(hwnd, WM_NULL, 0, 0);

                        if let Some(px) = TRAY_PROXY.get() {
                            if cmd == MENU_OPEN as i32 {
                                let _ = px.send_event(UiEvent::TrayRestore);
                            } else if cmd == MENU_RESCAN as i32 {
                                let _ = px.send_event(UiEvent::TrayRescan);
                            } else if cmd == MENU_CHECK_UPDATE as i32 {
                                let _ = px.send_event(UiEvent::TrayCheckUpdate);
                            } else if cmd == MENU_QUIT as i32 {
                                let _ = px.send_event(UiEvent::TrayQuit);
                            }
                        }
                    }
                    return 0;
                }
                _ => {}
            }
        }

        DefWindowProcW(hwnd, msg, wparam, lparam)
    }

    pub struct TrayIcon {
        hwnd: isize,
    }

    impl TrayIcon {
        pub fn new(proxy: EventLoopProxy<UiEvent>) -> Self {
            let _ = TRAY_PROXY.set(proxy);
            unsafe {
                let tb_name = to_wide("TaskbarCreated");
                TASKBAR_CREATED_MSG.store(RegisterWindowMessageW(tb_name.as_ptr()), Ordering::Relaxed);
                let rs_name = to_wide("ZakievBridgeRestoreWindow");
                RESTORE_WINDOW_MSG.store(RegisterWindowMessageW(rs_name.as_ptr()), Ordering::Relaxed);

                let hinstance = GetModuleHandleW(ptr::null());
                let class_name = to_wide("ZakievTrayMsgClass");
                let wc = WNDCLASSW {
                    style: 0,
                    lpfnWndProc: Some(tray_wnd_proc),
                    cbClsExtra: 0,
                    cbWndExtra: 0,
                    hInstance: hinstance,
                    hIcon: ptr::null_mut(),
                    hCursor: ptr::null_mut(),
                    hbrBackground: ptr::null_mut(),
                    lpszMenuName: ptr::null(),
                    lpszClassName: class_name.as_ptr(),
                };
                let _ = RegisterClassW(&wc);

                let hwnd = CreateWindowExW(
                    0,
                    class_name.as_ptr(),
                    ptr::null(),
                    0,
                    0,
                    0,
                    0,
                    0,
                    ptr::null_mut(),
                    ptr::null_mut(),
                    hinstance,
                    ptr::null(),
                );
                if !hwnd.is_null() {
                    add_icon(hwnd);
                }
                Self {
                    hwnd: hwnd as isize,
                }
            }
        }

        pub fn notify_minimized_once(&self) {
            if self.hwnd == 0 || BALLOON_SHOWN_ONCE.swap(true, Ordering::AcqRel) {
                return;
            }
            unsafe {
                let mut nid: NOTIFYICONDATAW = std::mem::zeroed();
                nid.cbSize = std::mem::size_of::<NOTIFYICONDATAW>() as u32;
                nid.hWnd = self.hwnd as HWND;
                nid.uID = TRAY_UID;
                nid.uFlags = NIF_INFO;
                nid.dwInfoFlags = NIIF_INFO;
                copy_wide_slice(&mut nid.szInfoTitle, "Zakiev Bridge");
                copy_wide_slice(
                    &mut nid.szInfo,
                    crate::i18n::pick6(
                        "Le serveur reste actif en arrière-plan. Clique sur l'icône pour rouvrir.",
                        "Server stays active in the background. Click the tray icon to reopen.",
                        "El servidor sigue activo en segundo plano. Haz clic en el icono para reabrir.",
                        "O servidor continua ativo em segundo plano. Clique no ícone para reabrir.",
                        "Der Server bleibt im Hintergrund aktiv. Klicke auf das Symbol zum Öffnen.",
                        "Il server resta attivo in background. Clicca sull'icona per riaprire.",
                    ),
                );
                Shell_NotifyIconW(NIM_MODIFY, &nid);
            }
        }

        pub fn destroy(&mut self) {
            if self.hwnd != 0 {
                unsafe {
                    let mut nid: NOTIFYICONDATAW = std::mem::zeroed();
                    nid.cbSize = std::mem::size_of::<NOTIFYICONDATAW>() as u32;
                    nid.hWnd = self.hwnd as HWND;
                    nid.uID = TRAY_UID;
                    Shell_NotifyIconW(NIM_DELETE, &nid);
                    let _ = DestroyWindow(self.hwnd as HWND);
                }
                self.hwnd = 0;
            }
        }
    }

    impl Drop for TrayIcon {
        fn drop(&mut self) {
            self.destroy();
        }
    }

    pub fn bring_to_front(main_hwnd: isize) {
        if main_hwnd != 0 {
            unsafe {
                SetForegroundWindow(main_hwnd as HWND);
            }
        }
    }
}

#[cfg(not(target_os = "windows"))]
mod win_tray {
    use super::UiEvent;
    use tao::event_loop::EventLoopProxy;

    pub struct TrayIcon;
    impl TrayIcon {
        pub fn new(_proxy: EventLoopProxy<UiEvent>) -> Self {
            Self
        }
        pub fn notify_minimized_once(&self) {}
        pub fn destroy(&mut self) {}
    }
    pub fn bring_to_front(_main_hwnd: isize) {}
}

fn series_group_key_for_item(item: &MediaItem) -> Option<(String, Option<i32>, Option<i32>)> {
    if let Some(m) = item.tmdb.as_ref() {
        if m.is_episode || m.media_type == "tv" || m.season_number.is_some() {
            let key = if m.tmdb_id > 0 {
                format!("tv:{}", m.tmdb_id)
            } else {
                let norm = expand_common_abbreviations(&normalize_for_match(&m.title));
                format!(
                    "title:{}",
                    if norm.is_empty() {
                        m.title.trim().to_lowercase()
                    } else {
                        norm
                    }
                )
            };
            return Some((key, m.season_number, m.episode_number));
        }
    }
    let p = Path::new(&item.file_path);
    let (parent, gp) = extract_ancestor_folders(p);
    let parsed = parse_media_query_with_ancestors(
        &item.file_name,
        parent.as_deref().or(Some(item.folder_name.as_str())),
        gp.as_deref(),
    );
    if parsed.is_episode() {
        let norm = expand_common_abbreviations(&normalize_for_match(&parsed.clean_title));
        return Some((
            format!(
                "title:{}",
                if norm.is_empty() {
                    parsed.clean_title.trim().to_lowercase()
                } else {
                    norm
                }
            ),
            parsed.season,
            parsed.episode,
        ));
    }
    None
}

fn series_group_key_for_peer_item(item: &PeerMediaItem) -> Option<(String, Option<i32>, Option<i32>)> {
    if let Some(m) = item.tmdb.as_ref() {
        if m.is_episode || m.media_type == "tv" || m.season_number.is_some() {
            let key = if m.tmdb_id > 0 {
                format!("tv:{}", m.tmdb_id)
            } else {
                let norm = expand_common_abbreviations(&normalize_for_match(&m.title));
                format!(
                    "title:{}",
                    if norm.is_empty() {
                        m.title.trim().to_lowercase()
                    } else {
                        norm
                    }
                )
            };
            return Some((key, m.season_number, m.episode_number));
        }
    }
    if let Some(ref st) = item.parsed_series_title {
        let norm = expand_common_abbreviations(&normalize_for_match(st));
        return Some((
            format!(
                "title:{}",
                if norm.is_empty() {
                    st.trim().to_lowercase()
                } else {
                    norm
                }
            ),
            item.parsed_season,
            item.parsed_episode,
        ));
    }
    None
}

async fn prepare_playback_request(
    state: &AppState,
    item_id: &str,
    start_from_beginning: bool,
    generation: u64,
) -> Result<PlaybackOpenRequest, String> {
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();
    let (
        preferred_audio_lang,
        preferred_subtitle_lang,
        subtitle_scale,
        auto_play_next_episode,
        peer_configs,
    ) = {
        let cfg = state.config.read().await;
        (
            cfg.preferred_audio_lang.clone(),
            cfg.preferred_subtitle_lang.clone(),
            clamp_subtitle_scale(cfg.subtitle_scale),
            cfg.auto_play_next_episode,
            cfg.remote_peers.clone(),
        )
    };
    let visible_peer_snapshots: Vec<(String, String, Vec<PeerMediaItem>)> = {
        let rt_map = state.peer_runtime.read().await;
        peer_configs
            .iter()
            .filter(|c| c.visible)
            .filter_map(|c| {
                rt_map
                    .get(&c.id)
                    .filter(|r| r.online)
                    .map(|r| (c.id.clone(), c.name.clone(), r.items.clone()))
            })
            .collect()
    };

    // Remote peer item playback (`peer:<peer_id>:<remote_item_id>`) via direct LAN HTTP stream
    if let Some((peer_id, remote_id)) = parse_peer_item_id(item_id) {
        let peer_cfg = peer_configs
            .iter()
            .find(|p| p.id == peer_id)
            .cloned()
            .ok_or_else(|| {
                i18n::pick6(
                    "PC distant introuvable dans la configuration.",
                    "Remote PC not found in configuration.",
                    "PC remoto no encontrado en la configuración.",
                    "PC remoto não encontrado na configuração.",
                    "Entfernter PC in der Konfiguration nicht gefunden.",
                    "PC remoto non trovato nella configurazione.",
                )
                .to_string()
            })?;

        let target_remote = {
            let rt_map = state.peer_runtime.read().await;
            rt_map
                .get(peer_id)
                .filter(|r| r.online)
                .and_then(|r| r.items.iter().find(|i| i.id == remote_id).cloned())
        }
        .ok_or_else(|| {
            i18n::pick6(
                "Ce PC distant est hors ligne ou la vidéo n'est plus disponible.",
                "This remote PC is offline or the video is no longer available.",
                "Este PC remoto está sin conexión o el vídeo ya no está disponible.",
                "Este PC remoto está offline ou o vídeo não está mais disponível.",
                "Dieser entfernte PC ist offline oder das Video ist nicht mehr verfügbar.",
                "Questo PC remoto è offline o il video non è più disponibile.",
            )
            .to_string()
        })?;

        if !target_remote.is_available {
            let drive = target_remote
                .drive_label
                .as_deref()
                .map(|d| format!(" ({d})"))
                .unwrap_or_default();
            return Err(i18n::pick6(
                "Ce fichier est hors ligne sur {pc}{drive}.",
                "This file is offline on {pc}{drive}.",
                "Este archivo está sin conexión en {pc}{drive}.",
                "Este arquivo está offline em {pc}{drive}.",
                "Diese Datei ist auf {pc}{drive} offline.",
                "Questo file è offline su {pc}{drive}.",
            )
            .replace("{pc}", &peer_cfg.name)
            .replace("{drive}", &drive));
        }

        let (resolved_origin, stream_url) = match request_peer_stream_url(
            &state.peer_http_client,
            &peer_cfg,
            remote_id,
            &state.server_id,
        )
        .await
        {
                Ok(v) => v,
                Err(StreamTokenError::AuthRequired(msg)) => {
                    let mut rt_map = state.peer_runtime.write().await;
                    if let Some(rt) = rt_map.get_mut(peer_id) {
                        rt.online = false;
                        rt.auth_required = true;
                        rt.last_error = Some(msg.clone());
                    }
                    return Err(msg);
                }
                Err(StreamTokenError::Other(msg)) => return Err(msg),
            };

        let ext_subs = download_peer_subtitles(
            &state.peer_http_client,
            &state.data_dir,
            &peer_cfg,
            &resolved_origin,
            remote_id,
            &target_remote.subtitles,
        )
        .await;

        let start_secs = if start_from_beginning {
            None
        } else {
            target_remote.progress.as_ref().and_then(|rec| {
                if rec.position_ms > 5_000
                    && (rec.duration_ms == 0
                        || rec.position_ms.saturating_mul(100) < rec.duration_ms.saturating_mul(95))
                {
                    Some(rec.position_ms as f64 / 1000.0)
                } else {
                    None
                }
            })
        };

        let composite_id = item_id.to_string();
        let peer_name = peer_cfg.name.clone();
        let ts_cache = state.ts_magic_cache.clone();

        return tokio::task::spawn_blocking(move || {
            let target_series = series_group_key_for_peer_item(&target_remote);
            let mut playlist_entries: Vec<(i32, i32, String, serde_json::Value)> = Vec::new();
            let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();

            if let Some((ref target_key, _, _)) = target_series {
                // Local matching episodes
                for candidate in &items {
                    if let Some((cand_key, s_num, e_num)) = series_group_key_for_item(candidate) {
                        if &cand_key != target_key {
                            continue;
                        }
                        let cp = Path::new(&candidate.file_path);
                        let avail = is_safe_video_file_cached(
                            cp,
                            &candidate.extension,
                            Some(&mut ancestor_cache),
                            Some((&candidate.id, &ts_cache)),
                        );
                        let sn = s_num.unwrap_or(1);
                        let en = e_num.unwrap_or(0);
                        let code = format!("S{sn:02}E{en:02}");
                        let m = candidate.tmdb.as_ref();
                        let ep_title = m
                            .and_then(|t| t.episode_title.clone())
                            .filter(|s| !s.is_empty())
                            .unwrap_or_else(|| candidate.title.clone());
                        let thumb_url = m.and_then(|t| {
                            t.still_url
                                .as_ref()
                                .or(t.backdrop_url.as_ref())
                                .or(t.poster_url.as_ref())
                                .cloned()
                        });
                        let prog = progress.get(&candidate.id);
                        playlist_entries.push((
                            sn,
                            en,
                            candidate.file_name.to_ascii_lowercase(),
                            serde_json::json!({
                                "id": candidate.id,
                                "title": ep_title,
                                "code": code,
                                "seasonNumber": sn,
                                "episodeNumber": en,
                                "thumbUrl": thumb_url,
                                "runtimeMinutes": m.and_then(|t| t.runtime_minutes),
                                "extension": candidate.extension,
                                "isAvailable": avail,
                                "positionMs": prog.map(|p| p.position_ms).unwrap_or(0),
                                "durationMs": prog.map(|p| p.duration_ms).unwrap_or(0),
                            }),
                        ));
                    }
                }
                // Remote matching episodes across visible online peers
                for (pid, _pname, pitems) in &visible_peer_snapshots {
                    for cand in pitems {
                        if let Some((cand_key, s_num, e_num)) = series_group_key_for_peer_item(cand)
                        {
                            if &cand_key != target_key {
                                continue;
                            }
                            let sn = s_num.unwrap_or(1);
                            let en = e_num.unwrap_or(0);
                            let code = format!("S{sn:02}E{en:02}");
                            let m = cand.tmdb.as_ref();
                            let ep_title = m
                                .and_then(|t| t.episode_title.clone())
                                .filter(|s| !s.is_empty())
                                .unwrap_or_else(|| cand.title.clone());
                            let thumb_url = m.and_then(|t| {
                                t.still_url
                                    .as_ref()
                                    .or(t.backdrop_url.as_ref())
                                    .or(t.poster_url.as_ref())
                                    .cloned()
                            });
                            let prog = cand.progress.as_ref();
                            playlist_entries.push((
                                sn,
                                en,
                                cand.file_name.to_ascii_lowercase(),
                                serde_json::json!({
                                    "id": make_peer_item_id(pid, &cand.id),
                                    "title": ep_title,
                                    "code": code,
                                    "seasonNumber": sn,
                                    "episodeNumber": en,
                                    "thumbUrl": thumb_url,
                                    "runtimeMinutes": m.and_then(|t| t.runtime_minutes),
                                    "extension": cand.extension,
                                    "isAvailable": cand.is_available,
                                    "positionMs": prog.map(|p| p.position_ms).unwrap_or(0),
                                    "durationMs": prog.map(|p| p.duration_ms).unwrap_or(0),
                                }),
                            ));
                        }
                    }
                }
                playlist_entries
                    .sort_by(|a, b| a.0.cmp(&b.0).then(a.1.cmp(&b.1)).then(a.2.cmp(&b.2)));
            }

            let display_title = target_remote
                .tmdb
                .as_ref()
                .map(|t| t.title.clone())
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| target_remote.title.clone());
            let base_subtitle = match (&target_series, target_remote.tmdb.as_ref()) {
                (Some((_, Some(sn), Some(en))), m) => {
                    let code = format!("S{sn:02}E{en:02}");
                    match m.and_then(|t| t.episode_title.as_deref()).filter(|s| !s.is_empty()) {
                        Some(ep_name) => format!("{code} — {ep_name}"),
                        None => code,
                    }
                }
                (_, Some(m)) if m.year.as_deref().is_some_and(|y| !y.is_empty()) => {
                    let mut parts = vec![m.year.clone().unwrap_or_default()];
                    if let Some(rt) = m.runtime_minutes {
                        parts.push(format!("{rt} min"));
                    }
                    parts.push(target_remote.extension.clone());
                    parts.join(" • ")
                }
                _ => target_remote.extension.clone(),
            };
            let display_subtitle = format!("{base_subtitle} • {peer_name}");

            let playlist_json = deduplicate_series_playlist(playlist_entries, &composite_id);
            let payload = serde_json::json!({
                "type": "media",
                "lang": i18n::code(),
                "media": {
                    "id": composite_id,
                    "title": display_title,
                    "subtitle": display_subtitle,
                    "isSeries": target_series.is_some(),
                    "autoPlayNextEpisode": auto_play_next_episode,
                    "subtitleScale": subtitle_scale,
                    "tmdb": target_remote.tmdb,
                    "playlist": playlist_json,
                }
            });
            let payload_json = serde_json::to_string(&payload).map_err(|_| {
                i18n::pick6(
                    "Erreur de sérialisation des métadonnées lecteur.",
                    "Failed to serialize player metadata.",
                    "Error al serializar metadatos del reproductor.",
                    "Falha ao serializar metadados do player.",
                    "Fehler beim Serialisieren der Player-Metadaten.",
                    "Errore nella serializzazione dei metadati del lettore.",
                )
                .to_string()
            })?;

            Ok(PlaybackOpenRequest {
                generation,
                item_id: composite_id,
                video_path: stream_url,
                start_secs,
                external_subtitles: ext_subs,
                preferred_audio_lang,
                preferred_subtitle_lang,
                subtitle_scale,
                media_payload_json: payload_json,
            })
        })
        .await
        .map_err(|_| {
            i18n::pick6(
                "Erreur interne lors de la préparation de la lecture.",
                "Internal error while preparing playback.",
                "Error interno al preparar la reproducción.",
                "Erro interno ao preparar a reprodução.",
                "Interner Fehler beim Vorbereiten der Wiedergabe.",
                "Errore interno durante la preparazione della riproduzione.",
            )
            .to_string()
        })?;
    }

    let ts_cache = state.ts_magic_cache.clone();
    let target_id = item_id.to_string();

    enum LocalPrepareError {
        DeletedOnOnlineDrive,
        Message(String),
    }

    let prepared = tokio::task::spawn_blocking(move || {
        let Some(target) = items.iter().find(|i| i.id == target_id).cloned() else {
            return Err(LocalPrepareError::Message(
                i18n::pick6(
                    "Média introuvable dans le catalogue.",
                    "Media not found in library.",
                    "Archivo no encontrado en la biblioteca.",
                    "Mídia não encontrada na biblioteca.",
                    "Medium in der Bibliothek nicht gefunden.",
                    "File multimediale non trovato nella libreria.",
                )
                .to_string(),
            ));
        };
        let target_path = Path::new(&target.file_path);
        let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
        if !is_safe_video_file_cached(
            target_path,
            &target.extension,
            Some(&mut ancestor_cache),
            Some((&target.id, &ts_cache)),
        ) {
            if is_deleted_on_online_drive(target_path, target.volume_serial) {
                return Err(LocalPrepareError::DeletedOnOnlineDrive);
            }
            let drive = target
                .drive_label
                .as_deref()
                .map(|d| format!(" ({d})"))
                .unwrap_or_default();
            return Err(LocalPrepareError::Message(
                i18n::pick6(
                    "Ce fichier est actuellement hors ligne{drive}. Rebranche le disque puis réessaie.",
                    "This file is currently offline{drive}. Reconnect the drive and try again.",
                    "Este archivo está sin conexión{drive}. Vuelve a conectar el disco e inténtalo de nuevo.",
                    "Este arquivo está offline{drive}. Reconecte o disco e tente novamente.",
                    "Diese Datei ist derzeit offline{drive}. Schließe das Laufwerk wieder an und versuche es erneut.",
                    "Questo file è attualmente offline{drive}. Ricollega il disco e riprova.",
                )
                .replace("{drive}", &drive),
            ));
        }

        let ext_subs: Vec<String> = find_sibling_subtitles(target_path)
            .into_iter()
            .filter(|s| validate_safe_local_path(Path::new(&s.path)).is_ok())
            .map(|s| s.path)
            .collect();

        let start_secs = if start_from_beginning {
            None
        } else {
            progress.get(&target.id).and_then(|rec| {
                if rec.position_ms > 5_000
                    && (rec.duration_ms == 0 || rec.position_ms.saturating_mul(100) < rec.duration_ms.saturating_mul(95))
                {
                    Some(rec.position_ms as f64 / 1000.0)
                } else {
                    None
                }
            })
        };

        let target_series = series_group_key_for_item(&target);
        let mut playlist_entries: Vec<(i32, i32, String, serde_json::Value)> = Vec::new();
        if let Some((ref target_key, _, _)) = target_series {
            for candidate in &items {
                if let Some((cand_key, s_num, e_num)) = series_group_key_for_item(candidate) {
                    if &cand_key != target_key {
                        continue;
                    }
                    let cp = Path::new(&candidate.file_path);
                    let avail = is_safe_video_file_cached(
                        cp,
                        &candidate.extension,
                        Some(&mut ancestor_cache),
                        Some((&candidate.id, &ts_cache)),
                    );
                    let sn = s_num.unwrap_or(1);
                    let en = e_num.unwrap_or(0);
                    let code = format!("S{sn:02}E{en:02}");
                    let m = candidate.tmdb.as_ref();
                    let ep_title = m
                        .and_then(|t| t.episode_title.clone())
                        .filter(|s| !s.is_empty())
                        .unwrap_or_else(|| candidate.title.clone());
                    let thumb_url = m
                        .and_then(|t| {
                            t.still_url
                                .as_ref()
                                .or(t.backdrop_url.as_ref())
                                .or(t.poster_url.as_ref())
                                .cloned()
                        });
                    let prog = progress.get(&candidate.id);
                    playlist_entries.push((
                        sn,
                        en,
                        candidate.file_name.to_ascii_lowercase(),
                        serde_json::json!({
                            "id": candidate.id,
                            "title": ep_title,
                            "code": code,
                            "seasonNumber": sn,
                            "episodeNumber": en,
                            "thumbUrl": thumb_url,
                            "runtimeMinutes": m.and_then(|t| t.runtime_minutes),
                            "extension": candidate.extension,
                            "isAvailable": avail,
                            "positionMs": prog.map(|p| p.position_ms).unwrap_or(0),
                            "durationMs": prog.map(|p| p.duration_ms).unwrap_or(0),
                        }),
                    ));
                }
            }
            // Also include matching remote episodes from visible online peers so multi-PC series chain seamlessly
            for (pid, _pname, pitems) in &visible_peer_snapshots {
                for cand in pitems {
                    if let Some((cand_key, s_num, e_num)) = series_group_key_for_peer_item(cand) {
                        if &cand_key != target_key {
                            continue;
                        }
                        let sn = s_num.unwrap_or(1);
                        let en = e_num.unwrap_or(0);
                        let code = format!("S{sn:02}E{en:02}");
                        let m = cand.tmdb.as_ref();
                        let ep_title = m
                            .and_then(|t| t.episode_title.clone())
                            .filter(|s| !s.is_empty())
                            .unwrap_or_else(|| cand.title.clone());
                        let thumb_url = m.and_then(|t| {
                            t.still_url
                                .as_ref()
                                .or(t.backdrop_url.as_ref())
                                .or(t.poster_url.as_ref())
                                .cloned()
                        });
                        let prog = cand.progress.as_ref();
                        playlist_entries.push((
                            sn,
                            en,
                            cand.file_name.to_ascii_lowercase(),
                            serde_json::json!({
                                "id": make_peer_item_id(pid, &cand.id),
                                "title": ep_title,
                                "code": code,
                                "seasonNumber": sn,
                                "episodeNumber": en,
                                "thumbUrl": thumb_url,
                                "runtimeMinutes": m.and_then(|t| t.runtime_minutes),
                                "extension": cand.extension,
                                "isAvailable": cand.is_available,
                                "positionMs": prog.map(|p| p.position_ms).unwrap_or(0),
                                "durationMs": prog.map(|p| p.duration_ms).unwrap_or(0),
                            }),
                        ));
                    }
                }
            }
            playlist_entries.sort_by(|a, b| a.0.cmp(&b.0).then(a.1.cmp(&b.1)).then(a.2.cmp(&b.2)));
        }

        let display_title = target
            .tmdb
            .as_ref()
            .map(|t| t.title.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| target.title.clone());
        let display_subtitle = match (&target_series, target.tmdb.as_ref()) {
            (Some((_, Some(sn), Some(en))), m) => {
                let code = format!("S{sn:02}E{en:02}");
                match m.and_then(|t| t.episode_title.as_deref()).filter(|s| !s.is_empty()) {
                    Some(ep_name) => format!("{code} — {ep_name}"),
                    None => code,
                }
            }
            (_, Some(m)) if m.year.as_deref().is_some_and(|y| !y.is_empty()) => {
                let mut parts = vec![m.year.clone().unwrap_or_default()];
                if let Some(rt) = m.runtime_minutes {
                    parts.push(format!("{rt} min"));
                }
                parts.push(target.extension.clone());
                parts.join(" • ")
            }
            _ => target.extension.clone(),
        };

            let playlist_json = deduplicate_series_playlist(playlist_entries, &target.id);

        let payload = serde_json::json!({
            "type": "media",
            "lang": i18n::code(),
            "media": {
                "id": target.id,
                "title": display_title,
                "subtitle": display_subtitle,
                "isSeries": target_series.is_some(),
                "autoPlayNextEpisode": auto_play_next_episode,
                "subtitleScale": subtitle_scale,
                "tmdb": target.tmdb,
                "playlist": playlist_json,
            }
        });
        let payload_json = serde_json::to_string(&payload).map_err(|_| {
            LocalPrepareError::Message(
                i18n::pick6(
                    "Erreur de sérialisation des métadonnées lecteur.",
                    "Failed to serialize player metadata.",
                    "Error al serializar metadatos del reproductor.",
                    "Falha ao serializar metadados do player.",
                    "Fehler beim Serialisieren der Player-Metadaten.",
                    "Errore nella serializzazione dei metadati del lettore.",
                )
                .to_string(),
            )
        })?;

        Ok(PlaybackOpenRequest {
            generation,
            item_id: target.id,
            video_path: target.file_path,
            start_secs,
            external_subtitles: ext_subs,
            preferred_audio_lang,
            preferred_subtitle_lang,
            subtitle_scale,
            media_payload_json: payload_json,
        })
    })
    .await
    .map_err(|_| {
        i18n::pick6(
            "Erreur interne lors de la préparation de la lecture.",
            "Internal error while preparing playback.",
            "Error interno al preparar la reproducción.",
            "Erro interno ao preparar a reprodução.",
            "Interner Fehler beim Vorbereiten der Wiedergabe.",
            "Errore interno durante la preparazione della riproduzione.",
        )
        .to_string()
    })?;

    match prepared {
        Ok(req) => Ok(req),
        Err(LocalPrepareError::DeletedOnOnlineDrive) => {
            let _ = state.prune_item_if_deleted_on_online_drive(item_id, true).await;
            Err(i18n::pick6(
                "Ce fichier a été supprimé du disque et a été retiré de Zakiev Bridge.",
                "This file was deleted from disk and has been removed from Zakiev Bridge.",
                "Este archivo se eliminó del disco y se retiró de Zakiev Bridge.",
                "Este arquivo foi excluído do disco e removido do Zakiev Bridge.",
                "Diese Datei wurde vom Datenträger gelöscht und aus Zakiev Bridge entfernt.",
                "Questo file è stato eliminato dal disco ed è stato rimosso da Zakiev Bridge.",
            )
            .to_string())
        }
        Err(LocalPrepareError::Message(msg)) => Err(msg),
    }
}

#[derive(Debug, Clone, PartialEq, Eq, serde::Serialize)]
#[serde(rename_all = "camelCase")]
struct ServerNetSignal {
    /// "wifi" | "ethernet" | "offline"
    kind: &'static str,
    signal_pct: Option<u32>,
    link_mbps: Option<u32>,
}

/// Queries active Windows Wi-Fi signal quality (0..=100%) natively via System32 `wlanapi.dll`
/// (zero subprocesses, zero network traffic, fails safely to `None` if unavailable or denied).
#[cfg(target_os = "windows")]
fn query_windows_wifi_signal_pct() -> Option<u32> {
    use std::ffi::c_void;

    #[repr(C)]
    #[derive(Clone, Copy)]
    struct WinGuid {
        data1: u32,
        data2: u16,
        data3: u16,
        data4: [u8; 8],
    }

    #[repr(C)]
    struct WlanInterfaceInfo {
        interface_guid: WinGuid,
        description: [u16; 256],
        is_state: u32,
    }

    #[repr(C)]
    struct WlanInterfaceInfoList {
        num_items: u32,
        index: u32,
        interface_info: [WlanInterfaceInfo; 1],
    }

    #[repr(C)]
    struct Dot11Ssid {
        ssid_len: u32,
        ssid: [u8; 32],
    }

    #[repr(C)]
    struct WlanAssociationAttributesPrefix {
        dot11_ssid: Dot11Ssid,
        dot11_bss_type: u32,
        dot11_bssid: [u8; 6],
        dot11_phy_type: u32,
        dot11_phy_index: u32,
        wlan_signal_quality: u32,
        rx_rate: u32,
        tx_rate: u32,
    }

    #[repr(C)]
    struct WlanConnectionAttributesPrefix {
        is_state: u32,
        wlan_connection_mode: u32,
        profile_name: [u16; 256],
        assoc: WlanAssociationAttributesPrefix,
    }

    type FnWlanOpenHandle =
        unsafe extern "system" fn(u32, *mut c_void, *mut u32, *mut *mut c_void) -> u32;
    type FnWlanCloseHandle = unsafe extern "system" fn(*mut c_void, *mut c_void) -> u32;
    type FnWlanEnumInterfaces = unsafe extern "system" fn(
        *mut c_void,
        *mut c_void,
        *mut *mut WlanInterfaceInfoList,
    ) -> u32;
    type FnWlanQueryInterface = unsafe extern "system" fn(
        *mut c_void,
        *const WinGuid,
        u32,
        *mut c_void,
        *mut u32,
        *mut *mut c_void,
        *mut u32,
    ) -> u32;
    type FnWlanFreeMemory = unsafe extern "system" fn(*mut c_void);

    const WLAN_INTERFACE_STATE_CONNECTED: u32 = 1;
    const WLAN_INTF_OPCODE_CURRENT_CONNECTION: u32 = 7;

    let lib = unsafe { libloading::Library::new("wlanapi.dll") }.ok()?;
    let open_fn: libloading::Symbol<FnWlanOpenHandle> =
        unsafe { lib.get(b"WlanOpenHandle\0") }.ok()?;
    let close_fn: libloading::Symbol<FnWlanCloseHandle> =
        unsafe { lib.get(b"WlanCloseHandle\0") }.ok()?;
    let enum_fn: libloading::Symbol<FnWlanEnumInterfaces> =
        unsafe { lib.get(b"WlanEnumInterfaces\0") }.ok()?;
    let query_fn: libloading::Symbol<FnWlanQueryInterface> =
        unsafe { lib.get(b"WlanQueryInterface\0") }.ok()?;
    let free_fn: libloading::Symbol<FnWlanFreeMemory> =
        unsafe { lib.get(b"WlanFreeMemory\0") }.ok()?;

    let mut negotiated_ver: u32 = 0;
    let mut client_handle: *mut c_void = std::ptr::null_mut();
    let rc = unsafe { open_fn(2, std::ptr::null_mut(), &mut negotiated_ver, &mut client_handle) };
    if rc != 0 || client_handle.is_null() {
        return None;
    }

    let mut best_pct: Option<u32> = None;
    let mut list_ptr: *mut WlanInterfaceInfoList = std::ptr::null_mut();
    let rc_enum = unsafe { enum_fn(client_handle, std::ptr::null_mut(), &mut list_ptr) };
    if rc_enum == 0 && !list_ptr.is_null() {
        let count = unsafe { (*list_ptr).num_items.min(32) as usize };
        let base_ptr = unsafe { (*list_ptr).interface_info.as_ptr() };
        for i in 0..count {
            let info = unsafe { &*base_ptr.add(i) };
            if info.is_state != WLAN_INTERFACE_STATE_CONNECTED {
                continue;
            }
            let mut data_size: u32 = 0;
            let mut data_ptr: *mut c_void = std::ptr::null_mut();
            let mut opcode_val_type: u32 = 0;
            let rc_q = unsafe {
                query_fn(
                    client_handle,
                    &info.interface_guid,
                    WLAN_INTF_OPCODE_CURRENT_CONNECTION,
                    std::ptr::null_mut(),
                    &mut data_size,
                    &mut data_ptr,
                    &mut opcode_val_type,
                )
            };
            if rc_q == 0 && !data_ptr.is_null() {
                if (data_size as usize) >= std::mem::size_of::<WlanConnectionAttributesPrefix>() {
                    let attrs = unsafe { &*(data_ptr as *const WlanConnectionAttributesPrefix) };
                    let pct = attrs.assoc.wlan_signal_quality.min(100);
                    best_pct = Some(best_pct.map_or(pct, |cur| cur.max(pct)));
                }
                unsafe { free_fn(data_ptr) };
            }
        }
        unsafe { free_fn(list_ptr as *mut c_void) };
    }

    unsafe { close_fn(client_handle, std::ptr::null_mut()) };
    best_pct
}

/// Detects the primary active server network interface (Ethernet or Wi-Fi + signal % / link Mbps).
#[cfg(target_os = "windows")]
fn detect_server_net_signal() -> ServerNetSignal {
    use std::net::Ipv4Addr;
    use windows_sys::Win32::Foundation::{ERROR_BUFFER_OVERFLOW, NO_ERROR};
    use windows_sys::Win32::NetworkManagement::IpHelper::{
        GetAdaptersAddresses, GAA_FLAG_SKIP_ANYCAST, GAA_FLAG_SKIP_DNS_SERVER,
        GAA_FLAG_SKIP_FRIENDLY_NAME, GAA_FLAG_SKIP_MULTICAST, IP_ADAPTER_ADDRESSES_LH,
    };
    use windows_sys::Win32::Networking::WinSock::{AF_INET, SOCKADDR_IN};

    const IF_TYPE_ETHERNET_CSMACD: u32 = 6;
    const IF_TYPE_IEEE80211: u32 = 71;

    let primary_ip: Option<Ipv4Addr> = UdpSocket::bind("0.0.0.0:0")
        .ok()
        .and_then(|s| s.connect("8.8.8.8:80").ok().and_then(|_| s.local_addr().ok()))
        .and_then(|a| match a.ip() {
            std::net::IpAddr::V4(v4) if !v4.is_loopback() => Some(v4),
            _ => None,
        });

    let flags = GAA_FLAG_SKIP_ANYCAST
        | GAA_FLAG_SKIP_MULTICAST
        | GAA_FLAG_SKIP_DNS_SERVER
        | GAA_FLAG_SKIP_FRIENDLY_NAME;
    let mut size: u32 = 16 * 1024;
    let mut buf: Vec<u8> = vec![0u8; size as usize];

    let mut matched_primary: Option<(u32, Option<u32>)> = None;
    let mut fallback_eth: Option<Option<u32>> = None;
    let mut fallback_wifi: Option<Option<u32>> = None;

    for _ in 0..3 {
        let rc = unsafe {
            GetAdaptersAddresses(
                AF_INET as u32,
                flags,
                std::ptr::null_mut(),
                buf.as_mut_ptr() as *mut IP_ADAPTER_ADDRESSES_LH,
                &mut size,
            )
        };
        if rc == ERROR_BUFFER_OVERFLOW {
            buf.resize(size as usize, 0);
            continue;
        }
        if rc != NO_ERROR {
            break;
        }
        let mut cur = buf.as_ptr() as *const IP_ADAPTER_ADDRESSES_LH;
        while !cur.is_null() {
            let adapter = unsafe { &*cur };
            if adapter.OperStatus == 1
                && (adapter.IfType == IF_TYPE_ETHERNET_CSMACD
                    || adapter.IfType == IF_TYPE_IEEE80211)
            {
                let mut has_private = false;
                let mut matches_primary = false;
                let mut uni = adapter.FirstUnicastAddress;
                while !uni.is_null() {
                    let ua = unsafe { &*uni };
                    if !ua.Address.lpSockaddr.is_null() {
                        let sa = unsafe { &*(ua.Address.lpSockaddr as *const SOCKADDR_IN) };
                        if sa.sin_family == AF_INET {
                            let octets = unsafe { sa.sin_addr.S_un.S_un_b };
                            let ip = Ipv4Addr::new(octets.s_b1, octets.s_b2, octets.s_b3, octets.s_b4);
                            if primary_ip == Some(ip) {
                                matches_primary = true;
                            }
                            if ip.is_private() {
                                has_private = true;
                            }
                        }
                    }
                    uni = ua.Next;
                }
                if has_private || matches_primary {
                    let speed_bps = adapter.TransmitLinkSpeed;
                    let mbps = if speed_bps > 0 && speed_bps != u64::MAX {
                        Some(((speed_bps / 1_000_000).min(u32::MAX as u64)) as u32)
                    } else {
                        None
                    };
                    if matches_primary {
                        matched_primary = Some((adapter.IfType, mbps));
                        break;
                    }
                    if adapter.IfType == IF_TYPE_ETHERNET_CSMACD && fallback_eth.is_none() {
                        fallback_eth = Some(mbps);
                    } else if adapter.IfType == IF_TYPE_IEEE80211 && fallback_wifi.is_none() {
                        fallback_wifi = Some(mbps);
                    }
                }
            }
            cur = adapter.Next;
        }
        break;
    }

    match matched_primary {
        Some((IF_TYPE_IEEE80211, mbps)) => ServerNetSignal {
            kind: "wifi",
            signal_pct: query_windows_wifi_signal_pct(),
            link_mbps: mbps,
        },
        Some((IF_TYPE_ETHERNET_CSMACD, mbps)) => ServerNetSignal {
            kind: "ethernet",
            signal_pct: None,
            link_mbps: mbps,
        },
        _ => {
            if let Some(mbps) = fallback_eth {
                ServerNetSignal {
                    kind: "ethernet",
                    signal_pct: None,
                    link_mbps: mbps,
                }
            } else if let Some(mbps) = fallback_wifi {
                ServerNetSignal {
                    kind: "wifi",
                    signal_pct: query_windows_wifi_signal_pct(),
                    link_mbps: mbps,
                }
            } else if let Some(pct) = query_windows_wifi_signal_pct() {
                ServerNetSignal {
                    kind: "wifi",
                    signal_pct: Some(pct),
                    link_mbps: None,
                }
            } else {
                ServerNetSignal {
                    kind: "offline",
                    signal_pct: None,
                    link_mbps: None,
                }
            }
        }
    }
}

#[cfg(not(target_os = "windows"))]
fn detect_server_net_signal() -> ServerNetSignal {
    ServerNetSignal {
        kind: "ethernet",
        signal_pct: None,
        link_mbps: None,
    }
}

#[cfg(target_os = "windows")]
fn enumerate_windows_lan_ipv4s() -> Vec<std::net::Ipv4Addr> {
    use std::net::Ipv4Addr;
    use windows_sys::Win32::Foundation::{ERROR_BUFFER_OVERFLOW, NO_ERROR};
    use windows_sys::Win32::NetworkManagement::IpHelper::{
        GetAdaptersAddresses, GAA_FLAG_SKIP_ANYCAST, GAA_FLAG_SKIP_DNS_SERVER,
        GAA_FLAG_SKIP_FRIENDLY_NAME, GAA_FLAG_SKIP_MULTICAST, IP_ADAPTER_ADDRESSES_LH,
    };
    use windows_sys::Win32::Networking::WinSock::{AF_INET, SOCKADDR_IN};

    let flags = GAA_FLAG_SKIP_ANYCAST
        | GAA_FLAG_SKIP_MULTICAST
        | GAA_FLAG_SKIP_DNS_SERVER
        | GAA_FLAG_SKIP_FRIENDLY_NAME;
    let mut size: u32 = 16 * 1024;
    let mut buf: Vec<u8> = vec![0u8; size as usize];

    for _ in 0..3 {
        let rc = unsafe {
            GetAdaptersAddresses(
                AF_INET as u32,
                flags,
                std::ptr::null_mut(),
                buf.as_mut_ptr() as *mut IP_ADAPTER_ADDRESSES_LH,
                &mut size,
            )
        };
        if rc == ERROR_BUFFER_OVERFLOW {
            buf.resize(size as usize, 0);
            continue;
        }
        if rc != NO_ERROR {
            return Vec::new();
        }
        let mut private_lan = Vec::new();
        let mut cgnat = Vec::new();
        let mut cur = buf.as_ptr() as *const IP_ADAPTER_ADDRESSES_LH;
        while !cur.is_null() {
            let adapter = unsafe { &*cur };
            // IfOperStatusUp == 1, skip software loopback (IF_TYPE_SOFTWARE_LOOPBACK == 24)
            if adapter.OperStatus == 1 && adapter.IfType != 24 {
                let mut uni = adapter.FirstUnicastAddress;
                while !uni.is_null() {
                    let ua = unsafe { &*uni };
                    if !ua.Address.lpSockaddr.is_null() {
                        let sa = unsafe { &*(ua.Address.lpSockaddr as *const SOCKADDR_IN) };
                        if sa.sin_family == AF_INET {
                            let octets = unsafe { sa.sin_addr.S_un.S_un_b };
                            let ip = Ipv4Addr::new(octets.s_b1, octets.s_b2, octets.s_b3, octets.s_b4);
                            if !ip.is_loopback() && !ip.is_link_local() && !ip.is_unspecified() {
                                if ip.is_private() {
                                    if !private_lan.contains(&ip) {
                                        private_lan.push(ip);
                                    }
                                } else {
                                    let [a, b, _, _] = ip.octets();
                                    if a == 100 && (64..=127).contains(&b) && !cgnat.contains(&ip) {
                                        cgnat.push(ip);
                                    }
                                }
                            }
                        }
                    }
                    uni = ua.Next;
                }
            }
            cur = adapter.Next;
        }
        private_lan.extend(cgnat);
        return private_lan;
    }
    Vec::new()
}

fn detect_local_lan_ips(port: u16) -> Vec<String> {
    let mut urls = Vec::new();
    // Primary route via UDP socket first (best default gateway interface)
    if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
        if sock.connect("8.8.8.8:80").is_ok() {
            if let Ok(addr) = sock.local_addr() {
                if !addr.ip().is_loopback() {
                    urls.push(format!("http://{}:{port}", addr.ip()));
                }
            }
        }
    }
    // Add all active Windows LAN adapters so offline LANs (no internet) still detect their real IP
    #[cfg(target_os = "windows")]
    {
        for ip in enumerate_windows_lan_ipv4s() {
            let candidate = format!("http://{ip}:{port}");
            if !urls.contains(&candidate) {
                urls.push(candidate);
            }
        }
    }
    if urls.is_empty() {
        urls.push(format!("http://127.0.0.1:{port}"));
    }
    urls
}

async fn build_ui_state_payload(state: &AppState) -> serde_json::Value {
    let (
        server_name,
        preferred_audio_lang,
        preferred_subtitle_lang,
        subtitle_scale,
        ui_language,
        tmdb_enabled,
        auto_play_next_episode,
        auto_scan_folders,
        watched_folders,
        minimize_to_tray,
        launch_at_startup,
        compact_header_mode,
    ) = {
        let cfg = state.config.read().await;
        (
            cfg.server_name.clone(),
            normalize_preferred_audio_lang(&cfg.preferred_audio_lang).to_string(),
            normalize_preferred_subtitle_lang(&cfg.preferred_subtitle_lang).to_string(),
            clamp_subtitle_scale(cfg.subtitle_scale),
            i18n::normalize_ui_language(&cfg.ui_language).to_string(),
            cfg.tmdb_enabled,
            cfg.auto_play_next_episode,
            cfg.auto_scan_folders,
            cfg.watched_folders.clone(),
            cfg.minimize_to_tray,
            cfg.launch_at_startup,
            cfg.compact_header_mode,
        )
    };
    let display_pin = state.cached_display_pin.read().await.clone();
    let has_custom_tmdb = !state.cached_custom_tmdb_key.read().await.is_empty();
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();
    let ts_cache = state.ts_magic_cache.clone();

    let (ui_items, total_count, online_count) = tokio::task::spawn_blocking(move || {
        let mut sub_index = SubtitleDirIndex::default();
        let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
        let total_count = items.len();
        let mut online_count = 0usize;
        let out = items
            .into_iter()
            .map(|item| {
                let p = Path::new(&item.file_path);
                let is_available = is_safe_video_file_cached(
                    p,
                    &item.extension,
                    Some(&mut ancestor_cache),
                    Some((&item.id, &ts_cache)),
                );
                if is_available {
                    online_count += 1;
                }
                let subtitle_count = if is_available {
                    sub_index.find_for_video(p).len()
                } else {
                    0
                };
                let prog = progress.get(&item.id).cloned();
                let (parent_folder, grandparent_folder) = extract_ancestor_folders(p);
                let parsed = parse_media_query_with_ancestors(
                    &item.file_name,
                    parent_folder.as_deref().or(Some(item.folder_name.as_str())),
                    grandparent_folder.as_deref(),
                );
                let (parsed_series_title, parsed_season, parsed_episode) = if parsed.is_episode() {
                    (Some(parsed.clean_title), parsed.season, parsed.episode)
                } else {
                    (None, None, None)
                };
                LocalUiMediaItem {
                    id: item.id,
                    file_path: item.file_path,
                    file_name: item.file_name,
                    title: item.title,
                    folder_name: item.folder_name,
                    size_bytes: item.size_bytes,
                    extension: item.extension,
                    added_at: item.added_at,
                    is_available,
                    drive_label: item.drive_label,
                    subtitle_count,
                    tmdb: item.tmdb,
                    progress: prog,
                    parsed_series_title,
                    parsed_season,
                    parsed_episode,
                    source_peer_id: None,
                    source_peer_name: None,
                }
            })
            .collect::<Vec<_>>();
        (out, total_count, online_count)
    })
    .await
    .unwrap_or_else(|_| (Vec::new(), 0, 0));

    *state.cached_stats.write().await = (total_count, online_count);

    let (peers_summaries, peer_ui_items) = {
        let peer_cfgs = state.config.read().await.remote_peers.clone();
        let peer_rt = state.peer_runtime.read().await;
        build_peers_ui_payload(&peer_cfgs, &peer_rt)
    };
    let net_signal = tokio::task::spawn_blocking(detect_server_net_signal)
        .await
        .unwrap_or(ServerNetSignal {
            kind: "offline",
            signal_pct: None,
            link_mbps: None,
        });

    serde_json::json!({
        "type": "state",
        "lang": i18n::code(),
        "serverName": server_name,
        "version": BRIDGE_VERSION,
        "patchRev": BRIDGE_PATCH_REV,
        "port": state.port,
        "lanOnline": state.lan_server_online.load(Ordering::Acquire),
        "lanUrls": detect_local_lan_ips(state.port),
        "netSignal": net_signal,
        "connectedClients": state.connected_client_count(),
        "compactHeaderMode": compact_header_mode,
        "pin": display_pin,
        "hasBuiltInTmdb": !default_compiled_tmdb_key().is_empty(),
        "hasCustomTmdb": has_custom_tmdb,
        "tmdbEnabled": tmdb_enabled,
        "preferredAudioLang": preferred_audio_lang,
        "preferredSubtitleLang": preferred_subtitle_lang,
        "subtitleScale": subtitle_scale,
        "uiLanguage": ui_language,
        "autoPlayNextEpisode": auto_play_next_episode,
        "autoScanFolders": auto_scan_folders,
        "watchedFolders": watched_folders,
        "minimizeToTray": minimize_to_tray,
        "launchAtStartup": launch_at_startup,
        "officialRepo": OFFICIAL_GITHUB_REPO,
        "items": ui_items,
        "peers": peers_summaries,
        "peerItems": peer_ui_items,
    })
}

fn normalize_excluded_path(p: &str) -> String {
    p.trim().to_ascii_lowercase().replace('/', "\\")
}

fn collect_safe_videos_recursive(
    dir: &Path,
    depth: usize,
    ancestor_cache: &mut HashMap<PathBuf, bool>,
    skip_ids: &HashSet<String>,
    excluded_paths: &HashSet<String>,
    out: &mut Vec<(PathBuf, u64)>,
) {
    if depth > MAX_SCAN_DEPTH || out.len() >= MAX_IMPORT_FILES {
        return;
    }
    if validate_safe_local_path(dir).is_err() || is_reparse_point_or_symlink(dir) {
        return;
    }
    ancestor_cache.insert(dir.to_path_buf(), true);
    let Ok(entries) = std::fs::read_dir(dir) else {
        return;
    };
    for entry in entries.flatten() {
        if out.len() >= MAX_IMPORT_FILES {
            break;
        }
        let p = entry.path();
        let Ok(meta) = std::fs::symlink_metadata(&p) else {
            continue;
        };
        if is_dangerous_reparse_point(&p, &meta) {
            continue;
        }
        if meta.is_dir() {
            collect_safe_videos_recursive(&p, depth + 1, ancestor_cache, skip_ids, excluded_paths, out);
        } else if meta.is_file() && meta.len() > 0 {
            let path_str = p.to_string_lossy();
            let id = stable_id_for_path(&path_str);
            if skip_ids.contains(&id) || excluded_paths.contains(&normalize_excluded_path(&path_str)) {
                continue;
            }
            if let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_string()) {
                if is_video_extension(&ext)
                    && is_safe_video_file_cached(&p, &ext, Some(ancestor_cache), None)
                {
                    out.push((p, meta.len()));
                }
            }
        }
    }
}

/// Returns `true` if a full UI state event was already pushed.
async fn import_paths(
    state: Arc<AppState>,
    proxy: EventLoopProxy<UiEvent>,
    raw_paths: Vec<PathBuf>,
    silent_if_empty: bool,
    respect_exclusions: bool,
) -> bool {
    let skip_ids: HashSet<String> = state
        .catalog
        .read()
        .await
        .iter()
        .map(|i| i.id.clone())
        .collect();
    let excluded_paths: HashSet<String> = if respect_exclusions {
        state
            .config
            .read()
            .await
            .excluded_paths
            .iter()
            .map(|s| normalize_excluded_path(s))
            .collect()
    } else {
        HashSet::new()
    };

    let (video_paths, folder_paths) = tokio::task::spawn_blocking(move || {
        let mut videos: Vec<(PathBuf, u64)> = Vec::new();
        let mut folders = Vec::new();
        let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
        for p in raw_paths {
            if validate_safe_local_path(&p).is_err() {
                continue;
            }
            let Ok(meta) = std::fs::symlink_metadata(&p) else {
                continue;
            };
            if is_dangerous_reparse_point(&p, &meta) {
                continue;
            }
            if meta.is_dir() {
                folders.push(p.to_string_lossy().to_string());
                collect_safe_videos_recursive(
                    &p,
                    0,
                    &mut ancestor_cache,
                    &skip_ids,
                    &excluded_paths,
                    &mut videos,
                );
            } else if meta.is_file() {
                let path_str = p.to_string_lossy();
                let id = stable_id_for_path(&path_str);
                if skip_ids.contains(&id)
                    || excluded_paths.contains(&normalize_excluded_path(&path_str))
                {
                    continue;
                }
                if let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_string()) {
                    if is_video_extension(&ext)
                        && is_safe_video_file_cached(&p, &ext, Some(&mut ancestor_cache), None)
                    {
                        videos.push((p, meta.len()));
                    }
                }
            }
        }
        (videos, folders)
    })
    .await
    .unwrap_or_default();

    // Update watched folders (and clear re-added explicit paths from excluded_paths)
    {
        let mut cfg = state.config.write().await;
        let mut cfg_changed = false;
        for f in &folder_paths {
            if !cfg.watched_folders.iter().any(|w| w.eq_ignore_ascii_case(f)) {
                cfg.watched_folders.push(f.clone());
                cfg_changed = true;
            }
        }
        if !respect_exclusions && !cfg.excluded_paths.is_empty() {
            let added_norms: HashSet<String> = video_paths
                .iter()
                .map(|(p, _)| normalize_excluded_path(&p.to_string_lossy()))
                .collect();
            let before = cfg.excluded_paths.len();
            cfg.excluded_paths
                .retain(|e| !added_norms.contains(&normalize_excluded_path(e)));
            if cfg.excluded_paths.len() != before {
                cfg_changed = true;
            }
        }
        drop(cfg);
        if cfg_changed {
            let _ = state.save_config().await;
        }
    }

    let mut added_count = 0usize;
    let mut newly_added_ids: Vec<(String, String, String, Option<String>)> = Vec::new();
    let mut drive_cache: HashMap<PathBuf, DriveProbe> = HashMap::new();
    {
        let mut catalog = state.catalog.write().await;
        let mut existing_ids: HashSet<String> = catalog.iter().map(|i| i.id.clone()).collect();
        for (p, size_bytes) in video_paths {
            let path_str = p.to_string_lossy().to_string();
            let id = stable_id_for_path(&path_str);
            if !existing_ids.insert(id.clone()) {
                continue;
            }
            let file_name = p
                .file_name()
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_else(|| "video".to_string());
            let ext = p
                .extension()
                .map(|e| e.to_string_lossy().to_ascii_uppercase())
                .unwrap_or_else(|| "VID".to_string());
            let title = strip_extension(&file_name);
            let folder_path = p
                .parent()
                .map(|d| d.to_string_lossy().to_string())
                .unwrap_or_default();
            let (parent_opt, grandparent_opt) = extract_ancestor_folders(&p);
            let folder_name = parent_opt.unwrap_or_else(|| "PC".to_string());
            let drive_label = extract_drive_label(&path_str);
            let volume_serial = probe_drive_root_cached(&p, Some(&mut drive_cache)).volume_serial;

            catalog.push(MediaItem {
                id: id.clone(),
                file_path: path_str,
                file_name: file_name.clone(),
                title,
                folder_name: folder_name.clone(),
                folder_path,
                size_bytes,
                extension: ext,
                added_at: unix_now_secs(),
                drive_label,
                volume_serial,
                tmdb: None,
            });
            newly_added_ids.push((id, file_name, folder_name, grandparent_opt));
            added_count += 1;
        }
    }

    if added_count > 0 {
        let _ = state.save_catalog().await;
        let tmdb_enabled = state.config.read().await.tmdb_enabled;
        let api_key = if tmdb_enabled {
            state.effective_tmdb_key().await
        } else {
            String::new()
        };
        let import_toast = if !api_key.is_empty() {
            i18n::pick6(
                "{n} vidéo(s) ajoutée(s). Recherche TMDB en cours...",
                "{n} video(s) added. Fetching TMDB metadata...",
                "{n} vídeo(s) añadido(s). Obteniendo datos de TMDB...",
                "{n} vídeo(s) adicionado(s). Buscando dados do TMDB...",
                "{n} Video(s) hinzugefügt. TMDB-Daten werden geladen...",
                "{n} video aggiunti. Recupero metadati TMDB...",
            )
        } else {
            i18n::pick6(
                "{n} vidéo(s) ajoutée(s) à la bibliothèque.",
                "{n} video(s) added to the library.",
                "{n} vídeo(s) añadido(s) a la biblioteca.",
                "{n} vídeo(s) adicionado(s) à biblioteca.",
                "{n} Video(s) zur Bibliothek hinzugefügt.",
                "{n} video aggiunti alla libreria.",
            )
        }
        .replace("{n}", &added_count.to_string());
        push_event(&proxy, serde_json::json!({ "type": "toast", "message": import_toast }));
        push_event(&proxy, build_ui_state_payload(&state).await);

        if !api_key.is_empty() {
            // Queue behind tmdb_work_lock instead of dropping concurrent imports (`BUG-B12`)
            let st_bg = state.clone();
            let px_bg = proxy.clone();
            tokio::spawn(async move {
                let _work_guard = st_bg.tmdb_work_lock.lock().await;
                let mut cache = TmdbBatchCache::default();
                let mut changed = false;
                for (id, file_name, folder_name, grandparent_opt) in newly_added_ids {
                    if let Some(meta) = fetch_tmdb_auto_cached(
                        &st_bg.http_client,
                        &api_key,
                        &file_name,
                        Some(&folder_name),
                        grandparent_opt.as_deref(),
                        &mut cache,
                    )
                    .await
                    {
                        let mut cat = st_bg.catalog.write().await;
                        if let Some(item) = cat.iter_mut().find(|i| i.id == id) {
                            item.tmdb = Some(meta);
                            changed = true;
                        }
                    }
                }
                if changed {
                    let _ = st_bg.save_catalog().await;
                    push_event(&px_bg, build_ui_state_payload(&st_bg).await);
                }
            });
        }
        true
    } else {
        if !silent_if_empty {
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick6(
                        "Aucune nouvelle vidéo compatible trouvée (fichiers déjà liés ou non vidéo).",
                        "No new compatible videos found (already linked or unsupported files).",
                        "No se encontraron nuevos vídeos compatibles (ya vinculados o no compatibles).",
                        "Nenhum novo vídeo compatível encontrado (já vinculado ou não suportado).",
                        "Keine neuen kompatiblen Videos gefunden (bereits verknüpft oder nicht unterstützt).",
                        "Nessun nuovo video compatibile trovato (già collegato o non supportato)."
                    )
                }),
            );
        }
        false
    }
}

#[derive(Clone)]
struct IpcCtx {
    state: Arc<AppState>,
    proxy: EventLoopProxy<UiEvent>,
    latest_update: Arc<tokio::sync::RwLock<Option<UpdateCheckResult>>>,
    engine_install_running: Arc<AtomicBool>,
    minimize_to_tray_flag: Arc<AtomicBool>,
    live_placement: Arc<std::sync::Mutex<Option<SavedPlacement>>>,
    playback_generation: Arc<AtomicU64>,
    main_window_visible: Arc<AtomicBool>,
    player_active_flag: Arc<AtomicBool>,
    scan_running: Arc<AtomicBool>,
    startup_update_checked: Arc<AtomicBool>,
    is_update_restart: bool,
    start_minimized: bool,
}

fn should_auto_install_update(
    info: &UpdateCheckResult,
    connected_clients: usize,
    player_active: bool,
    is_update_restart: bool,
    from_startup: bool,
) -> bool {
    if !info.has_update {
        return false;
    }
    let can_silent = info
        .download_url
        .as_deref()
        .map(|s| !s.trim().is_empty())
        .unwrap_or(false)
        && info
            .checksums_url
            .as_deref()
            .map(|s| !s.trim().is_empty())
            .unwrap_or(false);
    if !can_silent {
        return false;
    }
    if from_startup && is_update_restart {
        return false;
    }
    connected_clients == 0 && !player_active
}

async fn install_update_now(
    info: &UpdateCheckResult,
    state: &Arc<AppState>,
    proxy: &EventLoopProxy<UiEvent>,
    live_placement: &Arc<std::sync::Mutex<Option<SavedPlacement>>>,
    main_window_visible: &Arc<AtomicBool>,
) {
    if state
        .update_install_running
        .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
        .is_err()
    {
        return;
    }
    push_event(
        proxy,
        serde_json::json!({
            "type": "update_progress",
            "percent": 0,
            "label": i18n::pick6(
                "Préparation de la mise à jour...",
                "Preparing update...",
                "Preparando actualización...",
                "Preparando atualização...",
                "Update wird vorbereitet...",
                "Preparazione aggiornamento...",
            ),
        }),
    );
    // Persist current window placement & flush pending state BEFORE spawning the new binary (`CRASH-B2`)
    if let Some(p) = live_placement.lock().ok().and_then(|g| *g) {
        {
            let mut cfg = state.config.write().await;
            cfg.window_x = Some(p.x);
            cfg.window_y = Some(p.y);
            cfg.window_width = Some(p.width);
            cfg.window_height = Some(p.height);
            cfg.window_maximized = p.maximized;
        }
        let _ = state.save_config().await;
    }
    if state.progress_dirty.swap(false, Ordering::AcqRel) {
        let _ = state.save_progress(true).await;
    }
    // Ensure no concurrent config/catalog/progress writes are in flight before spawning updated exe
    {
        let _c1 = state.config_write_lock.lock().await;
        let _c2 = state.catalog_write_lock.lock().await;
        let _c3 = state.progress_write_lock.lock().await;
    }
    let start_minimized = !main_window_visible.load(Ordering::Acquire);
    let px_progress = proxy.clone();
    match download_and_apply_update(info, start_minimized, |pct, label| {
        push_event(
            &px_progress,
            serde_json::json!({
                "type": "update_progress",
                "percent": pct,
                "label": label,
            }),
        );
    })
    .await
    {
        Ok(()) => {
            let _ = proxy.send_event(UiEvent::ExitAfterUpdate);
        }
        Err(msg) => {
            state.update_install_running.store(false, Ordering::SeqCst);
            push_event(
                proxy,
                serde_json::json!({ "type": "update_error", "message": msg }),
            );
        }
    }
}

struct AtomicFlagGuard(Arc<AtomicBool>);
impl Drop for AtomicFlagGuard {
    fn drop(&mut self) {
        self.0.store(false, Ordering::Release);
    }
}

async fn run_folder_rescan(
    state: Arc<AppState>,
    proxy: EventLoopProxy<UiEvent>,
    scan_running: Arc<AtomicBool>,
    show_toast: bool,
    refresh_peers: bool,
) {
    if scan_running
        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
        .is_err()
    {
        return;
    }
    let _guard = AtomicFlagGuard(scan_running);

    let folders: Vec<PathBuf> = state
        .config
        .read()
        .await
        .watched_folders
        .iter()
        .map(PathBuf::from)
        .collect();
    let prev_stats = *state.cached_stats.read().await;
    let pruned_count = state.prune_deleted_items_on_online_drives(false).await;

    let already_pushed = if !folders.is_empty() {
        import_paths(state.clone(), proxy.clone(), folders, true, true).await
    } else {
        false
    };
    if refresh_peers && !state.config.read().await.remote_peers.is_empty() {
        refresh_all_peers_state(&state).await;
    }

    if show_toast {
        if !already_pushed {
            push_event(&proxy, build_ui_state_payload(&state).await);
        } else if refresh_peers {
            push_event(&proxy, build_peers_update_payload(&state).await);
        }
        push_event(
            &proxy,
            serde_json::json!({
                "type": "toast",
                "message": i18n::pick6(
                    "Bibliothèque et disques externes actualisés.",
                    "Library and external drives refreshed.",
                    "Biblioteca y discos externos actualizados.",
                    "Biblioteca e discos externos atualizados.",
                    "Bibliothek und externe Laufwerke aktualisiert.",
                    "Libreria e dischi esterni aggiornati."
                )
            }),
        );
    } else if !already_pushed {
        // Silent 5-min auto-scan: refresh UI / invalidate LAN cache if files were pruned or drive availability changed
        if pruned_count > 0 {
            push_event(&proxy, build_ui_state_payload(&state).await);
        } else {
            let items = state.catalog.read().await.clone();
            let ts_cache = state.ts_magic_cache.clone();
            let next_stats = tokio::task::spawn_blocking(move || {
                let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
                let total = items.len();
                let mut online = 0usize;
                for item in &items {
                    if is_safe_video_file_cached(
                        Path::new(&item.file_path),
                        &item.extension,
                        Some(&mut ancestor_cache),
                        Some((&item.id, &ts_cache)),
                    ) {
                        online += 1;
                    }
                }
                (total, online)
            })
            .await
            .unwrap_or(prev_stats);
            if next_stats != prev_stats {
                state.invalidate_library_cache();
                push_event(&proxy, build_ui_state_payload(&state).await);
            }
        }
    }
}

#[cfg(target_os = "windows")]
fn open_file_in_explorer(file_path: &str) -> Result<(), String> {
    use std::os::windows::process::CommandExt;

    let path = Path::new(file_path);
    validate_safe_local_path(path).map_err(|_| {
        i18n::pick6(
            "Chemin de fichier refusé par sécurité.",
            "File path rejected for security.",
            "Ruta de archivo rechazada por seguridad.",
            "Caminho do arquivo recusado por segurança.",
            "Dateipfad aus Sicherheitsgründen abgelehnt.",
            "Percorso file rifiutato per sicurezza.",
        )
        .to_string()
    })?;
    if !path.exists() || is_reparse_point_or_symlink(path) {
        return Err(i18n::pick6(
            "Fichier introuvable sur le disque (disque déconnecté ?).",
            "File not found on disk (drive disconnected?).",
            "Archivo no encontrado en el disco (¿unidad desconectada?).",
            "Arquivo não encontrado no disco (unidade desconectada?).",
            "Datei auf der Festplatte nicht gefunden (Laufwerk getrennt?).",
            "File non trovato sul disco (unità disconnessa?).",
        )
        .to_string());
    }
    let canonical = std::fs::canonicalize(path).unwrap_or_else(|_| path.to_path_buf());
    let raw = canonical.to_string_lossy();
    let clean = raw.strip_prefix(r"\\?\").unwrap_or(&raw);
    if clean.is_empty()
        || clean.starts_with(r"UNC\")
        || clean.contains('"')
        || clean.contains('\0')
        || clean.contains('\r')
        || clean.contains('\n')
    {
        return Err(i18n::pick6(
            "Impossible d'ouvrir ce chemin dans l'Explorateur.",
            "Unable to open this path in Explorer.",
            "No se puede abrir esta ruta en el Explorador.",
            "Não foi possível abrir este caminho no Explorador.",
            "Dieser Pfad kann nicht im Explorer geöffnet werden.",
            "Impossibile aprire questo percorso in Esplora file.",
        )
        .to_string());
    }
    std::process::Command::new("explorer.exe")
        .raw_arg(format!("/select,\"{clean}\""))
        .spawn()
        .map(|_| ())
        .map_err(|_| {
            i18n::pick6(
                "Impossible de lancer l'Explorateur Windows.",
                "Failed to launch Windows Explorer.",
                "No se pudo abrir el Explorador de Windows.",
                "Falha ao abrir o Explorador do Windows.",
                "Windows-Explorer konnte nicht gestartet werden.",
                "Impossibile avviare Esplora file di Windows.",
            )
            .to_string()
        })
}

#[cfg(not(target_os = "windows"))]
fn open_file_in_explorer(_file_path: &str) -> Result<(), String> {
    Err("Unsupported platform".to_string())
}

fn normalize_path_for_prefix_ci(p: &Path) -> String {
    let raw = p.to_string_lossy();
    let stripped = raw.strip_prefix(r"\\?\").unwrap_or(&raw);
    stripped
        .replace('/', "\\")
        .trim_end_matches('\\')
        .to_lowercase()
}

fn is_path_inside_dir_ci(file: &Path, dir: &Path) -> bool {
    let f = normalize_path_for_prefix_ci(file);
    let d = normalize_path_for_prefix_ci(dir);
    if f.is_empty() || d.is_empty() {
        return false;
    }
    f.starts_with(&d) && f.as_bytes().get(d.len()) == Some(&b'\\')
}

fn remove_watched_folder_from_catalog(
    catalog: &mut Vec<MediaItem>,
    removed_folder: &str,
    remaining_watched: &[String],
) -> Vec<String> {
    let removed_dir = Path::new(removed_folder);
    let mut removed_ids = Vec::new();
    catalog.retain(|item| {
        let fp = Path::new(&item.file_path);
        let in_removed = is_path_inside_dir_ci(fp, removed_dir);
        let still_covered = in_removed
            && remaining_watched
                .iter()
                .any(|w| is_path_inside_dir_ci(fp, Path::new(w)));
        if in_removed && !still_covered {
            removed_ids.push(item.id.clone());
            false
        } else {
            true
        }
    });
    removed_ids
}

fn detect_portable_downloads_exe_path() -> Option<String> {
    let exe = std::env::current_exe().ok()?;
    let canon_exe = std::fs::canonicalize(&exe).unwrap_or(exe);
    let downloads = directories::UserDirs::new()?.download_dir()?.to_path_buf();
    let canon_downloads = std::fs::canonicalize(&downloads).unwrap_or(downloads);
    if !is_path_inside_dir_ci(&canon_exe, &canon_downloads) {
        return None;
    }
    let raw = canon_exe.to_string_lossy();
    let clean = raw.strip_prefix(r"\\?\").unwrap_or(&raw).to_string();
    if clean.is_empty() {
        None
    } else {
        Some(clean)
    }
}

#[cfg(target_os = "windows")]
fn open_self_exe_in_explorer() -> Result<(), String> {
    use std::os::windows::process::CommandExt;
    let exe = std::env::current_exe().map_err(|_| "exe path error".to_string())?;
    let canonical = std::fs::canonicalize(&exe).unwrap_or(exe);
    let raw = canonical.to_string_lossy();
    let clean = raw.strip_prefix(r"\\?\").unwrap_or(&raw);
    if clean.is_empty()
        || clean.starts_with(r"UNC\")
        || clean.contains('"')
        || clean.contains('\0')
        || clean.contains('\r')
        || clean.contains('\n')
    {
        return Err(i18n::pick6(
            "Impossible d'ouvrir ce chemin dans l'Explorateur.",
            "Unable to open this path in Explorer.",
            "No se puede abrir esta ruta en el Explorador.",
            "Não foi possível abrir este caminho no Explorador.",
            "Dieser Pfad kann nicht im Explorer geöffnet werden.",
            "Impossibile aprire questo percorso in Esplora file.",
        )
        .to_string());
    }
    std::process::Command::new("explorer.exe")
        .raw_arg(format!("/select,\"{clean}\""))
        .spawn()
        .map(|_| ())
        .map_err(|_| {
            i18n::pick6(
                "Impossible de lancer l'Explorateur Windows.",
                "Failed to launch Windows Explorer.",
                "No se pudo abrir el Explorador de Windows.",
                "Falha ao abrir o Explorador do Windows.",
                "Windows-Explorer konnte nicht gestartet werden.",
                "Impossibile avviare Esplora file di Windows.",
            )
            .to_string()
        })
}

#[cfg(not(target_os = "windows"))]
fn open_self_exe_in_explorer() -> Result<(), String> {
    Err("Unsupported platform".to_string())
}

async fn handle_ipc_command(cmd: IpcCommand, ctx: IpcCtx) {
    let IpcCtx {
        state,
        proxy,
        latest_update,
        engine_install_running,
        minimize_to_tray_flag,
        live_placement,
        playback_generation,
        main_window_visible,
        player_active_flag,
        scan_running,
        startup_update_checked,
        is_update_restart,
        start_minimized,
    } = ctx;
    match cmd {
        IpcCommand::Init => {
            let _ = state.prune_deleted_items_on_online_drives(false).await;
            push_event(&proxy, build_ui_state_payload(&state).await);
            push_event(
                &proxy,
                serde_json::json!({ "type": "engine_status", "status": get_engine_status() }),
            );
            // One-time portable Downloads tip modal (never shown on --minimized or auto-update restart)
            if !is_update_restart
                && !start_minimized
                && !state.config.read().await.portable_tip_dismissed
            {
                if let Some(exe_path) = detect_portable_downloads_exe_path() {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "portable_tip",
                            "exePath": exe_path,
                        }),
                    );
                }
            }
            // Non-blocking parallel refresh of configured remote PC peers on startup
            if !state.config.read().await.remote_peers.is_empty() {
                let st_peers = state.clone();
                let px_peers = proxy.clone();
                tokio::spawn(async move {
                    refresh_all_peers_state(&st_peers).await;
                    push_event(&px_peers, build_peers_update_payload(&st_peers).await);
                });
            }
            if !startup_update_checked.swap(true, Ordering::AcqRel) {
                let info = check_github_update().await;
                *latest_update.write().await = Some(info.clone());
                if info.has_update {
                    let connected = state.connected_client_count();
                    let playing = player_active_flag.load(Ordering::Acquire);
                    let auto_install = should_auto_install_update(
                        &info,
                        connected,
                        playing,
                        is_update_restart,
                        true,
                    );
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "update_info",
                            "info": info,
                            "connectedClients": connected,
                            "autoInstalling": auto_install,
                            "manualCheck": false,
                        }),
                    );
                    if auto_install {
                        install_update_now(
                            &info,
                            &state,
                            &proxy,
                            &live_placement,
                            &main_window_visible,
                        )
                        .await;
                    }
                }
            } else if let Some(cached) = latest_update.read().await.clone() {
                if cached.has_update {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "update_info",
                            "info": cached,
                            "connectedClients": state.connected_client_count(),
                            "autoInstalling": state.update_install_running.load(Ordering::Acquire),
                            "manualCheck": false,
                        }),
                    );
                }
            }
        }
        IpcCommand::PickFiles => {
            let picked = tokio::task::spawn_blocking(|| {
                rfd::FileDialog::new()
                    .set_title(i18n::pick6(
                        "Sélectionner des vidéos — Zakiev Bridge",
                        "Select videos — Zakiev Bridge",
                        "Seleccionar vídeos — Zakiev Bridge",
                        "Selecionar vídeos — Zakiev Bridge",
                        "Videos auswählen — Zakiev Bridge",
                        "Seleziona video — Zakiev Bridge",
                    ))
                    .add_filter(
                        i18n::pick6("Vidéos", "Videos", "Vídeos", "Vídeos", "Videos", "Video"),
                        &["mp4", "mkv", "m4v", "webm", "avi", "mov", "ts", "m2ts", "flv", "wmv", "mpg", "mpeg"],
                    )
                    .pick_files()
                    .unwrap_or_default()
            })
            .await
            .unwrap_or_default();
            if !picked.is_empty() {
                import_paths(state, proxy, picked, false, false).await;
            }
        }
        IpcCommand::PickFolder => {
            let picked = tokio::task::spawn_blocking(|| {
                rfd::FileDialog::new()
                    .set_title(i18n::pick6(
                        "Sélectionner un dossier de films ou séries — Zakiev Bridge",
                        "Select a movies or series folder — Zakiev Bridge",
                        "Seleccionar carpeta de películas o series — Zakiev Bridge",
                        "Selecionar pasta de filmes ou séries — Zakiev Bridge",
                        "Film- oder Serienordner auswählen — Zakiev Bridge",
                        "Seleziona una cartella di film o serie — Zakiev Bridge",
                    ))
                    .pick_folder()
            })
            .await
            .ok()
            .flatten();
            if let Some(dir) = picked {
                import_paths(state, proxy, vec![dir], false, false).await;
            }
        }
        IpcCommand::Rescan => {
            run_folder_rescan(state, proxy, scan_running, true, true).await;
        }
        IpcCommand::RemoveWatchedFolder { path } => {
            let trimmed = path.trim();
            if trimmed.is_empty() {
                return;
            }
            let target_norm = normalize_path_for_prefix_ci(Path::new(trimmed));
            if target_norm.is_empty() {
                return;
            }
            let removed_dir = Path::new(trimmed);
            let (removed, remaining_watched) = {
                let mut cfg = state.config.write().await;
                let before = cfg.watched_folders.len();
                cfg.watched_folders
                    .retain(|w| normalize_path_for_prefix_ci(Path::new(w)) != target_norm);
                let remaining = cfg.watched_folders.clone();
                if cfg.watched_folders.len() != before {
                    cfg.excluded_paths.retain(|e| {
                        let ep = Path::new(e);
                        let in_removed = is_path_inside_dir_ci(ep, removed_dir);
                        let still_covered = in_removed
                            && remaining
                                .iter()
                                .any(|w| is_path_inside_dir_ci(ep, Path::new(w)));
                        !(in_removed && !still_covered)
                    });
                }
                (cfg.watched_folders.len() != before, remaining)
            };
            let removed_ids = if removed {
                let mut cat = state.catalog.write().await;
                remove_watched_folder_from_catalog(&mut cat, trimmed, &remaining_watched)
            } else {
                Vec::new()
            };
            if !removed_ids.is_empty() {
                if let Ok(mut cache) = state.ts_magic_cache.lock() {
                    for id in &removed_ids {
                        cache.remove(id);
                    }
                }
            }
            if removed {
                let _ = state.save_config().await;
                if !removed_ids.is_empty() {
                    let _ = state.save_catalog().await;
                }
                push_event(&proxy, build_ui_state_payload(&state).await);
                let removed_count = removed_ids.len();
                let msg = if removed_count > 0 {
                    i18n::pick6(
                        "Dossier retiré ({n} vidéo(s) enlevée(s) du catalogue, fichiers disque intacts).",
                        "Folder removed ({n} video(s) removed from library, files on disk untouched).",
                        "Carpeta eliminada ({n} vídeo(s) quitado(s) de la biblioteca, archivos en disco intactos).",
                        "Pasta removida ({n} vídeo(s) retirado(s) da biblioteca, arquivos no disco intactos).",
                        "Ordner entfernt ({n} Video(s) aus der Bibliothek entfernt, Dateien bleiben erhalten).",
                        "Cartella rimossa ({n} video rimossi dalla libreria, file su disco intatti).",
                    )
                    .replace("{n}", &removed_count.to_string())
                } else {
                    i18n::pick6(
                        "Dossier retiré de la bibliothèque (fichiers disque intacts).",
                        "Folder removed from library (files on disk untouched).",
                        "Carpeta eliminada de la biblioteca (archivos en disco intactos).",
                        "Pasta removida da biblioteca (arquivos no disco intactos).",
                        "Ordner aus der Bibliothek entfernt (Dateien bleiben erhalten).",
                        "Cartella rimossa dalla libreria (file su disco intatti).",
                    )
                    .to_string()
                };
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": msg
                    }),
                );
            }
        }
        IpcCommand::ClearLibrary => {
            let removed_count = {
                let mut cat = state.catalog.write().await;
                let n = cat.len();
                cat.clear();
                n
            };
            let folders_cleared = {
                let mut cfg = state.config.write().await;
                let had_any = !cfg.watched_folders.is_empty() || !cfg.excluded_paths.is_empty();
                cfg.watched_folders.clear();
                cfg.excluded_paths.clear();
                had_any
            };
            if let Ok(mut cache) = state.ts_magic_cache.lock() {
                cache.clear();
            }
            if removed_count > 0 || folders_cleared {
                let _ = state.save_config().await;
                let _ = state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                let msg = if removed_count > 0 {
                    i18n::pick6(
                        "Bibliothèque vidée ({n} vidéo(s) retirée(s), fichiers disque intacts).",
                        "Library cleared ({n} video(s) removed, files on disk untouched).",
                        "Biblioteca vaciada ({n} vídeo(s) eliminado(s), archivos en disco intactos).",
                        "Biblioteca limpa ({n} vídeo(s) removido(s), arquivos no disco intactos).",
                        "Bibliothek geleert ({n} Video(s) entfernt, Dateien auf Datenträger bleiben erhalten).",
                        "Libreria svuotata ({n} video rimossi, file su disco intatti).",
                    )
                    .replace("{n}", &removed_count.to_string())
                } else {
                    i18n::pick6(
                        "Bibliothèque vidée (fichiers disque intacts).",
                        "Library cleared (files on disk untouched).",
                        "Biblioteca vaciada (archivos en disco intactos).",
                        "Biblioteca limpa (arquivos no disco intactos).",
                        "Bibliothek geleert (Dateien auf Datenträger bleiben erhalten).",
                        "Libreria svuotata (file su disco intatti).",
                    )
                    .to_string()
                };
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": msg
                    }),
                );
            }
        }
        IpcCommand::CheckItem { id } => {
            if parse_peer_item_id(&id).is_some() {
                return;
            }
            if state.prune_item_if_deleted_on_online_drive(&id, true).await {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Ce fichier a été supprimé du disque et a été retiré de Zakiev Bridge.",
                            "This file was deleted from disk and has been removed from Zakiev Bridge.",
                            "Este archivo se eliminó del disco y se retiró de Zakiev Bridge.",
                            "Este arquivo foi excluído do disco e removido do Zakiev Bridge.",
                            "Diese Datei wurde vom Datenträger gelöscht und aus Zakiev Bridge entfernt.",
                            "Questo file è stato eliminato dal disco ed è stato rimosso da Zakiev Bridge."
                        )
                    }),
                );
            }
        }
        IpcCommand::OpenItemFolder { id } => {
            let file_path = state
                .catalog
                .read()
                .await
                .iter()
                .find(|i| i.id == id)
                .map(|i| i.file_path.clone());
            let Some(fp) = file_path else {
                return;
            };
            let res = tokio::task::spawn_blocking(move || open_file_in_explorer(&fp))
                .await
                .unwrap_or_else(|_| Err("Explorer error".to_string()));
            if let Err(msg) = res {
                if state.prune_item_if_deleted_on_online_drive(&id, true).await {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick6(
                                "Ce fichier a été supprimé du disque et a été retiré de Zakiev Bridge.",
                                "This file was deleted from disk and has been removed from Zakiev Bridge.",
                                "Este archivo se eliminó del disco y se retiró de Zakiev Bridge.",
                                "Este arquivo foi excluído do disco e removido do Zakiev Bridge.",
                                "Diese Datei wurde vom Datenträger gelöscht und aus Zakiev Bridge entfernt.",
                                "Questo file è stato eliminato dal disco ed è stato rimosso da Zakiev Bridge."
                            )
                        }),
                    );
                } else {
                    push_event(&proxy, serde_json::json!({ "type": "toast", "message": msg }));
                }
            }
        }
        IpcCommand::OpenSelfFolder => {
            let res = tokio::task::spawn_blocking(open_self_exe_in_explorer)
                .await
                .unwrap_or_else(|_| Err("Explorer error".to_string()));
            if let Err(msg) = res {
                push_event(&proxy, serde_json::json!({ "type": "toast", "message": msg }));
            }
        }
        IpcCommand::DismissPortableTip => {
            {
                let mut cfg = state.config.write().await;
                cfg.portable_tip_dismissed = true;
            }
            let _ = state.save_config().await;
        }
        IpcCommand::RemoveItem { id } => {
            let removed_path = {
                let mut cat = state.catalog.write().await;
                let found_path = cat.iter().find(|i| i.id == id).map(|i| i.file_path.clone());
                if found_path.is_some() {
                    cat.retain(|i| i.id != id);
                }
                found_path
            };
            if let Some(path_str) = removed_path {
                let norm = normalize_excluded_path(&path_str);
                {
                    let mut cfg = state.config.write().await;
                    if !cfg.excluded_paths.iter().any(|e| normalize_excluded_path(e) == norm) {
                        if cfg.excluded_paths.len() >= 5000 {
                            cfg.excluded_paths.remove(0);
                        }
                        cfg.excluded_paths.push(norm);
                    }
                }
                let _ = state.save_config().await;
                let prog_removed = {
                    let mut prog = state.progress.write().await;
                    prog.remove(&id).is_some()
                };
                if let Ok(mut cache) = state.ts_magic_cache.lock() {
                    cache.remove(&id);
                }
                if prog_removed {
                    state.progress_dirty.store(true, Ordering::Release);
                    state.progress_flush_notify.notify_one();
                }
                let _ = state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Lien retiré du catalogue (fichier disque intact).",
                            "Removed from library (file on disk untouched).",
                            "Eliminado de la biblioteca (archivo en disco intacto).",
                            "Removido da biblioteca (arquivo no disco intacto).",
                            "Aus Bibliothek entfernt (Datei auf Datenträger bleibt erhalten).",
                            "Rimosso dalla libreria (file su disco intatto)."
                        )
                    }),
                );
            }
        }
        IpcCommand::MarkWatched { id } => {
            if let Some((peer_id, remote_id)) = parse_peer_item_id(&id) {
                let dur = {
                    let rt_map = state.peer_runtime.read().await;
                    rt_map
                        .get(peer_id)
                        .and_then(|r| r.items.iter().find(|i| i.id == remote_id))
                        .map(|item| {
                            let existing = item.progress.as_ref().map(|p| p.duration_ms).unwrap_or(0);
                            if existing > 0 {
                                existing
                            } else {
                                item.tmdb
                                    .as_ref()
                                    .and_then(|t| t.runtime_minutes)
                                    .filter(|m| *m > 0)
                                    .map(|m| (m as u64) * 60_000)
                                    .unwrap_or(60_000)
                            }
                        })
                };
                if let Some(dur) = dur {
                    let prev_prog = state
                        .peer_runtime
                        .read()
                        .await
                        .get(peer_id)
                        .and_then(|r| r.items.iter().find(|i| i.id == remote_id))
                        .and_then(|i| i.progress.clone());
                    match record_peer_progress_and_sync(&state, peer_id, remote_id, dur, dur, true).await {
                        Ok(()) => {
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "toast",
                                    "message": i18n::pick6(
                                        "Marqué comme vu.",
                                        "Marked as watched.",
                                        "Marcado como visto.",
                                        "Marcado como assistido.",
                                        "Als gesehen markiert.",
                                        "Segnato come visto."
                                    )
                                }),
                            );
                        }
                        Err(_) => {
                            // Revert local cache & UI progress bar on remote failure (`P2-7`)
                            {
                                let mut rt_map = state.peer_runtime.write().await;
                                if let Some(rt) = rt_map.get_mut(peer_id) {
                                    if let Some(it) = rt.items.iter_mut().find(|i| i.id == remote_id) {
                                        it.progress = prev_prog.clone();
                                    }
                                }
                            }
                            if let Ok(mut pending) = state.progress_pending_ui.lock() {
                                pending.insert(id.clone(), prev_prog.unwrap_or_default());
                            }
                            state.progress_ui_notify.notify_one();
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "toast",
                                    "message": i18n::pick6(
                                        "Impossible de synchroniser la progression avec le PC distant.",
                                        "Failed to sync progress with the remote PC.",
                                        "No se pudo sincronizar el progreso con el PC remoto.",
                                        "Falha ao sincronizar o progresso com o PC remoto.",
                                        "Fortschritt konnte nicht mit dem entfernten PC synchronisiert werden.",
                                        "Impossibile sincronizzare l'avanzamento con il PC remoto."
                                    )
                                }),
                            );
                        }
                    }
                }
                return;
            }
            let item_opt = state.catalog.read().await.iter().find(|i| i.id == id).cloned();
            if let Some(item) = item_opt {
                let existing_dur = state
                    .progress
                    .read()
                    .await
                    .get(&id)
                    .map(|p| p.duration_ms)
                    .unwrap_or(0);
                let dur = if existing_dur > 0 {
                    existing_dur
                } else {
                    item.tmdb
                        .as_ref()
                        .and_then(|t| t.runtime_minutes)
                        .filter(|m| *m > 0)
                        .map(|m| (m as u64) * 60_000)
                        .unwrap_or(60_000)
                };
                let rec = ProgressRecord {
                    position_ms: dur,
                    duration_ms: dur,
                    updated_at: unix_now_secs(),
                };
                {
                    let mut prog = state.progress.write().await;
                    prog.insert(id.clone(), rec.clone());
                }
                if let Ok(mut pending) = state.progress_pending_ui.lock() {
                    pending.insert(id, rec);
                }
                state.progress_ui_notify.notify_one();
                state.progress_dirty.store(true, Ordering::Release);
                state.progress_flush_notify.notify_one();
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Marqué comme vu.",
                            "Marked as watched.",
                            "Marcado como visto.",
                            "Marcado como assistido.",
                            "Als gesehen markiert.",
                            "Segnato come visto."
                        )
                    }),
                );
            }
        }
        IpcCommand::ResetProgress { id } => {
            if let Some((peer_id, remote_id)) = parse_peer_item_id(&id) {
                let prev_prog = state
                    .peer_runtime
                    .read()
                    .await
                    .get(peer_id)
                    .and_then(|r| r.items.iter().find(|i| i.id == remote_id))
                    .and_then(|i| i.progress.clone());
                match record_peer_progress_and_sync(&state, peer_id, remote_id, 0, 0, true).await {
                    Ok(()) => {
                        push_event(
                            &proxy,
                            serde_json::json!({
                                "type": "toast",
                                "message": i18n::pick6(
                                    "Progression remise à zéro.",
                                    "Progress reset.",
                                    "Progreso restablecido.",
                                    "Progresso zerado.",
                                    "Fortschritt zurückgesetzt.",
                                    "Avanzamento azzerato."
                                )
                            }),
                        );
                    }
                    Err(_) => {
                        {
                            let mut rt_map = state.peer_runtime.write().await;
                            if let Some(rt) = rt_map.get_mut(peer_id) {
                                if let Some(it) = rt.items.iter_mut().find(|i| i.id == remote_id) {
                                    it.progress = prev_prog.clone();
                                }
                            }
                        }
                        if let Ok(mut pending) = state.progress_pending_ui.lock() {
                            pending.insert(id.clone(), prev_prog.unwrap_or_default());
                        }
                        state.progress_ui_notify.notify_one();
                        push_event(
                            &proxy,
                            serde_json::json!({
                                "type": "toast",
                                "message": i18n::pick6(
                                    "Impossible de synchroniser la progression avec le PC distant.",
                                    "Failed to sync progress with the remote PC.",
                                    "No se pudo sincronizar el progreso con el PC remoto.",
                                    "Falha ao sincronizar o progresso com o PC remoto.",
                                    "Fortschritt konnte nicht mit dem entfernten PC synchronisiert werden.",
                                    "Impossibile sincronizzare l'avanzamento con il PC remoto."
                                )
                            }),
                        );
                    }
                }
                return;
            }
            let existed = {
                let mut prog = state.progress.write().await;
                prog.remove(&id).is_some()
            };
            let cleared = ProgressRecord {
                position_ms: 0,
                duration_ms: 0,
                updated_at: unix_now_secs(),
            };
            if let Ok(mut pending) = state.progress_pending_ui.lock() {
                pending.insert(id, cleared);
            }
            state.progress_ui_notify.notify_one();
            if existed {
                state.progress_dirty.store(true, Ordering::Release);
                state.progress_flush_notify.notify_one();
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick6(
                        "Progression remise à zéro.",
                        "Progress reset.",
                        "Progreso restablecido.",
                        "Progresso zerado.",
                        "Fortschritt zurückgesetzt.",
                        "Avanzamento azzerato."
                    )
                }),
            );
        }
        IpcCommand::RegeneratePin => {
            // Compute Argon2id + DPAPI + encrypted HMAC secret off the config write lock (`SEC-05`)
            let pin_for_task = generate_random_pin_6();
            let prev_secret = state.tokens.current_secret();
            let new_secret = generate_random_secret_32();
            let computed = tokio::task::spawn_blocking(move || {
                let hash = hash_pin_argon2(&pin_for_task)?;
                let dpapi = dpapi_protect_base64(&pin_for_task)?;
                let hmac_dpapi = ServerConfig::encrypt_hmac_secret(&new_secret)?;
                Ok::<(String, String, String, String, [u8; 32]), String>((
                    pin_for_task,
                    hash,
                    dpapi,
                    hmac_dpapi,
                    new_secret,
                ))
            })
            .await;
            match computed {
                Ok(Ok((raw_pin, pin_hash, pin_dpapi, hmac_dpapi, secret))) => {
                    let prev_cfg = state.config.read().await.clone();
                    let prev_pin = state.cached_display_pin.read().await.clone();
                    {
                        let mut cfg = state.config.write().await;
                        cfg.pin_hash = pin_hash;
                        cfg.pin_dpapi = pin_dpapi;
                        cfg.hmac_secret_dpapi = hmac_dpapi;
                    }
                    state.tokens.set_secret(secret);
                    *state.cached_display_pin.write().await = raw_pin;
                    match state.save_config().await {
                        Ok(()) => {
                            state.clear_connected_clients();
                            push_event(&proxy, build_ui_state_payload(&state).await);
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "toast",
                                    "message": i18n::pick6(
                                        "Nouveau code PIN généré et sessions révoquées.",
                                        "New PIN generated and sessions revoked.",
                                        "Nuevo código PIN generado y sesiones revocadas.",
                                        "Novo código PIN gerado e sessões revogadas.",
                                        "Neue PIN erstellt und Sitzungen widerrufen.",
                                        "Nuovo codice PIN generato e sessioni revocate."
                                    )
                                }),
                            );
                        }
                        Err(_) => {
                            // Rollback in-memory state if disk persistence failed (`SEC-05`)
                            *state.config.write().await = prev_cfg;
                            state.tokens.set_secret(prev_secret);
                            *state.cached_display_pin.write().await = prev_pin;
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "toast",
                                    "message": i18n::pick6(
                                        "Erreur d'enregistrement du nouveau PIN (config.json inaccessible).",
                                        "Failed to save new PIN (config.json unavailable).",
                                        "Error al guardar el nuevo PIN (config.json inaccesible).",
                                        "Falha ao salvar o novo PIN (config.json inacessível).",
                                        "Neue PIN konnte nicht gespeichert werden (config.json nicht erreichbar).",
                                        "Errore nel salvataggio del nuovo PIN (config.json inaccessibile)."
                                    )
                                }),
                            );
                        }
                    }
                }
                _ => {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick6(
                                "Impossible de chiffrer le nouveau code PIN (Windows DPAPI).",
                                "Failed to encrypt new PIN (Windows DPAPI).",
                                "No se pudo cifrar el nuevo código PIN (Windows DPAPI).",
                                "Falha ao criptografar o novo código PIN (Windows DPAPI).",
                                "Neue PIN konnte nicht verschlüsselt werden (Windows DPAPI).",
                                "Impossibile cifrare il nuovo codice PIN (Windows DPAPI)."
                            )
                        }),
                    );
                }
            }
        }
        IpcCommand::RevokeAllSessions => {
            let prev_secret = state.tokens.current_secret();
            let new_secret = generate_random_secret_32();
            let encrypted_hmac = tokio::task::spawn_blocking(move || {
                let hmac_dpapi = ServerConfig::encrypt_hmac_secret(&new_secret)?;
                Ok::<(String, [u8; 32]), String>((hmac_dpapi, new_secret))
            })
            .await;
            match encrypted_hmac {
                Ok(Ok((hmac_dpapi, secret))) => {
                    let prev_hmac_dpapi = {
                        let mut cfg = state.config.write().await;
                        let old = cfg.hmac_secret_dpapi.clone();
                        cfg.hmac_secret_dpapi = hmac_dpapi;
                        old
                    };
                    state.tokens.set_secret(secret);
                    match state.save_config().await {
                        Ok(()) => {
                            state.clear_connected_clients();
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "clients_update",
                                    "connectedClients": state.connected_client_count(),
                                }),
                            );
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "toast",
                                    "message": i18n::pick6(
                                        "Tous les appareils ont été déconnectés.",
                                        "All devices have been disconnected.",
                                        "Todos los dispositivos han sido desconectados.",
                                        "Todos os dispositivos foram desconectados.",
                                        "Alle Geräte wurden getrennt.",
                                        "Tutti i dispositivi sono stati disconnessi."
                                    )
                                }),
                            );
                        }
                        Err(_) => {
                            state.config.write().await.hmac_secret_dpapi = prev_hmac_dpapi;
                            state.tokens.set_secret(prev_secret);
                            push_event(
                                &proxy,
                                serde_json::json!({
                                    "type": "toast",
                                    "message": i18n::pick6(
                                        "Impossible d'enregistrer la révocation des sessions (config.json inaccessible).",
                                        "Failed to persist session revocation (config.json unavailable).",
                                        "No se pudo guardar la revocación de sesiones (config.json inaccesible).",
                                        "Falha ao salvar a revogação de sessões (config.json inacessível).",
                                        "Sitzungswiderruf konnte nicht gespeichert werden (config.json nicht erreichbar).",
                                        "Impossibile salvare la revoca delle sessioni (config.json inaccessibile)."
                                    )
                                }),
                            );
                        }
                    }
                }
                _ => {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick6(
                                "Impossible de révoquer les sessions (erreur chiffrement DPAPI).",
                                "Failed to revoke sessions (DPAPI encryption error).",
                                "No se pudieron revocar las sesiones (error de cifrado DPAPI).",
                                "Falha ao revogar sessões (erro de criptografia DPAPI).",
                                "Sitzungen konnten nicht widerrufen werden (DPAPI-Fehler).",
                                "Impossibile revocare le sessioni (errore cifratura DPAPI)."
                            )
                        }),
                    );
                }
            }
        }
        IpcCommand::SetCompactHeader { compact } => {
            {
                let mut cfg = state.config.write().await;
                cfg.compact_header_mode = Some(compact);
            }
            let _ = state.save_config().await;
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "header_update",
                    "compactHeaderMode": compact,
                }),
            );
        }
        IpcCommand::SaveSettings {
            server_name,
            new_pin,
            new_tmdb,
            tmdb_enabled,
            preferred_audio_lang,
            preferred_subtitle_lang,
            ui_language,
            auto_play_next_episode,
            auto_scan_folders,
            minimize_to_tray,
            launch_at_startup,
        } => {
            let pin_trim = new_pin.trim().to_string();
            let tmdb_trim = new_tmdb.trim().to_string();

            // Validate & compute heavy Argon2id / DPAPI operations BEFORE taking any write lock (`SEC-05`)
            let prepared = tokio::task::spawn_blocking(move || {
                let pin_update = if !pin_trim.is_empty() {
                    if pin_trim.len() < 6 || pin_trim.len() > 32 {
                        return Err(i18n::pick6(
                            "Le code PIN doit contenir entre 6 et 32 caractères.",
                            "PIN must be between 6 and 32 characters.",
                            "El código PIN debe tener entre 6 y 32 caracteres.",
                            "O código PIN deve ter entre 6 e 32 caracteres.",
                            "Der PIN-Code muss zwischen 6 und 32 Zeichen lang sein.",
                            "Il codice PIN deve avere tra 6 e 32 caratteri.",
                        )
                        .to_string());
                    }
                    let hash = hash_pin_argon2(&pin_trim)?;
                    let dpapi = dpapi_protect_base64(&pin_trim)?;
                    let fresh_secret = generate_random_secret_32();
                    let hmac_dpapi = ServerConfig::encrypt_hmac_secret(&fresh_secret)?;
                    Some((pin_trim, hash, dpapi, hmac_dpapi, fresh_secret))
                } else {
                    None
                };

                let tmdb_update = if !tmdb_trim.is_empty() {
                    if tmdb_trim == "-" {
                        Some((String::new(), String::new()))
                    } else {
                        let dpapi = dpapi_protect_base64(&tmdb_trim)?;
                        Some((tmdb_trim, dpapi))
                    }
                } else {
                    None
                };

                Ok((pin_update, tmdb_update))
            })
            .await;

            match prepared {
                Ok(Ok((pin_update, tmdb_update))) => {
                    let mut startup_err: Option<String> = None;
                    if let Some(startup_val) = launch_at_startup {
                        if let Err(e) = win_autostart::set_startup_enabled(startup_val) {
                            startup_err = Some(e);
                        }
                    }
                    let prev_cfg = state.config.read().await.clone();
                    let prev_secret = state.tokens.current_secret();
                    let prev_pin = state.cached_display_pin.read().await.clone();
                    let prev_tmdb = state.cached_custom_tmdb_key.read().await.clone();

                    let (effective_auto_next, lang_updated) = {
                        let mut cfg = state.config.write().await;
                        let clean_name: String = server_name.trim().chars().take(48).collect();
                        if !clean_name.is_empty() {
                            cfg.server_name = clean_name;
                        }
                        if let Some((_, ref hash, ref dpapi, ref hmac_dpapi, _)) = pin_update {
                            cfg.pin_hash = hash.clone();
                            cfg.pin_dpapi = dpapi.clone();
                            cfg.hmac_secret_dpapi = hmac_dpapi.clone();
                        }
                        if let Some((_, ref dpapi)) = tmdb_update {
                            cfg.tmdb_api_key_dpapi = dpapi.clone();
                        }
                        if let Some(enabled) = tmdb_enabled {
                            cfg.tmdb_enabled = enabled;
                        }
                        if let Some(ref lang_raw) = preferred_audio_lang {
                            cfg.preferred_audio_lang =
                                normalize_preferred_audio_lang(lang_raw).to_string();
                        }
                        if let Some(ref sub_lang_raw) = preferred_subtitle_lang {
                            cfg.preferred_subtitle_lang =
                                normalize_preferred_subtitle_lang(sub_lang_raw).to_string();
                        }
                        let mut lang_changed = false;
                        if let Some(ref ui_lang_raw) = ui_language {
                            let norm = i18n::normalize_ui_language(ui_lang_raw);
                            if cfg.ui_language != norm {
                                cfg.ui_language = norm.to_string();
                                lang_changed = true;
                            }
                            i18n::set_override_code(norm);
                        }
                        if let Some(auto_next) = auto_play_next_episode {
                            cfg.auto_play_next_episode = auto_next;
                        }
                        if let Some(auto_scan) = auto_scan_folders {
                            cfg.auto_scan_folders = auto_scan;
                        }
                        if let Some(min_tray) = minimize_to_tray {
                            cfg.minimize_to_tray = min_tray;
                            minimize_to_tray_flag.store(min_tray, Ordering::Release);
                        }
                        if let Some(startup_val) = launch_at_startup {
                            if startup_err.is_none() {
                                cfg.launch_at_startup = startup_val;
                            }
                        }
                        (cfg.auto_play_next_episode, lang_changed)
                    };
                    if let Some((ref raw_pin, _, _, _, secret)) = pin_update {
                        state.tokens.set_secret(secret);
                        *state.cached_display_pin.write().await = raw_pin.clone();
                    }
                    if let Some((ref raw_tmdb, _)) = tmdb_update {
                        *state.cached_custom_tmdb_key.write().await = raw_tmdb.clone();
                    }
                    if let Err(_) = state.save_config().await {
                        // Rollback all in-memory settings on persistence failure (`SEC-05`)
                        let prev_ui_lang = prev_cfg.ui_language.clone();
                        let prev_min_tray = prev_cfg.minimize_to_tray;
                        *state.config.write().await = prev_cfg;
                        state.tokens.set_secret(prev_secret);
                        *state.cached_display_pin.write().await = prev_pin;
                        *state.cached_custom_tmdb_key.write().await = prev_tmdb;
                        i18n::set_override_code(&prev_ui_lang);
                        minimize_to_tray_flag.store(prev_min_tray, Ordering::Release);
                        push_event(&proxy, build_ui_state_payload(&state).await);
                        push_event(
                            &proxy,
                            serde_json::json!({
                                "type": "toast",
                                "message": i18n::pick6(
                                    "Erreur d'enregistrement des paramètres (config.json inaccessible).",
                                    "Failed to save settings (config.json unavailable).",
                                    "Error al guardar los ajustes (config.json inaccesible).",
                                    "Falha ao salvar configurações (config.json inacessível).",
                                    "Einstellungen konnten nicht gespeichert werden (config.json nicht erreichbar).",
                                    "Errore nel salvataggio delle impostazioni (config.json inaccessibile)."
                                )
                            }),
                        );
                        return;
                    }
                    if pin_update.is_some() {
                        state.clear_connected_clients();
                    }
                    if lang_updated {
                        push_player_event(
                            &proxy,
                            serde_json::json!({ "type": "lang", "lang": i18n::code() }),
                        );
                    }
                    push_player_event(
                        &proxy,
                        serde_json::json!({
                            "type": "auto_play_next",
                            "enabled": effective_auto_next,
                        }),
                    );
                    push_event(&proxy, build_ui_state_payload(&state).await);
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "toast",
                            "message": startup_err.unwrap_or_else(|| i18n::pick6(
                                "Paramètres enregistrés.",
                                "Settings saved.",
                                "Ajustes guardados.",
                                "Configurações salvas.",
                                "Einstellungen gespeichert.",
                                "Impostazioni salvate."
                            ).to_string())
                        }),
                    );
                }
                Ok(Err(e)) => {
                    push_event(&proxy, serde_json::json!({ "type": "toast", "message": e }));
                }
                Err(_) => {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick6(
                                "Erreur lors de l'enregistrement des paramètres.",
                                "Failed to save settings.",
                                "Error al guardar los ajustes.",
                                "Erro ao salvar as configurações.",
                                "Fehler beim Speichern der Einstellungen.",
                                "Errore durante il salvataggio delle impostazioni."
                            )
                        }),
                    );
                }
            }
        }
        IpcCommand::SearchTmdb { query } => {
            let api_key = state.effective_tmdb_key().await;
            let results = search_tmdb_multi(&state.http_client, &api_key, &query).await;
            push_event(
                &proxy,
                serde_json::json!({ "type": "tmdb_results", "results": results }),
            );
        }
        IpcCommand::ApplyTmdb {
            id,
            tmdb_id,
            media_type,
            season,
            episode,
        } => {
            let api_key = state.effective_tmdb_key().await;
            let meta = if media_type == "tv" {
                fetch_tv_by_id(&state.http_client, &api_key, tmdb_id, season, episode).await
            } else {
                fetch_movie_by_id(&state.http_client, &api_key, tmdb_id).await
            };
            if let Some(m) = meta {
                {
                    let mut cat = state.catalog.write().await;
                    if let Some(item) = cat.iter_mut().find(|i| i.id == id) {
                        item.tmdb = Some(m);
                    }
                }
                let _ = state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Fiche TMDB mise à jour !",
                            "TMDB entry updated!",
                            "¡Ficha de TMDB actualizada!",
                            "Ficha do TMDB atualizada!",
                            "TMDB-Eintrag aktualisiert!",
                            "Scheda TMDB aggiornata!"
                        )
                    }),
                );
            } else {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Impossible de récupérer cette fiche TMDB.",
                            "Unable to fetch this TMDB entry.",
                            "No se pudo obtener esta ficha de TMDB.",
                            "Não foi possível obter esta ficha do TMDB.",
                            "TMDB-Eintrag konnte nicht geladen werden.",
                            "Impossibile recuperare questa scheda TMDB."
                        )
                    }),
                );
            }
        }
        IpcCommand::ApplyTmdbSeries { ids, tmdb_id } => {
            if ids.is_empty() || tmdb_id <= 0 {
                return;
            }
            let api_key = state.effective_tmdb_key().await;
            if api_key.is_empty() {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Configure une clé TMDB dans Paramètres.",
                            "Configure a TMDB API key in Settings.",
                            "Configura una clave API de TMDB en Ajustes.",
                            "Configure uma chave API do TMDB em Configurações.",
                            "Konfiguriere einen TMDB-API-Schlüssel in den Einstellungen.",
                            "Configura una chiave API TMDB nelle Impostazioni."
                        )
                    }),
                );
                return;
            }
            let targets: Vec<(String, Option<i32>, Option<i32>)> = {
                let cat = state.catalog.read().await;
                cat.iter()
                    .filter(|item| ids.iter().any(|x| x == &item.id))
                    .map(|item| {
                        let p = Path::new(&item.file_path);
                        let (parent, gp) = extract_ancestor_folders(p);
                        let parsed = parse_media_query_with_ancestors(
                            &item.file_name,
                            parent.as_deref().or(Some(item.folder_name.as_str())),
                            gp.as_deref(),
                        );
                        let season = item
                            .tmdb
                            .as_ref()
                            .and_then(|t| t.season_number)
                            .or(parsed.season);
                        let episode = item
                            .tmdb
                            .as_ref()
                            .and_then(|t| t.episode_number)
                            .or(parsed.episode);
                        (item.id.clone(), season, episode)
                    })
                    .collect()
            };
            if targets.is_empty() {
                return;
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick6(
                        "Mise à jour TMDB de {n} épisode(s)...",
                        "Updating TMDB metadata for {n} episode(s)...",
                        "Actualizando metadatos TMDB de {n} episodio(s)...",
                        "Atualizando metadados TMDB de {n} episódio(s)...",
                        "TMDB-Daten für {n} Folge(n) werden aktualisiert...",
                        "Aggiornamento metadati TMDB per {n} episodio/i..."
                    )
                    .replace("{n}", &targets.len().to_string())
                }),
            );
            let mut cache = TmdbBatchCache::default();
            let mut updated_count = 0usize;
            for (id, season, episode) in targets {
                if let Some(meta) = fetch_tv_by_id_cached(
                    &state.http_client,
                    &api_key,
                    tmdb_id,
                    season,
                    episode,
                    &mut cache,
                )
                .await
                {
                    let mut cat = state.catalog.write().await;
                    if let Some(item) = cat.iter_mut().find(|i| i.id == id) {
                        item.tmdb = Some(meta);
                        updated_count += 1;
                    }
                }
            }
            if updated_count > 0 {
                let _ = state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick6(
                        "Série mise à jour ({n} épisode(s)).",
                        "Series updated ({n} episode(s)).",
                        "Serie actualizada ({n} episodio(s)).",
                        "Série atualizada ({n} episódio(s)).",
                        "Serie aktualisiert ({n} Folge(n)).",
                        "Serie aggiornata ({n} episodio/i)."
                    )
                    .replace("{n}", &updated_count.to_string())
                }),
            );
        }
        IpcCommand::RefreshMissingTmdb | IpcCommand::RefreshAllTmdb => {
            if !state.config.read().await.tmdb_enabled {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Les affiches TMDB sont désactivées dans les Paramètres.",
                            "TMDB posters are disabled in Settings.",
                            "Los pósteres de TMDB están desactivados en Ajustes.",
                            "Os pôsteres do TMDB estão desativados em Configurações.",
                            "TMDB-Poster sind in den Einstellungen deaktiviert.",
                            "Le locandine TMDB sono disattivate nelle Impostazioni."
                        )
                    }),
                );
                return;
            }
            let force_all = matches!(cmd, IpcCommand::RefreshAllTmdb);
            if state
                .tmdb_refresh_running
                .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
                .is_err()
            {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Recherche TMDB déjà en cours...",
                            "TMDB scan already in progress...",
                            "Búsqueda de TMDB ya en curso...",
                            "Busca do TMDB já em andamento...",
                            "TMDB-Suche läuft bereits...",
                            "Scansione TMDB già in corso..."
                        )
                    }),
                );
                return;
            }
            let _work_guard = state.tmdb_work_lock.lock().await;
            let api_key = state.effective_tmdb_key().await;
            if api_key.is_empty() {
                state.tmdb_refresh_running.store(false, Ordering::SeqCst);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Configure une clé TMDB dans Paramètres.",
                            "Configure a TMDB API key in Settings.",
                            "Configura una clave API de TMDB en Ajustes.",
                            "Configure uma chave API do TMDB em Configurações.",
                            "Konfiguriere einen TMDB-API-Schlüssel in den Einstellungen.",
                            "Configura una chiave API TMDB nelle Impostazioni."
                        )
                    }),
                );
                return;
            }
            let targets: Vec<(String, String, String, Option<String>)> = state
                .catalog
                .read()
                .await
                .iter()
                .filter(|i| force_all || i.tmdb.is_none())
                .map(|i| {
                    let (parent, gp) = extract_ancestor_folders(Path::new(&i.file_path));
                    (
                        i.id.clone(),
                        i.file_name.clone(),
                        parent.unwrap_or_else(|| i.folder_name.clone()),
                        gp,
                    )
                })
                .collect();
            if targets.is_empty() {
                state.tmdb_refresh_running.store(false, Ordering::SeqCst);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Tous tes médias ont déjà leur fiche TMDB !",
                            "All your media already have TMDB metadata!",
                            "¡Todos tus archivos ya tienen ficha de TMDB!",
                            "Todas as suas mídias já têm dados do TMDB!",
                            "Alle Medien haben bereits TMDB-Metadaten!",
                            "Tutti i tuoi file hanno già i metadati TMDB!"
                        )
                    }),
                );
                return;
            }
            let start_msg = if force_all {
                i18n::pick6(
                    "Ré-analyse TMDB pour {n} média(s)...",
                    "Re-scanning TMDB metadata for {n} item(s)...",
                    "Reanalizando metadatos TMDB para {n} archivo(s)...",
                    "Reanalisando metadados TMDB para {n} item(ns)...",
                    "TMDB-Metadaten für {n} Element(e) werden neu geprüft...",
                    "Nuova scansione TMDB per {n} elemento/i...",
                )
            } else {
                i18n::pick6(
                    "Recherche TMDB pour {n} média(s)...",
                    "Fetching TMDB metadata for {n} item(s)...",
                    "Buscando metadatos TMDB para {n} archivo(s)...",
                    "Buscando metadados TMDB para {n} item(ns)...",
                    "TMDB-Metadaten für {n} Element(e) werden geladen...",
                    "Ricerca metadati TMDB per {n} elemento/i...",
                )
            }
            .replace("{n}", &targets.len().to_string());
            push_event(&proxy, serde_json::json!({ "type": "toast", "message": start_msg }));
            let mut cache = TmdbBatchCache::default();
            let mut updated_count = 0usize;
            for (id, file_name, folder_name, gp) in targets {
                if let Some(meta) = fetch_tmdb_auto_cached(
                    &state.http_client,
                    &api_key,
                    &file_name,
                    Some(&folder_name),
                    gp.as_deref(),
                    &mut cache,
                )
                .await
                {
                    let mut cat = state.catalog.write().await;
                    if let Some(item) = cat.iter_mut().find(|i| i.id == id) {
                        item.tmdb = Some(meta);
                        updated_count += 1;
                    }
                }
            }
            if updated_count > 0 {
                let _ = state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
            }
            state.tmdb_refresh_running.store(false, Ordering::SeqCst);
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick6(
                        "{n} fiche(s) TMDB mise(s) à jour.",
                        "{n} TMDB entry(ies) updated.",
                        "{n} ficha(s) TMDB actualizada(s).",
                        "{n} ficha(s) TMDB atualizada(s).",
                        "{n} TMDB-Eintrag/Einträge aktualisiert.",
                        "{n} scheda/e TMDB aggiornata/e."
                    )
                    .replace("{n}", &updated_count.to_string())
                }),
            );
        }
        IpcCommand::CheckUpdate => {
            let info = check_github_update().await;
            *latest_update.write().await = Some(info.clone());
            let connected = state.connected_client_count();
            let playing = player_active_flag.load(Ordering::Acquire);
            let auto_install = should_auto_install_update(
                &info,
                connected,
                playing,
                is_update_restart,
                false,
            );
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "update_info",
                    "info": info,
                    "connectedClients": connected,
                    "autoInstalling": auto_install,
                    "manualCheck": true,
                }),
            );
            if auto_install {
                install_update_now(
                    &info,
                    &state,
                    &proxy,
                    &live_placement,
                    &main_window_visible,
                )
                .await;
            }
        }
        IpcCommand::InstallUpdate => {
            let info_opt = latest_update.read().await.clone();
            let info = match info_opt {
                Some(i) => i,
                None => check_github_update().await,
            };
            install_update_now(
                &info,
                &state,
                &proxy,
                &live_placement,
                &main_window_visible,
            )
            .await;
        }
        IpcCommand::OpenExternalUrl { url } => {
            let _ = open_external_https_url(&url);
        }
        IpcCommand::CheckEngineStatus => {
            push_event(
                &proxy,
                serde_json::json!({ "type": "engine_status", "status": get_engine_status() }),
            );
        }
        IpcCommand::InstallEngine { pending_item_id } => {
            if engine_install_running
                .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
                .is_err()
            {
                return;
            }
            let px_prog = proxy.clone();
            let res = download_and_install_engine(|pct, label| {
                push_event(
                    &px_prog,
                    serde_json::json!({
                        "type": "engine_progress",
                        "percent": pct,
                        "label": label,
                    }),
                );
            })
            .await;
            engine_install_running.store(false, Ordering::SeqCst);

            match res {
                Ok(dll_path) => {
                    // Warm & SHA-256 verify libmpv API off the UI thread (`MPV-08`)
                    let preload_path = dll_path.clone();
                    let _ = tokio::task::spawn_blocking(move || preload_engine_api(&preload_path)).await;
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "engine_installed",
                            "status": get_engine_status(),
                        }),
                    );
                    if let Some(item_id) = pending_item_id.filter(|s| !s.is_empty()) {
                        let gen = playback_generation.fetch_add(1, Ordering::AcqRel) + 1;
                        match prepare_playback_request(&state, &item_id, false, gen).await {
                            Ok(req) => {
                                let _ = proxy.send_event(UiEvent::OpenPlayback(req));
                            }
                            Err(msg) => {
                                push_event(
                                    &proxy,
                                    serde_json::json!({ "type": "toast", "message": msg }),
                                );
                            }
                        }
                    }
                }
                Err(msg) => {
                    push_event(
                        &proxy,
                        serde_json::json!({ "type": "engine_error", "message": msg }),
                    );
                }
            }
        }
        IpcCommand::PlayItem {
            id,
            start_from_beginning,
        } => {
            let item_title = || async {
                if let Some((peer_id, remote_id)) = parse_peer_item_id(&id) {
                    if let Some(title) = state
                        .peer_runtime
                        .read()
                        .await
                        .get(peer_id)
                        .and_then(|r| r.items.iter().find(|i| i.id == remote_id))
                        .map(|i| {
                            i.tmdb
                                .as_ref()
                                .map(|t| t.title.clone())
                                .filter(|s| !s.is_empty())
                                .unwrap_or_else(|| i.title.clone())
                        })
                    {
                        return title;
                    }
                }
                state
                    .catalog
                    .read()
                    .await
                    .iter()
                    .find(|i| i.id == id)
                    .map(|i| {
                        i.tmdb
                            .as_ref()
                            .map(|t| t.title.clone())
                            .filter(|s| !s.is_empty())
                            .unwrap_or_else(|| i.title.clone())
                    })
                    .unwrap_or_else(|| {
                        i18n::pick6(
                            "cette vidéo",
                            "this video",
                            "este vídeo",
                            "este vídeo",
                            "dieses Video",
                            "questo video",
                        )
                        .to_string()
                    })
            };

            let Some(dll_path) = find_installed_engine_dll() else {
                let title = item_title().await;
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "engine_required",
                        "itemId": id,
                        "title": title,
                        "status": get_engine_status(),
                    }),
                );
                return;
            };

            // Preload & SHA-256 verify DLL off the UI thread (`MPV-08`) + trigger clean reinstall on bad hash (`MPV-04`)
            let preload_res = tokio::task::spawn_blocking(move || preload_engine_api(&dll_path))
                .await
                .unwrap_or_else(|_| {
                    Err(EngineLoadError::Other(
                        i18n::pick6(
                            "Erreur chargement moteur vidéo.",
                            "Failed to load video engine.",
                            "Error al cargar el motor de vídeo.",
                            "Falha ao carregar o motor de vídeo.",
                            "Fehler beim Laden der Video-Engine.",
                            "Errore nel caricamento del motore video.",
                        )
                        .to_string(),
                    ))
                });
            match preload_res {
                Ok(()) => {}
                Err(EngineLoadError::HashMismatch(msg)) => {
                    let title = item_title().await;
                    push_event(&proxy, serde_json::json!({ "type": "toast", "message": msg }));
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "engine_required",
                            "itemId": id,
                            "title": title,
                            "status": get_engine_status(),
                        }),
                    );
                    return;
                }
                Err(EngineLoadError::Other(msg)) => {
                    push_event(&proxy, serde_json::json!({ "type": "toast", "message": msg }));
                    return;
                }
            }

            let gen = playback_generation.fetch_add(1, Ordering::AcqRel) + 1;
            match prepare_playback_request(&state, &id, start_from_beginning, gen).await {
                Ok(req) => {
                    let _ = proxy.send_event(UiEvent::OpenPlayback(req));
                }
                Err(msg) => {
                    push_event(
                        &proxy,
                        serde_json::json!({ "type": "toast", "message": msg }),
                    );
                }
            }
        }
        IpcCommand::DiscoverPeers => {
            let configured_sids: HashSet<String> = state
                .config
                .read()
                .await
                .remote_peers
                .iter()
                .map(|p| p.server_id.clone())
                .filter(|s| !s.is_empty())
                .collect();
            let discovered = discover_lan_peers(&state.server_id, &configured_sids).await;
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "peers_discovered",
                    "peers": discovered,
                }),
            );
        }
        IpcCommand::ConnectPeer {
            url,
            pin,
            name,
            expected_server_id,
        } => {
            let auth_res = ping_and_auth_peer(
                &state.peer_http_client,
                &url,
                &pin,
                &state.server_id,
                expected_server_id.as_deref(),
            )
            .await;
            match auth_res {
                Ok(auth) => {
                    let token_plain = auth.session_token.clone();
                    let encrypted_res = tokio::task::spawn_blocking(move || {
                        dpapi_protect_base64(&token_plain)
                    })
                    .await;
                    let Ok(Ok(token_dpapi)) = encrypted_res else {
                        let msg = i18n::pick6(
                            "Impossible de chiffrer la session du PC distant (Windows DPAPI).",
                            "Failed to encrypt remote PC session (Windows DPAPI).",
                            "No se pudo cifrar la sesión del PC remoto (Windows DPAPI).",
                            "Falha ao criptografar a sessão do PC remoto (Windows DPAPI).",
                            "Sitzung des entfernten PCs konnte nicht verschlüsselt werden (Windows DPAPI).",
                            "Impossibile cifrare la sessione del PC remoto (Windows DPAPI).",
                        )
                        .to_string();
                        push_event(
                            &proxy,
                            serde_json::json!({ "type": "peer_connect_result", "ok": false, "error": msg }),
                        );
                        return;
                    };

                    let prev_peers = state.config.read().await.remote_peers.clone();
                    let desired_name: String = name
                        .as_deref()
                        .map(|s| s.trim())
                        .filter(|s| !s.is_empty())
                        .unwrap_or(&auth.server_name)
                        .chars()
                        .take(48)
                        .collect();

                    let peer_id = {
                        let mut cfg = state.config.write().await;
                        if let Some(existing) = cfg
                            .remote_peers
                            .iter_mut()
                            .find(|p| !p.server_id.is_empty() && p.server_id == auth.server_id)
                        {
                            existing.base_url = auth.normalized_url.clone();
                            existing.session_token_dpapi = token_dpapi;
                            if name.as_deref().is_some_and(|s| !s.trim().is_empty()) {
                                existing.name = desired_name.clone();
                            }
                            existing.id.clone()
                        } else {
                            if cfg.remote_peers.len() >= MAX_REMOTE_PEERS {
                                drop(cfg);
                                let msg = i18n::pick6(
                                    "Limite atteinte (16 PC distants maximum).",
                                    "Limit reached (maximum 16 remote PCs).",
                                    "Límite alcanzado (máximo 16 PC remotos).",
                                    "Limite atingido (máximo de 16 PCs remotos).",
                                    "Limit erreicht (maximal 16 entfernte PCs).",
                                    "Limite raggiunto (massimo 16 PC remoti).",
                                )
                                .to_string();
                                push_event(
                                    &proxy,
                                    serde_json::json!({ "type": "peer_connect_result", "ok": false, "error": msg }),
                                );
                                return;
                            }
                            let new_id = generate_peer_id();
                            cfg.remote_peers.push(RemotePeerConfig {
                                id: new_id.clone(),
                                name: desired_name.clone(),
                                base_url: auth.normalized_url.clone(),
                                server_id: auth.server_id.clone(),
                                visible: true,
                                session_token_dpapi: token_dpapi,
                                added_at: unix_now_secs(),
                            });
                            new_id
                        }
                    };

                    if state.save_config().await.is_err() {
                        state.config.write().await.remote_peers = prev_peers;
                        let msg = i18n::pick6(
                            "Erreur d'enregistrement du PC distant (config.json inaccessible).",
                            "Failed to save remote PC (config.json unavailable).",
                            "Error al guardar el PC remoto (config.json inaccesible).",
                            "Falha ao salvar o PC remoto (config.json inacessível).",
                            "Entfernter PC konnte nicht gespeichert werden (config.json nicht erreichbar).",
                            "Errore nel salvataggio del PC remoto (config.json inaccessibile).",
                        )
                        .to_string();
                        push_event(
                            &proxy,
                            serde_json::json!({ "type": "peer_connect_result", "ok": false, "error": msg }),
                        );
                        return;
                    }

                    refresh_single_peer_state(&state, &peer_id).await;
                    push_event(&proxy, build_peers_update_payload(&state).await);
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "peer_connect_result",
                            "ok": true,
                            "peerId": peer_id,
                        }),
                    );
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick6(
                                "{name} connecté !",
                                "{name} connected!",
                                "¡{name} conectado!",
                                "{name} conectado!",
                                "{name} verbunden!",
                                "{name} connesso!"
                            )
                            .replace("{name}", &desired_name)
                        }),
                    );
                }
                Err(msg) => {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "peer_connect_result",
                            "ok": false,
                            "error": msg,
                        }),
                    );
                }
            }
        }
        IpcCommand::RefreshPeers => {
            refresh_all_peers_state(&state).await;
            push_event(&proxy, build_peers_update_payload(&state).await);
        }
        IpcCommand::RefreshPeer { peer_id } => {
            refresh_single_peer_state(&state, &peer_id).await;
            push_event(&proxy, build_peers_update_payload(&state).await);
            let is_online = state
                .peer_runtime
                .read()
                .await
                .get(&peer_id)
                .map(|r| r.online)
                .unwrap_or(false);
            if is_online {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "PC distant actualisé.",
                            "Remote PC refreshed.",
                            "PC remoto actualizado.",
                            "PC remoto atualizado.",
                            "Entfernter PC aktualisiert.",
                            "PC remoto aggiornato."
                        )
                    }),
                );
            }
        }
        IpcCommand::TogglePeerVisible { peer_id, visible } => {
            let prev_peers = state.config.read().await.remote_peers.clone();
            let mut found = false;
            {
                let mut cfg = state.config.write().await;
                if let Some(p) = cfg.remote_peers.iter_mut().find(|p| p.id == peer_id) {
                    p.visible = visible;
                    found = true;
                }
            }
            if !found {
                return;
            }
            if state.save_config().await.is_err() {
                state.config.write().await.remote_peers = prev_peers;
                return;
            }
            if visible {
                let needs_sync = state
                    .peer_runtime
                    .read()
                    .await
                    .get(&peer_id)
                    .map(|r| !r.online)
                    .unwrap_or(true);
                if needs_sync {
                    refresh_single_peer_state(&state, &peer_id).await;
                }
            }
            push_event(&proxy, build_peers_update_payload(&state).await);
        }
        IpcCommand::RenamePeer { peer_id, name } => {
            let clean: String = name.trim().chars().take(48).collect();
            if clean.is_empty() {
                return;
            }
            let prev_peers = state.config.read().await.remote_peers.clone();
            let mut found = false;
            {
                let mut cfg = state.config.write().await;
                if let Some(p) = cfg.remote_peers.iter_mut().find(|p| p.id == peer_id) {
                    p.name = clean;
                    found = true;
                }
            }
            if !found {
                return;
            }
            if state.save_config().await.is_err() {
                state.config.write().await.remote_peers = prev_peers;
                return;
            }
            push_event(&proxy, build_peers_update_payload(&state).await);
        }
        IpcCommand::UpdatePeer { peer_id, url, pin } => {
            let existing_opt = state
                .config
                .read()
                .await
                .remote_peers
                .iter()
                .find(|p| p.id == peer_id)
                .cloned();
            let Some(existing) = existing_opt else {
                return;
            };
            let normalized_url = match normalize_peer_url(&url) {
                Ok(u) => u,
                Err(e) => {
                    push_event(
                        &proxy,
                        serde_json::json!({ "type": "peer_connect_result", "ok": false, "error": e }),
                    );
                    return;
                }
            };
            let pin_clean = pin.as_deref().map(|s| s.trim()).unwrap_or("");
            let new_token_dpapi_and_sid = if !pin_clean.is_empty() {
                match ping_and_auth_peer(
                    &state.peer_http_client,
                    &normalized_url,
                    pin_clean,
                    &state.server_id,
                    None,
                )
                .await
                {
                    Ok(auth) => {
                        // Reject duplicate peer serverId already linked under another entry (`P2-3`)
                        let is_dup = state.config.read().await.remote_peers.iter().any(|p| {
                            p.id != existing.id
                                && !p.server_id.is_empty()
                                && p.server_id == auth.server_id
                        });
                        if is_dup {
                            let msg = i18n::pick6(
                                "Ce PC est déjà enregistré dans ta liste d'autres PC.",
                                "This PC is already saved in your Other PCs list.",
                                "Este PC ya está guardado en tu lista de Otros PC.",
                                "Este PC já está salvo na sua lista de Outros PCs.",
                                "Dieser PC ist bereits in deiner Liste gespeichert.",
                                "Questo PC è già presente nella lista Altri PC.",
                            )
                            .to_string();
                            push_event(
                                &proxy,
                                serde_json::json!({ "type": "peer_connect_result", "ok": false, "error": msg }),
                            );
                            return;
                        }
                        let tok = auth.session_token;
                        let enc = tokio::task::spawn_blocking(move || dpapi_protect_base64(&tok))
                            .await;
                        match enc {
                            Ok(Ok(dpapi)) => Some((dpapi, auth.server_id)),
                            _ => {
                                push_event(
                                    &proxy,
                                    serde_json::json!({
                                        "type": "peer_connect_result",
                                        "ok": false,
                                        "error": i18n::pick6(
                                            "Impossible de chiffrer la session du PC distant (Windows DPAPI).",
                                            "Failed to encrypt remote PC session (Windows DPAPI).",
                                            "No se pudo cifrar la sesión del PC remoto (Windows DPAPI).",
                                            "Falha ao criptografar a sessão do PC remoto (Windows DPAPI).",
                                            "Sitzung des entfernten PCs konnte nicht verschlüsselt werden (Windows DPAPI).",
                                            "Impossibile cifrare la sessione del PC remoto (Windows DPAPI)."
                                        )
                                    }),
                                );
                                return;
                            }
                        }
                    }
                    Err(e) => {
                        push_event(
                            &proxy,
                            serde_json::json!({ "type": "peer_connect_result", "ok": false, "error": e }),
                        );
                        return;
                    }
                }
            } else {
                None
            };

            let prev_peers = state.config.read().await.remote_peers.clone();
            {
                let mut cfg = state.config.write().await;
                if let Some(p) = cfg.remote_peers.iter_mut().find(|p| p.id == existing.id) {
                    p.base_url = normalized_url;
                    if let Some((dpapi, sid)) = new_token_dpapi_and_sid {
                        p.session_token_dpapi = dpapi;
                        p.server_id = sid;
                    }
                }
            }
            if state.save_config().await.is_err() {
                state.config.write().await.remote_peers = prev_peers;
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "peer_connect_result",
                        "ok": false,
                        "error": i18n::pick6(
                            "Erreur d'enregistrement du PC distant (config.json inaccessible).",
                            "Failed to save remote PC (config.json unavailable).",
                            "Error al guardar el PC remoto (config.json inaccesible).",
                            "Falha ao salvar o PC remoto (config.json inacessível).",
                            "Entfernter PC konnte nicht gespeichert werden (config.json nicht erreichbar).",
                            "Errore nel salvataggio del PC remoto (config.json inaccessibile)."
                        )
                    }),
                );
                return;
            }
            refresh_single_peer_state(&state, &peer_id).await;
            push_event(&proxy, build_peers_update_payload(&state).await);
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "peer_connect_result",
                    "ok": true,
                    "peerId": peer_id,
                }),
            );
        }
        IpcCommand::RemovePeer { peer_id } => {
            let prev_peers = state.config.read().await.remote_peers.clone();
            let removed_name = {
                let mut cfg = state.config.write().await;
                let name = cfg
                    .remote_peers
                    .iter()
                    .find(|p| p.id == peer_id)
                    .map(|p| p.name.clone());
                cfg.remote_peers.retain(|p| p.id != peer_id);
                name
            };
            if removed_name.is_none() {
                return;
            }
            if state.save_config().await.is_err() {
                state.config.write().await.remote_peers = prev_peers;
                return;
            }
            state.peer_runtime.write().await.remove(&peer_id);
            push_event(&proxy, build_peers_update_payload(&state).await);
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick6(
                        "PC distant supprimé.",
                        "Remote PC removed.",
                        "PC remoto eliminado.",
                        "PC remoto removido.",
                        "Entfernter PC entfernt.",
                        "PC remoto rimosso."
                    )
                }),
            );
        }
        IpcCommand::QuitApp => {
            let _ = proxy.send_event(UiEvent::TrayQuit);
        }
    }
}

fn main() {
    // Strip proxy env vars before spawning any threads so libmpv/FFmpeg never leaks LAN stream tokens
    // through an external HTTP proxy (`P2-8`).
    for var in ["http_proxy", "HTTP_PROXY", "all_proxy", "ALL_PROXY"] {
        std::env::remove_var(var);
    }
    win_instance::harden_dll_search_order();
    win_instance::wait_for_previous_pid_if_requested();

    let is_update_restart = std::env::args().any(|a| a == "--cleanup-old");
    let Some(mut single_instance_guard) = win_instance::SingleInstanceGuard::acquire(is_update_restart) else {
        return;
    };

    cleanup_old_binary_if_present();

    let state = Arc::new(AppState::load_or_init(data_dir()));
    cleanup_peer_subtitles_dir(&state.data_dir);
    let (init_ui_lang, init_min_to_tray, init_launch_startup, saved_placement, want_maximized_default) = {
        let cfg = state.config.blocking_read();
        // Always launch maximized by default (preserving saved monitor / normal restore bounds
        // if the user chooses to unmaximize manually during the session).
        let placement = match (cfg.window_x, cfg.window_y, cfg.window_width, cfg.window_height) {
            (Some(x), Some(y), Some(w), Some(h)) => Some(SavedPlacement {
                x,
                y,
                width: w,
                height: h,
                maximized: true,
            }),
            _ => None,
        };
        (
            cfg.ui_language.clone(),
            cfg.minimize_to_tray,
            cfg.launch_at_startup,
            placement,
            true,
        )
    };
    i18n::set_override_code(&init_ui_lang);

    // Keep Windows Run registry synced with current exe path if enabled, or reflect manual OS disable
    if init_launch_startup {
        let _ = win_autostart::set_startup_enabled(true);
    } else if win_autostart::is_startup_enabled() {
        let mut cfg = state.config.blocking_write();
        cfg.launch_at_startup = true;
    }

    let minimize_to_tray_flag = Arc::new(AtomicBool::new(init_min_to_tray));
    let start_minimized = std::env::args().any(|a| a == "--minimized");
    let main_window_visible = Arc::new(AtomicBool::new(!start_minimized));
    let player_active_flag = Arc::new(AtomicBool::new(false));
    let scan_running = Arc::new(AtomicBool::new(false));
    let startup_update_checked = Arc::new(AtomicBool::new(false));

    let latest_update: Arc<tokio::sync::RwLock<Option<UpdateCheckResult>>> =
        Arc::new(tokio::sync::RwLock::new(None));

    // Dedicated Tokio runtime with bounded worker/blocking pools for low RAM & CPU footprint
    let rt = Arc::new(
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .max_blocking_threads(8)
            .enable_all()
            .build()
            .expect("Failed to start Tokio runtime"),
    );

    // Native Windows GUI window via tao + wry (WebView2, ZERO black CMD windows!)
    let event_loop = EventLoopBuilder::<UiEvent>::with_user_event().build();
    let proxy = event_loop.create_proxy();

    // Start LAN Data-Plane HTTP server (0.0.0.0:8765) and UDP Discovery responder (0.0.0.0:8766)
    // with retry loops so a self-update restart cleanly acquires both ports as soon as the old process exits.
    let (http_task, udp_task) = {
        let st_http = state.clone();
        let px_http = proxy.clone();
        let st_udp = state.clone();
        let http_handle = rt.spawn(async move {
            let port = st_http.port;
            let addr = SocketAddr::from(([0, 0, 0, 0], port));
            let mut listener_opt = None;
            for attempt in 0..60u32 {
                match tokio::net::TcpListener::bind(addr).await {
                    Ok(l) => {
                        listener_opt = Some(l);
                        break;
                    }
                    Err(_) if attempt + 1 < 60 => {
                        tokio::time::sleep(Duration::from_millis(250)).await;
                    }
                    Err(_) => break,
                }
            }
            if let Some(listener) = listener_opt {
                st_http.lan_server_online.store(true, Ordering::Release);
                push_event(
                    &px_http,
                    serde_json::json!({ "type": "lan_status", "online": true }),
                );
                let app = build_lan_router(st_http.clone());
                let _ = axum::serve(
                    listener,
                    app.into_make_service_with_connect_info::<SocketAddr>(),
                )
                .await;
                st_http.lan_server_online.store(false, Ordering::Release);
            } else {
                st_http.lan_server_online.store(false, Ordering::Release);
                push_event(
                    &px_http,
                    serde_json::json!({ "type": "lan_status", "online": false }),
                );
            }
        });
        let udp_handle = rt.spawn(async move {
            run_udp_discovery_responder(st_udp).await;
        });
        (http_handle, udp_handle)
    };

    // Lightweight delta UI progress updater (ZERO disk scan / ZERO full DOM rebuild)
    {
        let st_prog = state.clone();
        let px_prog = proxy.clone();
        rt.spawn(async move {
            loop {
                st_prog.progress_ui_notify.notified().await;
                tokio::time::sleep(Duration::from_millis(400)).await;
                let drained = {
                    if let Ok(mut pending) = st_prog.progress_pending_ui.lock() {
                        std::mem::take(&mut *pending)
                    } else {
                        HashMap::new()
                    }
                };
                if !drained.is_empty() {
                    push_event(
                        &px_prog,
                        serde_json::json!({
                            "type": "progress_update",
                            "updates": drained,
                        }),
                    );
                }
            }
        });
    }

    // Debounced progress.json persistence (every 25s when dirty, or immediately on >=95% completion)
    {
        let st_flush = state.clone();
        rt.spawn(async move {
            loop {
                tokio::select! {
                    _ = tokio::time::sleep(Duration::from_secs(25)) => {}
                    _ = st_flush.progress_flush_notify.notified() => {}
                }
                if st_flush.progress_dirty.swap(false, Ordering::AcqRel) {
                    let _ = st_flush.save_progress(false).await;
                }
            }
        });
    }

    // Lightweight connected-clients count updater (RAM-only, pushes only when count changes)
    {
        let st_cli = state.clone();
        let px_cli = proxy.clone();
        rt.spawn(async move {
            let mut last_count = usize::MAX;
            loop {
                tokio::select! {
                    _ = st_cli.clients_ui_notify.notified() => {}
                    _ = tokio::time::sleep(Duration::from_secs(30)) => {}
                }
                let count = st_cli.connected_client_count();
                if count != last_count {
                    last_count = count;
                    push_event(
                        &px_cli,
                        serde_json::json!({
                            "type": "clients_update",
                            "connectedClients": count,
                        }),
                    );
                }
            }
        });
    }

    // Alert local desktop UI on repeated failed PIN attempts on the LAN (`SEC-02`)
    {
        let st_alert = state.clone();
        let px_alert = proxy.clone();
        rt.spawn(async move {
            loop {
                st_alert.auth_alert_notify.notified().await;
                push_event(
                    &px_alert,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick6(
                            "Alerte sécurité : plusieurs tentatives de PIN erroné détectées sur le réseau.",
                            "Security alert: repeated invalid PIN attempts detected on the network.",
                            "Alerta de seguridad: varios intentos de PIN incorrectos detectados en la red.",
                            "Alerta de segurança: várias tentativas de PIN incorreto detectadas na rede.",
                            "Sicherheitswarnung: wiederholte falsche PIN-Versuche im Netzwerk erkannt.",
                            "Avviso di sicurezza: rilevati ripetuti tentativi di PIN errato sulla rete."
                        )
                    }),
                );
            }
        });
    }

    // Periodic background refresh of configured remote PC peers (spaced to 5 min & paused while hidden
    // in tray so remote PC hard drives can spin down cleanly, `P2-6`)
    {
        let st_peers = state.clone();
        let px_peers = proxy.clone();
        let vis_peers = main_window_visible.clone();
        rt.spawn(async move {
            loop {
                tokio::time::sleep(Duration::from_secs(300)).await;
                if !vis_peers.load(Ordering::Acquire)
                    || st_peers.config.read().await.remote_peers.is_empty()
                {
                    continue;
                }
                refresh_all_peers_state(&st_peers).await;
                push_event(&px_peers, build_peers_update_payload(&st_peers).await);
            }
        });
    }

    // Refresh desktop UI whenever a deleted file is auto-pruned (e.g. triggered by phone/LAN or click)
    {
        let st_cat = state.clone();
        let px_cat = proxy.clone();
        rt.spawn(async move {
            loop {
                st_cat.catalog_ui_notify.notified().await;
                tokio::time::sleep(Duration::from_millis(120)).await;
                push_event(&px_cat, build_ui_state_payload(&st_cat).await);
            }
        });
    }

    // Lightweight Wi-Fi / Ethernet signal watcher (0 network calls, paused when hidden in tray or playing)
    {
        let px_sig = proxy.clone();
        let vis_sig = main_window_visible.clone();
        let playing_sig = player_active_flag.clone();
        rt.spawn(async move {
            let mut last_signal: Option<ServerNetSignal> = None;
            loop {
                tokio::time::sleep(Duration::from_secs(20)).await;
                if !vis_sig.load(Ordering::Acquire) || playing_sig.load(Ordering::Acquire) {
                    continue;
                }
                let Ok(sig) = tokio::task::spawn_blocking(detect_server_net_signal).await else {
                    continue;
                };
                if last_signal.as_ref() != Some(&sig) {
                    last_signal = Some(sig.clone());
                    push_event(
                        &px_sig,
                        serde_json::json!({
                            "type": "net_signal",
                            "signal": sig,
                        }),
                    );
                }
            }
        });
    }

    // One-shot startup prune (also covers --minimized tray boot before WebView Init runs)
    {
        let st_boot = state.clone();
        rt.spawn(async move {
            let _ = st_boot.prune_deleted_items_on_online_drives(true).await;
        });
    }

    // Periodic 5-minute incremental auto-scan of watched folders & deleted-file cleanup
    // (skipped while local player is active)
    {
        let st_scan = state.clone();
        let px_scan = proxy.clone();
        let scan_flag = scan_running.clone();
        let playing_scan = player_active_flag.clone();
        rt.spawn(async move {
            loop {
                tokio::time::sleep(Duration::from_secs(300)).await;
                if playing_scan.load(Ordering::Acquire) {
                    continue;
                }
                let (enabled, has_folders) = {
                    let cfg = st_scan.config.read().await;
                    (cfg.auto_scan_folders, !cfg.watched_folders.is_empty())
                };
                let has_catalog = !st_scan.catalog.read().await.is_empty();
                if !enabled || (!has_folders && !has_catalog) {
                    continue;
                }
                run_folder_rescan(st_scan.clone(), px_scan.clone(), scan_flag.clone(), false, false)
                    .await;
            }
        });
    }

    // Auto-collapse top banner on first successful client pairing (when user hasn't pinned a mode)
    {
        let st_auto = state.clone();
        let px_auto = proxy.clone();
        rt.spawn(async move {
            st_auto.first_client_notify.notified().await;
            let is_auto_mode = st_auto.config.read().await.compact_header_mode.is_none();
            if is_auto_mode {
                push_event(
                    &px_auto,
                    serde_json::json!({
                        "type": "clients_update",
                        "connectedClients": st_auto.connected_client_count(),
                        "autoCollapse": true,
                    }),
                );
            }
        });
    }

    let window = WindowBuilder::new()
        .with_title("Zakiev Bridge")
        .with_inner_size(LogicalSize::new(1040.0, 740.0))
        .with_min_inner_size(LogicalSize::new(760.0, 540.0))
        .with_visible(false)
        .build(&event_loop)
        .expect("Failed to create Zakiev Bridge window");

    let mut tray_icon = win_tray::TrayIcon::new(proxy.clone());

    #[cfg(target_os = "windows")]
    let main_hwnd: isize = window.hwnd();
    #[cfg(not(target_os = "windows"))]
    let main_hwnd: isize = 0;

    win_instance::apply_window_icon(main_hwnd);

    let mut initial_placement_applied = false;
    if !start_minimized {
        win_instance::apply_window_placement(
            main_hwnd,
            saved_placement,
            want_maximized_default,
            true,
        );
        #[cfg(not(target_os = "windows"))]
        {
            if want_maximized_default {
                window.set_maximized(true);
            }
        }
        // Keep `tao`'s internal `WindowFlags::VISIBLE` in sync with Win32 `SetWindowPlacement`/
        // `ShowWindow` so later `set_decorations`/`set_fullscreen` flag diffs never hide `main_hwnd`.
        window.set_visible(true);
        initial_placement_applied = true;
    }

    let live_placement: Arc<std::sync::Mutex<Option<SavedPlacement>>> =
        Arc::new(std::sync::Mutex::new(saved_placement));
    let live_placement_ipc = live_placement.clone();

    // Periodic 6-hour background update check (auto-installs only when 0 LAN clients & no local playback)
    {
        let st_upd = state.clone();
        let px_upd = proxy.clone();
        let latest_upd = latest_update.clone();
        let lp_upd = live_placement.clone();
        let vis_upd = main_window_visible.clone();
        let playing_upd = player_active_flag.clone();
        rt.spawn(async move {
            loop {
                tokio::time::sleep(Duration::from_secs(6 * 3600)).await;
                if st_upd.update_install_running.load(Ordering::Acquire) {
                    continue;
                }
                let info = check_github_update().await;
                *latest_upd.write().await = Some(info.clone());
                if info.has_update {
                    let connected = st_upd.connected_client_count();
                    let playing = playing_upd.load(Ordering::Acquire);
                    let auto_install =
                        should_auto_install_update(&info, connected, playing, false, false);
                    push_event(
                        &px_upd,
                        serde_json::json!({
                            "type": "update_info",
                            "info": info,
                            "connectedClients": connected,
                            "autoInstalling": auto_install,
                            "manualCheck": false,
                        }),
                    );
                    if auto_install {
                        install_update_now(&info, &st_upd, &px_upd, &lp_upd, &vis_upd).await;
                    }
                }
            }
        });
    }

    let video_hwnd = win_video_host::create_video_host_hwnd(main_hwnd);

    #[cfg(target_os = "windows")]
    let overlay_window = WindowBuilder::new()
        .with_title("")
        .with_decorations(false)
        .with_transparent(true)
        .with_visible(false)
        .with_owner_window(main_hwnd)
        .with_skip_taskbar(true)
        .with_undecorated_shadow(false)
        .build(&event_loop)
        .expect("Failed to create Zakiev Player overlay window");
    #[cfg(not(target_os = "windows"))]
    let overlay_window = WindowBuilder::new()
        .with_title("")
        .with_decorations(false)
        .with_transparent(true)
        .with_visible(false)
        .build(&event_loop)
        .expect("Failed to create Zakiev Player overlay window");

    #[cfg(target_os = "windows")]
    let overlay_hwnd: isize = overlay_window.hwnd();
    #[cfg(not(target_os = "windows"))]
    let overlay_hwnd: isize = 0;

    // Exclude the transparent HUD overlay from Discord/OBS screen-share window pickers & Alt+Tab (`r5`)
    win_video_host::mark_overlay_tool_window(overlay_hwnd);

    let main_window_id = window.id();

    let rt_ipc = rt.clone();
    let st_ipc = state.clone();
    let px_ipc = proxy.clone();
    let upd_ipc = latest_update.clone();
    let eng_ipc = Arc::new(AtomicBool::new(false));
    let tray_flag_ipc = minimize_to_tray_flag.clone();
    let tray_flag_close = minimize_to_tray_flag.clone();
    let playback_generation = Arc::new(AtomicU64::new(0));
    let playback_gen_ipc = playback_generation.clone();
    let sub_picker_open = Arc::new(AtomicBool::new(false));
    let ipc_ctx_base = IpcCtx {
        state: st_ipc,
        proxy: px_ipc,
        latest_update: upd_ipc,
        engine_install_running: eng_ipc,
        minimize_to_tray_flag: tray_flag_ipc,
        live_placement: live_placement_ipc,
        playback_generation: playback_gen_ipc,
        main_window_visible: main_window_visible.clone(),
        player_active_flag: player_active_flag.clone(),
        scan_running: scan_running.clone(),
        startup_update_checked: startup_update_checked.clone(),
        is_update_restart,
        start_minimized,
    };
    let tray_latest_update = latest_update.clone();
    let tray_scan_running = scan_running.clone();
    let tray_player_active = player_active_flag.clone();

    let px_player_ipc = proxy.clone();

    let rt_dnd = rt.clone();
    let st_dnd = state.clone();
    let px_dnd = proxy.clone();
    let drag_active = Arc::new(AtomicBool::new(false));
    let rt_exit = rt.clone();
    let st_exit = state.clone();
    let rt_player = rt.clone();
    let st_player = state.clone();
    let px_player = proxy.clone();

    // Shared WebContext inside AppData\Local — NEVER creates WebView2 folders next to the .exe!
    let webview_dir = data_dir().join("webview2");
    let _ = std::fs::create_dir_all(&webview_dir);
    let mut web_context = WebContext::new(Some(webview_dir));

    let webview = WebViewBuilder::with_web_context(&mut web_context)
        .with_custom_protocol("zakiev".to_string(), move |_id, request| {
            let path = request.uri().path();
            if path == "/app.js" {
                WryResponse::builder()
                    .header("Content-Type", "application/javascript; charset=utf-8")
                    .header("X-Content-Type-Options", "nosniff")
                    .body(APP_JS.as_bytes().to_vec().into())
                    .unwrap()
            } else {
                WryResponse::builder()
                    .header("Content-Type", "text/html; charset=utf-8")
                    .header("X-Content-Type-Options", "nosniff")
                    .header(
                        "Content-Security-Policy",
                        "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https://image.tmdb.org data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none';",
                    )
                    .body(UI_HTML.as_bytes().to_vec().into())
                    .unwrap()
            }
        })
        .with_navigation_handler(|url| is_allowed_webview_url(&url))
        .with_new_window_req_handler(|_| false)
        .with_devtools(cfg!(debug_assertions))
        .with_ipc_handler(move |msg| {
            let origin_uri = msg.uri().to_string();
            if !is_allowed_webview_url(&origin_uri) {
                return;
            }
            let body = msg.body();
            if let Ok(cmd) = serde_json::from_str::<IpcCommand>(body) {
                let ctx = ipc_ctx_base.clone();
                rt_ipc.spawn(async move {
                    handle_ipc_command(cmd, ctx).await;
                });
            }
        })
        .with_drag_drop_handler(move |event| {
            match event {
                DragDropEvent::Enter { .. } | DragDropEvent::Over { .. } => {
                    if !drag_active.swap(true, Ordering::AcqRel) {
                        push_event(&px_dnd, serde_json::json!({ "type": "drag", "active": true }));
                    }
                }
                DragDropEvent::Leave => {
                    if drag_active.swap(false, Ordering::AcqRel) {
                        push_event(&px_dnd, serde_json::json!({ "type": "drag", "active": false }));
                    }
                }
                DragDropEvent::Drop { paths, .. } => {
                    if drag_active.swap(false, Ordering::AcqRel) {
                        push_event(&px_dnd, serde_json::json!({ "type": "drag", "active": false }));
                    }
                    if !paths.is_empty() {
                        let st = st_dnd.clone();
                        let px = px_dnd.clone();
                        rt_dnd.spawn(async move {
                            import_paths(st, px, paths, false, false).await;
                        });
                    }
                }
                _ => {}
            }
            true
        })
        .with_url("zakiev://localhost/")
        .build(&window)
        .expect("Failed to initialize Zakiev Bridge WebView2 window");

    let overlay_webview = WebViewBuilder::with_web_context(&mut web_context)
        .with_transparent(true)
        .with_background_color((0, 0, 0, 0))
        .with_custom_protocol("zakiev-player".to_string(), move |_id, request| {
            let path = request.uri().path();
            if path == "/player.js" {
                WryResponse::builder()
                    .header("Content-Type", "application/javascript; charset=utf-8")
                    .header("X-Content-Type-Options", "nosniff")
                    .body(PLAYER_JS.as_bytes().to_vec().into())
                    .unwrap()
            } else {
                WryResponse::builder()
                    .header("Content-Type", "text/html; charset=utf-8")
                    .header("X-Content-Type-Options", "nosniff")
                    .header(
                        "Content-Security-Policy",
                        "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https://image.tmdb.org data:; frame-ancestors 'none'; base-uri 'none'; form-action 'none';",
                    )
                    .body(PLAYER_HTML.as_bytes().to_vec().into())
                    .unwrap()
            }
        })
        .with_navigation_handler(|url| is_allowed_player_webview_url(&url))
        .with_new_window_req_handler(|_| false)
        .with_devtools(cfg!(debug_assertions))
        .with_ipc_handler(move |msg| {
            let origin_uri = msg.uri().to_string();
            if !is_allowed_player_webview_url(&origin_uri) {
                return;
            }
            if let Ok(cmd) = serde_json::from_str::<PlayerIpcCommand>(msg.body()) {
                let _ = px_player_ipc.send_event(UiEvent::PlayerCmd(cmd));
            }
        })
        .with_url("zakiev-player://localhost/")
        .build(&overlay_window)
        .expect("Failed to initialize Zakiev Player overlay WebView2");

    let mut mpv_player: Option<MpvPlayer> = None;
    let mut player_active = false;
    let mut maximized_before_fullscreen = false;
    let mut placement_before_fullscreen: Option<SavedPlacement> = None;
    let mut last_media_json: Option<String> = None;
    let current_playing_id: Arc<std::sync::Mutex<Option<String>>> =
        Arc::new(std::sync::Mutex::new(None));

    event_loop.run(move |event, _, control_flow| {
        *control_flow = ControlFlow::Wait;
        match event {
            Event::WindowEvent {
                window_id,
                event: WindowEvent::CloseRequested,
                ..
            } => {
                if player_active {
                    // Never exit the whole app accidentally while watching a video; return to library instead.
                    let _ = px_player.send_event(UiEvent::ClosePlayback);
                    return;
                }
                if window_id == main_window_id {
                    let captured = win_instance::capture_window_placement(main_hwnd)
                        .or_else(|| live_placement.lock().ok().and_then(|g| *g));
                    if let Some(p) = captured {
                        if let Ok(mut lp) = live_placement.lock() {
                            *lp = Some(p);
                        }
                    }
                    save_placement_to_config_sync(captured, &st_exit, &rt_exit);

                    if tray_flag_close.load(Ordering::Acquire) {
                        // Always hide any player overlay before minimizing main window to tray.
                        win_video_host::sync_video_and_overlay(
                            main_hwnd,
                            video_hwnd,
                            overlay_hwnd,
                            false,
                            true,
                        );
                        window.set_visible(false);
                        main_window_visible.store(false, Ordering::Release);
                        tray_icon.notify_minimized_once();
                        return;
                    }
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        false,
                        true,
                    );
                    tray_icon.destroy();
                    let mut mpv_dropped_cleanly = true;
                    if let Some(p) = mpv_player.take() {
                        persist_active_playback_sync(&p, &current_playing_id, &st_exit, &rt_exit);
                        // Flush progress.json BEFORE dropping libmpv (`WIN-02`)
                        if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                            let _ = rt_exit.block_on(st_exit.save_progress(true));
                        }
                        mpv_dropped_cleanly = drop_mpv_player_safely(p);
                    } else if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                        let _ = rt_exit.block_on(st_exit.save_progress(true));
                    }
                    if mpv_dropped_cleanly {
                        win_video_host::destroy_hwnd(video_hwnd);
                    }
                    single_instance_guard.release();
                    *control_flow = ControlFlow::Exit;
                } else {
                    // CloseRequested on overlay window when playback is inactive -> force hide overlay.
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        false,
                        false,
                    );
                }
            }
            Event::UserEvent(UiEvent::TrayRestore) => {
                if !initial_placement_applied {
                    let restore_p = live_placement.lock().ok().and_then(|g| *g);
                    win_instance::apply_window_placement(
                        main_hwnd,
                        restore_p,
                        want_maximized_default,
                        true,
                    );
                    window.set_visible(true);
                    initial_placement_applied = true;
                } else {
                    window.set_visible(true);
                    if window.is_minimized() {
                        window.set_minimized(false);
                    }
                }
                window.set_focus();
                main_window_visible.store(true, Ordering::Release);
                win_tray::bring_to_front(main_hwnd);
                if player_active {
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        true,
                        false,
                    );
                    overlay_window.set_focus();
                    win_video_host::focus_overlay(overlay_hwnd);
                    let _ = overlay_webview.focus();
                }
            }
            Event::UserEvent(UiEvent::TrayRescan) => {
                let st = st_player.clone();
                let px = px_player.clone();
                let sf = tray_scan_running.clone();
                rt_player.spawn(async move {
                    run_folder_rescan(st, px, sf, true, true).await;
                });
            }
            Event::UserEvent(UiEvent::TrayCheckUpdate) => {
                let st = st_player.clone();
                let px = px_player.clone();
                let lu = tray_latest_update.clone();
                let lp = live_placement.clone();
                let vis = main_window_visible.clone();
                let playing_f = tray_player_active.clone();
                rt_player.spawn(async move {
                    let info = check_github_update().await;
                    *lu.write().await = Some(info.clone());
                    let connected = st.connected_client_count();
                    let playing = playing_f.load(Ordering::Acquire);
                    let auto_install = should_auto_install_update(
                        &info,
                        connected,
                        playing,
                        is_update_restart,
                        false,
                    );
                    push_event(
                        &px,
                        serde_json::json!({
                            "type": "update_info",
                            "info": info,
                            "connectedClients": connected,
                            "autoInstalling": auto_install,
                            "manualCheck": true,
                        }),
                    );
                    if auto_install {
                        install_update_now(&info, &st, &px, &lp, &vis).await;
                    } else {
                        if !info.has_update {
                            let msg = info.error.clone().unwrap_or_else(|| {
                                i18n::pick6(
                                    "Zakiev Bridge est à jour (v{v}).",
                                    "Zakiev Bridge is up to date (v{v}).",
                                    "Zakiev Bridge está actualizado (v{v}).",
                                    "Zakiev Bridge está atualizado (v{v}).",
                                    "Zakiev Bridge ist aktuell (v{v}).",
                                    "Zakiev Bridge è aggiornato (v{v}).",
                                )
                                .replace("{v}", &info.current_version)
                            });
                            push_event(&px, serde_json::json!({ "type": "toast", "message": msg }));
                        }
                        if !vis.load(Ordering::Acquire) {
                            let _ = px.send_event(UiEvent::TrayRestore);
                        }
                    }
                });
            }
            Event::UserEvent(UiEvent::TrayQuit) => {
                let captured = if !player_active && window.is_visible() && !window.is_minimized() {
                    win_instance::capture_window_placement(main_hwnd)
                        .or_else(|| live_placement.lock().ok().and_then(|g| *g))
                } else {
                    live_placement.lock().ok().and_then(|g| *g)
                };
                save_placement_to_config_sync(captured, &st_exit, &rt_exit);
                tray_icon.destroy();
                let mut mpv_dropped_cleanly = true;
                if let Some(p) = mpv_player.take() {
                    persist_active_playback_sync(&p, &current_playing_id, &st_exit, &rt_exit);
                    if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                        let _ = rt_exit.block_on(st_exit.save_progress(true));
                    }
                    mpv_dropped_cleanly = drop_mpv_player_safely(p);
                } else if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                    let _ = rt_exit.block_on(st_exit.save_progress(true));
                }
                if mpv_dropped_cleanly {
                    win_video_host::destroy_hwnd(video_hwnd);
                }
                single_instance_guard.release();
                *control_flow = ControlFlow::Exit;
            }
            Event::WindowEvent {
                window_id,
                event:
                    WindowEvent::Moved(_)
                    | WindowEvent::Resized(_)
                    | WindowEvent::ScaleFactorChanged { .. },
                ..
            } if window_id == main_window_id => {
                if !player_active && window.is_visible() && !window.is_minimized() {
                    if let Some(p) = win_instance::capture_window_placement(main_hwnd) {
                        if let Ok(mut lp) = live_placement.lock() {
                            *lp = Some(p);
                        }
                    }
                }
                if player_active {
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        true,
                        window.is_minimized(),
                    );
                }
            }
            Event::WindowEvent {
                window_id,
                event: WindowEvent::Focused(true),
                ..
            } if window_id == main_window_id => {
                if player_active {
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        true,
                        window.is_minimized(),
                    );
                    overlay_window.set_focus();
                    win_video_host::focus_overlay(overlay_hwnd);
                    let _ = overlay_webview.focus();
                }
            }
            Event::UserEvent(UiEvent::SyncPlayerGeometry) => {
                if player_active {
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        true,
                        window.is_minimized(),
                    );
                }
            }
            Event::UserEvent(UiEvent::PushJson(json_payload)) => {
                let script = format!("window.__zakievPush && window.__zakievPush({json_payload});");
                let _ = webview.evaluate_script(&script);
            }
            Event::UserEvent(UiEvent::PushPlayerJson(json_payload)) => {
                let script =
                    format!("window.__zakievPlayerPush && window.__zakievPlayerPush({json_payload});");
                let _ = overlay_webview.evaluate_script(&script);
            }
            Event::UserEvent(UiEvent::OpenPlayback(req)) => {
                // Cancel stale OpenPlayback / SwitchItem requests if playback closed or superseded (`WIN-01`)
                if req.generation != playback_generation.load(Ordering::Acquire) {
                    return;
                }
                let Some(dll_path) = find_installed_engine_dll() else {
                    push_event(
                        &px_player,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick6(
                                "Moteur vidéo libmpv introuvable. Réessaie l'installation.",
                                "libmpv video engine not found. Please retry installation.",
                                "Motor de vídeo libmpv no encontrado. Intenta instalarlo de nuevo.",
                                "Motor de vídeo libmpv não encontrado. Tente instalar novamente.",
                                "libmpv-Video-Engine nicht gefunden. Bitte erneut installieren.",
                                "Motore video libmpv non trovato. Riprova l'installazione."
                            )
                        }),
                    );
                    return;
                };

                if !window.is_visible() {
                    // Main window was closed to tray while playback preparation was in flight;
                    // abort so an orphaned transparent player overlay can never appear alone.
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        false,
                        true,
                    );
                    return;
                }

                // Hide library WebView, remove Windows titlebar (cinema mode: hides Windows close X),
                // maximize to full screen work area (windowed maximized, not borderless fullscreen),
                // and expose dedicated Win32 child video host HWND.
                let _ = webview.set_visible(false);
                let entering_player = !player_active;
                player_active = true;
                player_active_flag.store(true, Ordering::Release);
                if entering_player {
                    window.set_decorations(false);
                    if window.fullscreen().is_none()
                        && !(window.is_maximized() || win_instance::is_hwnd_maximized(main_hwnd))
                    {
                        window.set_maximized(true);
                    }
                }
                win_video_host::sync_video_and_overlay(
                    main_hwnd,
                    video_hwnd,
                    overlay_hwnd,
                    true,
                    window.is_minimized(),
                );

                // Lazily initialize libmpv attached to video_hwnd
                if mpv_player.is_none() {
                    let px_cb = px_player.clone();
                    let st_cb = st_player.clone();
                    let rt_cb = rt_player.clone();
                    let playing_id_cb = current_playing_id.clone();

                    match MpvPlayer::new(&dll_path, video_hwnd, move |ev| match ev {
                        PlayerCallbackEvent::State(snap) => {
                            push_player_event(
                                &px_cb,
                                serde_json::json!({ "type": "state", "state": snap }),
                            );
                        }
                        PlayerCallbackEvent::FileLoaded { item_id } => {
                            // Activate current_playing_id ONLY when FILE_LOADED confirms the track (`MPV-01`)
                            if let Ok(mut g) = playing_id_cb.lock() {
                                *g = Some(item_id);
                            }
                        }
                        PlayerCallbackEvent::ProgressTick {
                            item_id,
                            position_ms,
                            duration_ms,
                            force_save,
                        } => {
                            if !item_id.is_empty() {
                                let st_w = st_cb.clone();
                                rt_cb.spawn(async move {
                                    let is_completed = duration_ms > 0
                                        && position_ms.saturating_mul(100)
                                            >= duration_ms.saturating_mul(95);
                                    if let Some((peer_id, remote_id)) = parse_peer_item_id(&item_id)
                                    {
                                        let _ = record_peer_progress_and_sync(
                                            &st_w,
                                            peer_id,
                                            remote_id,
                                            position_ms,
                                            duration_ms,
                                            force_save || is_completed,
                                        )
                                        .await;
                                        return;
                                    }
                                    let rec = ProgressRecord {
                                        position_ms,
                                        duration_ms,
                                        updated_at: unix_now_secs(),
                                    };
                                    {
                                        let mut map = st_w.progress.write().await;
                                        map.insert(item_id.clone(), rec.clone());
                                    }
                                    st_w.invalidate_library_cache();
                                    if let Ok(mut pending) = st_w.progress_pending_ui.lock() {
                                        pending.insert(item_id, rec);
                                    }
                                    st_w.progress_ui_notify.notify_one();
                                    st_w.progress_dirty.store(true, Ordering::Release);
                                    if force_save || is_completed {
                                        st_w.progress_flush_notify.notify_one();
                                    }
                                });
                            }
                        }
                        PlayerCallbackEvent::EndOfFile => {
                            push_player_event(&px_cb, serde_json::json!({ "type": "eof" }));
                        }
                        PlayerCallbackEvent::PlaybackError(msg) => {
                            push_player_event(
                                &px_cb,
                                serde_json::json!({ "type": "error", "message": msg }),
                            );
                        }
                    }) {
                        Ok(player) => {
                            mpv_player = Some(player);
                        }
                        Err(err) => {
                            player_active = false;
                            player_active_flag.store(false, Ordering::Release);
                            maximized_before_fullscreen = false;
                            placement_before_fullscreen = None;
                            #[cfg(target_os = "windows")]
                            window.set_undecorated_shadow(true);
                            window.set_decorations(true);
                            win_video_host::sync_video_and_overlay(
                                main_hwnd,
                                video_hwnd,
                                overlay_hwnd,
                                false,
                                false,
                            );
                            let _ = webview.set_visible(true);
                            push_event(
                                &px_player,
                                serde_json::json!({ "type": "toast", "message": err.message() }),
                            );
                            if matches!(err, EngineLoadError::HashMismatch(_)) {
                                push_event(
                                    &px_player,
                                    serde_json::json!({
                                        "type": "engine_required",
                                        "itemId": req.item_id,
                                        "title": "",
                                        "status": get_engine_status(),
                                    }),
                                );
                            }
                            return;
                        }
                    }
                }

                // Persist previous item's position before switching to the new file
                if let Some(ref player) = mpv_player {
                    persist_active_playback_sync(player, &current_playing_id, &st_player, &rt_player);
                }
                last_media_json = Some(req.media_payload_json.clone());
                let _ = px_player.send_event(UiEvent::PushPlayerJson(req.media_payload_json));
                push_player_event(
                    &px_player,
                    serde_json::json!({
                        "type": "fullscreen",
                        "fullscreen": window.fullscreen().is_some(),
                    }),
                );

                if let Some(ref player) = mpv_player {
                    if let Err(err) = player.load_file(
                        &req.item_id,
                        &req.video_path,
                        req.start_secs,
                        req.external_subtitles,
                        &req.preferred_audio_lang,
                        &req.preferred_subtitle_lang,
                        req.subtitle_scale,
                    ) {
                        push_player_event(
                            &px_player,
                            serde_json::json!({ "type": "error", "message": err }),
                        );
                    }
                }

                overlay_window.set_focus();
                win_video_host::focus_overlay(overlay_hwnd);
                let _ = overlay_webview.focus();

                let px_sync = px_player.clone();
                rt_player.spawn(async move {
                    tokio::time::sleep(Duration::from_millis(50)).await;
                    let _ = px_sync.send_event(UiEvent::SyncPlayerGeometry);
                    tokio::time::sleep(Duration::from_millis(120)).await;
                    let _ = px_sync.send_event(UiEvent::SyncPlayerGeometry);
                });
            }
            Event::UserEvent(UiEvent::ClosePlayback) => {
                // Bump playback_generation immediately so any in-flight SwitchItem/OpenPlayback is dropped (`WIN-01`)
                playback_generation.fetch_add(1, Ordering::AcqRel);
                // Always hide the overlay immediately — even if `player_active` is already false
                // — so an orphaned transparent overlay can always be dismissed cleanly.
                win_video_host::sync_video_and_overlay(
                    main_hwnd,
                    video_hwnd,
                    overlay_hwnd,
                    false,
                    false,
                );
                if !player_active {
                    let _ = webview.set_visible(true);
                    return;
                }
                // Persist final position and release libmpv immediately (0 VRAM / 0 CPU in library & tray, P2-M10)
                if let Some(player) = mpv_player.take() {
                    persist_active_playback_sync(&player, &current_playing_id, &st_player, &rt_player);
                    if st_player.progress_dirty.load(Ordering::Acquire) {
                        st_player.progress_flush_notify.notify_one();
                    }
                    let _ = drop_mpv_player_safely(player);
                }

                player_active = false;
                player_active_flag.store(false, Ordering::Release);
                last_media_json = None;
                push_player_event(&px_player, serde_json::json!({ "type": "reset" }));

                let was_fs = window.fullscreen().is_some();
                if was_fs {
                    window.set_fullscreen(None);
                }
                #[cfg(target_os = "windows")]
                window.set_undecorated_shadow(true);
                window.set_decorations(true);
                let saved_pre_fs = placement_before_fullscreen.take();
                if was_fs {
                    if maximized_before_fullscreen {
                        window.set_maximized(true);
                    } else if let Some(mut p) = saved_pre_fs {
                        p.maximized = false;
                        win_instance::apply_window_placement(main_hwnd, Some(p), false, true);
                    }
                }
                maximized_before_fullscreen = false;
                win_video_host::sync_video_and_overlay(
                    main_hwnd,
                    video_hwnd,
                    overlay_hwnd,
                    false,
                    false,
                );
                let _ = webview.set_visible(true);
                window.set_focus();
                let _ = webview.focus();
            }
            Event::UserEvent(UiEvent::ExternalSubtitlePicked(expected_item_id, path)) => {
                // Only apply external subtitle if still playing the exact same item (`WIN-05`)
                let active_id = mpv_player
                    .as_ref()
                    .and_then(|p| p.loaded_item_id())
                    .or_else(|| current_playing_id.lock().ok().and_then(|g| g.clone()));
                if player_active && active_id.as_deref() == Some(expected_item_id.as_str()) {
                    if let Some(ref p) = mpv_player {
                        if validate_safe_local_path(&path).is_ok() {
                            let _ = p.add_external_subtitle(&path.to_string_lossy());
                        }
                    }
                }
            }
            Event::UserEvent(UiEvent::PlayerCmd(cmd)) => match cmd {
                PlayerIpcCommand::Ready => {
                    if player_active {
                        if let Some(ref json) = last_media_json {
                            let _ = px_player.send_event(UiEvent::PushPlayerJson(json.clone()));
                        }
                        if let Some(ref p) = mpv_player {
                            push_player_event(
                                &px_player,
                                serde_json::json!({ "type": "state", "state": p.current_snapshot() }),
                            );
                        }
                    }
                }
                PlayerIpcCommand::TogglePause => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.toggle_pause();
                    }
                }
                PlayerIpcCommand::SetPause { paused } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_pause(paused);
                    }
                }
                PlayerIpcCommand::SeekAbsolute { secs } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.seek_absolute(secs);
                    }
                }
                PlayerIpcCommand::SeekRelative { delta } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.seek_relative(delta);
                    }
                }
                PlayerIpcCommand::SetVolume { volume } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_volume(volume);
                    }
                }
                PlayerIpcCommand::ToggleMute => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.toggle_mute();
                    }
                }
                PlayerIpcCommand::SetSpeed { speed } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_speed(speed);
                    }
                }
                PlayerIpcCommand::SetAudioTrack { id } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_audio_track(id);
                    }
                }
                PlayerIpcCommand::SetSubtitleTrack { id } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_subtitle_track(id);
                    }
                }
                PlayerIpcCommand::ToggleSubtitles => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.toggle_subtitles();
                    }
                }
                PlayerIpcCommand::PickExternalSubtitle => {
                    // Single-flight & bound to current item_id (`WIN-05`, `BUG-B7`)
                    if !player_active {
                        return;
                    }
                    let expected_item_id = mpv_player
                        .as_ref()
                        .and_then(|p| p.loaded_item_id())
                        .or_else(|| current_playing_id.lock().ok().and_then(|g| g.clone()));
                    let Some(expected_item_id) = expected_item_id else {
                        return;
                    };
                    if sub_picker_open
                        .compare_exchange(false, true, Ordering::AcqRel, Ordering::Acquire)
                        .is_err()
                    {
                        return;
                    }
                    let px_sub = px_player.clone();
                    let picker_flag = sub_picker_open.clone();
                    rt_player.spawn(async move {
                        let picked = tokio::task::spawn_blocking(|| {
                            rfd::FileDialog::new()
                                .set_title(i18n::pick6(
                                    "Charger un fichier de sous-titres — Zakiev Bridge",
                                    "Load subtitle file — Zakiev Bridge",
                                    "Cargar archivo de subtítulos — Zakiev Bridge",
                                    "Carregar arquivo de legendas — Zakiev Bridge",
                                    "Untertiteldatei laden — Zakiev Bridge",
                                    "Carica file sottotitoli — Zakiev Bridge",
                                ))
                                .add_filter(
                                    i18n::pick6(
                                        "Sous-titres",
                                        "Subtitles",
                                        "Subtítulos",
                                        "Legendas",
                                        "Untertitel",
                                        "Sottotitoli",
                                    ),
                                    &["srt", "ass", "ssa", "vtt", "sub"],
                                )
                                .pick_file()
                        })
                        .await
                        .ok()
                        .flatten();
                        picker_flag.store(false, Ordering::Release);
                        if let Some(path) = picked {
                            let _ = px_sub.send_event(UiEvent::ExternalSubtitlePicked(
                                expected_item_id,
                                path,
                            ));
                        }
                    });
                }
                PlayerIpcCommand::AdjustSubDelay { delta_secs } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.adjust_sub_delay(delta_secs);
                        push_player_event(
                            &px_player,
                            serde_json::json!({ "type": "state", "state": p.current_snapshot() }),
                        );
                    }
                }
                PlayerIpcCommand::ResetSubDelay => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_sub_delay(0.0);
                        push_player_event(
                            &px_player,
                            serde_json::json!({ "type": "state", "state": p.current_snapshot() }),
                        );
                    }
                }
                PlayerIpcCommand::SetSubScale { scale } => {
                    let clamped = clamp_subtitle_scale(scale);
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_sub_scale(clamped);
                        push_player_event(
                            &px_player,
                            serde_json::json!({ "type": "state", "state": p.current_snapshot() }),
                        );
                    }
                    let st_sc = st_player.clone();
                    let px_sc = px_player.clone();
                    rt_player.spawn(async move {
                        {
                            let mut cfg = st_sc.config.write().await;
                            cfg.subtitle_scale = clamped;
                        }
                        let _ = st_sc.save_config().await;
                        push_player_event(
                            &px_sc,
                            serde_json::json!({ "type": "sub_scale", "scale": clamped }),
                        );
                    });
                }
                PlayerIpcCommand::SkipIntro => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.skip_intro();
                    }
                }
                PlayerIpcCommand::JumpChapter { secs } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.seek_to_chapter(secs);
                    }
                }
                PlayerIpcCommand::SetAutoPlayNext { enabled } => {
                    let st_an = st_player.clone();
                    let px_an = px_player.clone();
                    rt_player.spawn(async move {
                        {
                            let mut cfg = st_an.config.write().await;
                            cfg.auto_play_next_episode = enabled;
                        }
                        let _ = st_an.save_config().await;
                        push_player_event(
                            &px_an,
                            serde_json::json!({ "type": "auto_play_next", "enabled": enabled }),
                        );
                        push_event(&px_an, build_ui_state_payload(&st_an).await);
                    });
                }
                PlayerIpcCommand::SetAspectMode { mode } => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.set_aspect_mode(&mode);
                        push_player_event(
                            &px_player,
                            serde_json::json!({ "type": "state", "state": p.current_snapshot() }),
                        );
                    }
                }
                PlayerIpcCommand::ToggleFullscreen => {
                    // Ignore ToggleFullscreen outside active playback (`WIN-03`)
                    if !player_active {
                        return;
                    }
                    let next_fs = window.fullscreen().is_none();
                    if next_fs {
                        let current_monitor = window.current_monitor();
                        let was_max =
                            window.is_maximized() || win_instance::is_hwnd_maximized(main_hwnd);
                        maximized_before_fullscreen = was_max;
                        // `tao-0.30.8`'s `set_fullscreen` uses `WINDOWPLACEMENT::default()` (`length == 0`),
                        // which fails silently on Windows. Capture normal bounds explicitly so exiting
                        // fullscreen from a non-maximized window always restores its exact rect.
                        placement_before_fullscreen =
                            win_instance::capture_window_placement(main_hwnd);
                        if was_max {
                            // `tao`'s Windows WM_NCCALCSIZE clips maximized borderless windows to
                            // `rcWork` (excluding the taskbar). Restore out of maximized state
                            // before entering fullscreen so the client rect covers 100% of the monitor.
                            window.set_maximized(false);
                            win_instance::restore_if_maximized(main_hwnd);
                        }
                        #[cfg(target_os = "windows")]
                        window.set_undecorated_shadow(false);
                        window.set_fullscreen(Some(Fullscreen::Borderless(current_monitor)));
                    } else {
                        window.set_fullscreen(None);
                        #[cfg(target_os = "windows")]
                        window.set_undecorated_shadow(true);
                        let saved_pre_fs = placement_before_fullscreen.take();
                        if maximized_before_fullscreen {
                            maximized_before_fullscreen = false;
                            window.set_maximized(true);
                        } else if let Some(mut p) = saved_pre_fs {
                            p.maximized = false;
                            win_instance::apply_window_placement(main_hwnd, Some(p), false, true);
                        }
                    }
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        player_active,
                        window.is_minimized(),
                    );
                    push_player_event(
                        &px_player,
                        serde_json::json!({ "type": "fullscreen", "fullscreen": next_fs }),
                    );
                    let px_sync = px_player.clone();
                    rt_player.spawn(async move {
                        tokio::time::sleep(Duration::from_millis(40)).await;
                        let _ = px_sync.send_event(UiEvent::SyncPlayerGeometry);
                        tokio::time::sleep(Duration::from_millis(120)).await;
                        let _ = px_sync.send_event(UiEvent::SyncPlayerGeometry);
                    });
                }
                PlayerIpcCommand::DragWindow => {
                    if player_active && window.fullscreen().is_none() {
                        let _ = window.drag_window();
                    }
                }
                PlayerIpcCommand::MinimizeWindow => {
                    if player_active {
                        win_video_host::sync_video_and_overlay(
                            main_hwnd,
                            video_hwnd,
                            overlay_hwnd,
                            true,
                            true,
                        );
                        window.set_minimized(true);
                    }
                }
                PlayerIpcCommand::SwitchItem { id } => {
                    if !player_active {
                        return;
                    }
                    let gen = playback_generation.fetch_add(1, Ordering::AcqRel) + 1;
                    let pb_gen = playback_generation.clone();
                    let st_sw = st_player.clone();
                    let px_sw = px_player.clone();
                    rt_player.spawn(async move {
                        match prepare_playback_request(&st_sw, &id, false, gen).await {
                            Ok(req) => {
                                if pb_gen.load(Ordering::Acquire) == gen {
                                    let _ = px_sw.send_event(UiEvent::OpenPlayback(req));
                                }
                            }
                            Err(msg) => {
                                if pb_gen.load(Ordering::Acquire) == gen {
                                    push_player_event(
                                        &px_sw,
                                        serde_json::json!({ "type": "error", "message": msg }),
                                    );
                                }
                            }
                        }
                    });
                }
                PlayerIpcCommand::ClosePlayer => {
                    let _ = px_player.send_event(UiEvent::ClosePlayback);
                }
            },
            Event::UserEvent(UiEvent::ExitAfterUpdate) => {
                // Immediately release LAN HTTP/UDP sockets and single-instance mutex so the new Bridge starts right away
                http_task.abort();
                udp_task.abort();
                let captured = if !player_active && window.is_visible() && !window.is_minimized() {
                    win_instance::capture_window_placement(main_hwnd)
                        .or_else(|| live_placement.lock().ok().and_then(|g| *g))
                } else {
                    live_placement.lock().ok().and_then(|g| *g)
                };
                save_placement_to_config_sync(captured, &st_exit, &rt_exit);
                tray_icon.destroy();
                let mut mpv_dropped_cleanly = true;
                if let Some(p) = mpv_player.take() {
                    persist_active_playback_sync(&p, &current_playing_id, &st_exit, &rt_exit);
                    if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                        let _ = rt_exit.block_on(st_exit.save_progress(true));
                    }
                    mpv_dropped_cleanly = drop_mpv_player_safely(p);
                } else if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                    let _ = rt_exit.block_on(st_exit.save_progress(true));
                }
                if mpv_dropped_cleanly {
                    win_video_host::destroy_hwnd(video_hwnd);
                }
                single_instance_guard.release();
                *control_flow = ControlFlow::Exit;
            }
            _ => {}
        }
    });
}

#[cfg(test)]
mod e2e_tests {
    use super::*;
    use axum::body::Body;
    use axum::http::{Request, StatusCode};
    use tower::ServiceExt;

    #[tokio::test]
    async fn lan_server_enforces_zero_admin_routes_and_full_auth_flow() {
        let tmp_dir = std::env::temp_dir().join(format!("zakiev_bridge_e2e_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp_dir);
        std::fs::create_dir_all(&tmp_dir).unwrap();

        let state = Arc::new(AppState::load_or_init(tmp_dir.clone()));
        let pin = state.config.read().await.display_pin_for_local_ui();
        assert_eq!(pin.len(), 6);

        // Create a real mock video file
        let vid_path = tmp_dir.join("TestMovie.2024.mp4");
        let vid_bytes: Vec<u8> = (0..4096).map(|i| (i % 251) as u8).collect();
        std::fs::write(&vid_path, &vid_bytes).unwrap();

        let item_id = stable_id_for_path(&vid_path.to_string_lossy());
        {
            let mut cat = state.catalog.write().await;
            cat.push(MediaItem {
                id: item_id.clone(),
                file_path: vid_path.to_string_lossy().to_string(),
                file_name: "TestMovie.2024.mp4".to_string(),
                title: "TestMovie".to_string(),
                folder_name: "Films".to_string(),
                folder_path: tmp_dir.to_string_lossy().to_string(),
                size_bytes: vid_bytes.len() as u64,
                extension: "MP4".to_string(),
                added_at: unix_now_secs(),
                drive_label: Some("Disque E:".to_string()),
                volume_serial: crate::security::get_volume_serial_for_path(&vid_path),
                tmdb: None,
            });
        }

        let router = build_lan_router(state.clone());
        let with_lan_peer = |mut req: Request<Body>| -> Request<Body> {
            req.extensions_mut()
                .insert(axum::extract::ConnectInfo(SocketAddr::from((
                    [127, 0, 0, 1],
                    54321,
                ))));
            req
        };

        // 0. Missing ConnectInfo MUST fail closed with 500 (`SEC-11`)
        let no_ci_req = Request::builder()
            .uri("/api/ping")
            .header("host", "127.0.0.1:8765")
            .body(Body::empty())
            .unwrap();
        let resp = router.clone().oneshot(no_ci_req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::INTERNAL_SERVER_ERROR);

        // 1. Admin routes MUST NOT exist on LAN (404)
        for forbidden in ["/", "/api/config", "/api/import/paths", "/api/update/check"] {
            let req = with_lan_peer(
                Request::builder()
                    .uri(forbidden)
                    .header("host", "127.0.0.1:8765")
                    .body(Body::empty())
                    .unwrap(),
            );
            let resp = router.clone().oneshot(req).await.unwrap();
            assert_eq!(resp.status(), StatusCode::NOT_FOUND, "Route {forbidden} must not exist");
        }

        // 2. DNS rebinding Host header MUST be blocked (403)
        let req = with_lan_peer(
            Request::builder()
                .uri("/api/ping")
                .header("host", "evil.attacker.com:8765")
                .body(Body::empty())
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::FORBIDDEN);

        // 3. Unauthenticated /api/library MUST be rejected (401)
        let req = with_lan_peer(
            Request::builder()
                .uri("/api/library")
                .header("host", "127.0.0.1:8765")
                .body(Body::empty())
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::UNAUTHORIZED);

        // 3b. Unauthenticated /api/progress/:id with malformed body MUST return 401 BEFORE JSON parsing (`SEC-01`)
        let req = with_lan_peer(
            Request::builder()
                .method("POST")
                .uri(format!("/api/progress/{item_id}"))
                .header("host", "127.0.0.1:8765")
                .header("content-type", "application/json")
                .body(Body::from("{not-valid-json"))
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::UNAUTHORIZED);

        // 4. Issue session token directly and verify library hides filePath & folderPath
        let session_token = state.tokens.issue_session_token();
        let req = with_lan_peer(
            Request::builder()
                .uri("/api/library")
                .header("host", "127.0.0.1:8765")
                .header("authorization", format!("Bearer {session_token}"))
                .body(Body::empty())
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        assert!(resp.headers().get("access-control-allow-origin").is_none());
        let body_bytes = axum::body::to_bytes(resp.into_body(), 1024 * 1024).await.unwrap();
        let body_str = String::from_utf8(body_bytes.to_vec()).unwrap();
        assert!(!body_str.contains("filePath"), "filePath must never leak on LAN");
        assert!(!body_str.contains("folderPath"), "folderPath must never leak on LAN");
        assert!(body_str.contains("folderId"));

        // 5. Issue stream token and verify Range: bytes=-0 returns 416 (no panic!)
        let stream_token = state.tokens.issue_stream_token(&item_id);
        let req = with_lan_peer(
            Request::builder()
                .uri(format!("/api/stream/{item_id}?token={}", urlencoding::encode(&stream_token)))
                .header("host", "127.0.0.1:8765")
                .header("range", "bytes=-0")
                .body(Body::empty())
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::RANGE_NOT_SATISFIABLE);

        // 6. Valid HTTP 206 partial content stream with ephemeral stream token
        let req = with_lan_peer(
            Request::builder()
                .uri(format!("/api/stream/{item_id}?token={}", urlencoding::encode(&stream_token)))
                .header("host", "127.0.0.1:8765")
                .header("range", "bytes=0-127")
                .body(Body::empty())
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
        let chunk = axum::body::to_bytes(resp.into_body(), 1024).await.unwrap();
        assert_eq!(chunk.len(), 128);
        assert_eq!(&chunk[..], &vid_bytes[..128]);

        // 7. Unplugged external drive -> item remains visible as offline, stream returns 503
        #[cfg(windows)]
        {
            let unused = (b'D'..=b'Z').rev().find(|&b| {
                let root = format!("{}:\\", b as char);
                std::fs::metadata(&root).is_err()
            });
            if let Some(letter) = unused {
                let off_id = "offline999988887".to_string();
                let off_path = format!("{}:\\Films\\DisconnectedDrive.mp4", letter as char);
                state.catalog.write().await.push(MediaItem {
                    id: off_id.clone(),
                    file_path: off_path,
                    file_name: "DisconnectedDrive.mp4".to_string(),
                    title: "DisconnectedDrive".to_string(),
                    folder_name: "Films".to_string(),
                    folder_path: format!("{}:\\Films", letter as char),
                    size_bytes: 1024,
                    extension: "MP4".to_string(),
                    added_at: unix_now_secs(),
                    drive_label: Some(format!("Disque {}:", letter as char)),
                    volume_serial: Some(0xABCD_EF01),
                    tmdb: None,
                });
                let off_token = state.tokens.issue_stream_token(&off_id);
                let req = with_lan_peer(
                    Request::builder()
                        .uri(format!(
                            "/api/stream/{off_id}?token={}",
                            urlencoding::encode(&off_token)
                        ))
                        .header("host", "127.0.0.1:8765")
                        .body(Body::empty())
                        .unwrap(),
                );
                let resp = router.clone().oneshot(req).await.unwrap();
                assert_eq!(resp.status(), StatusCode::SERVICE_UNAVAILABLE);
                assert!(state.catalog.read().await.iter().any(|i| i.id == off_id));
                state.catalog.write().await.retain(|i| i.id != off_id);
            }
        }

        // 8. Progress on unknown ID is rejected (404)
        let req = with_lan_peer(
            Request::builder()
                .method("POST")
                .uri("/api/progress/nonexistent_id")
                .header("host", "127.0.0.1:8765")
                .header("authorization", format!("Bearer {session_token}"))
                .header("content-type", "application/json")
                .body(Body::from(r#"{"positionMs":1000,"durationMs":5000}"#))
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NOT_FOUND);

        // 9. Progress save and reset (positionMs=0 removes progress record cleanly)
        let req = with_lan_peer(
            Request::builder()
                .method("POST")
                .uri(format!("/api/progress/{item_id}"))
                .header("host", "127.0.0.1:8765")
                .header("authorization", format!("Bearer {session_token}"))
                .header("content-type", "application/json")
                .body(Body::from(r#"{"positionMs":120000,"durationMs":600000}"#))
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NO_CONTENT);
        assert!(state.progress.read().await.contains_key(&item_id));

        let req = with_lan_peer(
            Request::builder()
                .method("POST")
                .uri(format!("/api/progress/{item_id}"))
                .header("host", "127.0.0.1:8765")
                .header("authorization", format!("Bearer {session_token}"))
                .header("content-type", "application/json")
                .body(Body::from(r#"{"positionMs":0,"durationMs":600000}"#))
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NO_CONTENT);
        assert!(!state.progress.read().await.contains_key(&item_id));

        // 10. Public peer IP via ConnectInfo MUST be rejected (403, CP6)
        let mut pub_req = Request::builder()
            .uri("/api/ping")
            .header("host", "127.0.0.1:8765")
            .body(Body::empty())
            .unwrap();
        pub_req
            .extensions_mut()
            .insert(axum::extract::ConnectInfo(SocketAddr::from((
                [8, 8, 8, 8],
                54321,
            ))));
        let resp = router.clone().oneshot(pub_req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::FORBIDDEN);

        // 11. /api/ping exposes persistent serverId, hides counters before auth (`SEC-08`), and reveals them when authed
        let ping_req = with_lan_peer(
            Request::builder()
                .uri("/api/ping")
                .header("host", "127.0.0.1:8765")
                .body(Body::empty())
                .unwrap(),
        );
        let ping_resp = router.clone().oneshot(ping_req).await.unwrap();
        assert_eq!(ping_resp.status(), StatusCode::OK);
        let ping_body = axum::body::to_bytes(ping_resp.into_body(), 64 * 1024)
            .await
            .unwrap();
        let ping_json: serde_json::Value = serde_json::from_slice(&ping_body).unwrap();
        assert_eq!(
            ping_json.get("serverId").and_then(|v| v.as_str()),
            Some(state.server_id.as_str())
        );
        assert_eq!(ping_json.get("totalItems").and_then(|v| v.as_u64()), Some(0));

        let authed_ping_req = with_lan_peer(
            Request::builder()
                .uri("/api/ping")
                .header("host", "127.0.0.1:8765")
                .header("authorization", format!("Bearer {session_token}"))
                .body(Body::empty())
                .unwrap(),
        );
        let authed_ping_resp = router.clone().oneshot(authed_ping_req).await.unwrap();
        assert_eq!(authed_ping_resp.status(), StatusCode::OK);
        let authed_ping_body = axum::body::to_bytes(authed_ping_resp.into_body(), 64 * 1024)
            .await
            .unwrap();
        let authed_ping_json: serde_json::Value = serde_json::from_slice(&authed_ping_body).unwrap();
        assert_eq!(authed_ping_json.get("totalItems").and_then(|v| v.as_u64()), Some(1));

        // 12. Deleted file on an ONLINE drive -> stream returns 404 and auto-prunes the item from catalog
        std::fs::remove_file(&vid_path).unwrap();
        let req = with_lan_peer(
            Request::builder()
                .uri(format!("/api/stream/{item_id}?token={}", urlencoding::encode(&stream_token)))
                .header("host", "127.0.0.1:8765")
                .body(Body::empty())
                .unwrap(),
        );
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NOT_FOUND);
        assert!(
            !state.catalog.read().await.iter().any(|i| i.id == item_id),
            "Deleted file on online drive must be auto-pruned from catalog"
        );

        let reloaded = AppState::load_or_init(tmp_dir.clone());
        assert_eq!(reloaded.server_id, state.server_id);
        assert!(
            reloaded.tokens.verify_session_token(&session_token),
            "Persistent session token must survive Bridge restart"
        );
        reloaded.tokens.rotate_secret();
        assert!(!reloaded.tokens.verify_session_token(&session_token));

        let _ = std::fs::remove_dir_all(&tmp_dir);
    }

    #[tokio::test]
    async fn lan_library_never_relays_remote_peer_items() {
        let tmp_dir = std::env::temp_dir().join(format!("zakiev_bridge_nonrelay_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp_dir);
        std::fs::create_dir_all(&tmp_dir).unwrap();

        let state = Arc::new(AppState::load_or_init(tmp_dir.clone()));

        // Local catalog has 1 existing movie on disk
        let local_film_path = tmp_dir.join("LocalFilm.mp4");
        std::fs::write(&local_film_path, b"dummy mp4").unwrap();
        {
            let mut cat = state.catalog.write().await;
            cat.push(MediaItem {
                id: "local111122223333".to_string(),
                file_path: local_film_path.to_string_lossy().to_string(),
                file_name: "LocalFilm.mp4".to_string(),
                title: "LocalFilm".to_string(),
                folder_name: "Films".to_string(),
                folder_path: tmp_dir.to_string_lossy().to_string(),
                size_bytes: 1024,
                extension: "MP4".to_string(),
                added_at: unix_now_secs(),
                drive_label: Some("Disque C:".to_string()),
                volume_serial: crate::security::get_volume_serial_for_path(&local_film_path),
                tmdb: None,
            });
        }

        // Configure an online visible remote PC peer with a distinct video
        {
            let mut cfg = state.config.write().await;
            cfg.remote_peers.push(RemotePeerConfig {
                id: "peer9999".to_string(),
                name: "PC Salon".to_string(),
                base_url: "http://192.168.1.42:8765".to_string(),
                server_id: "remote_srv_id_9999".to_string(),
                visible: true,
                session_token_dpapi: String::new(),
                added_at: unix_now_secs(),
            });
        }
        {
            let mut rt = state.peer_runtime.write().await;
            rt.insert(
                "peer9999".to_string(),
                crate::peer_client::PeerRuntimeState {
                    online: true,
                    items: vec![PeerMediaItem {
                        id: "remote77778888".to_string(),
                        file_name: "SecretRemoteFilm.mkv".to_string(),
                        title: "SecretRemoteFilm".to_string(),
                        folder_name: "Salon".to_string(),
                        size_bytes: 2048,
                        extension: "MKV".to_string(),
                        added_at: unix_now_secs(),
                        is_available: true,
                        drive_label: Some("Disque D:".to_string()),
                        subtitles: Vec::new(),
                        tmdb: None,
                        progress: None,
                        parsed_series_title: None,
                        parsed_season: None,
                        parsed_episode: None,
                    }],
                    ..Default::default()
                },
            );
        }

        // 1. Local desktop UI DOES see the remote peer item
        let ui_payload = build_ui_state_payload(&state).await;
        let peer_items = ui_payload.get("peerItems").and_then(|v| v.as_array()).unwrap();
        assert_eq!(peer_items.len(), 1);
        assert_eq!(
            peer_items[0].get("id").and_then(|v| v.as_str()),
            Some("peer:peer9999:remote77778888")
        );

        // 2. Local LAN GET /api/library MUST NEVER relay or expose remote peer items!
        let router = build_lan_router(state.clone());
        let session_token = state.tokens.issue_session_token();
        let mut req = Request::builder()
            .uri("/api/library")
            .header("host", "127.0.0.1:8765")
            .header("authorization", format!("Bearer {session_token}"))
            .body(Body::empty())
            .unwrap();
        req.extensions_mut()
            .insert(axum::extract::ConnectInfo(SocketAddr::from((
                [127, 0, 0, 1],
                54322,
            ))));
        let resp = router.oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        let body_bytes = axum::body::to_bytes(resp.into_body(), 1024 * 1024).await.unwrap();
        let body_str = String::from_utf8(body_bytes.to_vec()).unwrap();
        assert!(body_str.contains("LocalFilm"));
        assert!(
            !body_str.contains("SecretRemoteFilm") && !body_str.contains("remote77778888"),
            "LAN /api/library must NEVER relay remote peer items!"
        );

        let _ = std::fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn deduplicate_series_playlist_prefers_active_then_available_then_local() {
        let entries = vec![
            (
                1,
                1,
                "s01e01.mkv".to_string(),
                serde_json::json!({ "id": "peer:p1:rem1", "isAvailable": true }),
            ),
            (
                1,
                1,
                "s01e01.mkv".to_string(),
                serde_json::json!({ "id": "loc1", "isAvailable": true }),
            ),
            (
                1,
                2,
                "s01e02.mkv".to_string(),
                serde_json::json!({ "id": "loc2", "isAvailable": false }),
            ),
            (
                1,
                2,
                "s01e02.mkv".to_string(),
                serde_json::json!({ "id": "peer:p1:rem2", "isAvailable": true }),
            ),
        ];
        // Playing the remote copy of S01E01 keeps it active; S01E02 picks available remote over offline local
        let dedup = deduplicate_series_playlist(entries.clone(), "peer:p1:rem1");
        assert_eq!(dedup.len(), 2);
        assert_eq!(dedup[0].get("id").and_then(|v| v.as_str()), Some("peer:p1:rem1"));
        assert_eq!(dedup[1].get("id").and_then(|v| v.as_str()), Some("peer:p1:rem2"));

        // Playing another item makes local online S01E01 beat remote online S01E01
        let dedup2 = deduplicate_series_playlist(entries, "other");
        assert_eq!(dedup2.len(), 2);
        assert_eq!(dedup2[0].get("id").and_then(|v| v.as_str()), Some("loc1"));
    }

    #[test]
    fn webview_origin_guard_blocks_lookalike_domains() {
        assert!(is_allowed_webview_url("zakiev://localhost/"));
        assert!(is_allowed_webview_url("http://zakiev.localhost/"));
        assert!(is_allowed_webview_url("http://zakiev.localhost/app.js"));
        assert!(!is_allowed_webview_url("http://zakiev.localhost.evil.com/"));
        assert!(!is_allowed_webview_url("https://evil.com/"));

        assert!(is_allowed_player_webview_url("zakiev-player://localhost/"));
        assert!(is_allowed_player_webview_url("http://zakiev-player.localhost/player.js"));
        assert!(!is_allowed_player_webview_url("http://zakiev-player.localhost.evil.com/"));
        assert!(!is_allowed_player_webview_url("zakiev://localhost/"));
    }

    #[test]
    fn auto_install_update_respects_clients_playback_and_restart_loop_guard() {
        let valid_update = UpdateCheckResult {
            has_update: true,
            current_version: "2.5.0".to_string(),
            latest_version: Some("2.5.0".to_string()),
            latest_patch_rev: Some(1),
            is_micro_patch: true,
            release_url: Some("https://github.com/exandersfr/zakiev-player/releases/tag/v2.5.0".to_string()),
            download_url: Some("https://github.com/exandersfr/zakiev-player/releases/download/v2.5.0/Zakiev.Bridge.exe".to_string()),
            checksums_url: Some("https://github.com/exandersfr/zakiev-player/releases/download/v2.5.0/SHA256SUMS.txt".to_string()),
            asset_name: Some("Zakiev.Bridge.exe".to_string()),
            release_notes: None,
            error: None,
        };
        // Startup with 0 clients & no playback -> auto-install!
        assert!(should_auto_install_update(&valid_update, 0, false, false, true));
        // Startup right after an update restart -> anti-loop guard blocks auto-install
        assert!(!should_auto_install_update(&valid_update, 0, false, true, true));
        // Manual check right after restart with 0 clients -> allowed
        assert!(should_auto_install_update(&valid_update, 0, false, true, false));
        // Connected LAN client -> must NOT auto-install (warning shown instead)
        assert!(!should_auto_install_update(&valid_update, 1, false, false, false));
        assert!(!should_auto_install_update(&valid_update, 2, false, false, true));
        // Active local playback -> must NOT auto-install
        assert!(!should_auto_install_update(&valid_update, 0, true, false, false));
        // Missing checksums or download URL -> must NOT auto-install
        let mut missing_sums = valid_update.clone();
        missing_sums.checksums_url = None;
        assert!(!should_auto_install_update(&missing_sums, 0, false, false, true));
        // No update available -> false
        let mut up_to_date = valid_update;
        up_to_date.has_update = false;
        assert!(!should_auto_install_update(&up_to_date, 0, false, false, true));
    }

    #[test]
    fn portable_downloads_dir_detection_is_strict_and_case_insensitive() {
        let dl = Path::new(r"C:\Users\Alex\Downloads");
        assert!(is_path_inside_dir_ci(
            Path::new(r"C:\Users\Alex\Downloads\Zakiev.Bridge.exe"),
            dl
        ));
        assert!(is_path_inside_dir_ci(
            Path::new(r"\\?\c:\users\alex\downloads\sub\Zakiev.Bridge.exe"),
            dl
        ));
        assert!(!is_path_inside_dir_ci(
            Path::new(r"C:\Users\Alex\DownloadsBackup\Zakiev.Bridge.exe"),
            dl
        ));
        assert!(!is_path_inside_dir_ci(
            Path::new(r"C:\Users\Alex\Desktop\Zakiev.Bridge.exe"),
            dl
        ));
    }

    #[test]
    fn removing_watched_folder_removes_matching_catalog_items_safely() {
        let mk = |id: &str, fp: &str| MediaItem {
            id: id.to_string(),
            file_path: fp.to_string(),
            ..Default::default()
        };
        let mut catalog = vec![
            mk("1", r"D:\Films\Inception.mkv"),
            mk("2", r"D:\Films\Sci-Fi\Dune.mkv"),
            mk("3", r"D:\Films 4K\Avatar.mkv"),
            mk("4", r"D:\Vidéos\Épisode 1.mkv"),
            mk("5", r"D:\Medias\Animes\Ep01.mkv"),
            mk("6", r"D:\Medias\Solo.mkv"),
            mk("7", r"E:\RootMovie.mkv"),
        ];

        // Removing D:\Films must remove 1 & 2, NEVER 3 (D:\Films 4K)!
        let removed = remove_watched_folder_from_catalog(&mut catalog, r"D:\Films\", &[]);
        assert_eq!(removed, vec!["1", "2"]);
        assert!(catalog.iter().any(|i| i.id == "3"));

        // Case + Unicode accent insensitive matching (D:\VIDÉOS vs D:\Vidéos)
        let removed_unicode = remove_watched_folder_from_catalog(&mut catalog, r"d:/VIDÉOS", &[]);
        assert_eq!(removed_unicode, vec!["4"]);

        // Nested watched folder preserved when parent folder is removed
        let remaining = vec![r"D:\Medias\Animes".to_string()];
        let removed_parent =
            remove_watched_folder_from_catalog(&mut catalog, r"D:\Medias", &remaining);
        assert_eq!(removed_parent, vec!["6"]);
        assert!(catalog.iter().any(|i| i.id == "5"));

        // Drive root folder E:\ removes E:\RootMovie.mkv without touching D:\ items
        let removed_root = remove_watched_folder_from_catalog(&mut catalog, r"E:\", &[]);
        assert_eq!(removed_root, vec!["7"]);
        let remaining_ids: Vec<&str> = catalog.iter().map(|i| i.id.as_str()).collect();
        assert_eq!(remaining_ids, vec!["3", "5"]);
    }
}

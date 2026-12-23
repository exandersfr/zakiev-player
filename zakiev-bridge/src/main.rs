#![cfg_attr(all(not(test), target_os = "windows"), windows_subsystem = "windows")]

mod i18n;
mod lan_server;
mod models;
mod mpv_engine;
mod security;
mod tmdb;
mod updater;

use crate::lan_server::{build_lan_router, run_udp_discovery_responder, AppState};
use crate::models::{
    data_dir, default_compiled_tmdb_key, extract_drive_label, find_sibling_subtitles,
    is_video_extension, normalize_preferred_audio_lang, stable_id_for_path, LocalUiMediaItem,
    MediaItem, ProgressRecord, SubtitleDirIndex, UpdateCheckResult, BRIDGE_PATCH_REV,
    BRIDGE_VERSION, OFFICIAL_GITHUB_REPO,
};
use crate::mpv_engine::{
    download_and_install_engine, find_installed_engine_dll, get_engine_status, MpvPlayer,
    PlayerCallbackEvent,
};
use crate::security::{
    dpapi_protect_base64, generate_random_pin_6, hash_pin_argon2, is_reparse_point_from_meta,
    is_reparse_point_or_symlink, is_safe_video_file_cached, open_external_https_url, unix_now_secs,
    validate_safe_local_path,
};
use crate::tmdb::{
    extract_ancestor_folders, fetch_movie_by_id, fetch_tmdb_auto_cached, fetch_tv_by_id,
    fetch_tv_by_id_cached, parse_media_query_with_ancestors, search_tmdb_multi, strip_extension,
    TmdbBatchCache,
};
use crate::updater::{check_github_update, cleanup_old_binary_if_present, download_and_apply_update};
use serde::Deserialize;
use std::collections::{HashMap, HashSet};
use std::net::{SocketAddr, UdpSocket};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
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
    item_id: String,
    video_path: String,
    start_secs: Option<f64>,
    external_subtitles: Vec<String>,
    preferred_audio_lang: String,
    media_payload_json: String,
}

#[derive(Debug)]
enum UiEvent {
    PushJson(String),
    PushPlayerJson(String),
    OpenPlayback(PlaybackOpenRequest),
    ClosePlayback,
    PlayerCmd(PlayerIpcCommand),
    SyncPlayerGeometry,
    TrayRestore,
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
    RemoveItem { id: String },
    MarkWatched { id: String },
    ResetProgress { id: String },
    RegeneratePin,
    SaveSettings {
        #[serde(rename = "serverName", default)]
        server_name: String,
        #[serde(rename = "newPin", default)]
        new_pin: String,
        #[serde(rename = "newTmdb", default)]
        new_tmdb: String,
        #[serde(rename = "preferredAudioLang", default)]
        preferred_audio_lang: Option<String>,
        #[serde(rename = "uiLanguage", default)]
        ui_language: Option<String>,
        #[serde(rename = "autoPlayNextEpisode", default)]
        auto_play_next_episode: Option<bool>,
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
    SkipIntro,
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

#[cfg(target_os = "windows")]
mod win_video_host {
    use std::ptr;
    use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, RECT, WPARAM};
    use windows_sys::Win32::Graphics::Gdi::{ClientToScreen, GetStockObject, BLACK_BRUSH, HBRUSH};
    use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        CreateWindowExW, DefWindowProcW, DestroyWindow, GetClientRect, RegisterClassW, SetWindowPos,
        ShowWindow, SWP_NOACTIVATE, SWP_NOZORDER, SWP_SHOWWINDOW, SW_HIDE, WNDCLASSW, WS_CHILD,
        WS_CLIPCHILDREN, WS_CLIPSIBLINGS,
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
            if !active || is_minimized {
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

    static TRAY_PROXY: OnceLock<EventLoopProxy<UiEvent>> = OnceLock::new();
    static TASKBAR_CREATED_MSG: AtomicU32 = AtomicU32::new(0);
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
                format!("title:{}", m.title.trim().to_ascii_lowercase())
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
        return Some((
            format!("title:{}", parsed.clean_title.trim().to_ascii_lowercase()),
            parsed.season,
            parsed.episode,
        ));
    }
    None
}

async fn prepare_playback_request(
    state: &AppState,
    item_id: &str,
    start_from_beginning: bool,
) -> Result<PlaybackOpenRequest, String> {
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();
    let (preferred_audio_lang, auto_play_next_episode) = {
        let cfg = state.config.read().await;
        (cfg.preferred_audio_lang.clone(), cfg.auto_play_next_episode)
    };
    let ts_cache = state.ts_magic_cache.clone();
    let target_id = item_id.to_string();

    tokio::task::spawn_blocking(move || {
        let Some(target) = items.iter().find(|i| i.id == target_id).cloned() else {
            return Err(i18n::pick(
                "Média introuvable dans le catalogue.",
                "Media not found in library.",
            )
            .to_string());
        };
        let target_path = Path::new(&target.file_path);
        let mut ancestor_cache: HashMap<PathBuf, bool> = HashMap::new();
        if !is_safe_video_file_cached(
            target_path,
            &target.extension,
            Some(&mut ancestor_cache),
            Some((&target.id, &ts_cache)),
        ) {
            let drive = target
                .drive_label
                .as_deref()
                .map(|d| format!(" ({d})"))
                .unwrap_or_default();
            return Err(if i18n::is_fr() {
                format!("Ce fichier est actuellement hors ligne{drive}. Rebranche le disque puis réessaie.")
            } else {
                format!("This file is currently offline{drive}. Reconnect the drive and try again.")
            });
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
                    && (rec.duration_ms == 0 || rec.position_ms * 100 < rec.duration_ms * 94)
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

        let playlist_json: Vec<serde_json::Value> =
            playlist_entries.into_iter().map(|e| e.3).collect();

        let payload = serde_json::json!({
            "type": "media",
            "lang": i18n::code(),
            "media": {
                "id": target.id,
                "title": display_title,
                "subtitle": display_subtitle,
                "isSeries": target_series.is_some(),
                "autoPlayNextEpisode": auto_play_next_episode,
                "tmdb": target.tmdb,
                "playlist": playlist_json,
            }
        });
        let payload_json = serde_json::to_string(&payload).map_err(|_| {
            i18n::pick(
                "Erreur de sérialisation des métadonnées lecteur.",
                "Failed to serialize player metadata.",
            )
            .to_string()
        })?;

        Ok(PlaybackOpenRequest {
            item_id: target.id,
            video_path: target.file_path,
            start_secs,
            external_subtitles: ext_subs,
            preferred_audio_lang,
            media_payload_json: payload_json,
        })
    })
    .await
    .map_err(|_| {
        i18n::pick(
            "Erreur interne lors de la préparation de la lecture.",
            "Internal error while preparing playback.",
        )
        .to_string()
    })?
}

fn detect_local_lan_ips(port: u16) -> Vec<String> {
    let mut urls = Vec::new();
    if let Ok(sock) = UdpSocket::bind("0.0.0.0:0") {
        if sock.connect("8.8.8.8:80").is_ok() {
            if let Ok(addr) = sock.local_addr() {
                if !addr.ip().is_loopback() {
                    urls.push(format!("http://{}:{port}", addr.ip()));
                }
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
        ui_language,
        auto_play_next_episode,
        minimize_to_tray,
        launch_at_startup,
    ) = {
        let cfg = state.config.read().await;
        (
            cfg.server_name.clone(),
            normalize_preferred_audio_lang(&cfg.preferred_audio_lang).to_string(),
            i18n::normalize_ui_language(&cfg.ui_language).to_string(),
            cfg.auto_play_next_episode,
            cfg.minimize_to_tray,
            cfg.launch_at_startup,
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
                }
            })
            .collect::<Vec<_>>();
        (out, total_count, online_count)
    })
    .await
    .unwrap_or_else(|_| (Vec::new(), 0, 0));

    *state.cached_stats.write().await = (total_count, online_count);

    serde_json::json!({
        "type": "state",
        "lang": i18n::code(),
        "serverName": server_name,
        "version": BRIDGE_VERSION,
        "patchRev": BRIDGE_PATCH_REV,
        "port": state.port,
        "lanOnline": state.lan_server_online.load(Ordering::Acquire),
        "lanUrls": detect_local_lan_ips(state.port),
        "pin": display_pin,
        "hasBuiltInTmdb": !default_compiled_tmdb_key().is_empty(),
        "hasCustomTmdb": has_custom_tmdb,
        "preferredAudioLang": preferred_audio_lang,
        "uiLanguage": ui_language,
        "autoPlayNextEpisode": auto_play_next_episode,
        "minimizeToTray": minimize_to_tray,
        "launchAtStartup": launch_at_startup,
        "officialRepo": OFFICIAL_GITHUB_REPO,
        "items": ui_items,
    })
}

fn collect_safe_videos_recursive(
    dir: &Path,
    depth: usize,
    ancestor_cache: &mut HashMap<PathBuf, bool>,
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
        if is_reparse_point_from_meta(&meta) {
            continue;
        }
        if meta.is_dir() {
            collect_safe_videos_recursive(&p, depth + 1, ancestor_cache, out);
        } else if meta.is_file() {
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
) -> bool {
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
            if is_reparse_point_from_meta(&meta) {
                continue;
            }
            if meta.is_dir() {
                folders.push(p.to_string_lossy().to_string());
                collect_safe_videos_recursive(&p, 0, &mut ancestor_cache, &mut videos);
            } else if meta.is_file() {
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

    if !folder_paths.is_empty() {
        let mut cfg = state.config.write().await;
        for f in folder_paths {
            if !cfg.watched_folders.iter().any(|w| w.eq_ignore_ascii_case(&f)) {
                cfg.watched_folders.push(f);
            }
        }
        drop(cfg);
        state.save_config().await;
    }

    let mut added_count = 0usize;
    let mut newly_added_ids: Vec<(String, String, String, Option<String>)> = Vec::new();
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
                tmdb: None,
            });
            newly_added_ids.push((id, file_name, folder_name, grandparent_opt));
            added_count += 1;
        }
    }

    if added_count > 0 {
        state.save_catalog().await;
        push_event(
            &proxy,
            serde_json::json!({
                "type": "toast",
                "message": if i18n::is_fr() {
                    format!("{added_count} vidéo(s) liée(s) sans copie. Recherche TMDB en cours...")
                } else {
                    format!("{added_count} video(s) linked without copying. Fetching TMDB metadata...")
                }
            }),
        );
        push_event(&proxy, build_ui_state_payload(&state).await);

        let api_key = state.effective_tmdb_key().await;
        if !api_key.is_empty()
            && state
                .tmdb_refresh_running
                .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
                .is_ok()
        {
            let st_bg = state.clone();
            let px_bg = proxy.clone();
            tokio::spawn(async move {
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
                    st_bg.save_catalog().await;
                    push_event(&px_bg, build_ui_state_payload(&st_bg).await);
                }
                st_bg.tmdb_refresh_running.store(false, Ordering::SeqCst);
            });
        }
        true
    } else {
        if !silent_if_empty {
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick(
                        "Aucune nouvelle vidéo compatible trouvée (fichiers déjà liés ou non vidéo).",
                        "No new compatible videos found (already linked or unsupported files)."
                    )
                }),
            );
        }
        false
    }
}

async fn handle_ipc_command(
    cmd: IpcCommand,
    state: Arc<AppState>,
    proxy: EventLoopProxy<UiEvent>,
    latest_update: Arc<tokio::sync::RwLock<Option<UpdateCheckResult>>>,
    engine_install_running: Arc<AtomicBool>,
    minimize_to_tray_flag: Arc<AtomicBool>,
) {
    match cmd {
        IpcCommand::Init => {
            push_event(&proxy, build_ui_state_payload(&state).await);
            push_event(
                &proxy,
                serde_json::json!({ "type": "engine_status", "status": get_engine_status() }),
            );
            let info = check_github_update().await;
            *latest_update.write().await = Some(info.clone());
            if info.has_update {
                push_event(&proxy, serde_json::json!({ "type": "update_info", "info": info }));
            }
        }
        IpcCommand::PickFiles => {
            let picked = tokio::task::spawn_blocking(|| {
                rfd::FileDialog::new()
                    .set_title(i18n::pick(
                        "Sélectionner des vidéos — Zakiev Bridge",
                        "Select videos — Zakiev Bridge",
                    ))
                    .add_filter(
                        i18n::pick("Vidéos", "Videos"),
                        &["mp4", "mkv", "m4v", "webm", "avi", "mov", "ts", "m2ts", "flv", "wmv", "mpg", "mpeg"],
                    )
                    .pick_files()
                    .unwrap_or_default()
            })
            .await
            .unwrap_or_default();
            if !picked.is_empty() {
                import_paths(state, proxy, picked, false).await;
            }
        }
        IpcCommand::PickFolder => {
            let picked = tokio::task::spawn_blocking(|| {
                rfd::FileDialog::new()
                    .set_title(i18n::pick(
                        "Sélectionner un dossier de films ou séries — Zakiev Bridge",
                        "Select a movies or series folder — Zakiev Bridge",
                    ))
                    .pick_folder()
            })
            .await
            .ok()
            .flatten();
            if let Some(dir) = picked {
                import_paths(state, proxy, vec![dir], false).await;
            }
        }
        IpcCommand::Rescan => {
            let folders: Vec<PathBuf> = state
                .config
                .read()
                .await
                .watched_folders
                .iter()
                .map(PathBuf::from)
                .collect();
            let already_pushed = if !folders.is_empty() {
                import_paths(state.clone(), proxy.clone(), folders, true).await
            } else {
                false
            };
            if !already_pushed {
                push_event(&proxy, build_ui_state_payload(&state).await);
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": i18n::pick(
                        "Bibliothèque et disques externes actualisés.",
                        "Library and external drives refreshed."
                    )
                }),
            );
        }
        IpcCommand::RemoveItem { id } => {
            let removed = {
                let mut cat = state.catalog.write().await;
                let before = cat.len();
                cat.retain(|i| i.id != id);
                cat.len() < before
            };
            if removed {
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
                state.save_catalog().await;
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
            // Compute Argon2id + DPAPI off the config write lock
            let pin_for_task = generate_random_pin_6();
            let computed = tokio::task::spawn_blocking(move || {
                let hash = hash_pin_argon2(&pin_for_task)?;
                let dpapi = dpapi_protect_base64(&pin_for_task)?;
                Ok::<(String, String, String), String>((pin_for_task, hash, dpapi))
            })
            .await;
            if let Ok(Ok((raw_pin, pin_hash, pin_dpapi))) = computed {
                {
                    let mut cfg = state.config.write().await;
                    cfg.pin_hash = pin_hash;
                    cfg.pin_dpapi = pin_dpapi;
                }
                *state.cached_display_pin.write().await = raw_pin;
                state.save_config().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick("Nouveau code PIN généré !", "New PIN generated!")
                    }),
                );
            }
        }
        IpcCommand::SaveSettings {
            server_name,
            new_pin,
            new_tmdb,
            preferred_audio_lang,
            ui_language,
            auto_play_next_episode,
            minimize_to_tray,
            launch_at_startup,
        } => {
            let pin_trim = new_pin.trim().to_string();
            let tmdb_trim = new_tmdb.trim().to_string();

            // Validate & compute heavy Argon2id / DPAPI operations BEFORE taking any write lock
            let prepared = tokio::task::spawn_blocking(move || {
                let pin_update = if !pin_trim.is_empty() {
                    if pin_trim.len() < 4 || pin_trim.len() > 32 {
                        return Err(i18n::pick6(
                            "Le code PIN doit contenir entre 4 et 32 caractères.",
                            "PIN must be between 4 and 32 characters.",
                            "El código PIN debe tener entre 4 y 32 caracteres.",
                            "O código PIN deve ter entre 4 e 32 caracteres.",
                            "Der PIN-Code muss zwischen 4 und 32 Zeichen lang sein.",
                            "Il codice PIN deve avere tra 4 e 32 caratteri.",
                        )
                        .to_string());
                    }
                    let hash = hash_pin_argon2(&pin_trim)?;
                    let dpapi = dpapi_protect_base64(&pin_trim)?;
                    Some((pin_trim, hash, dpapi))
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

                    let (effective_auto_next, lang_updated) = {
                        let mut cfg = state.config.write().await;
                        let clean_name: String = server_name.trim().chars().take(48).collect();
                        if !clean_name.is_empty() {
                            cfg.server_name = clean_name;
                        }
                        if let Some((_, ref hash, ref dpapi)) = pin_update {
                            cfg.pin_hash = hash.clone();
                            cfg.pin_dpapi = dpapi.clone();
                        }
                        if let Some((_, ref dpapi)) = tmdb_update {
                            cfg.tmdb_api_key_dpapi = dpapi.clone();
                        }
                        if let Some(ref lang_raw) = preferred_audio_lang {
                            cfg.preferred_audio_lang =
                                normalize_preferred_audio_lang(lang_raw).to_string();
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
                    if let Some((raw_pin, _, _)) = pin_update {
                        *state.cached_display_pin.write().await = raw_pin;
                    }
                    if let Some((raw_tmdb, _)) = tmdb_update {
                        *state.cached_custom_tmdb_key.write().await = raw_tmdb;
                    }
                    state.save_config().await;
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
                            "message": i18n::pick(
                                "Erreur lors de l'enregistrement des paramètres.",
                                "Failed to save settings."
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
                state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick("Fiche TMDB mise à jour !", "TMDB entry updated!")
                    }),
                );
            } else {
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick(
                            "Impossible de récupérer cette fiche TMDB.",
                            "Unable to fetch this TMDB entry."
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
                        "message": i18n::pick(
                            "Configure une clé TMDB dans Paramètres.",
                            "Configure a TMDB API key in Settings."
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
                    "message": if i18n::is_fr() {
                        format!("Mise à jour TMDB de {} épisode(s)...", targets.len())
                    } else {
                        format!("Updating TMDB metadata for {} episode(s)...", targets.len())
                    }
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
                state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": if i18n::is_fr() {
                        format!("Série mise à jour ({updated_count} épisode(s)).")
                    } else {
                        format!("Series updated ({updated_count} episode(s)).")
                    }
                }),
            );
        }
        IpcCommand::RefreshMissingTmdb | IpcCommand::RefreshAllTmdb => {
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
                        "message": i18n::pick(
                            "Recherche TMDB déjà en cours...",
                            "TMDB scan already in progress..."
                        )
                    }),
                );
                return;
            }
            let api_key = state.effective_tmdb_key().await;
            if api_key.is_empty() {
                state.tmdb_refresh_running.store(false, Ordering::SeqCst);
                push_event(
                    &proxy,
                    serde_json::json!({
                        "type": "toast",
                        "message": i18n::pick(
                            "Configure une clé TMDB dans Paramètres.",
                            "Configure a TMDB API key in Settings."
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
                        "message": i18n::pick(
                            "Tous tes médias ont déjà leur fiche TMDB !",
                            "All your media already have TMDB metadata!"
                        )
                    }),
                );
                return;
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": if i18n::is_fr() {
                        format!(
                            "{} TMDB pour {} média(s)...",
                            if force_all { "Ré-analyse" } else { "Recherche" },
                            targets.len()
                        )
                    } else {
                        format!(
                            "{} TMDB metadata for {} item(s)...",
                            if force_all { "Re-scanning" } else { "Fetching" },
                            targets.len()
                        )
                    }
                }),
            );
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
                state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
            }
            state.tmdb_refresh_running.store(false, Ordering::SeqCst);
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": if i18n::is_fr() {
                        format!("{updated_count} fiche(s) TMDB mise(s) à jour.")
                    } else {
                        format!("{updated_count} TMDB entry(ies) updated.")
                    }
                }),
            );
        }
        IpcCommand::CheckUpdate => {
            let info = check_github_update().await;
            *latest_update.write().await = Some(info.clone());
            push_event(&proxy, serde_json::json!({ "type": "update_info", "info": info }));
        }
        IpcCommand::InstallUpdate => {
            if state
                .update_install_running
                .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
                .is_err()
            {
                return;
            }
            let info_opt = latest_update.read().await.clone();
            let info = match info_opt {
                Some(i) => i,
                None => check_github_update().await,
            };
            let px_progress = proxy.clone();
            match download_and_apply_update(&info, |pct, label| {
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
                        &proxy,
                        serde_json::json!({ "type": "update_error", "message": msg }),
                    );
                }
            }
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
                Ok(_dll_path) => {
                    push_event(
                        &proxy,
                        serde_json::json!({
                            "type": "engine_installed",
                            "status": get_engine_status(),
                        }),
                    );
                    if let Some(item_id) = pending_item_id.filter(|s| !s.is_empty()) {
                        match prepare_playback_request(&state, &item_id, false).await {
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
            if find_installed_engine_dll().is_none() {
                let title = state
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
                    .unwrap_or_else(|| i18n::pick("cette vidéo", "this video").to_string());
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
            match prepare_playback_request(&state, &id, start_from_beginning).await {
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
        IpcCommand::QuitApp => {
            let _ = proxy.send_event(UiEvent::TrayQuit);
        }
    }
}

fn main() {
    cleanup_old_binary_if_present();

    let state = Arc::new(AppState::load_or_init(data_dir()));
    let (init_ui_lang, init_min_to_tray, init_launch_startup) = {
        let cfg = state.config.blocking_read();
        (
            cfg.ui_language.clone(),
            cfg.minimize_to_tray,
            cfg.launch_at_startup,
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
                    st_flush.save_progress(false).await;
                }
            }
        });
    }

    let window = WindowBuilder::new()
        .with_title("Zakiev Bridge")
        .with_inner_size(LogicalSize::new(1040.0, 740.0))
        .with_min_inner_size(LogicalSize::new(760.0, 540.0))
        .with_visible(!start_minimized)
        .build(&event_loop)
        .expect("Failed to create Zakiev Bridge window");

    let mut tray_icon = win_tray::TrayIcon::new(proxy.clone());

    #[cfg(target_os = "windows")]
    let main_hwnd: isize = window.hwnd();
    #[cfg(not(target_os = "windows"))]
    let main_hwnd: isize = 0;

    let video_hwnd = win_video_host::create_video_host_hwnd(main_hwnd);

    #[cfg(target_os = "windows")]
    let overlay_window = WindowBuilder::new()
        .with_title("Zakiev Player")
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
        .with_title("Zakiev Player")
        .with_decorations(false)
        .with_transparent(true)
        .with_visible(false)
        .build(&event_loop)
        .expect("Failed to create Zakiev Player overlay window");

    #[cfg(target_os = "windows")]
    let overlay_hwnd: isize = overlay_window.hwnd();
    #[cfg(not(target_os = "windows"))]
    let overlay_hwnd: isize = 0;

    let main_window_id = window.id();

    let rt_ipc = rt.clone();
    let st_ipc = state.clone();
    let px_ipc = proxy.clone();
    let upd_ipc = latest_update.clone();
    let eng_ipc = Arc::new(AtomicBool::new(false));
    let tray_flag_ipc = minimize_to_tray_flag.clone();
    let tray_flag_close = minimize_to_tray_flag.clone();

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
                        "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https://image.tmdb.org data:; frame-ancestors 'none';",
                    )
                    .body(UI_HTML.as_bytes().to_vec().into())
                    .unwrap()
            }
        })
        .with_navigation_handler(|url| is_allowed_webview_url(&url))
        .with_devtools(cfg!(debug_assertions))
        .with_ipc_handler(move |msg| {
            let origin_uri = msg.uri().to_string();
            if !is_allowed_webview_url(&origin_uri) {
                return;
            }
            let body = msg.body();
            if let Ok(cmd) = serde_json::from_str::<IpcCommand>(body) {
                let st = st_ipc.clone();
                let px = px_ipc.clone();
                let upd = upd_ipc.clone();
                let eng = eng_ipc.clone();
                let tray_f = tray_flag_ipc.clone();
                rt_ipc.spawn(async move {
                    handle_ipc_command(cmd, st, px, upd, eng, tray_f).await;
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
                            import_paths(st, px, paths, false).await;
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
                        "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https://image.tmdb.org data:; frame-ancestors 'none';",
                    )
                    .body(PLAYER_HTML.as_bytes().to_vec().into())
                    .unwrap()
            }
        })
        .with_navigation_handler(|url| is_allowed_player_webview_url(&url))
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
                    if tray_flag_close.load(Ordering::Acquire) {
                        window.set_visible(false);
                        tray_icon.notify_minimized_once();
                        return;
                    }
                    tray_icon.destroy();
                    if let Some(p) = mpv_player.take() {
                        p.stop();
                        drop(p);
                    }
                    win_video_host::destroy_hwnd(video_hwnd);
                    if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                        rt_exit.block_on(st_exit.save_progress(true));
                    }
                    *control_flow = ControlFlow::Exit;
                }
            }
            Event::UserEvent(UiEvent::TrayRestore) => {
                window.set_visible(true);
                if window.is_minimized() {
                    window.set_minimized(false);
                }
                window.set_focus();
                win_tray::bring_to_front(main_hwnd);
                if player_active {
                    win_video_host::sync_video_and_overlay(
                        main_hwnd,
                        video_hwnd,
                        overlay_hwnd,
                        true,
                        false,
                    );
                }
            }
            Event::UserEvent(UiEvent::TrayQuit) => {
                tray_icon.destroy();
                if let Some(p) = mpv_player.take() {
                    p.stop();
                    drop(p);
                }
                win_video_host::destroy_hwnd(video_hwnd);
                if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                    rt_exit.block_on(st_exit.save_progress(true));
                }
                *control_flow = ControlFlow::Exit;
            }
            Event::WindowEvent {
                window_id,
                event: WindowEvent::Moved(_) | WindowEvent::Resized(_) | WindowEvent::Focused(true),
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
                let Some(dll_path) = find_installed_engine_dll() else {
                    push_event(
                        &px_player,
                        serde_json::json!({
                            "type": "toast",
                            "message": i18n::pick(
                                "Moteur vidéo libmpv introuvable. Réessaie l'installation.",
                                "libmpv video engine not found. Please retry installation."
                            )
                        }),
                    );
                    return;
                };

                // Hide library WebView, remove Windows titlebar (cinema mode: hides Windows close X),
                // and expose dedicated Win32 child video host HWND.
                let _ = webview.set_visible(false);
                if !player_active {
                    window.set_decorations(false);
                }
                player_active = true;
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
                        PlayerCallbackEvent::ProgressTick {
                            position_ms,
                            duration_ms,
                            force_save,
                        } => {
                            let active_id = playing_id_cb
                                .lock()
                                .ok()
                                .and_then(|g| g.clone());
                            if let Some(item_id) = active_id {
                                let st_w = st_cb.clone();
                                rt_cb.spawn(async move {
                                    let rec = ProgressRecord {
                                        position_ms,
                                        duration_ms,
                                        updated_at: unix_now_secs(),
                                    };
                                    {
                                        let mut map = st_w.progress.write().await;
                                        map.insert(item_id.clone(), rec.clone());
                                    }
                                    if let Ok(mut pending) = st_w.progress_pending_ui.lock() {
                                        pending.insert(item_id, rec);
                                    }
                                    st_w.progress_ui_notify.notify_one();
                                    st_w.progress_dirty.store(true, Ordering::Release);
                                    if force_save
                                        || (duration_ms > 0
                                            && position_ms.saturating_mul(100)
                                                >= duration_ms.saturating_mul(95))
                                    {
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
                                serde_json::json!({ "type": "toast", "message": err }),
                            );
                            return;
                        }
                    }
                }

                if let Ok(mut g) = current_playing_id.lock() {
                    *g = Some(req.item_id.clone());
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
                        &req.video_path,
                        req.start_secs,
                        req.external_subtitles,
                        &req.preferred_audio_lang,
                    ) {
                        push_player_event(
                            &px_player,
                            serde_json::json!({ "type": "error", "message": err }),
                        );
                    }
                }

                overlay_window.set_focus();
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
                if !player_active {
                    return;
                }
                if let Some(ref player) = mpv_player {
                    let snap = player.current_snapshot();
                    let active_id = current_playing_id.lock().ok().and_then(|mut g| g.take());
                    if let Some(item_id) = active_id {
                        if snap.duration_secs > 1.0 {
                            let rec = ProgressRecord {
                                position_ms: (snap.position_secs.max(0.0) * 1000.0) as u64,
                                duration_ms: (snap.duration_secs.max(0.0) * 1000.0) as u64,
                                updated_at: unix_now_secs(),
                            };
                            let st_w = st_player.clone();
                            rt_player.spawn(async move {
                                {
                                    let mut map = st_w.progress.write().await;
                                    map.insert(item_id.clone(), rec.clone());
                                }
                                if let Ok(mut pending) = st_w.progress_pending_ui.lock() {
                                    pending.insert(item_id, rec);
                                }
                                st_w.progress_ui_notify.notify_one();
                                st_w.progress_dirty.store(true, Ordering::Release);
                                st_w.progress_flush_notify.notify_one();
                            });
                        }
                    }
                    player.stop();
                }

                player_active = false;
                last_media_json = None;
                push_player_event(&px_player, serde_json::json!({ "type": "reset" }));

                if window.fullscreen().is_some() {
                    window.set_fullscreen(None);
                }
                window.set_decorations(true);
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
                    if let Some(ref p) = mpv_player {
                        let picked = rfd::FileDialog::new()
                            .set_title(i18n::pick(
                                "Charger un fichier de sous-titres — Zakiev Bridge",
                                "Load subtitle file — Zakiev Bridge",
                            ))
                            .add_filter(
                                i18n::pick("Sous-titres", "Subtitles"),
                                &["srt", "ass", "ssa", "vtt", "sub"],
                            )
                            .pick_file();
                        if let Some(path) = picked {
                            if validate_safe_local_path(&path).is_ok() {
                                let _ = p.add_external_subtitle(&path.to_string_lossy());
                            }
                        }
                    }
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
                PlayerIpcCommand::SkipIntro => {
                    if let Some(ref p) = mpv_player {
                        let _ = p.skip_intro();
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
                        st_an.save_config().await;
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
                    let next_fs = window.fullscreen().is_none();
                    window.set_fullscreen(if next_fs {
                        Some(Fullscreen::Borderless(None))
                    } else {
                        None
                    });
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
                        tokio::time::sleep(Duration::from_millis(70)).await;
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
                    let st_sw = st_player.clone();
                    let px_sw = px_player.clone();
                    rt_player.spawn(async move {
                        match prepare_playback_request(&st_sw, &id, false).await {
                            Ok(req) => {
                                let _ = px_sw.send_event(UiEvent::OpenPlayback(req));
                            }
                            Err(msg) => {
                                push_player_event(
                                    &px_sw,
                                    serde_json::json!({ "type": "error", "message": msg }),
                                );
                            }
                        }
                    });
                }
                PlayerIpcCommand::ClosePlayer => {
                    let _ = px_player.send_event(UiEvent::ClosePlayback);
                }
            },
            Event::UserEvent(UiEvent::ExitAfterUpdate) => {
                // Immediately release LAN HTTP/UDP sockets so the freshly spawned Bridge binds right away
                http_task.abort();
                udp_task.abort();
                tray_icon.destroy();
                if let Some(p) = mpv_player.take() {
                    p.stop();
                    drop(p);
                }
                win_video_host::destroy_hwnd(video_hwnd);
                if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                    rt_exit.block_on(st_exit.save_progress(true));
                }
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
                tmdb: None,
            });
        }

        let router = build_lan_router(state.clone());

        // 1. Admin routes MUST NOT exist on LAN (404)
        for forbidden in ["/", "/api/config", "/api/import/paths", "/api/update/check"] {
            let req = Request::builder()
                .uri(forbidden)
                .header("host", "127.0.0.1:8765")
                .body(Body::empty())
                .unwrap();
            let resp = router.clone().oneshot(req).await.unwrap();
            assert_eq!(resp.status(), StatusCode::NOT_FOUND, "Route {forbidden} must not exist");
        }

        // 2. DNS rebinding Host header MUST be blocked (403)
        let req = Request::builder()
            .uri("/api/ping")
            .header("host", "evil.attacker.com:8765")
            .body(Body::empty())
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::FORBIDDEN);

        // 3. Unauthenticated /api/library MUST be rejected (401)
        let req = Request::builder()
            .uri("/api/library")
            .header("host", "127.0.0.1:8765")
            .body(Body::empty())
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::UNAUTHORIZED);

        // 4. Issue session token directly and verify library hides filePath & folderPath
        let session_token = state.tokens.issue_session_token();
        let req = Request::builder()
            .uri("/api/library")
            .header("host", "127.0.0.1:8765")
            .header("authorization", format!("Bearer {session_token}"))
            .body(Body::empty())
            .unwrap();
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
        let req = Request::builder()
            .uri(format!("/api/stream/{item_id}?token={}", urlencoding::encode(&stream_token)))
            .header("host", "127.0.0.1:8765")
            .header("range", "bytes=-0")
            .body(Body::empty())
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::RANGE_NOT_SATISFIABLE);

        // 6. Valid HTTP 206 partial content stream with ephemeral stream token
        let req = Request::builder()
            .uri(format!("/api/stream/{item_id}?token={}", urlencoding::encode(&stream_token)))
            .header("host", "127.0.0.1:8765")
            .header("range", "bytes=0-127")
            .body(Body::empty())
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
        let chunk = axum::body::to_bytes(resp.into_body(), 1024).await.unwrap();
        assert_eq!(chunk.len(), 128);
        assert_eq!(&chunk[..], &vid_bytes[..128]);

        // 7. Unplugged external drive -> item remains visible as offline, stream returns 503
        std::fs::remove_file(&vid_path).unwrap();
        let req = Request::builder()
            .uri(format!("/api/stream/{item_id}?token={}", urlencoding::encode(&stream_token)))
            .header("host", "127.0.0.1:8765")
            .body(Body::empty())
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::SERVICE_UNAVAILABLE);

        // 8. Progress on unknown ID is rejected (404)
        let req = Request::builder()
            .method("POST")
            .uri("/api/progress/nonexistent_id")
            .header("host", "127.0.0.1:8765")
            .header("authorization", format!("Bearer {session_token}"))
            .header("content-type", "application/json")
            .body(Body::from(r#"{"positionMs":1000,"durationMs":5000}"#))
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NOT_FOUND);

        // 9. Progress save and reset (positionMs=0 removes progress record cleanly)
        let req = Request::builder()
            .method("POST")
            .uri(format!("/api/progress/{item_id}"))
            .header("host", "127.0.0.1:8765")
            .header("authorization", format!("Bearer {session_token}"))
            .header("content-type", "application/json")
            .body(Body::from(r#"{"positionMs":120000,"durationMs":600000}"#))
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NO_CONTENT);
        assert!(state.progress.read().await.contains_key(&item_id));

        let req = Request::builder()
            .method("POST")
            .uri(format!("/api/progress/{item_id}"))
            .header("host", "127.0.0.1:8765")
            .header("authorization", format!("Bearer {session_token}"))
            .header("content-type", "application/json")
            .body(Body::from(r#"{"positionMs":0,"durationMs":600000}"#))
            .unwrap();
        let resp = router.clone().oneshot(req).await.unwrap();
        assert_eq!(resp.status(), StatusCode::NO_CONTENT);
        assert!(!state.progress.read().await.contains_key(&item_id));

        let _ = std::fs::remove_dir_all(&tmp_dir);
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
}

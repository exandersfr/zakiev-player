#![cfg_attr(all(not(test), target_os = "windows"), windows_subsystem = "windows")]

mod lan_server;
mod models;
mod security;
mod tmdb;
mod updater;

use crate::lan_server::{build_lan_router, run_udp_discovery_responder, AppState};
use crate::models::{
    data_dir, default_compiled_tmdb_key, extract_drive_label, find_sibling_subtitles,
    is_video_extension, stable_id_for_path, LocalUiMediaItem, MediaItem, UpdateCheckResult,
    BRIDGE_VERSION, OFFICIAL_GITHUB_REPO,
};
use crate::security::{
    generate_random_pin_6, is_reparse_point_or_symlink, is_safe_video_file,
    open_external_https_url, unix_now_secs, validate_safe_local_path,
};
use crate::tmdb::{fetch_movie_by_id, fetch_tmdb_auto, fetch_tv_by_id, search_tmdb_multi, strip_extension};
use crate::updater::{check_github_update, cleanup_old_binary_if_present, download_and_apply_update};
use serde::Deserialize;
use std::net::{SocketAddr, UdpSocket};
use std::path::{Path, PathBuf};
use std::sync::atomic::Ordering;
use std::sync::Arc;
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy},
    window::WindowBuilder,
};
use wry::{http::Response as WryResponse, DragDropEvent, WebViewBuilder};

const UI_HTML: &str = include_str!("ui.html");
const APP_JS: &str = include_str!("app.js");

const MAX_SCAN_DEPTH: usize = 16;
const MAX_IMPORT_FILES: usize = 2000;

#[derive(Debug)]
enum UiEvent {
    PushJson(String),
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
    RegeneratePin,
    SaveSettings {
        #[serde(rename = "serverName", default)]
        server_name: String,
        #[serde(rename = "newPin", default)]
        new_pin: String,
        #[serde(rename = "newTmdb", default)]
        new_tmdb: String,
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
    RefreshMissingTmdb,
    CheckUpdate,
    InstallUpdate,
    OpenExternalUrl { url: String },
}

fn push_event(proxy: &EventLoopProxy<UiEvent>, value: serde_json::Value) {
    if let Ok(json_str) = serde_json::to_string(&value) {
        let _ = proxy.send_event(UiEvent::PushJson(json_str));
    }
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
    let cfg = state.config.read().await.clone();
    let items = state.catalog.read().await.clone();
    let progress = state.progress.read().await.clone();

    let ui_items = tokio::task::spawn_blocking(move || {
        items
            .into_iter()
            .map(|item| {
                let p = Path::new(&item.file_path);
                let is_available = is_safe_video_file(p, &item.extension);
                let subtitle_count = if is_available {
                    find_sibling_subtitles(p).len()
                } else {
                    0
                };
                let prog = progress.get(&item.id).cloned();
                LocalUiMediaItem {
                    id: item.id,
                    file_path: item.file_path,
                    file_name: item.file_name,
                    title: item.title,
                    folder_name: item.folder_name,
                    size_bytes: item.size_bytes,
                    extension: item.extension,
                    is_available,
                    drive_label: item.drive_label,
                    subtitle_count,
                    tmdb: item.tmdb,
                    progress: prog,
                }
            })
            .collect::<Vec<_>>()
    })
    .await
    .unwrap_or_default();

    serde_json::json!({
        "type": "state",
        "serverName": cfg.server_name,
        "version": BRIDGE_VERSION,
        "port": cfg.port,
        "lanUrls": detect_local_lan_ips(cfg.port),
        "pin": cfg.display_pin_for_local_ui(),
        "hasBuiltInTmdb": !default_compiled_tmdb_key().is_empty(),
        "hasCustomTmdb": !cfg.custom_tmdb_key().is_empty(),
        "officialRepo": OFFICIAL_GITHUB_REPO,
        "items": ui_items,
    })
}

fn collect_safe_videos_recursive(
    dir: &Path,
    depth: usize,
    out: &mut Vec<PathBuf>,
) {
    if depth > MAX_SCAN_DEPTH || out.len() >= MAX_IMPORT_FILES {
        return;
    }
    if validate_safe_local_path(dir).is_err() || is_reparse_point_or_symlink(dir) {
        return;
    }
    let Ok(entries) = std::fs::read_dir(dir) else {
        return;
    };
    for entry in entries.flatten() {
        if out.len() >= MAX_IMPORT_FILES {
            break;
        }
        let p = entry.path();
        if is_reparse_point_or_symlink(&p) {
            continue;
        }
        let Ok(meta) = std::fs::symlink_metadata(&p) else {
            continue;
        };
        if meta.is_dir() {
            collect_safe_videos_recursive(&p, depth + 1, out);
        } else if meta.is_file() {
            if let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_string()) {
                if is_video_extension(&ext) && is_safe_video_file(&p, &ext) {
                    out.push(p);
                }
            }
        }
    }
}

async fn import_paths(
    state: Arc<AppState>,
    proxy: EventLoopProxy<UiEvent>,
    raw_paths: Vec<PathBuf>,
) {
    let (video_paths, folder_paths) = tokio::task::spawn_blocking(move || {
        let mut videos = Vec::new();
        let mut folders = Vec::new();
        for p in raw_paths {
            if validate_safe_local_path(&p).is_err() || is_reparse_point_or_symlink(&p) {
                continue;
            }
            let Ok(meta) = std::fs::symlink_metadata(&p) else {
                continue;
            };
            if meta.is_dir() {
                folders.push(p.to_string_lossy().to_string());
                collect_safe_videos_recursive(&p, 0, &mut videos);
            } else if meta.is_file() {
                if let Some(ext) = p.extension().map(|e| e.to_string_lossy().to_string()) {
                    if is_video_extension(&ext) && is_safe_video_file(&p, &ext) {
                        videos.push(p);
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
    let mut newly_added_ids: Vec<(String, String, String)> = Vec::new();
    {
        let mut catalog = state.catalog.write().await;
        for p in video_paths {
            let path_str = p.to_string_lossy().to_string();
            let id = stable_id_for_path(&path_str);
            if catalog.iter().any(|i| i.id == id) {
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
            let folder_name = p
                .parent()
                .and_then(|d| d.file_name())
                .map(|s| s.to_string_lossy().to_string())
                .unwrap_or_else(|| "PC".to_string());
            let size_bytes = std::fs::symlink_metadata(&p).map(|m| m.len()).unwrap_or(0);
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
            newly_added_ids.push((id, file_name, folder_name));
            added_count += 1;
        }
    }

    if added_count > 0 {
        state.save_catalog().await;
        push_event(
            &proxy,
            serde_json::json!({
                "type": "toast",
                "message": format!("{added_count} vidéo(s) liée(s) sans copie. Recherche TMDB en cours...")
            }),
        );
        push_event(&proxy, build_ui_state_payload(&state).await);

        let api_key = state.config.read().await.effective_tmdb_key();
        if !api_key.is_empty() {
            let st_bg = state.clone();
            let px_bg = proxy.clone();
            tokio::spawn(async move {
                let mut changed = false;
                for (id, file_name, folder_name) in newly_added_ids {
                    if let Some(meta) = fetch_tmdb_auto(
                        &st_bg.http_client,
                        &api_key,
                        &file_name,
                        Some(&folder_name),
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
            });
        }
    } else {
        push_event(
            &proxy,
            serde_json::json!({
                "type": "toast",
                "message": "Aucune nouvelle vidéo compatible trouvée (fichiers déjà liés ou non vidéo)."
            }),
        );
    }
}

async fn handle_ipc_command(
    cmd: IpcCommand,
    state: Arc<AppState>,
    proxy: EventLoopProxy<UiEvent>,
    latest_update: Arc<tokio::sync::RwLock<Option<UpdateCheckResult>>>,
) {
    match cmd {
        IpcCommand::Init => {
            push_event(&proxy, build_ui_state_payload(&state).await);
            let info = check_github_update().await;
            *latest_update.write().await = Some(info.clone());
            if info.has_update {
                push_event(&proxy, serde_json::json!({ "type": "update_info", "info": info }));
            }
        }
        IpcCommand::PickFiles => {
            let picked = tokio::task::spawn_blocking(|| {
                rfd::FileDialog::new()
                    .set_title("Sélectionner des vidéos — Zakiev Bridge")
                    .add_filter(
                        "Vidéos",
                        &["mp4", "mkv", "m4v", "webm", "avi", "mov", "ts", "m2ts", "flv", "wmv", "mpg", "mpeg"],
                    )
                    .pick_files()
                    .unwrap_or_default()
            })
            .await
            .unwrap_or_default();
            if !picked.is_empty() {
                import_paths(state, proxy, picked).await;
            }
        }
        IpcCommand::PickFolder => {
            let picked = tokio::task::spawn_blocking(|| {
                rfd::FileDialog::new()
                    .set_title("Sélectionner un dossier de films ou séries — Zakiev Bridge")
                    .pick_folder()
            })
            .await
            .ok()
            .flatten();
            if let Some(dir) = picked {
                import_paths(state, proxy, vec![dir]).await;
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
            if !folders.is_empty() {
                import_paths(state.clone(), proxy.clone(), folders).await;
            }
            push_event(&proxy, build_ui_state_payload(&state).await);
            push_event(
                &proxy,
                serde_json::json!({ "type": "toast", "message": "Bibliothèque et disques externes actualisés." }),
            );
        }
        IpcCommand::RemoveItem { id } => {
            let mut removed = false;
            {
                let mut cat = state.catalog.write().await;
                let before = cat.len();
                cat.retain(|i| i.id != id);
                removed = cat.len() < before;
            }
            if removed {
                state.save_catalog().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Lien retiré du catalogue (fichier disque intact)." }),
                );
            }
        }
        IpcCommand::RegeneratePin => {
            let new_pin = generate_random_pin_6();
            let res = {
                let mut cfg = state.config.write().await;
                cfg.set_pin(&new_pin)
            };
            if res.is_ok() {
                state.save_config().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Nouveau code PIN généré !" }),
                );
            }
        }
        IpcCommand::SaveSettings {
            server_name,
            new_pin,
            new_tmdb,
        } => {
            let mut err_msg: Option<String> = None;
            {
                let mut cfg = state.config.write().await;
                let clean_name: String = server_name.trim().chars().take(48).collect();
                if !clean_name.is_empty() {
                    cfg.server_name = clean_name;
                }
                if !new_pin.trim().is_empty() {
                    if let Err(e) = cfg.set_pin(&new_pin) {
                        err_msg = Some(e);
                    }
                }
                if err_msg.is_none() && !new_tmdb.trim().is_empty() {
                    let key_val = if new_tmdb.trim() == "-" { "" } else { new_tmdb.trim() };
                    if let Err(e) = cfg.set_custom_tmdb_key(key_val) {
                        err_msg = Some(e);
                    }
                }
            }
            if let Some(e) = err_msg {
                push_event(&proxy, serde_json::json!({ "type": "toast", "message": e }));
            } else {
                state.save_config().await;
                push_event(&proxy, build_ui_state_payload(&state).await);
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Paramètres enregistrés." }),
                );
            }
        }
        IpcCommand::SearchTmdb { query } => {
            let api_key = state.config.read().await.effective_tmdb_key();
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
            let api_key = state.config.read().await.effective_tmdb_key();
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
                    serde_json::json!({ "type": "toast", "message": "Fiche TMDB mise à jour !" }),
                );
            } else {
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Impossible de récupérer cette fiche TMDB." }),
                );
            }
        }
        IpcCommand::RefreshMissingTmdb => {
            if state
                .tmdb_refresh_running
                .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
                .is_err()
            {
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Recherche TMDB déjà en cours..." }),
                );
                return;
            }
            let api_key = state.config.read().await.effective_tmdb_key();
            if api_key.is_empty() {
                state.tmdb_refresh_running.store(false, Ordering::SeqCst);
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Configure une clé TMDB dans Paramètres." }),
                );
                return;
            }
            let targets: Vec<(String, String, String)> = state
                .catalog
                .read()
                .await
                .iter()
                .filter(|i| i.tmdb.is_none())
                .map(|i| (i.id.clone(), i.file_name.clone(), i.folder_name.clone()))
                .collect();
            if targets.is_empty() {
                state.tmdb_refresh_running.store(false, Ordering::SeqCst);
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Tous tes médias ont déjà leur fiche TMDB !" }),
                );
                return;
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": format!("Recherche TMDB pour {} média(s)...", targets.len())
                }),
            );
            let mut updated_count = 0usize;
            for (id, file_name, folder_name) in targets {
                if let Some(meta) = fetch_tmdb_auto(
                    &state.http_client,
                    &api_key,
                    &file_name,
                    Some(&folder_name),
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
                    "message": format!("{updated_count} fiche(s) TMDB ajoutée(s).")
                }),
            );
        }
        IpcCommand::CheckUpdate => {
            let info = check_github_update().await;
            *latest_update.write().await = Some(info.clone());
            push_event(&proxy, serde_json::json!({ "type": "update_info", "info": info }));
        }
        IpcCommand::InstallUpdate => {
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
    }
}

fn main() {
    cleanup_old_binary_if_present();

    let state = Arc::new(AppState::load_or_init(data_dir()));
    let latest_update: Arc<tokio::sync::RwLock<Option<UpdateCheckResult>>> =
        Arc::new(tokio::sync::RwLock::new(None));

    // Dedicated Tokio runtime for the LAN streaming server, UDP discovery & async IPC workers
    let rt = Arc::new(
        tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
            .expect("Failed to start Tokio runtime"),
    );

    // Start LAN Data-Plane HTTP server (0.0.0.0:8765) and UDP Discovery responder (0.0.0.0:8766)
    {
        let st_http = state.clone();
        let st_udp = state.clone();
        rt.spawn(async move {
            let port = st_http.config.read().await.port;
            let app = build_lan_router(st_http);
            let addr = SocketAddr::from(([0, 0, 0, 0], port));
            if let Ok(listener) = tokio::net::TcpListener::bind(addr).await {
                let _ = axum::serve(
                    listener,
                    app.into_make_service_with_connect_info::<SocketAddr>(),
                )
                .await;
            }
        });
        rt.spawn(async move {
            run_udp_discovery_responder(st_udp).await;
        });
    }

    // Native Windows GUI window via tao + wry (WebView2, ZERO black CMD windows!)
    let event_loop = EventLoopBuilder::<UiEvent>::with_user_event().build();
    let proxy = event_loop.create_proxy();

    let window = WindowBuilder::new()
        .with_title("Zakiev Bridge")
        .with_inner_size(LogicalSize::new(1040.0, 740.0))
        .with_min_inner_size(LogicalSize::new(760.0, 540.0))
        .build(&event_loop)
        .expect("Failed to create Zakiev Bridge window");

    let rt_ipc = rt.clone();
    let st_ipc = state.clone();
    let px_ipc = proxy.clone();
    let upd_ipc = latest_update.clone();

    let rt_dnd = rt.clone();
    let st_dnd = state.clone();
    let px_dnd = proxy.clone();

    let webview = WebViewBuilder::new()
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
                    .body(UI_HTML.as_bytes().to_vec().into())
                    .unwrap()
            }
        })
        .with_navigation_handler(|url| {
            // Strictly lock WebView navigation to our local custom protocol only
            url.starts_with("zakiev://localhost") || url.starts_with("http://zakiev.localhost")
        })
        .with_devtools(cfg!(debug_assertions))
        .with_ipc_handler(move |msg| {
            let body = msg.body();
            if let Ok(cmd) = serde_json::from_str::<IpcCommand>(body) {
                let st = st_ipc.clone();
                let px = px_ipc.clone();
                let upd = upd_ipc.clone();
                rt_ipc.spawn(async move {
                    handle_ipc_command(cmd, st, px, upd).await;
                });
            }
        })
        .with_drag_drop_handler(move |event| {
            match event {
                DragDropEvent::Enter { .. } | DragDropEvent::Over { .. } => {
                    push_event(&px_dnd, serde_json::json!({ "type": "drag", "active": true }));
                }
                DragDropEvent::Leave => {
                    push_event(&px_dnd, serde_json::json!({ "type": "drag", "active": false }));
                }
                DragDropEvent::Drop { paths, .. } => {
                    push_event(&px_dnd, serde_json::json!({ "type": "drag", "active": false }));
                    if !paths.is_empty() {
                        let st = st_dnd.clone();
                        let px = px_dnd.clone();
                        rt_dnd.spawn(async move {
                            import_paths(st, px, paths).await;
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

    event_loop.run(move |event, _, control_flow| {
        *control_flow = ControlFlow::Wait;
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => {
                *control_flow = ControlFlow::Exit;
            }
            Event::UserEvent(UiEvent::PushJson(json_payload)) => {
                // Safe JSON injection: serde_json::to_string produces valid JS literal
                let script = format!("window.__zakievPush && window.__zakievPush({json_payload});");
                let _ = webview.evaluate_script(&script);
            }
            Event::UserEvent(UiEvent::ExitAfterUpdate) => {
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

        let _ = std::fs::remove_dir_all(&tmp_dir);
    }
}

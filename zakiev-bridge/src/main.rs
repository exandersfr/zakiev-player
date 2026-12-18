#![cfg_attr(all(not(test), target_os = "windows"), windows_subsystem = "windows")]

mod lan_server;
mod models;
mod security;
mod tmdb;
mod updater;

use crate::lan_server::{build_lan_router, run_udp_discovery_responder, AppState};
use crate::models::{
    data_dir, default_compiled_tmdb_key, extract_drive_label, is_video_extension,
    stable_id_for_path, LocalUiMediaItem, MediaItem, SubtitleDirIndex, UpdateCheckResult,
    BRIDGE_VERSION, OFFICIAL_GITHUB_REPO,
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
}

fn is_allowed_webview_url(url: &str) -> bool {
    url == "zakiev://localhost"
        || url == "zakiev://localhost/"
        || url.starts_with("zakiev://localhost/")
        || url == "http://zakiev.localhost"
        || url == "http://zakiev.localhost/"
        || url.starts_with("http://zakiev.localhost/")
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
    let server_name = state.config.read().await.server_name.clone();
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
        "serverName": server_name,
        "version": BRIDGE_VERSION,
        "port": state.port,
        "lanUrls": detect_local_lan_ips(state.port),
        "pin": display_pin,
        "hasBuiltInTmdb": !default_compiled_tmdb_key().is_empty(),
        "hasCustomTmdb": has_custom_tmdb,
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
                "message": format!("{added_count} vidéo(s) liée(s) sans copie. Recherche TMDB en cours...")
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
                    "message": "Aucune nouvelle vidéo compatible trouvée (fichiers déjà liés ou non vidéo)."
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
                import_paths(state, proxy, picked, false).await;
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
                serde_json::json!({ "type": "toast", "message": "Bibliothèque et disques externes actualisés." }),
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
                    serde_json::json!({ "type": "toast", "message": "Lien retiré du catalogue (fichier disque intact)." }),
                );
            }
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
                    serde_json::json!({ "type": "toast", "message": "Nouveau code PIN généré !" }),
                );
            }
        }
        IpcCommand::SaveSettings {
            server_name,
            new_pin,
            new_tmdb,
        } => {
            let pin_trim = new_pin.trim().to_string();
            let tmdb_trim = new_tmdb.trim().to_string();

            // Validate & compute heavy Argon2id / DPAPI operations BEFORE taking any write lock
            let prepared = tokio::task::spawn_blocking(move || {
                let pin_update = if !pin_trim.is_empty() {
                    if pin_trim.len() < 4 || pin_trim.len() > 32 {
                        return Err("Le code PIN doit contenir entre 4 et 32 caractères.".to_string());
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
                    {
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
                    }
                    if let Some((raw_pin, _, _)) = pin_update {
                        *state.cached_display_pin.write().await = raw_pin;
                    }
                    if let Some((raw_tmdb, _)) = tmdb_update {
                        *state.cached_custom_tmdb_key.write().await = raw_tmdb;
                    }
                    state.save_config().await;
                    push_event(&proxy, build_ui_state_payload(&state).await);
                    push_event(
                        &proxy,
                        serde_json::json!({ "type": "toast", "message": "Paramètres enregistrés." }),
                    );
                }
                Ok(Err(e)) => {
                    push_event(&proxy, serde_json::json!({ "type": "toast", "message": e }));
                }
                Err(_) => {
                    push_event(
                        &proxy,
                        serde_json::json!({ "type": "toast", "message": "Erreur lors de l'enregistrement des paramètres." }),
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
                    serde_json::json!({ "type": "toast", "message": "Fiche TMDB mise à jour !" }),
                );
            } else {
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Impossible de récupérer cette fiche TMDB." }),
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
                    serde_json::json!({ "type": "toast", "message": "Configure une clé TMDB dans Paramètres." }),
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
                    "message": format!("Mise à jour TMDB de {} épisode(s)...", targets.len())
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
                    "message": format!("Série mise à jour ({updated_count} épisode(s)).")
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
                    serde_json::json!({ "type": "toast", "message": "Recherche TMDB déjà en cours..." }),
                );
                return;
            }
            let api_key = state.effective_tmdb_key().await;
            if api_key.is_empty() {
                state.tmdb_refresh_running.store(false, Ordering::SeqCst);
                push_event(
                    &proxy,
                    serde_json::json!({ "type": "toast", "message": "Configure une clé TMDB dans Paramètres." }),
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
                    serde_json::json!({ "type": "toast", "message": "Tous tes médias ont déjà leur fiche TMDB !" }),
                );
                return;
            }
            push_event(
                &proxy,
                serde_json::json!({
                    "type": "toast",
                    "message": format!(
                        "{} TMDB pour {} média(s)...",
                        if force_all { "Ré-analyse" } else { "Recherche" },
                        targets.len()
                    )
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
                    "message": format!("{updated_count} fiche(s) TMDB mise(s) à jour.")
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
    }
}

fn main() {
    cleanup_old_binary_if_present();

    let state = Arc::new(AppState::load_or_init(data_dir()));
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

    // Start LAN Data-Plane HTTP server (0.0.0.0:8765) and UDP Discovery responder (0.0.0.0:8766)
    {
        let st_http = state.clone();
        let st_udp = state.clone();
        rt.spawn(async move {
            let port = st_http.port;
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
        .build(&event_loop)
        .expect("Failed to create Zakiev Bridge window");

    let rt_ipc = rt.clone();
    let st_ipc = state.clone();
    let px_ipc = proxy.clone();
    let upd_ipc = latest_update.clone();

    let rt_dnd = rt.clone();
    let st_dnd = state.clone();
    let px_dnd = proxy.clone();
    let drag_active = Arc::new(AtomicBool::new(false));
    let rt_exit = rt.clone();
    let st_exit = state.clone();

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
                rt_ipc.spawn(async move {
                    handle_ipc_command(cmd, st, px, upd).await;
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

    event_loop.run(move |event, _, control_flow| {
        *control_flow = ControlFlow::Wait;
        match event {
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => {
                if st_exit.progress_dirty.swap(false, Ordering::AcqRel) {
                    rt_exit.block_on(st_exit.save_progress(true));
                }
                *control_flow = ControlFlow::Exit;
            }
            Event::UserEvent(UiEvent::PushJson(json_payload)) => {
                // Safe JSON injection: serde_json::to_string produces valid JS literal
                let script = format!("window.__zakievPush && window.__zakievPush({json_payload});");
                let _ = webview.evaluate_script(&script);
            }
            Event::UserEvent(UiEvent::ExitAfterUpdate) => {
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

        let _ = std::fs::remove_dir_all(&tmp_dir);
    }

    #[test]
    fn webview_origin_guard_blocks_lookalike_domains() {
        assert!(is_allowed_webview_url("zakiev://localhost/"));
        assert!(is_allowed_webview_url("http://zakiev.localhost/"));
        assert!(is_allowed_webview_url("http://zakiev.localhost/app.js"));
        assert!(!is_allowed_webview_url("http://zakiev.localhost.evil.com/"));
        assert!(!is_allowed_webview_url("https://evil.com/"));
    }
}

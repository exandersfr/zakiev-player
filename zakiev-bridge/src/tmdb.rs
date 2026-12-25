use crate::models::TmdbMetadata;
use futures_util::StreamExt;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{HashMap, HashSet};
use std::path::Path;

const TMDB_API_BASE: &str = "https://api.themoviedb.org/3";
const MAX_TMDB_JSON_BYTES: usize = 2 * 1024 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ParsedQuery {
    pub clean_title: String,
    pub year: Option<u32>,
    pub season: Option<i32>,
    pub episode: Option<i32>,
}

impl ParsedQuery {
    pub fn is_episode(&self) -> bool {
        self.season.is_some() && self.episode.is_some()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TmdbSearchCandidate {
    pub tmdb_id: i64,
    pub media_type: String,
    pub title: String,
    pub year: Option<String>,
    pub rating: Option<f64>,
    pub overview: String,
    pub poster_url: Option<String>,
}

#[derive(Debug, Clone)]
pub struct CachedSeasonEpisode {
    pub name: Option<String>,
    pub overview: Option<String>,
    pub rating: Option<f64>,
    pub runtime: Option<i32>,
    pub still_url: Option<String>,
}

#[derive(Debug, Clone)]
#[allow(dead_code)]
pub struct CachedShowDetail {
    pub tmdb_id: i64,
    pub show_name: String,
    pub original_name: Option<String>,
    pub year: Option<String>,
    pub rating: Option<f64>,
    pub genres: Vec<String>,
    pub overview: String,
    pub cast: Vec<String>,
    pub poster_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub available_seasons: HashSet<i32>,
    pub number_of_seasons: i32,
}

#[derive(Default)]
pub struct TmdbBatchCache {
    pub shows: HashMap<i64, CachedShowDetail>,
    pub seasons: HashMap<(i64, i32), HashMap<i32, CachedSeasonEpisode>>,
    pub query_to_tv_id: HashMap<String, i64>,
}

pub fn strip_extension(file_name: &str) -> String {
    match file_name.rfind('.') {
        Some(idx) if idx > 0 => file_name[..idx].to_string(),
        _ => file_name.to_string(),
    }
}

fn strip_paired(input: &str, open: char, close: char) -> String {
    let mut out = String::with_capacity(input.len());
    let mut depth = 0usize;
    for ch in input.chars() {
        if ch == open {
            if depth == 0 {
                out.push(' ');
            }
            depth += 1;
        } else if ch == close && depth > 0 {
            depth -= 1;
        } else if depth == 0 {
            out.push(ch);
        }
    }
    out
}

fn is_sep(c: char) -> bool {
    matches!(c, ' ' | '.' | '_' | '-' | '(' | ')' | '[' | ']' | '\t')
}

fn is_hard_noise_token(token: &str) -> bool {
    let low = token.to_ascii_lowercase();
    matches!(
        low.as_str(),
        "multi"
            | "vf"
            | "vf2"
            | "vff"
            | "vfq"
            | "vfi"
            | "vostfr"
            | "vost"
            | "truefrench"
            | "subfrench"
            | "fansub"
            | "2160p"
            | "1080p"
            | "720p"
            | "576p"
            | "480p"
            | "4k"
            | "uhd"
            | "hdr"
            | "hdr10"
            | "hdr10+"
            | "dovi"
            | "dv"
            | "10bit"
            | "8bit"
            | "bluray"
            | "blu-ray"
            | "bdrip"
            | "brrip"
            | "web-dl"
            | "webdl"
            | "webrip"
            | "hdtv"
            | "dvdrip"
            | "remux"
            | "proper"
            | "repack"
            | "extended"
            | "unrated"
            | "imax"
            | "x264"
            | "x265"
            | "h264"
            | "h265"
            | "hevc"
            | "av1"
            | "xvid"
            | "aac"
            | "ac3"
            | "eac3"
            | "dts"
            | "dts-hd"
            | "truehd"
            | "atmos"
            | "flac"
            | "ddp5"
            | "dd5"
            | "5.1"
            | "7.1"
    )
}

/// Soft release tags that also appear inside real titles ("The French Dispatch", "Madame Web").
fn is_soft_noise_token(token: &str) -> bool {
    matches!(token.to_ascii_lowercase().as_str(), "french" | "web")
}

fn is_generic_folder(name: &str) -> bool {
    matches!(
        name.trim().to_lowercase().as_str(),
        "movies"
            | "films"
            | "film"
            | "video"
            | "videos"
            | "vidéos"
            | "download"
            | "downloads"
            | "téléchargements"
            | "series"
            | "séries"
            | "serie"
            | "série"
            | "tv"
            | "tv shows"
            | "anime"
            | "animes"
            | "pc"
    )
}

pub fn extract_ancestor_folders(path: &Path) -> (Option<String>, Option<String>) {
    let parent = path
        .parent()
        .and_then(|d| d.file_name())
        .map(|s| s.to_string_lossy().to_string());
    let grandparent = path
        .parent()
        .and_then(|d| d.parent())
        .and_then(|d| d.file_name())
        .map(|s| s.to_string_lossy().to_string());
    (parent, grandparent)
}

fn find_sxxexx(s: &str) -> Option<(usize, i32, i32)> {
    let bytes = s.as_bytes();
    for (i, ch) in s.char_indices() {
        let prev_ok = i == 0 || s[..i].chars().next_back().map(is_sep).unwrap_or(false);
        if !prev_ok {
            continue;
        }
        // S01E05 / S01E1089 / S01E01E02
        if matches!(ch, 'S' | 's') {
            let mut j = i + 1;
            let s_start = j;
            while j < bytes.len() && bytes[j].is_ascii_digit() && j - s_start < 2 {
                j += 1;
            }
            if j > s_start {
                let s_end = j;
                while j < bytes.len() && matches!(bytes[j], b' ' | b'.' | b'_' | b'-') {
                    j += 1;
                }
                if j < bytes.len() && matches!(bytes[j], b'E' | b'e') {
                    j += 1;
                    let e_start = j;
                    while j < bytes.len() && bytes[j].is_ascii_digit() && j - e_start < 4 {
                        j += 1;
                    }
                    let multi_ep_next = j + 1 < bytes.len()
                        && matches!(bytes[j], b'E' | b'e')
                        && bytes[j + 1].is_ascii_digit();
                    let next_ok = j == bytes.len()
                        || multi_ep_next
                        || s[j..].chars().next().map(is_sep).unwrap_or(false);
                    if j > e_start && next_ok {
                        let season = s[s_start..s_end].parse::<i32>().ok()?;
                        let episode = s[e_start..j].parse::<i32>().ok()?;
                        return Some((i, season, episode));
                    }
                }
            }
        }
        // 1x05 (exclude video aspect ratios 4x3, 16x9, 16x10, 21x9)
        if ch.is_ascii_digit() {
            let mut j = i;
            while j < bytes.len() && bytes[j].is_ascii_digit() && j - i < 2 {
                j += 1;
            }
            let s_end = j;
            if j < bytes.len() && matches!(bytes[j], b'x' | b'X') {
                j += 1;
                let e_start = j;
                while j < bytes.len() && bytes[j].is_ascii_digit() && j - e_start < 4 {
                    j += 1;
                }
                let next_ok = j == bytes.len() || s[j..].chars().next().map(is_sep).unwrap_or(false);
                if j > e_start && next_ok {
                    let season = s[i..s_end].parse::<i32>().ok()?;
                    let episode = s[e_start..j].parse::<i32>().ok()?;
                    if matches!((season, episode), (4, 3) | (16, 9) | (16, 10) | (21, 9)) {
                        continue;
                    }
                    return Some((i, season, episode));
                }
            }
        }
    }
    None
}

pub fn find_folder_season(folder: &str) -> Option<i32> {
    let low = folder.to_lowercase();
    let trimmed = low.trim();
    if matches!(
        trimmed,
        "specials" | "special" | "spéciaux" | "speciaux" | "ova" | "oav" | "hors-série" | "hors serie"
    ) {
        return Some(0);
    }
    for marker in ["saison", "season"] {
        if let Some(pos) = low.find(marker) {
            let rest = &low[pos + marker.len()..];
            let digits: String = rest
                .chars()
                .skip_while(|c| matches!(c, ' ' | '.' | '_' | '-' | ':'))
                .take_while(|c| c.is_ascii_digit())
                .collect();
            if let Ok(n) = digits.parse::<i32>() {
                if (0..=99).contains(&n) {
                    return Some(n);
                }
            }
        }
    }
    // Standalone S1 / S01 / S12 token
    let bytes = low.as_bytes();
    for (i, ch) in low.char_indices() {
        if ch != 's' {
            continue;
        }
        let prev_ok = i == 0 || low[..i].chars().next_back().map(is_sep).unwrap_or(false);
        if !prev_ok {
            continue;
        }
        let mut j = i + 1;
        let d_start = j;
        while j < bytes.len() && bytes[j].is_ascii_digit() && j - d_start < 2 {
            j += 1;
        }
        let next_ok = j == bytes.len() || low[j..].chars().next().map(is_sep).unwrap_or(false);
        if j > d_start && next_ok {
            if let Ok(n) = low[d_start..j].parse::<i32>() {
                return Some(n);
            }
        }
    }
    None
}

fn strip_season_marker_from_folder(folder: &str) -> String {
    let normalized = folder.replace(['.', '_'], " ");
    let mut out_tokens: Vec<&str> = Vec::new();
    let tokens: Vec<&str> = normalized.split_whitespace().collect();
    let mut i = 0;
    while i < tokens.len() {
        let low = tokens[i].to_lowercase();
        let trimmed = low.trim_matches(|c| matches!(c, '(' | ')' | '[' | ']' | '-' | ':'));
        if trimmed == "saison" || trimmed == "season" {
            // Skip "Saison" and following number if present
            i += 1;
            if i < tokens.len() && tokens[i].chars().all(|c| c.is_ascii_digit()) {
                i += 1;
            }
            continue;
        }
        if (trimmed.starts_with("saison") || trimmed.starts_with("season"))
            && trimmed.chars().any(|c| c.is_ascii_digit())
        {
            i += 1;
            continue;
        }
        if let Some(rest) = trimmed.strip_prefix('s') {
            if !rest.is_empty() && rest.len() <= 2 && rest.chars().all(|c| c.is_ascii_digit()) {
                i += 1;
                continue;
            }
        }
        out_tokens.push(tokens[i]);
        i += 1;
    }
    out_tokens.join(" ")
}

/// Safe UTF-8 episode finder: slices directly on `low` so Unicode case-folding length changes
/// (such as `'İ'` U+0130) can never cause a byte-boundary panic. Enforces word boundaries so
/// movie titles like "Creep 2014" or "Sleep 2023" are never mistaken for episodes (`P2-C6`).
fn find_episode_only(s: &str) -> Option<(String, i32)> {
    let low = s.to_lowercase();
    for marker in ["épisode", "episode", "ep.", "ep "] {
        let mut search_from = 0usize;
        while let Some(rel) = low[search_from..].find(marker) {
            let pos = search_from + rel;
            let prev_ok = pos == 0 || low[..pos].chars().next_back().map(is_sep).unwrap_or(false);
            search_from = pos + marker.len();
            if !prev_ok {
                continue;
            }
            let rest = &low[pos + marker.len()..];
            let digits: String = rest
                .chars()
                .skip_while(|c| matches!(c, ' ' | '.' | '_' | '-'))
                .take_while(|c| c.is_ascii_digit())
                .collect();
            if let Ok(ep) = digits.parse::<i32>() {
                if (0..=1919).contains(&ep) && digits.len() <= 4 {
                    return Some((low[..pos].to_string(), ep));
                }
            }
        }
    }
    // Standalone E05 / E1089 token
    let bytes = low.as_bytes();
    for (i, ch) in low.char_indices() {
        if ch != 'e' {
            continue;
        }
        let prev_ok = i == 0 || low[..i].chars().next_back().map(is_sep).unwrap_or(false);
        if !prev_ok {
            continue;
        }
        let mut j = i + 1;
        let d_start = j;
        while j < bytes.len() && bytes[j].is_ascii_digit() && j - d_start < 4 {
            j += 1;
        }
        let next_ok = j == bytes.len() || low[j..].chars().next().map(is_sep).unwrap_or(false);
        if j > d_start && next_ok {
            if let Ok(ep) = low[d_start..j].parse::<i32>() {
                if (0..=1919).contains(&ep) {
                    return Some((low[..i].to_string(), ep));
                }
            }
        }
    }
    None
}

/// Anime dash episode pattern such as `Frieren - 05 (1080p)` or `One Piece - 1089`.
/// Requires at least 2 digits (e.g. `01`..`1919`) so single-digit movie sequels (`Rocky - 2`) stay movies.
fn find_anime_dash_episode(s: &str) -> Option<(String, i32)> {
    let mut search_from = 0usize;
    while let Some(rel) = s[search_from..].find(" - ") {
        let pos = search_from + rel;
        search_from = pos + 3;
        let prefix = s[..pos].trim();
        if prefix.len() < 2 {
            continue;
        }
        let after = s[pos + 3..].trim_start();
        let digits: String = after.chars().take_while(|c| c.is_ascii_digit()).collect();
        if digits.len() < 2 || digits.len() > 4 {
            continue;
        }
        let tail = &after[digits.len()..];
        let next_ok = tail.is_empty() || tail.chars().next().map(is_sep).unwrap_or(false);
        if !next_ok {
            continue;
        }
        if let Ok(ep) = digits.parse::<i32>() {
            if (1..=1919).contains(&ep) {
                return Some((prefix.to_string(), ep));
            }
        }
    }
    None
}

fn find_leading_episode(s: &str) -> Option<i32> {
    let trimmed = s.trim_start();
    let digits: String = trimmed.chars().take_while(|c| c.is_ascii_digit()).collect();
    if digits.is_empty() || digits.len() > 3 {
        return None;
    }
    let rest = &trimmed[digits.len()..];
    if rest.is_empty() {
        return None;
    }
    let after_space = rest.trim_start();
    if after_space.starts_with('-')
        || after_space.starts_with('.')
        || after_space.starts_with('_')
    {
        return digits.parse::<i32>().ok();
    }
    None
}

fn clean_title_and_year(raw: &str) -> (String, Option<u32>) {
    let normalized = raw.replace(['.', '_'], " ");
    let tokens: Vec<&str> = normalized
        .split_whitespace()
        .map(|t| t.trim_matches(|c| matches!(c, '(' | ')' | '[' | ']' | '-' | ':')))
        .filter(|t| !t.is_empty())
        .collect();

    let is_year_tok = |s: &str| -> Option<u32> {
        if s.len() == 4 && s.chars().all(|c| c.is_ascii_digit()) {
            let y = s.parse::<u32>().ok()?;
            if (1920..=2035).contains(&y) {
                return Some(y);
            }
        }
        None
    };

    // Pick the LAST valid year token (if preceded by >=1 token) so titles like "2001 A Space Odyssey (1968)" keep "2001".
    let last_year: Option<(usize, u32)> = tokens
        .iter()
        .enumerate()
        .skip(1)
        .filter_map(|(idx, tok)| is_year_tok(tok).map(|y| (idx, y)))
        .last();

    let mut year: Option<u32> = None;
    let mut words: Vec<String> = Vec::new();

    for (idx, stripped) in tokens.iter().enumerate() {
        if let Some((y_idx, y_val)) = last_year {
            if idx == y_idx && !words.is_empty() {
                year = Some(y_val);
                break;
            }
        }
        if !words.is_empty() {
            if is_hard_noise_token(stripped) {
                break;
            }
            if is_soft_noise_token(stripped) {
                let next_is_noise_or_eof = match tokens.get(idx + 1) {
                    None => true,
                    Some(next_tok) => {
                        is_hard_noise_token(next_tok)
                            || is_soft_noise_token(next_tok)
                            || is_year_tok(next_tok).is_some()
                    }
                };
                // Only cut at soft tags ("french", "web") if they look like trailing release metadata
                // (not inside titles like "The French Dispatch" or "Madame Web 2024")
                if next_is_noise_or_eof && tokens.get(idx + 1).and_then(|n| is_year_tok(n)).is_none()
                {
                    break;
                }
            }
        }
        words.push((*stripped).to_string());
    }

    (words.join(" ").trim().to_string(), year)
}

fn recover_show_from_folders(
    folder_name: Option<&str>,
    parent_folder_name: Option<&str>,
) -> (String, Option<u32>) {
    for cand in [folder_name, parent_folder_name].into_iter().flatten() {
        if is_generic_folder(cand) {
            continue;
        }
        let stripped = strip_season_marker_from_folder(cand);
        let (title, year) = clean_title_and_year(&stripped);
        if title.len() >= 2 {
            return (title, year);
        }
    }
    (String::new(), None)
}

fn recover_year_from_folders(
    clean_title: &str,
    folder_name: Option<&str>,
    parent_folder_name: Option<&str>,
) -> Option<u32> {
    let target_norm = expand_common_abbreviations(&normalize_for_match(clean_title));
    for cand in [folder_name, parent_folder_name].into_iter().flatten() {
        if is_generic_folder(cand) {
            continue;
        }
        let stripped = strip_season_marker_from_folder(cand);
        let (ft, fy) = clean_title_and_year(&stripped);
        if let Some(y) = fy {
            let f_norm = expand_common_abbreviations(&normalize_for_match(&ft));
            if !f_norm.is_empty()
                && (f_norm == target_norm
                    || f_norm.contains(&target_norm)
                    || target_norm.contains(&f_norm))
            {
                return Some(y);
            }
        }
    }
    None
}

#[allow(dead_code)]
pub fn parse_media_query(file_name: &str, folder_name: Option<&str>) -> ParsedQuery {
    parse_media_query_with_ancestors(file_name, folder_name, None)
}

pub fn parse_media_query_with_ancestors(
    file_name: &str,
    folder_name: Option<&str>,
    parent_folder_name: Option<&str>,
) -> ParsedQuery {
    let stem = strip_extension(file_name);
    let cleaned_raw = strip_paired(&strip_paired(&stem, '[', ']'), '{', '}');

    if let Some((idx, season, episode)) = find_sxxexx(&cleaned_raw) {
        let (mut title, mut year) = clean_title_and_year(&cleaned_raw[..idx]);
        if title.len() < 2 {
            let (ft, fy) = recover_show_from_folders(folder_name, parent_folder_name);
            if !ft.is_empty() {
                title = ft;
            }
            if year.is_none() {
                year = fy;
            }
        } else if year.is_none() {
            year = recover_year_from_folders(&title, folder_name, parent_folder_name);
        }
        return ParsedQuery {
            clean_title: title,
            year,
            season: Some(season),
            episode: Some(episode),
        };
    }

    if let Some((prefix_low, episode)) = find_episode_only(&cleaned_raw) {
        let season = folder_name
            .and_then(find_folder_season)
            .or_else(|| parent_folder_name.and_then(find_folder_season))
            .unwrap_or(1);
        let (mut title, mut year) = clean_title_and_year(&prefix_low);
        if title.len() < 2 {
            let (ft, fy) = recover_show_from_folders(folder_name, parent_folder_name);
            if !ft.is_empty() {
                title = ft;
            }
            if year.is_none() {
                year = fy;
            }
        } else if year.is_none() {
            year = recover_year_from_folders(&title, folder_name, parent_folder_name);
        }
        return ParsedQuery {
            clean_title: title,
            year,
            season: Some(season),
            episode: Some(episode),
        };
    }

    // Anime dash pattern like "Frieren - 05 (1080p).mkv"
    if let Some((prefix, episode)) = find_anime_dash_episode(&cleaned_raw) {
        let season = folder_name
            .and_then(find_folder_season)
            .or_else(|| parent_folder_name.and_then(find_folder_season))
            .unwrap_or(1);
        let (title, mut year) = clean_title_and_year(&prefix);
        if !title.is_empty() {
            if year.is_none() {
                year = recover_year_from_folders(&title, folder_name, parent_folder_name);
            }
            return ParsedQuery {
                clean_title: title,
                year,
                season: Some(season),
                episode: Some(episode),
            };
        }
    }

    // Leading episode number like "01 - Rose.mkv" inside a show or season folder
    let folder_season = folder_name.and_then(find_folder_season);
    if let Some(episode) = find_leading_episode(&cleaned_raw) {
        let (ft, fy) = recover_show_from_folders(folder_name, parent_folder_name);
        if !ft.is_empty() && (folder_season.is_some() || folder_name.map(|f| !is_generic_folder(f)).unwrap_or(false)) {
            return ParsedQuery {
                clean_title: ft,
                year: fy,
                season: Some(folder_season.unwrap_or(1)),
                episode: Some(episode),
            };
        }
    }

    let (title, mut year) = clean_title_and_year(&cleaned_raw);
    if year.is_none() {
        year = recover_year_from_folders(&title, folder_name, parent_folder_name);
    }
    ParsedQuery {
        clean_title: if title.is_empty() { stem } else { title },
        year,
        season: None,
        episode: None,
    }
}

/// Normalizes a media title for resilient exact/fuzzy matching across punctuation, accents,
/// and non-Latin scripts (CJK, Cyrillic, Arabic, Greek — `P2-C7`).
pub fn normalize_for_match(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let mut prev_space = true;
    for ch in input.chars() {
        match ch {
            'À' | 'Á' | 'Â' | 'Ã' | 'Ä' | 'Å' | 'à' | 'á' | 'â' | 'ã' | 'ä' | 'å' => {
                out.push('a');
                prev_space = false;
            }
            'È' | 'É' | 'Ê' | 'Ë' | 'è' | 'é' | 'ê' | 'ë' => {
                out.push('e');
                prev_space = false;
            }
            'Ì' | 'Í' | 'Î' | 'Ï' | 'ì' | 'í' | 'î' | 'ï' => {
                out.push('i');
                prev_space = false;
            }
            'Ò' | 'Ó' | 'Ô' | 'Õ' | 'Ö' | 'ò' | 'ó' | 'ô' | 'õ' | 'ö' => {
                out.push('o');
                prev_space = false;
            }
            'Ù' | 'Ú' | 'Û' | 'Ü' | 'ù' | 'ú' | 'û' | 'ü' => {
                out.push('u');
                prev_space = false;
            }
            'Ç' | 'ç' => {
                out.push('c');
                prev_space = false;
            }
            'Ñ' | 'ñ' => {
                out.push('n');
                prev_space = false;
            }
            'Ý' | 'Ÿ' | 'ý' | 'ÿ' => {
                out.push('y');
                prev_space = false;
            }
            'Œ' | 'œ' => {
                out.push_str("oe");
                prev_space = false;
            }
            'Æ' | 'æ' => {
                out.push_str("ae");
                prev_space = false;
            }
            'ß' => {
                out.push_str("ss");
                prev_space = false;
            }
            '&' => {
                if !prev_space {
                    out.push(' ');
                }
                out.push_str("and");
                prev_space = false;
            }
            c if c.is_alphanumeric() => {
                for lc in c.to_lowercase() {
                    out.push(lc);
                }
                prev_space = false;
            }
            _ => {
                if !prev_space {
                    out.push(' ');
                    prev_space = true;
                }
            }
        }
    }
    out.trim().to_string()
}

pub fn expand_common_abbreviations(norm: &str) -> String {
    let tokens: Vec<&str> = norm.split_whitespace().collect();
    if tokens.is_empty() {
        return String::new();
    }
    let expanded: Vec<&str> = tokens
        .into_iter()
        .enumerate()
        .map(|(idx, tok)| match (idx, tok) {
            (0, "dr") => "doctor",
            (0, "mr") => "mister",
            (0, "st") => "saint",
            _ => tok,
        })
        .collect();
    expanded.join(" ")
}

fn expanded_search_query_if_abbreviated(clean_title: &str) -> Option<String> {
    let trimmed = clean_title.trim();
    let low = trimmed.to_ascii_lowercase();
    if let Some(rest) = low.strip_prefix("dr ") {
        if !rest.trim().is_empty() {
            return Some(format!("Doctor {}", trimmed[3..].trim()));
        }
    } else if let Some(rest) = low.strip_prefix("dr.") {
        if !rest.trim().is_empty() {
            return Some(format!("Doctor {}", trimmed[3..].trim()));
        }
    }
    None
}

fn parse_year_u32(val: &Value, field: &str) -> Option<u32> {
    val.get(field)
        .and_then(|v| v.as_str())
        .and_then(|s| s.get(..4))
        .and_then(|y| y.parse::<u32>().ok())
}

/// Scores a TMDB search candidate so popular modern matches (e.g. Doctor Who 2005 vs 1963)
/// naturally beat old low-vote homonyms unless an explicit year was specified.
pub fn score_tmdb_candidate(
    item: &Value,
    query: &ParsedQuery,
    is_tv: bool,
    result_idx: usize,
) -> f64 {
    let title_field = if is_tv { "name" } else { "title" };
    let orig_field = if is_tv { "original_name" } else { "original_title" };
    let date_field = if is_tv { "first_air_date" } else { "release_date" };

    let title_raw = item.get(title_field).and_then(|v| v.as_str()).unwrap_or("");
    let orig_raw = item.get(orig_field).and_then(|v| v.as_str()).unwrap_or("");

    let q_norm = normalize_for_match(&query.clean_title);
    let q_exp = expand_common_abbreviations(&q_norm);

    let t_norm = normalize_for_match(title_raw);
    let t_exp = expand_common_abbreviations(&t_norm);
    let o_norm = normalize_for_match(orig_raw);
    let o_exp = expand_common_abbreviations(&o_norm);

    let mut score = 0.0f64;

    if !q_norm.is_empty()
        && (t_norm == q_norm || o_norm == q_norm || t_exp == q_exp || o_exp == q_exp)
    {
        score += 100.0;
    } else if !q_exp.is_empty()
        && (t_exp.starts_with(&q_exp) || o_exp.starts_with(&q_exp))
    {
        score += 45.0;
    } else if !q_exp.is_empty()
        && (t_exp.contains(&q_exp) || o_exp.contains(&q_exp) || q_exp.contains(&t_exp) && t_exp.len() >= 4)
    {
        score += 20.0;
    }

    score += (10usize.saturating_sub(result_idx) as f64) * 1.2;

    let cand_year = parse_year_u32(item, date_field);
    match (query.year, cand_year) {
        (Some(target), Some(cy)) => {
            if cy == target {
                score += 85.0;
            } else if cy.abs_diff(target) == 1 {
                score += 40.0;
            } else {
                score -= 25.0;
            }
        }
        (None, Some(cy)) => {
            if cy >= 2000 {
                score += 14.0;
            } else if cy >= 1990 {
                score += 6.0;
            } else if cy < 1985 {
                score -= 12.0;
            }
        }
        _ => {}
    }

    let vote_count = item
        .get("vote_count")
        .and_then(|v| v.as_u64())
        .unwrap_or(0) as f64;
    let popularity = item
        .get("popularity")
        .and_then(|v| v.as_f64())
        .unwrap_or(0.0)
        .max(0.0);

    score += (vote_count + 1.0).ln() * 12.0;
    score += (popularity + 1.0).ln() * 3.0;

    if item
        .get("poster_path")
        .and_then(|v| v.as_str())
        .map(|s| !s.is_empty())
        .unwrap_or(false)
    {
        score += 5.0;
    }
    if item
        .get("overview")
        .and_then(|v| v.as_str())
        .map(|s| !s.trim().is_empty())
        .unwrap_or(false)
    {
        score += 3.0;
    }

    score
}

pub fn rank_tmdb_candidates(candidates: &[Value], query: &ParsedQuery, is_tv: bool) -> Vec<(i64, f64)> {
    let mut seen = HashSet::new();
    let mut scored: Vec<(i64, f64)> = Vec::new();
    for (idx, item) in candidates.iter().enumerate() {
        let Some(id) = item.get("id").and_then(|v| v.as_i64()) else {
            continue;
        };
        if id <= 0 || !seen.insert(id) {
            continue;
        }
        let s = score_tmdb_candidate(item, query, is_tv, idx);
        scored.push((id, s));
    }
    scored.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal));
    scored
}

fn image_url(path: Option<&str>, size: &str) -> Option<String> {
    let p = path?.trim();
    if p.len() < 2 || p.len() > 120 || !p.starts_with('/') || p.contains("..") {
        return None;
    }
    if !p[1..]
        .bytes()
        .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'_' | b'.' | b'-'))
    {
        return None;
    }
    Some(format!("https://image.tmdb.org/t/p/{size}{p}"))
}

fn extract_genres(val: &Value) -> Vec<String> {
    val.get("genres")
        .and_then(|g| g.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|item| item.get("name").and_then(|n| n.as_str()).map(|s| s.to_string()))
                .take(4)
                .collect()
        })
        .unwrap_or_default()
}

fn extract_director(val: &Value) -> Option<String> {
    val.get("credits")?
        .get("crew")?
        .as_array()?
        .iter()
        .find(|p| p.get("job").and_then(|j| j.as_str()) == Some("Director"))
        .and_then(|p| p.get("name").and_then(|n| n.as_str()))
        .map(|s| s.to_string())
}

fn extract_cast(val: &Value) -> Vec<String> {
    val.get("credits")
        .and_then(|c| c.get("cast"))
        .and_then(|c| c.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|p| p.get("name").and_then(|n| n.as_str()).map(|s| s.to_string()))
                .take(6)
                .collect()
        })
        .unwrap_or_default()
}

async fn fetch_json(client: &Client, url: &str) -> Option<Value> {
    let resp = client.get(url).send().await.ok()?;
    if !resp.status().is_success() {
        return None;
    }
    if let Some(len) = resp.content_length() {
        if len > MAX_TMDB_JSON_BYTES as u64 {
            return None;
        }
    }
    let mut buf = Vec::with_capacity(
        resp.content_length()
            .map(|l| (l as usize).min(MAX_TMDB_JSON_BYTES))
            .unwrap_or(16 * 1024),
    );
    let mut stream = resp.bytes_stream();
    while let Some(chunk_res) = stream.next().await {
        let chunk = chunk_res.ok()?;
        if buf.len().saturating_add(chunk.len()) > MAX_TMDB_JSON_BYTES {
            return None;
        }
        buf.extend_from_slice(&chunk);
    }
    serde_json::from_slice::<Value>(&buf).ok()
}

#[allow(dead_code)]
pub async fn fetch_tmdb_auto(
    client: &Client,
    api_key: &str,
    file_name: &str,
    folder_name: Option<&str>,
) -> Option<TmdbMetadata> {
    let mut cache = TmdbBatchCache::default();
    fetch_tmdb_auto_cached(client, api_key, file_name, folder_name, None, &mut cache).await
}

pub async fn fetch_tmdb_auto_cached(
    client: &Client,
    api_key: &str,
    file_name: &str,
    folder_name: Option<&str>,
    parent_folder_name: Option<&str>,
    cache: &mut TmdbBatchCache,
) -> Option<TmdbMetadata> {
    let key = api_key.trim();
    if key.is_empty() {
        return None;
    }
    let query = parse_media_query_with_ancestors(file_name, folder_name, parent_folder_name);
    let title_chars = query.clean_title.trim().chars().count();
    if title_chars == 0 || (title_chars < 2 && query.year.is_none() && !query.is_episode()) {
        return None;
    }

    if query.is_episode() {
        if let Some(ep) = fetch_episode_by_query_cached(client, key, &query, cache).await {
            return Some(ep);
        }
        fetch_movie_by_query(client, key, &query).await
    } else {
        if let Some(movie) = fetch_movie_by_query(client, key, &query).await {
            return Some(movie);
        }
        fetch_tv_fallback_cached(client, key, &query, cache).await
    }
}

async fn fetch_movie_by_query(client: &Client, api_key: &str, query: &ParsedQuery) -> Option<TmdbMetadata> {
    let enc_key = urlencoding::encode(api_key);
    let encoded = urlencoding::encode(&query.clean_title);
    let lang = crate::i18n::tmdb_language();
    let mut url = format!("{TMDB_API_BASE}/search/movie?api_key={enc_key}&language={lang}&query={encoded}");
    if let Some(y) = query.year {
        url.push_str(&format!("&year={y}"));
    }

    let mut results = fetch_json(client, &url)
        .await
        .and_then(|j| j.get("results").and_then(|r| r.as_array()).cloned())
        .unwrap_or_default();

    if results.is_empty() && query.year.is_some() {
        let fallback_url = format!("{TMDB_API_BASE}/search/movie?api_key={enc_key}&language={lang}&query={encoded}");
        results = fetch_json(client, &fallback_url)
            .await
            .and_then(|j| j.get("results").and_then(|r| r.as_array()).cloned())
            .unwrap_or_default();
    }

    if let Some(expanded) = expanded_search_query_if_abbreviated(&query.clean_title) {
        let enc_exp = urlencoding::encode(&expanded);
        let exp_url = format!("{TMDB_API_BASE}/search/movie?api_key={enc_key}&language={lang}&query={enc_exp}");
        if let Some(extra) = fetch_json(client, &exp_url)
            .await
            .and_then(|j| j.get("results").and_then(|r| r.as_array()).cloned())
        {
            results.extend(extra);
        }
    }

    let ranked = rank_tmdb_candidates(&results, query, false);
    let (movie_id, _) = ranked.first()?;
    fetch_movie_by_id(client, api_key, *movie_id).await
}

pub async fn fetch_movie_by_id(client: &Client, api_key: &str, movie_id: i64) -> Option<TmdbMetadata> {
    let enc_key = urlencoding::encode(api_key.trim());
    let lang = crate::i18n::tmdb_language();
    let detail_url = format!(
        "{TMDB_API_BASE}/movie/{movie_id}?api_key={enc_key}&language={lang}&append_to_response=credits"
    );
    let detail = fetch_json(client, &detail_url).await?;

    let mut overview = detail
        .get("overview")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim()
        .to_string();
    if overview.is_empty() && lang != "en-US" {
        let en_url = format!("{TMDB_API_BASE}/movie/{movie_id}?api_key={enc_key}&language=en-US");
        if let Some(en) = fetch_json(client, &en_url).await {
            overview = en
                .get("overview")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
        }
    }

    let year = detail
        .get("release_date")
        .and_then(|v| v.as_str())
        .and_then(|s| s.get(..4))
        .map(|s| s.to_string());

    Some(TmdbMetadata {
        tmdb_id: movie_id,
        media_type: "movie".to_string(),
        is_episode: false,
        title: detail
            .get("title")
            .and_then(|v| v.as_str())
            .unwrap_or(crate::i18n::pick6("Film", "Movie", "Película", "Filme", "Film", "Film"))
            .to_string(),
        original_title: detail
            .get("original_title")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string()),
        episode_title: None,
        season_number: None,
        episode_number: None,
        year,
        rating: detail
            .get("vote_average")
            .and_then(|v| v.as_f64())
            .filter(|r| *r > 0.0),
        runtime_minutes: detail
            .get("runtime")
            .and_then(|v| v.as_i64())
            .filter(|r| *r > 0)
            .map(|r| r as i32),
        genres: extract_genres(&detail),
        overview,
        director: extract_director(&detail),
        cast: extract_cast(&detail),
        poster_url: image_url(detail.get("poster_path").and_then(|v| v.as_str()), "w500"),
        backdrop_url: image_url(detail.get("backdrop_path").and_then(|v| v.as_str()), "w780"),
        still_url: None,
    })
}

async fn resolve_best_tv_id_cached(
    client: &Client,
    api_key: &str,
    query: &ParsedQuery,
    cache: &mut TmdbBatchCache,
) -> Option<i64> {
    let norm_title = expand_common_abbreviations(&normalize_for_match(&query.clean_title));
    let cache_key = if norm_title.is_empty() {
        None
    } else {
        Some(format!(
            "{}|{}|{}",
            norm_title,
            query.year.map(|y| y.to_string()).unwrap_or_default(),
            query.season.map(|s| if s > 10 { s.to_string() } else { "std".to_string() }).unwrap_or_default(),
        ))
    };
    if let Some(ref key) = cache_key {
        if let Some(&cached_id) = cache.query_to_tv_id.get(key) {
            return Some(cached_id);
        }
    }

    let enc_key = urlencoding::encode(api_key);
    let encoded = urlencoding::encode(&query.clean_title);
    let lang = crate::i18n::tmdb_language();
    let mut url = format!("{TMDB_API_BASE}/search/tv?api_key={enc_key}&language={lang}&query={encoded}");
    if let Some(y) = query.year {
        url.push_str(&format!("&first_air_date_year={y}"));
    }

    let mut results = fetch_json(client, &url)
        .await
        .and_then(|j| j.get("results").and_then(|r| r.as_array()).cloned())
        .unwrap_or_default();

    if results.is_empty() && query.year.is_some() {
        let fallback_url = format!("{TMDB_API_BASE}/search/tv?api_key={enc_key}&language={lang}&query={encoded}");
        results = fetch_json(client, &fallback_url)
            .await
            .and_then(|j| j.get("results").and_then(|r| r.as_array()).cloned())
            .unwrap_or_default();
    }

    // Expand leading abbreviations like "Dr Who" -> also search "Doctor Who"
    if let Some(expanded) = expanded_search_query_if_abbreviated(&query.clean_title) {
        let enc_exp = urlencoding::encode(&expanded);
        let mut exp_url = format!("{TMDB_API_BASE}/search/tv?api_key={enc_key}&language={lang}&query={enc_exp}");
        if let Some(y) = query.year {
            exp_url.push_str(&format!("&first_air_date_year={y}"));
        }
        if let Some(extra) = fetch_json(client, &exp_url)
            .await
            .and_then(|j| j.get("results").and_then(|r| r.as_array()).cloned())
        {
            results.extend(extra);
        }
    }

    let ranked = rank_tmdb_candidates(&results, query, true);
    if ranked.is_empty() {
        return None;
    }

    // If a specific season is requested and no explicit year was given, verify the top candidate
    // actually has that season (e.g. Doctor Who S05 won't pick 2-season 2023 reboot, S15 picks 1963)
    let mut chosen_id = ranked[0].0;
    if let Some(req_season) = query.season.filter(|s| *s >= 1) {
        if query.year.is_none() && ranked.len() > 1 {
            let top_score = ranked[0].1;
            for &(cand_id, cand_score) in ranked.iter().take(3) {
                if top_score - cand_score > 65.0 {
                    break;
                }
                if let Some(detail) = fetch_tv_detail_cached(client, api_key, cand_id, cache).await {
                    let has_season = detail.available_seasons.contains(&req_season)
                        || detail.number_of_seasons >= req_season;
                    if has_season {
                        chosen_id = cand_id;
                        break;
                    }
                }
            }
        }
    }

    if let Some(key) = cache_key {
        cache.query_to_tv_id.insert(key, chosen_id);
    }
    Some(chosen_id)
}

async fn fetch_episode_by_query_cached(
    client: &Client,
    api_key: &str,
    query: &ParsedQuery,
    cache: &mut TmdbBatchCache,
) -> Option<TmdbMetadata> {
    let season = query.season?;
    let episode = query.episode?;
    let tv_id = resolve_best_tv_id_cached(client, api_key, query, cache).await?;
    fetch_tv_by_id_cached(client, api_key, tv_id, Some(season), Some(episode), cache).await
}

async fn fetch_tv_fallback_cached(
    client: &Client,
    api_key: &str,
    query: &ParsedQuery,
    cache: &mut TmdbBatchCache,
) -> Option<TmdbMetadata> {
    let tv_id = resolve_best_tv_id_cached(client, api_key, query, cache).await?;
    fetch_tv_by_id_cached(client, api_key, tv_id, None, None, cache).await
}

async fn fetch_tv_detail_cached(
    client: &Client,
    api_key: &str,
    tv_id: i64,
    cache: &mut TmdbBatchCache,
) -> Option<CachedShowDetail> {
    if let Some(existing) = cache.shows.get(&tv_id) {
        return Some(existing.clone());
    }
    let enc_key = urlencoding::encode(api_key.trim());
    let lang = crate::i18n::tmdb_language();
    let detail_url = format!(
        "{TMDB_API_BASE}/tv/{tv_id}?api_key={enc_key}&language={lang}&append_to_response=credits"
    );
    let detail = fetch_json(client, &detail_url).await?;

    let mut overview = detail
        .get("overview")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim()
        .to_string();
    if overview.is_empty() && lang != "en-US" {
        let en_url = format!("{TMDB_API_BASE}/tv/{tv_id}?api_key={enc_key}&language=en-US");
        if let Some(en) = fetch_json(client, &en_url).await {
            overview = en
                .get("overview")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim()
                .to_string();
        }
    }

    let mut available_seasons = HashSet::new();
    if let Some(seasons_arr) = detail.get("seasons").and_then(|v| v.as_array()) {
        for s in seasons_arr {
            if let Some(num) = s.get("season_number").and_then(|v| v.as_i64()) {
                available_seasons.insert(num as i32);
            }
        }
    }
    let number_of_seasons = detail
        .get("number_of_seasons")
        .and_then(|v| v.as_i64())
        .unwrap_or(available_seasons.len() as i64) as i32;

    let cached = CachedShowDetail {
        tmdb_id: tv_id,
        show_name: detail
            .get("name")
            .and_then(|v| v.as_str())
            .unwrap_or(crate::i18n::pick6("Série", "Series", "Serie", "Série", "Serie", "Serie"))
            .to_string(),
        original_name: detail
            .get("original_name")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string()),
        year: detail
            .get("first_air_date")
            .and_then(|v| v.as_str())
            .and_then(|s| s.get(..4))
            .map(|s| s.to_string()),
        rating: detail
            .get("vote_average")
            .and_then(|v| v.as_f64())
            .filter(|r| *r > 0.0),
        genres: extract_genres(&detail),
        overview,
        cast: extract_cast(&detail),
        poster_url: image_url(detail.get("poster_path").and_then(|v| v.as_str()), "w500"),
        backdrop_url: image_url(detail.get("backdrop_path").and_then(|v| v.as_str()), "w780"),
        available_seasons,
        number_of_seasons,
    };
    cache.shows.insert(tv_id, cached.clone());
    Some(cached)
}

async fn fetch_season_episode_cached(
    client: &Client,
    api_key: &str,
    tv_id: i64,
    season: i32,
    episode: i32,
    cache: &mut TmdbBatchCache,
) -> Option<CachedSeasonEpisode> {
    let key = (tv_id, season);
    if !cache.seasons.contains_key(&key) {
        let enc_key = urlencoding::encode(api_key.trim());
        let lang = crate::i18n::tmdb_language();
        let url = format!("{TMDB_API_BASE}/tv/{tv_id}/season/{season}?api_key={enc_key}&language={lang}");
        if let Some(json) = fetch_json(client, &url).await {
            let mut map = HashMap::new();
            if let Some(eps) = json.get("episodes").and_then(|v| v.as_array()) {
                for ep in eps {
                    let Some(num) = ep.get("episode_number").and_then(|v| v.as_i64()) else {
                        continue;
                    };
                    map.insert(
                        num as i32,
                        CachedSeasonEpisode {
                            name: ep
                                .get("name")
                                .and_then(|v| v.as_str())
                                .filter(|v| !v.trim().is_empty())
                                .map(|v| v.to_string()),
                            overview: ep
                                .get("overview")
                                .and_then(|v| v.as_str())
                                .filter(|v| !v.trim().is_empty())
                                .map(|v| v.trim().to_string()),
                            rating: ep
                                .get("vote_average")
                                .and_then(|v| v.as_f64())
                                .filter(|r| *r > 0.0),
                            runtime: ep
                                .get("runtime")
                                .and_then(|v| v.as_i64())
                                .filter(|r| *r > 0)
                                .map(|r| r as i32),
                            still_url: image_url(ep.get("still_path").and_then(|v| v.as_str()), "w500"),
                        },
                    );
                }
            }
            cache.seasons.insert(key, map);
        }
    }
    cache
        .seasons
        .get(&key)
        .and_then(|season_map| season_map.get(&episode).cloned())
}

pub async fn fetch_tv_by_id(
    client: &Client,
    api_key: &str,
    tv_id: i64,
    season: Option<i32>,
    episode: Option<i32>,
) -> Option<TmdbMetadata> {
    let mut cache = TmdbBatchCache::default();
    fetch_tv_by_id_cached(client, api_key, tv_id, season, episode, &mut cache).await
}

pub async fn fetch_tv_by_id_cached(
    client: &Client,
    api_key: &str,
    tv_id: i64,
    season: Option<i32>,
    episode: Option<i32>,
    cache: &mut TmdbBatchCache,
) -> Option<TmdbMetadata> {
    let detail = fetch_tv_detail_cached(client, api_key, tv_id, cache).await?;

    let ep_info = if let (Some(s), Some(e)) = (season, episode) {
        fetch_season_episode_cached(client, api_key, tv_id, s, e, cache).await
    } else {
        None
    };

    Some(TmdbMetadata {
        tmdb_id: tv_id,
        media_type: "tv".to_string(),
        is_episode: season.is_some() && episode.is_some(),
        title: detail.show_name,
        original_title: detail.original_name,
        episode_title: ep_info.as_ref().and_then(|e| e.name.clone()),
        season_number: season,
        episode_number: episode,
        year: detail.year,
        rating: ep_info.as_ref().and_then(|e| e.rating).or(detail.rating),
        runtime_minutes: ep_info.as_ref().and_then(|e| e.runtime),
        genres: detail.genres,
        overview: ep_info
            .as_ref()
            .and_then(|e| e.overview.clone())
            .unwrap_or(detail.overview),
        director: None,
        cast: detail.cast,
        poster_url: detail.poster_url,
        backdrop_url: detail.backdrop_url,
        still_url: ep_info.and_then(|e| e.still_url),
    })
}

pub async fn search_tmdb_multi(
    client: &Client,
    api_key: &str,
    query: &str,
) -> Vec<TmdbSearchCandidate> {
    let key = api_key.trim();
    if key.is_empty() || query.trim().len() < 2 {
        return Vec::new();
    }
    let enc_key = urlencoding::encode(key);
    let encoded = urlencoding::encode(query.trim());
    let lang = crate::i18n::tmdb_language();
    let url = format!("{TMDB_API_BASE}/search/multi?api_key={enc_key}&language={lang}&query={encoded}");
    let mut raw_items = fetch_json(client, &url)
        .await
        .and_then(|j| j.get("results").and_then(|v| v.as_array()).cloned())
        .unwrap_or_default();

    if let Some(expanded) = expanded_search_query_if_abbreviated(query.trim()) {
        let enc_exp = urlencoding::encode(&expanded);
        let exp_url = format!("{TMDB_API_BASE}/search/multi?api_key={enc_key}&language={lang}&query={enc_exp}");
        if let Some(extra) = fetch_json(client, &exp_url)
            .await
            .and_then(|j| j.get("results").and_then(|v| v.as_array()).cloned())
        {
            raw_items.extend(extra);
        }
    }

    let mut seen = HashSet::new();
    raw_items
        .iter()
        .filter_map(|item| {
            let media_type = item.get("media_type")?.as_str()?;
            if media_type != "movie" && media_type != "tv" {
                return None;
            }
            let tmdb_id = item.get("id")?.as_i64()?;
            if !seen.insert((media_type.to_string(), tmdb_id)) {
                return None;
            }
            let title = if media_type == "movie" {
                item.get("title")?.as_str()?.to_string()
            } else {
                item.get("name")?.as_str()?.to_string()
            };
            let date = if media_type == "movie" {
                item.get("release_date").and_then(|v| v.as_str())
            } else {
                item.get("first_air_date").and_then(|v| v.as_str())
            };
            Some(TmdbSearchCandidate {
                tmdb_id,
                media_type: media_type.to_string(),
                title,
                year: date.and_then(|d| d.get(..4)).map(|s| s.to_string()),
                rating: item.get("vote_average").and_then(|v| v.as_f64()).filter(|r| *r > 0.0),
                overview: item
                    .get("overview")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string(),
                poster_url: image_url(item.get("poster_path").and_then(|v| v.as_str()), "w300"),
            })
        })
        .take(12)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn parses_movie_and_year() {
        let q = parse_media_query(
            "Harry Potter and the Half-Blood Prince (2009) MULTi VF2 2160p 10bit.mkv",
            Some("Films"),
        );
        assert!(!q.is_episode());
        assert_eq!(q.clean_title, "Harry Potter and the Half-Blood Prince");
        assert_eq!(q.year, Some(2009));
    }

    #[test]
    fn parses_series_episode() {
        let q = parse_media_query("Breaking.Bad.S02E05.1080p.mkv", Some("Breaking Bad"));
        assert!(q.is_episode());
        assert_eq!(q.clean_title, "Breaking Bad");
        assert_eq!(q.season, Some(2));
        assert_eq!(q.episode, Some(5));
    }

    #[test]
    fn parses_nested_season_folder_and_grandparent_show_name() {
        let q = parse_media_query_with_ancestors(
            "01 - Rose.mkv",
            Some("S1"),
            Some("Doctor Who (2005)"),
        );
        assert!(q.is_episode());
        assert_eq!(q.clean_title, "Doctor Who");
        assert_eq!(q.year, Some(2005));
        assert_eq!(q.season, Some(1));
        assert_eq!(q.episode, Some(1));

        let q2 = parse_media_query_with_ancestors(
            "Doctor.Who.S02E03.1080p.mkv",
            Some("Saison 2"),
            Some("Doctor Who (2005)"),
        );
        assert!(q2.is_episode());
        assert_eq!(q2.clean_title, "Doctor Who");
        assert_eq!(q2.year, Some(2005));
        assert_eq!(q2.season, Some(2));
        assert_eq!(q2.episode, Some(3));
    }

    #[test]
    fn handles_unicode_case_expansion_without_panic() {
        // Turkish capital I with dot ('İ' U+0130) expands in byte length when lowercased
        let q = parse_media_query("İstanbul Episode 03.mkv", Some("Saison 1"));
        assert!(q.is_episode());
        assert_eq!(q.season, Some(1));
        assert_eq!(q.episode, Some(3));
    }

    #[test]
    fn ranks_doctor_who_2005_above_1963_and_2023_when_no_year() {
        let candidates = vec![
            json!({
                "id": 121,
                "name": "Doctor Who",
                "original_name": "Doctor Who",
                "first_air_date": "1963-11-23",
                "vote_count": 650,
                "popularity": 120.0,
                "poster_path": "/classic.jpg",
                "overview": "Classic 1963 series"
            }),
            json!({
                "id": 57243,
                "name": "Doctor Who",
                "original_name": "Doctor Who",
                "first_air_date": "2005-03-26",
                "vote_count": 3150,
                "popularity": 240.0,
                "poster_path": "/2005.jpg",
                "overview": "Modern 2005 series"
            }),
            json!({
                "id": 239770,
                "name": "Doctor Who",
                "original_name": "Doctor Who",
                "first_air_date": "2023-11-25",
                "vote_count": 420,
                "popularity": 110.0,
                "poster_path": "/2023.jpg",
                "overview": "2023 reboot"
            }),
        ];

        // "Dr Who" without year -> 2005 wins!
        let q = parse_media_query("Dr Who S01E01.mkv", None);
        let ranked = rank_tmdb_candidates(&candidates, &q, true);
        assert_eq!(ranked[0].0, 57243);

        // Explicit "(1963)" -> 1963 wins!
        let q_classic = parse_media_query("Doctor Who (1963) S01E01.mkv", None);
        let ranked_classic = rank_tmdb_candidates(&candidates, &q_classic, true);
        assert_eq!(ranked_classic[0].0, 121);
    }

    #[test]
    fn handles_tricky_movie_and_series_titles_without_false_positives() {
        // P2-C6: Creep / Sleep / 300 / 28 Days Later must stay movies
        let creep = parse_media_query("Creep.2014.1080p.mkv", Some("Films"));
        assert!(!creep.is_episode());
        assert_eq!(creep.clean_title, "Creep");
        assert_eq!(creep.year, Some(2014));

        let three_hundred = parse_media_query("300.mkv", Some("Films"));
        assert!(!three_hundred.is_episode());
        assert_eq!(three_hundred.clean_title, "300");

        let days = parse_media_query("28 Days Later (2002).mkv", Some("Horror"));
        assert!(!days.is_episode());
        assert_eq!(days.clean_title, "28 Days Later");
        assert_eq!(days.year, Some(2002));

        // P2-M12: Soft tags inside real titles + last-year rule
        let french = parse_media_query("The.French.Dispatch.2021.1080p.mkv", None);
        assert_eq!(french.clean_title, "The French Dispatch");
        assert_eq!(french.year, Some(2021));

        let web = parse_media_query("Madame.Web.2024.WEB-DL.mkv", None);
        assert_eq!(web.clean_title, "Madame Web");
        assert_eq!(web.year, Some(2024));

        let odyssey = parse_media_query("2001.A.Space.Odyssey.1968.2160p.mkv", None);
        assert_eq!(odyssey.clean_title, "2001 A Space Odyssey");
        assert_eq!(odyssey.year, Some(1968));

        // Long anime episodes, multi-episode, anime dash, Specials folder, aspect ratio guard
        let op = parse_media_query("One.Piece.S01E1089.1080p.mkv", None);
        assert_eq!((op.season, op.episode), (Some(1), Some(1089)));

        let multi = parse_media_query("Lost.S01E01E02.1080p.mkv", None);
        assert_eq!((multi.season, multi.episode), (Some(1), Some(1)));

        let anime = parse_media_query("Frieren - 05 (1080p).mkv", None);
        assert_eq!(anime.clean_title, "Frieren");
        assert_eq!((anime.season, anime.episode), (Some(1), Some(5)));

        assert_eq!(find_folder_season("Specials"), Some(0));
        assert_eq!(find_folder_season("Spéciaux"), Some(0));

        let aspect = parse_media_query("Classic.Movie.4x3.1995.mkv", None);
        assert!(!aspect.is_episode());

        // P2-C7: Unicode scripts preserved in normalize_for_match
        assert_eq!(normalize_for_match("進撃の巨人"), "進撃の巨人");
        assert_eq!(normalize_for_match("Сталкер"), "сталкер");
    }
}

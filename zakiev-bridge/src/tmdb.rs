use crate::models::TmdbMetadata;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use serde_json::Value;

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

fn is_noise_token(token: &str) -> bool {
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
            | "french"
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
            | "web"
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

fn is_generic_folder(name: &str) -> bool {
    matches!(
        name.trim().to_ascii_lowercase().as_str(),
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
            | "tv"
            | "anime"
            | "animes"
    )
}

fn find_sxxexx(s: &str) -> Option<(usize, i32, i32)> {
    let bytes = s.as_bytes();
    for (i, ch) in s.char_indices() {
        let prev_ok = i == 0 || s[..i].chars().next_back().map(is_sep).unwrap_or(false);
        if !prev_ok {
            continue;
        }
        // S01E05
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
                    while j < bytes.len() && bytes[j].is_ascii_digit() && j - e_start < 3 {
                        j += 1;
                    }
                    let next_ok = j == bytes.len() || s[j..].chars().next().map(is_sep).unwrap_or(false);
                    if j > e_start && next_ok {
                        let season = s[s_start..s_end].parse::<i32>().ok()?;
                        let episode = s[e_start..j].parse::<i32>().ok()?;
                        return Some((i, season, episode));
                    }
                }
            }
        }
        // 1x05
        if ch.is_ascii_digit() {
            let mut j = i;
            while j < bytes.len() && bytes[j].is_ascii_digit() && j - i < 2 {
                j += 1;
            }
            let s_end = j;
            if j < bytes.len() && matches!(bytes[j], b'x' | b'X') {
                j += 1;
                let e_start = j;
                while j < bytes.len() && bytes[j].is_ascii_digit() && j - e_start < 3 {
                    j += 1;
                }
                let next_ok = j == bytes.len() || s[j..].chars().next().map(is_sep).unwrap_or(false);
                if j > e_start && next_ok {
                    let season = s[i..s_end].parse::<i32>().ok()?;
                    let episode = s[e_start..j].parse::<i32>().ok()?;
                    return Some((i, season, episode));
                }
            }
        }
    }
    None
}

fn find_folder_season(folder: &str) -> Option<i32> {
    let low = folder.to_lowercase();
    for marker in ["saison", "season"] {
        if let Some(pos) = low.find(marker) {
            let rest = &low[pos + marker.len()..];
            let digits: String = rest
                .chars()
                .skip_while(|c| !c.is_ascii_digit())
                .take_while(|c| c.is_ascii_digit())
                .collect();
            if let Ok(n) = digits.parse::<i32>() {
                return Some(n);
            }
        }
    }
    None
}

/// Safe UTF-8 episode finder: slices directly on `low` so Unicode case-folding length changes
/// (such as `'İ'` U+0130) can never cause a byte-boundary panic.
fn find_episode_only(s: &str) -> Option<(String, i32)> {
    let low = s.to_lowercase();
    for marker in ["épisode", "episode", "ep.", "ep "] {
        if let Some(pos) = low.find(marker) {
            let rest = &low[pos + marker.len()..];
            let digits: String = rest
                .chars()
                .skip_while(|c| matches!(c, ' ' | '.' | '_' | '-'))
                .take_while(|c| c.is_ascii_digit())
                .collect();
            if let Ok(ep) = digits.parse::<i32>() {
                return Some((low[..pos].to_string(), ep));
            }
        }
    }
    None
}

fn clean_title_and_year(raw: &str) -> (String, Option<u32>) {
    let normalized = raw.replace(['.', '_'], " ");
    let mut year: Option<u32> = None;
    let mut words: Vec<String> = Vec::new();

    for token in normalized.split_whitespace() {
        let stripped = token.trim_matches(|c| matches!(c, '(' | ')' | '[' | ']' | '-' | ':'));
        if stripped.is_empty() {
            continue;
        }
        if stripped.len() == 4 && stripped.chars().all(|c| c.is_ascii_digit()) {
            if let Ok(y) = stripped.parse::<u32>() {
                if (1920..=2035).contains(&y) && !words.is_empty() {
                    year = Some(y);
                    break;
                }
            }
        }
        if is_noise_token(stripped) && !words.is_empty() {
            break;
        }
        words.push(stripped.to_string());
    }

    (words.join(" ").trim().to_string(), year)
}

pub fn parse_media_query(file_name: &str, folder_name: Option<&str>) -> ParsedQuery {
    let stem = strip_extension(file_name);
    let cleaned_raw = strip_paired(&strip_paired(&stem, '[', ']'), '{', '}');

    if let Some((idx, season, episode)) = find_sxxexx(&cleaned_raw) {
        let (mut title, year) = clean_title_and_year(&cleaned_raw[..idx]);
        if title.len() < 2 {
            if let Some(f) = folder_name.filter(|f| !is_generic_folder(f)) {
                let (ft, _) = clean_title_and_year(f);
                if !ft.is_empty() {
                    title = ft;
                }
            }
        }
        return ParsedQuery {
            clean_title: title,
            year,
            season: Some(season),
            episode: Some(episode),
        };
    }

    if let Some((prefix_low, episode)) = find_episode_only(&cleaned_raw) {
        let season = folder_name.and_then(find_folder_season).unwrap_or(1);
        let (mut title, year) = clean_title_and_year(&prefix_low);
        if title.len() < 2 {
            if let Some(f) = folder_name.filter(|f| !is_generic_folder(f)) {
                let cleaned_folder = f
                    .replace("Saison", "")
                    .replace("saison", "")
                    .replace("Season", "")
                    .replace("season", "");
                let (ft, _) = clean_title_and_year(&cleaned_folder);
                if !ft.is_empty() {
                    title = ft;
                }
            }
        }
        return ParsedQuery {
            clean_title: title,
            year,
            season: Some(season),
            episode: Some(episode),
        };
    }

    let (title, year) = clean_title_and_year(&cleaned_raw);
    ParsedQuery {
        clean_title: if title.is_empty() { stem } else { title },
        year,
        season: None,
        episode: None,
    }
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
    let bytes = resp.bytes().await.ok()?;
    if bytes.len() > MAX_TMDB_JSON_BYTES {
        return None;
    }
    serde_json::from_slice::<Value>(&bytes).ok()
}

pub async fn fetch_tmdb_auto(
    client: &Client,
    api_key: &str,
    file_name: &str,
    folder_name: Option<&str>,
) -> Option<TmdbMetadata> {
    let key = api_key.trim();
    if key.is_empty() {
        return None;
    }
    let query = parse_media_query(file_name, folder_name);
    if query.clean_title.len() < 2 {
        return None;
    }

    if query.is_episode() {
        if let Some(ep) = fetch_episode_by_query(client, key, &query).await {
            return Some(ep);
        }
        fetch_movie_by_query(client, key, &query).await
    } else {
        if let Some(movie) = fetch_movie_by_query(client, key, &query).await {
            return Some(movie);
        }
        fetch_tv_fallback(client, key, &query).await
    }
}

async fn fetch_movie_by_query(client: &Client, api_key: &str, query: &ParsedQuery) -> Option<TmdbMetadata> {
    let enc_key = urlencoding::encode(api_key);
    let encoded = urlencoding::encode(&query.clean_title);
    let mut url = format!("{TMDB_API_BASE}/search/movie?api_key={enc_key}&language=fr-FR&query={encoded}");
    if let Some(y) = query.year {
        url.push_str(&format!("&year={y}"));
    }

    let mut json = fetch_json(client, &url).await;
    let empty = json
        .as_ref()
        .and_then(|j| j.get("results"))
        .and_then(|r| r.as_array())
        .map(|a| a.is_empty())
        .unwrap_or(true);

    if empty && query.year.is_some() {
        let fallback_url = format!("{TMDB_API_BASE}/search/movie?api_key={enc_key}&language=fr-FR&query={encoded}");
        json = fetch_json(client, &fallback_url).await;
    }

    let first = json?.get("results")?.as_array()?.first()?.clone();
    let movie_id = first.get("id")?.as_i64()?;
    fetch_movie_by_id(client, api_key, movie_id).await
}

pub async fn fetch_movie_by_id(client: &Client, api_key: &str, movie_id: i64) -> Option<TmdbMetadata> {
    let enc_key = urlencoding::encode(api_key.trim());
    let detail_url = format!(
        "{TMDB_API_BASE}/movie/{movie_id}?api_key={enc_key}&language=fr-FR&append_to_response=credits"
    );
    let detail = fetch_json(client, &detail_url).await?;

    let mut overview = detail
        .get("overview")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim()
        .to_string();
    if overview.is_empty() {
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
            .unwrap_or("Film")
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

async fn fetch_episode_by_query(client: &Client, api_key: &str, query: &ParsedQuery) -> Option<TmdbMetadata> {
    let season = query.season?;
    let episode = query.episode?;
    let enc_key = urlencoding::encode(api_key);
    let encoded = urlencoding::encode(&query.clean_title);
    let url = format!("{TMDB_API_BASE}/search/tv?api_key={enc_key}&language=fr-FR&query={encoded}");
    let json = fetch_json(client, &url).await?;
    let first = json.get("results")?.as_array()?.first()?;
    let tv_id = first.get("id")?.as_i64()?;
    fetch_tv_by_id(client, api_key, tv_id, Some(season), Some(episode)).await
}

async fn fetch_tv_fallback(client: &Client, api_key: &str, query: &ParsedQuery) -> Option<TmdbMetadata> {
    let enc_key = urlencoding::encode(api_key);
    let encoded = urlencoding::encode(&query.clean_title);
    let url = format!("{TMDB_API_BASE}/search/tv?api_key={enc_key}&language=fr-FR&query={encoded}");
    let json = fetch_json(client, &url).await?;
    let first = json.get("results")?.as_array()?.first()?;
    let tv_id = first.get("id")?.as_i64()?;
    fetch_tv_by_id(client, api_key, tv_id, None, None).await
}

pub async fn fetch_tv_by_id(
    client: &Client,
    api_key: &str,
    tv_id: i64,
    season: Option<i32>,
    episode: Option<i32>,
) -> Option<TmdbMetadata> {
    let enc_key = urlencoding::encode(api_key.trim());
    let detail_url = format!(
        "{TMDB_API_BASE}/tv/{tv_id}?api_key={enc_key}&language=fr-FR&append_to_response=credits"
    );
    let detail = fetch_json(client, &detail_url).await?;

    let show_name = detail
        .get("name")
        .and_then(|v| v.as_str())
        .unwrap_or("Série")
        .to_string();
    let show_overview = detail
        .get("overview")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .trim()
        .to_string();
    let year = detail
        .get("first_air_date")
        .and_then(|v| v.as_str())
        .and_then(|s| s.get(..4))
        .map(|s| s.to_string());
    let show_rating = detail
        .get("vote_average")
        .and_then(|v| v.as_f64())
        .filter(|r| *r > 0.0);

    let mut ep_title: Option<String> = None;
    let mut ep_overview: Option<String> = None;
    let mut ep_rating: Option<f64> = None;
    let mut ep_runtime: Option<i32> = None;
    let mut ep_still: Option<String> = None;

    if let (Some(s), Some(e)) = (season, episode) {
        let ep_url = format!(
            "{TMDB_API_BASE}/tv/{tv_id}/season/{s}/episode/{e}?api_key={enc_key}&language=fr-FR"
        );
        if let Some(ep_json) = fetch_json(client, &ep_url).await {
            ep_title = ep_json
                .get("name")
                .and_then(|v| v.as_str())
                .filter(|v| !v.trim().is_empty())
                .map(|v| v.to_string());
            ep_overview = ep_json
                .get("overview")
                .and_then(|v| v.as_str())
                .filter(|v| !v.trim().is_empty())
                .map(|v| v.trim().to_string());
            ep_rating = ep_json
                .get("vote_average")
                .and_then(|v| v.as_f64())
                .filter(|r| *r > 0.0);
            ep_runtime = ep_json
                .get("runtime")
                .and_then(|v| v.as_i64())
                .filter(|r| *r > 0)
                .map(|r| r as i32);
            ep_still = image_url(ep_json.get("still_path").and_then(|v| v.as_str()), "w500");
        }
    }

    Some(TmdbMetadata {
        tmdb_id: tv_id,
        media_type: "tv".to_string(),
        is_episode: season.is_some() && episode.is_some(),
        title: show_name,
        original_title: detail
            .get("original_name")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string()),
        episode_title: ep_title,
        season_number: season,
        episode_number: episode,
        year,
        rating: ep_rating.or(show_rating),
        runtime_minutes: ep_runtime,
        genres: extract_genres(&detail),
        overview: ep_overview.unwrap_or(show_overview),
        director: None,
        cast: extract_cast(&detail),
        poster_url: image_url(detail.get("poster_path").and_then(|v| v.as_str()), "w500"),
        backdrop_url: image_url(detail.get("backdrop_path").and_then(|v| v.as_str()), "w780"),
        still_url: ep_still,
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
    let url = format!("{TMDB_API_BASE}/search/multi?api_key={enc_key}&language=fr-FR&query={encoded}");
    let Some(json) = fetch_json(client, &url).await else {
        return Vec::new();
    };
    let Some(arr) = json.get("results").and_then(|v| v.as_array()) else {
        return Vec::new();
    };

    arr.iter()
        .filter_map(|item| {
            let media_type = item.get("media_type")?.as_str()?;
            if media_type != "movie" && media_type != "tv" {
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
                tmdb_id: item.get("id")?.as_i64()?,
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
        .take(10)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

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
    fn handles_unicode_case_expansion_without_panic() {
        // Turkish capital I with dot ('İ' U+0130) expands in byte length when lowercased
        let q = parse_media_query("İstanbul Episode 03.mkv", Some("Saison 1"));
        assert!(q.is_episode());
        assert_eq!(q.season, Some(1));
        assert_eq!(q.episode, Some(3));
    }
}

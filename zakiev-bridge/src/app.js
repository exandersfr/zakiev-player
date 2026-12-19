(() => {
  "use strict";

  const state = {
    serverName: "Zakiev Bridge",
    version: "2.0.0",
    port: 8765,
    lanUrls: [],
    pin: "",
    pinRevealed: false,
    hasBuiltInTmdb: false,
    hasCustomTmdb: false,
    officialRepo: "exandersfr/zakiev-player",
    items: [],
    filter: "all",
    search: "",
    // Navigation drill-down:
    // { mode: "root" }
    // { mode: "series", seriesKey: string }
    // { mode: "season", seriesKey: string, seasonNumber: number }
    // { mode: "detail", itemId: string, backSeriesKey?: string, backSeasonNumber?: number }
    nav: { mode: "root" },
    updateInfo: null,
    engineStatus: null,
    pendingPlayItemId: null,
    tmdbTargetId: null,
    tmdbSeriesIds: null,
    tmdbCandidates: [],
  };

  function postIpc(cmd, payload = {}) {
    if (window.ipc && typeof window.ipc.postMessage === "function") {
      window.ipc.postMessage(JSON.stringify({ cmd, ...payload }));
    }
  }

  function escapeHtml(str) {
    return String(str ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  const frCollator = new Intl.Collator("fr", { sensitivity: "base", numeric: true });
  const naturalCollator = new Intl.Collator(undefined, { numeric: true });

  function isSafeTmdbImg(url) {
    return typeof url === "string" && url.startsWith("https://image.tmdb.org/t/p/");
  }

  function toGridPosterUrl(url) {
    if (!isSafeTmdbImg(url)) return null;
    return url.replace("/t/p/w500/", "/t/p/w342/");
  }

  function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return "";
    const gb = bytes / (1024 * 1024 * 1024);
    if (gb >= 1) return `${gb.toFixed(2)} Go`;
    const mb = bytes / (1024 * 1024);
    return `${mb.toFixed(0)} Mo`;
  }

  function renderWatchProgressBar(progress) {
    const pos = Number(progress?.positionMs || 0);
    const dur = Number(progress?.durationMs || 0);
    if (pos <= 0) return "";
    if (dur > 0 && pos / dur >= 0.95) {
      return `<div class="watch-progress-track" title="Vu (≥ 95 %)"><div class="watch-progress-fill completed" style="width:100%"></div></div>`;
    }
    const startThreshold = dur > 0 ? Math.max(1000, Math.min(dur * 0.05, 180000)) : 180000;
    if (pos < startThreshold) return "";
    const pct = dur > 0 ? Math.min(100, Math.max(4, (pos / dur) * 100)) : 8;
    return `<div class="watch-progress-track" title="En cours (${Math.round(pct)} %)"><div class="watch-progress-fill in-progress" style="width:${pct.toFixed(1)}%"></div></div>`;
  }

  function normalizeSeriesTitleKey(raw) {
    const base = String(raw || "")
      .normalize("NFD")
      .replace(/[\u0300-\u036f]/g, "")
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, " ")
      .trim();
    if (base.startsWith("dr ")) return `doctor ${base.slice(3)}`;
    return base;
  }

  function extractItemEpisodeInfo(item) {
    const m = item.tmdb;
    const isTvTmdb = Boolean(m && (m.isEpisode || m.mediaType === "tv") && (m.seasonNumber != null || item.parsedSeason != null));
    if (isTvTmdb) {
      return {
        isSeries: true,
        seriesKey: m.tmdbId > 0 ? `tmdb:${m.tmdbId}` : `title:${normalizeSeriesTitleKey(m.title || item.parsedSeriesTitle || item.title)}`,
        normTitle: normalizeSeriesTitleKey(m.title || item.parsedSeriesTitle || item.title),
        seriesTitle: m.title || item.parsedSeriesTitle || item.title,
        seasonNumber: m.seasonNumber ?? item.parsedSeason ?? 1,
        episodeNumber: m.episodeNumber ?? item.parsedEpisode ?? 0,
      };
    }
    if (item.parsedSeason != null && item.parsedEpisode != null && item.parsedSeriesTitle) {
      return {
        isSeries: true,
        seriesKey: `title:${normalizeSeriesTitleKey(item.parsedSeriesTitle)}`,
        normTitle: normalizeSeriesTitleKey(item.parsedSeriesTitle),
        seriesTitle: item.parsedSeriesTitle,
        seasonNumber: item.parsedSeason,
        episodeNumber: item.parsedEpisode,
      };
    }
    return { isSeries: false };
  }

  function buildCatalogEntries(items) {
    const tmdbKeyByNormTitle = new Map();
    items.forEach((item) => {
      const info = extractItemEpisodeInfo(item);
      if (info.isSeries && info.seriesKey.startsWith("tmdb:") && info.normTitle) {
        if (!tmdbKeyByNormTitle.has(info.normTitle)) {
          tmdbKeyByNormTitle.set(info.normTitle, info.seriesKey);
        }
      }
    });

    const seriesMap = new Map();
    const movies = [];

    items.forEach((item) => {
      const info = extractItemEpisodeInfo(item);
      if (!info.isSeries) {
        movies.push({ type: "movie", item });
        return;
      }
      const key =
        info.seriesKey.startsWith("title:") && tmdbKeyByNormTitle.has(info.normTitle)
          ? tmdbKeyByNormTitle.get(info.normTitle)
          : info.seriesKey;

      let group = seriesMap.get(key);
      if (!group) {
        group = {
          type: "series",
          seriesKey: key,
          title: info.seriesTitle,
          tmdbId: item.tmdb?.tmdbId || 0,
          year: item.tmdb?.year || null,
          rating: item.tmdb?.rating || null,
          genres: item.tmdb?.genres || [],
          overview: item.tmdb?.overview || "",
          posterUrl: item.tmdb?.posterUrl || null,
          backdropUrl: item.tmdb?.backdropUrl || null,
          seasonsMap: new Map(),
          episodes: [],
        };
        seriesMap.set(key, group);
      }
      // Prefer richer TMDB info if this episode has it
      if (item.tmdb) {
        if (!group.posterUrl && item.tmdb.posterUrl) group.posterUrl = item.tmdb.posterUrl;
        if (!group.backdropUrl && item.tmdb.backdropUrl) group.backdropUrl = item.tmdb.backdropUrl;
        if (!group.year && item.tmdb.year) group.year = item.tmdb.year;
        if (!group.rating && item.tmdb.rating) group.rating = item.tmdb.rating;
        if (group.genres.length === 0 && item.tmdb.genres?.length) group.genres = item.tmdb.genres;
        if (!group.overview && item.tmdb.overview) group.overview = item.tmdb.overview;
        if (item.tmdb.title && (!group.tmdbId || group.tmdbId === item.tmdb.tmdbId)) {
          group.title = item.tmdb.title;
          group.tmdbId = item.tmdb.tmdbId;
        }
      }

      const wrappedEp = {
        item,
        seasonNumber: info.seasonNumber,
        episodeNumber: info.episodeNumber,
      };
      group.episodes.push(wrappedEp);
      if (!group.seasonsMap.has(info.seasonNumber)) {
        group.seasonsMap.set(info.seasonNumber, []);
      }
      group.seasonsMap.get(info.seasonNumber).push(wrappedEp);
    });

    const seriesList = Array.from(seriesMap.values()).map((s) => {
      const seasons = Array.from(s.seasonsMap.entries())
        .sort((a, b) => a[0] - b[0])
        .map(([seasonNumber, eps]) => {
          eps.sort((a, b) => (a.episodeNumber - b.episodeNumber) || naturalCollator.compare(a.item.fileName, b.item.fileName));
          const onlineCount = eps.filter((e) => e.item.isAvailable).length;
          const previewStill = eps.find((e) => isSafeTmdbImg(e.item.tmdb?.stillUrl))?.item.tmdb?.stillUrl || s.backdropUrl || s.posterUrl;
          return {
            seasonNumber,
            episodes: eps,
            onlineCount,
            offlineCount: eps.length - onlineCount,
            previewImage: previewStill,
          };
        });
      const onlineCount = s.episodes.filter((e) => e.item.isAvailable).length;
      const offlineCount = s.episodes.length - onlineCount;
      const hasAnyNoTmdb = s.episodes.some((e) => !e.item.tmdb);
      return {
        ...s,
        seasons,
        onlineCount,
        offlineCount,
        hasAnyNoTmdb,
        isAnyOnline: onlineCount > 0,
      };
    });

    const allEntries = [...seriesList, ...movies];
    allEntries.sort((a, b) => {
      const ta = a.type === "series" ? a.title : (a.item.tmdb?.title || a.item.title);
      const tb = b.type === "series" ? b.title : (b.item.tmdb?.title || b.item.title);
      return frCollator.compare(ta, tb);
    });

    return { entries: allEntries, seriesMap: new Map(seriesList.map((s) => [s.seriesKey, s])) };
  }

  let toastTimer = null;
  function showToast(msg) {
    const el = document.getElementById("toast");
    el.textContent = msg;
    el.classList.add("show");
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove("show"), 3200);
  }

  function renderHeaderAndConnection() {
    document.getElementById("brandServerName").textContent = state.serverName || "Zakiev Bridge";
    document.getElementById("versionPill").textContent = `v${state.version}`;
    document.getElementById("aboutVersion").textContent = `Version ${state.version}`;
    document.getElementById("cfgOfficialRepo").textContent = state.officialRepo;

    const lanWrap = document.getElementById("lanUrls");
    lanWrap.innerHTML = "";
    const urls = state.lanUrls.length > 0 ? state.lanUrls : [`http://127.0.0.1:${state.port}`];
    urls.forEach((u) => {
      const span = document.createElement("span");
      span.className = "lan-chip";
      span.textContent = u;
      lanWrap.appendChild(span);
    });

    const pinEl = document.getElementById("pinDisplay");
    const toggleBtn = document.getElementById("btnTogglePin");
    if (state.pinRevealed) {
      pinEl.textContent = state.pin || "—";
      toggleBtn.textContent = "Masquer";
    } else {
      pinEl.textContent = state.pin ? "•".repeat(state.pin.length) : "—";
      toggleBtn.textContent = "Afficher";
    }

    const online = state.items.filter((i) => i.isAvailable).length;
    const offline = state.items.length - online;
    document.getElementById("statOnline").textContent = String(online);
    document.getElementById("statOffline").textContent = String(offline);
  }

  function renderUpdateBanner() {
    const banner = document.getElementById("updateBanner");
    const info = state.updateInfo;
    const statusEl = document.getElementById("cfgUpdateStatus");
    if (!info) {
      banner.classList.remove("visible");
      return;
    }
    if (info.hasUpdate) {
      banner.classList.add("visible");
      document.getElementById("updateTitle").textContent =
        `Mise à jour ${info.latestVersion} disponible (actuelle : v${info.currentVersion})`;
      const canSilent = Boolean(info.downloadUrl && info.checksumsUrl);
      document.getElementById("btnInstallUpdate").style.display = canSilent ? "inline-flex" : "none";
      statusEl.textContent = `Nouvelle version ${info.latestVersion} disponible !`;
    } else {
      banner.classList.remove("visible");
      statusEl.textContent = info.error
        ? info.error
        : `Zakiev Bridge est à jour (v${info.currentVersion}).`;
    }
  }

  function renderRootMosaic(entries) {
    const q = state.search.trim().toLowerCase();
    const filtered = entries.filter((entry) => {
      if (state.filter === "movies" && entry.type !== "movie") return false;
      if (state.filter === "series" && entry.type !== "series") return false;
      if (state.filter === "online") {
        if (entry.type === "movie" && !entry.item.isAvailable) return false;
        if (entry.type === "series" && entry.onlineCount === 0) return false;
      }
      if (state.filter === "offline") {
        if (entry.type === "movie" && entry.item.isAvailable) return false;
        if (entry.type === "series" && entry.offlineCount === 0) return false;
      }
      if (state.filter === "notmdb") {
        if (entry.type === "movie" && entry.item.tmdb) return false;
        if (entry.type === "series" && !entry.hasAnyNoTmdb) return false;
      }
      if (!q) return true;
      if (entry.type === "series") {
        if (entry.title.toLowerCase().includes(q)) return true;
        return entry.episodes.some((e) =>
          (e.item.fileName || "").toLowerCase().includes(q) ||
          (e.item.folderName || "").toLowerCase().includes(q) ||
          (e.item.tmdb?.episodeTitle || "").toLowerCase().includes(q)
        );
      }
      const item = entry.item;
      return (
        (item.tmdb?.title || item.title || "").toLowerCase().includes(q) ||
        (item.folderName || "").toLowerCase().includes(q) ||
        (item.fileName || "").toLowerCase().includes(q)
      );
    });

    if (filtered.length === 0) {
      return `
        <div class="empty-state">
          <h3>${state.items.length === 0 ? "Ta bibliothèque Zakiev Bridge est vide" : "Aucun média ne correspond à ce filtre"}</h3>
          <p>${state.items.length === 0
            ? "Glisse-dépose des fichiers vidéo ou dossiers ici, ou clique sur « + Fichiers » / « + Dossier »."
            : "Modifie ta recherche ou réinitialise les filtres."}</p>
        </div>
      `;
    }

    const cards = filtered.map((entry) => {
      if (entry.type === "series") {
        const gridPoster = toGridPosterUrl(entry.posterUrl);
        const posterImg = gridPoster
          ? `<img src="${escapeHtml(gridPoster)}" alt="" loading="lazy" decoding="async" />`
          : `<div class="poster-placeholder"><span class="poster-placeholder-ext">SÉRIE</span><span>${escapeHtml(entry.title)}</span></div>`;

        const seasonCount = entry.seasons.length;
        const seasonBadge = seasonCount > 1
          ? `S1–S${entry.seasons[seasonCount - 1].seasonNumber}`
          : `S${entry.seasons[0].seasonNumber}`;
        const ratingBadge = entry.rating
          ? `<span class="badge badge-rating">★ ${Number(entry.rating).toFixed(1)}</span>`
          : "";
        const statusBadge = entry.onlineCount === 0
          ? `<span class="badge badge-offline">Hors ligne</span>`
          : entry.offlineCount > 0
          ? `<span class="badge badge-offline">${entry.offlineCount} hors ligne</span>`
          : "";
        const subParts = [];
        if (entry.year) subParts.push(entry.year);
        subParts.push(`${seasonCount} saison${seasonCount > 1 ? "s" : ""}`);
        subParts.push(`${entry.episodes.length} ép.`);

        return `
          <article class="poster-card ${entry.onlineCount === 0 ? "offline" : ""}" data-open-series="${escapeHtml(entry.seriesKey)}">
            <div class="poster-media">
              ${posterImg}
              <div class="poster-scrim"></div>
              <div class="card-badges-top">
                <span class="badge badge-series">${escapeHtml(seasonBadge)}</span>
                ${ratingBadge}
              </div>
              <div class="card-badges-bottom">
                ${statusBadge}
              </div>
            </div>
            <div class="poster-body">
              <div class="poster-title">${escapeHtml(entry.title)}</div>
              <div class="poster-sub">${escapeHtml(subParts.join(" • "))}</div>
            </div>
          </article>
        `;
      }

      const item = entry.item;
      const m = item.tmdb;
      const title = m?.title || item.title;
      const posterUrl = toGridPosterUrl(m?.posterUrl) || (isSafeTmdbImg(m?.backdropUrl) ? m.backdropUrl : null);
      const posterImg = posterUrl
        ? `<img src="${escapeHtml(posterUrl)}" alt="" loading="lazy" decoding="async" />`
        : `<div class="poster-placeholder"><span class="poster-placeholder-ext">${escapeHtml(item.extension || "VID")}</span><span>${escapeHtml(title)}</span></div>`;

      const topLeft = item.isAvailable
        ? `<span class="badge badge-ext">${escapeHtml(item.extension)}</span>`
        : `<span class="badge badge-offline">Hors ligne</span>`;
      const ratingBadge = m?.rating
        ? `<span class="badge badge-rating">★ ${Number(m.rating).toFixed(1)}</span>`
        : "";
      const subParts = [];
      if (m?.year) subParts.push(m.year);
      if (m?.runtimeMinutes) subParts.push(`${m.runtimeMinutes} min`);
      if (item.sizeBytes > 0) subParts.push(formatBytes(item.sizeBytes));
      const hoverPlayBtn = item.isAvailable
        ? `<button class="poster-play-fab" data-action="play" data-id="${escapeHtml(item.id)}" title="Regarder">▶</button>`
        : "";

      return `
        <article class="poster-card ${item.isAvailable ? "" : "offline"}" data-open-movie="${escapeHtml(item.id)}">
          <div class="poster-media">
            ${posterImg}
            <div class="poster-scrim"></div>
            <div class="card-badges-top">
              ${topLeft}
              ${ratingBadge}
            </div>
            ${hoverPlayBtn}
          </div>
          <div data-progress-slot="${escapeHtml(item.id)}">${renderWatchProgressBar(item.progress)}</div>
          <div class="poster-body">
            <div class="poster-title">${escapeHtml(title)}</div>
            <div class="poster-sub">${escapeHtml(subParts.join(" • ") || item.folderName)}</div>
          </div>
        </article>
      `;
    }).join("");

    return `<div class="mosaic-grid">${cards}</div>`;
  }

  function formatClockMs(ms) {
    const total = Math.max(0, Math.floor((ms || 0) / 1000));
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    const pad = (n) => String(n).padStart(2, "0");
    return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
  }

  function getResumeInfo(item) {
    const p = item?.progress;
    if (!p || !p.positionMs || p.positionMs <= 5000) {
      return { isResume: false, label: "▶ Regarder", shortLabel: "▶ Regarder" };
    }
    if (p.durationMs > 0 && p.positionMs / p.durationMs >= 0.94) {
      return { isResume: false, label: "▶ Revoir", shortLabel: "▶ Revoir" };
    }
    return {
      isResume: true,
      label: `▶ Reprendre (${formatClockMs(p.positionMs)})`,
      shortLabel: "▶ Reprendre",
    };
  }

  function pickSeriesStartEpisode(series) {
    const onlineEps = series.episodes.filter((e) => e.item.isAvailable);
    if (onlineEps.length === 0) return null;

    let bestWatched = null;
    let bestIdx = -1;
    onlineEps.forEach((entry, idx) => {
      const p = entry.item.progress;
      if (p && p.positionMs > 5000) {
        if (!bestWatched || (p.updatedAt || 0) > (bestWatched.item.progress?.updatedAt || 0)) {
          bestWatched = entry;
          bestIdx = idx;
        }
      }
    });

    if (bestWatched) {
      const p = bestWatched.item.progress;
      const done = p.durationMs > 0 && p.positionMs / p.durationMs >= 0.94;
      if (done && bestIdx + 1 < onlineEps.length) {
        const next = onlineEps[bestIdx + 1];
        const code = `S${String(next.seasonNumber).padStart(2, "0")}E${String(next.episodeNumber).padStart(2, "0")}`;
        return { item: next.item, label: `▶ Regarder ${code}` };
      }
      const code = `S${String(bestWatched.seasonNumber).padStart(2, "0")}E${String(bestWatched.episodeNumber).padStart(2, "0")}`;
      return {
        item: bestWatched.item,
        label: done ? `▶ Revoir ${code}` : `▶ Reprendre ${code} (${formatClockMs(p.positionMs)})`,
      };
    }

    const first = onlineEps[0];
    const code = `S${String(first.seasonNumber).padStart(2, "0")}E${String(first.episodeNumber).padStart(2, "0")}`;
    return { item: first.item, label: `▶ Regarder ${code}` };
  }

  function renderSeriesSeasonsView(series) {
    const posterImg = isSafeTmdbImg(series.posterUrl)
      ? `<img src="${escapeHtml(series.posterUrl)}" alt="" />`
      : "SÉRIE";

    const genresHtml = (series.genres || [])
      .map((g) => `<span class="badge badge-genre">${escapeHtml(g)}</span>`)
      .join("");

    const startPick = pickSeriesStartEpisode(series);
    const seriesPlayBtn = startPick
      ? `<button class="btn btn-play" data-action="play" data-id="${escapeHtml(startPick.item.id)}">${escapeHtml(startPick.label)}</button>`
      : `<button class="btn btn-play" disabled>Hors ligne</button>`;

    const seasonCards = series.seasons.map((season) => {
      const thumb = isSafeTmdbImg(season.previewImage)
        ? `<img src="${escapeHtml(season.previewImage)}" alt="" loading="lazy" decoding="async" />`
        : "";
      const statusBadge = season.onlineCount === 0
        ? `<span class="badge badge-offline">Hors ligne</span>`
        : `<span class="badge badge-online">${season.onlineCount}/${season.episodes.length} en ligne</span>`;
      return `
        <article class="season-card" data-open-season="${season.seasonNumber}" data-series-key="${escapeHtml(series.seriesKey)}">
          <div class="season-thumb">
            ${thumb}
            <div class="season-big-label">S${season.seasonNumber}</div>
          </div>
          <div class="season-body">
            <div>
              <div class="season-name">Saison ${season.seasonNumber}</div>
              <div class="season-count">${season.episodes.length} épisode${season.episodes.length > 1 ? "s" : ""}</div>
            </div>
            ${statusBadge}
          </div>
        </article>
      `;
    }).join("");

    return `
      <div class="breadcrumb-bar">
        <div class="breadcrumb-trail">
          <button class="btn btn-sm" data-nav-root="1">← Bibliothèque</button>
          <span class="crumb-sep">/</span>
          <span class="crumb-current">${escapeHtml(series.title)}</span>
        </div>
        <button class="btn btn-sm btn-green" data-action="tmdb-series" data-series-key="${escapeHtml(series.seriesKey)}">Corriger fiche TMDB (toute la série)</button>
      </div>

      <section class="series-hero">
        <div class="series-hero-poster">${posterImg}</div>
        <div class="series-hero-info">
          <div class="series-hero-title">${escapeHtml(series.title)}</div>
          <div class="series-hero-meta">
            ${series.year ? `<span>${escapeHtml(series.year)}</span>` : ""}
            ${series.rating ? `<span class="badge badge-rating">★ ${Number(series.rating).toFixed(1)}</span>` : ""}
            <span>${series.seasons.length} saison${series.seasons.length > 1 ? "s" : ""} • ${series.episodes.length} épisode${series.episodes.length > 1 ? "s" : ""}</span>
            ${genresHtml}
          </div>
          ${series.overview ? `<div class="series-hero-overview">${escapeHtml(series.overview)}</div>` : ""}
          <div class="series-hero-actions" style="margin-top:12px;">
            ${seriesPlayBtn}
          </div>
        </div>
      </section>

      <div class="season-grid">${seasonCards}</div>
    `;
  }

  function renderSeasonEpisodesView(series, season) {
    const seasonPills = series.seasons.map((s) => `
      <button class="chip ${s.seasonNumber === season.seasonNumber ? "active" : ""}" data-open-season="${s.seasonNumber}" data-series-key="${escapeHtml(series.seriesKey)}">S${s.seasonNumber}</button>
    `).join("");

    const epCards = season.episodes.map(({ item, seasonNumber, episodeNumber }) => {
      const m = item.tmdb;
      const code = `S${String(seasonNumber).padStart(2, "0")}E${String(episodeNumber).padStart(2, "0")}`;
      const epTitle = m?.episodeTitle || item.title;
      const imgUrl = isSafeTmdbImg(m?.stillUrl)
        ? m.stillUrl
        : (isSafeTmdbImg(m?.backdropUrl) ? m.backdropUrl : (isSafeTmdbImg(series.posterUrl) ? series.posterUrl : null));
      const thumb = imgUrl
        ? `<img src="${escapeHtml(imgUrl)}" alt="" loading="lazy" decoding="async" />`
        : escapeHtml(code);
      const statusBadge = item.isAvailable
        ? `<span class="badge badge-online">En ligne</span>`
        : `<span class="badge badge-offline">Hors ligne</span>`;
      const metaParts = [];
      if (m?.runtimeMinutes) metaParts.push(`${m.runtimeMinutes} min`);
      if (item.sizeBytes > 0) metaParts.push(formatBytes(item.sizeBytes));
      if (item.subtitleCount > 0) metaParts.push(`${item.subtitleCount} ST`);
      metaParts.push(item.extension);

      const resumeInfo = getResumeInfo(item);
      const epHoverPlay = item.isAvailable
        ? `<button class="episode-play-hover" data-action="play" data-id="${escapeHtml(item.id)}" title="${escapeHtml(resumeInfo.shortLabel)}">▶</button>`
        : "";
      const epPlayBtn = item.isAvailable
        ? `<button class="btn btn-play btn-sm" data-action="play" data-id="${escapeHtml(item.id)}">${escapeHtml(resumeInfo.shortLabel)}</button>`
        : `<button class="btn btn-sm" disabled>Hors ligne</button>`;

      return `
        <article class="episode-card ${item.isAvailable ? "" : "offline"}" data-open-episode="${escapeHtml(item.id)}" data-series-key="${escapeHtml(series.seriesKey)}" data-season-num="${seasonNumber}">
          <div class="episode-thumb">
            ${thumb}
            <div class="poster-scrim"></div>
            <div class="card-badges-top">
              <span class="badge badge-series">${escapeHtml(code)}</span>
              ${statusBadge}
            </div>
            ${epHoverPlay}
          </div>
          <div data-progress-slot="${escapeHtml(item.id)}">${renderWatchProgressBar(item.progress)}</div>
          <div class="episode-body">
            <div class="episode-title">${escapeHtml(epTitle)}</div>
            <div class="episode-meta">${escapeHtml(metaParts.join(" • "))}</div>
            <div class="episode-actions">
              ${epPlayBtn}
              <button class="btn btn-sm" data-action="tmdb" data-id="${escapeHtml(item.id)}">TMDB</button>
              <button class="btn btn-sm btn-danger" data-action="remove" data-id="${escapeHtml(item.id)}">Retirer</button>
            </div>
          </div>
        </article>
      `;
    }).join("");

    return `
      <div class="breadcrumb-bar">
        <div class="breadcrumb-trail">
          <button class="btn btn-sm" data-nav-root="1">← Bibliothèque</button>
          <span class="crumb-sep">/</span>
          <button class="btn btn-sm" data-open-series="${escapeHtml(series.seriesKey)}">${escapeHtml(series.title)}</button>
          <span class="crumb-sep">/</span>
          <span class="crumb-current">S${season.seasonNumber} (${season.episodes.length} ép.)</span>
        </div>
        <div class="season-pills">
          ${seasonPills}
          <button class="btn btn-sm btn-green" data-action="tmdb-series" data-series-key="${escapeHtml(series.seriesKey)}">TMDB série</button>
        </div>
      </div>

      <div class="episode-grid">${epCards}</div>
    `;
  }

  function renderDirectDetailView(item, backSeries, backSeasonNumber) {
    const m = item.tmdb;
    const title = m?.title || item.title;
    let subtitle = "";
    if (m?.isEpisode && m.seasonNumber != null && m.episodeNumber != null) {
      const code = `S${String(m.seasonNumber).padStart(2, "0")}E${String(m.episodeNumber).padStart(2, "0")}`;
      subtitle = m.episodeTitle ? `${code} — ${m.episodeTitle}` : code;
    }

    const backdropUrl = isSafeTmdbImg(m?.backdropUrl) ? m.backdropUrl : (isSafeTmdbImg(m?.stillUrl) ? m.stillUrl : null);
    const posterUrl = isSafeTmdbImg(m?.posterUrl) ? m.posterUrl : backdropUrl;

    const statusBadge = item.isAvailable
      ? `<span class="badge badge-online">En ligne</span>`
      : `<span class="badge badge-offline">Hors ligne${item.driveLabel ? ` (${escapeHtml(item.driveLabel)})` : ""}</span>`;
    const genresHtml = (m?.genres || []).map((g) => `<span class="badge badge-genre">${escapeHtml(g)}</span>`).join("");

    const backTrail = backSeries
      ? `
        <button class="btn btn-sm" data-nav-root="1">← Bibliothèque</button>
        <span class="crumb-sep">/</span>
        <button class="btn btn-sm" data-open-series="${escapeHtml(backSeries.seriesKey)}">${escapeHtml(backSeries.title)}</button>
        ${backSeasonNumber != null ? `<span class="crumb-sep">/</span><button class="btn btn-sm" data-open-season="${backSeasonNumber}" data-series-key="${escapeHtml(backSeries.seriesKey)}">S${backSeasonNumber}</button>` : ""}
        <span class="crumb-sep">/</span>
        <span class="crumb-current">${escapeHtml(subtitle || title)}</span>
      `
      : `
        <button class="btn btn-sm" data-nav-root="1">← Retour à la mosaïque</button>
        <span class="crumb-sep">/</span>
        <span class="crumb-current">${escapeHtml(title)}</span>
      `;

    return `
      <div class="breadcrumb-bar">
        <div class="breadcrumb-trail">${backTrail}</div>
      </div>

      <section class="detail-panel">
        <div class="detail-backdrop">
          ${backdropUrl ? `<img src="${escapeHtml(backdropUrl)}" alt="" />` : ""}
          <div class="detail-backdrop-scrim"></div>
        </div>
        <div class="detail-content">
          <div class="detail-poster">
            ${posterUrl ? `<img src="${escapeHtml(posterUrl)}" alt="" />` : escapeHtml(item.extension || "VID")}
          </div>
          <div class="detail-main">
            <div class="detail-title">${escapeHtml(title)}</div>
            ${subtitle ? `<div class="detail-sub">${escapeHtml(subtitle)}</div>` : ""}
            <div class="detail-badges">
              ${statusBadge}
              <span class="badge badge-ext">${escapeHtml(item.extension)}</span>
              ${m?.year ? `<span class="badge badge-ext">${escapeHtml(m.year)}</span>` : ""}
              ${m?.runtimeMinutes ? `<span class="badge badge-ext">${m.runtimeMinutes} min</span>` : ""}
              ${m?.rating ? `<span class="badge badge-rating">★ ${Number(m.rating).toFixed(1)}</span>` : ""}
              ${genresHtml}
            </div>
            ${m?.overview ? `<div class="detail-overview">${escapeHtml(m.overview)}</div>` : `<div class="detail-overview" style="color:var(--dim);">Aucune fiche TMDB associée pour le moment.</div>`}
            ${m?.director ? `<div style="font-size:12.5px;color:var(--muted);margin-bottom:4px;"><strong>Réalisation :</strong> ${escapeHtml(m.director)}</div>` : ""}
            ${m?.cast?.length ? `<div style="font-size:12.5px;color:var(--muted);margin-bottom:12px;"><strong>Avec :</strong> ${escapeHtml(m.cast.join(", "))}</div>` : ""}
            <div class="detail-tech">
              <div><strong>Fichier :</strong> ${escapeHtml(item.fileName)} ${item.sizeBytes > 0 ? `(${formatBytes(item.sizeBytes)})` : ""} ${item.subtitleCount > 0 ? `• ${item.subtitleCount} sous-titre(s)` : ""}</div>
              <div class="detail-path">${escapeHtml(item.filePath)}</div>
            </div>
            <div class="series-hero-actions">
              ${item.isAvailable
                ? `<button class="btn btn-play" data-action="play" data-id="${escapeHtml(item.id)}">${escapeHtml(getResumeInfo(item).label)}</button>`
                : `<button class="btn btn-play" disabled>Disque hors ligne</button>`}
              ${item.isAvailable && getResumeInfo(item).isResume
                ? `<button class="btn btn-sm" data-action="play-restart" data-id="${escapeHtml(item.id)}">Depuis le début</button>`
                : ""}
              <button class="btn btn-sm" data-action="tmdb" data-id="${escapeHtml(item.id)}">Corriger la fiche TMDB</button>
              <button class="btn btn-danger btn-sm" data-action="remove" data-id="${escapeHtml(item.id)}">Retirer du catalogue</button>
            </div>
          </div>
        </div>
      </section>
    `;
  }

  let lastBuiltCatalog = { entries: [], seriesMap: new Map() };
  let itemById = new Map();

  function rebuildCatalogCache() {
    itemById = new Map(state.items.map((item) => [item.id, item]));
    lastBuiltCatalog = buildCatalogEntries(state.items);
  }

  function applyProgressUpdates(updates) {
    if (!updates || typeof updates !== "object") return;
    const rootEl = document.getElementById("catalogList");
    let detailOrSeriesAffected = false;
    for (const [id, progress] of Object.entries(updates)) {
      const item = itemById.get(id);
      if (item) {
        item.progress = progress;
      }
      if (state.nav.mode === "detail" && state.nav.itemId === id) {
        detailOrSeriesAffected = true;
      } else if (state.nav.mode === "series") {
        detailOrSeriesAffected = true;
      }
      if (rootEl) {
        const safeId = typeof CSS !== "undefined" && CSS.escape ? CSS.escape(id) : id.replace(/["\\]/g, "\\$&");
        const slots = rootEl.querySelectorAll(`[data-progress-slot="${safeId}"]`);
        if (slots.length > 0) {
          const html = renderWatchProgressBar(progress);
          slots.forEach((slot) => {
            slot.innerHTML = html;
          });
        }
      }
    }
    if (detailOrSeriesAffected) {
      renderCatalog();
    }
  }

  function renderCatalog() {
    const rootEl = document.getElementById("catalogList");
    const toolbarEl = document.getElementById("toolbar");

    const { entries, seriesMap } = lastBuiltCatalog;

    // Validate current navigation target still exists
    if (state.nav.mode === "series" || state.nav.mode === "season") {
      const series = seriesMap.get(state.nav.seriesKey);
      if (!series) {
        state.nav = { mode: "root" };
      } else if (state.nav.mode === "season") {
        const season = series.seasons.find((s) => s.seasonNumber === state.nav.seasonNumber);
        if (!season) {
          state.nav = { mode: "series", seriesKey: series.seriesKey };
        }
      }
    } else if (state.nav.mode === "detail") {
      if (!itemById.has(state.nav.itemId)) {
        state.nav = state.nav.backSeriesKey
          ? { mode: "series", seriesKey: state.nav.backSeriesKey }
          : { mode: "root" };
      }
    }

    toolbarEl.style.display = state.nav.mode === "root" ? "flex" : "none";

    if (state.nav.mode === "series") {
      const series = seriesMap.get(state.nav.seriesKey);
      rootEl.innerHTML = renderSeriesSeasonsView(series);
    } else if (state.nav.mode === "season") {
      const series = seriesMap.get(state.nav.seriesKey);
      const season = series.seasons.find((s) => s.seasonNumber === state.nav.seasonNumber);
      rootEl.innerHTML = renderSeasonEpisodesView(series, season);
    } else if (state.nav.mode === "detail") {
      const item = itemById.get(state.nav.itemId);
      const backSeries = state.nav.backSeriesKey ? seriesMap.get(state.nav.backSeriesKey) : null;
      rootEl.innerHTML = renderDirectDetailView(item, backSeries, state.nav.backSeasonNumber);
    } else {
      rootEl.innerHTML = renderRootMosaic(entries);
    }
  }

  function renderTmdbResults() {
    const wrap = document.getElementById("tmdbResults");
    const isSeriesMode = Array.isArray(state.tmdbSeriesIds) && state.tmdbSeriesIds.length > 0;
    const list = isSeriesMode
      ? state.tmdbCandidates.filter((c) => c.mediaType === "tv")
      : state.tmdbCandidates;

    if (list.length === 0) {
      wrap.innerHTML = `<div style="font-size:12px;color:var(--muted);padding:10px 0;">Aucun résultat.</div>`;
      return;
    }
    wrap.innerHTML = list.map((c) => {
      const origIdx = state.tmdbCandidates.indexOf(c);
      const img = isSafeTmdbImg(c.posterUrl)
        ? `<img src="${escapeHtml(c.posterUrl)}" alt="" />`
        : `<div style="width:40px;height:58px;border-radius:6px;background:#0f1116;"></div>`;
      const typeLabel = c.mediaType === "tv" ? "Série" : "Film";
      return `
        <div class="tmdb-item" data-tmdb-idx="${origIdx}">
          ${img}
          <div style="flex:1;min-width:0;">
            <div style="font-weight:700;font-size:13px;">${escapeHtml(c.title)} ${c.year ? `(${escapeHtml(c.year)})` : ""}</div>
            <div style="font-size:11.5px;color:var(--muted);">${typeLabel}${c.rating ? ` • ★ ${Number(c.rating).toFixed(1)}` : ""}</div>
          </div>
        </div>
      `;
    }).join("");
  }

  function openSingleTmdbModal(item) {
    state.tmdbTargetId = item.id;
    state.tmdbSeriesIds = null;
    state.tmdbCandidates = [];
    document.getElementById("tmdbModalHeading").textContent = "Associer une fiche TMDB";
    document.getElementById("tmdbTargetName").textContent = item.fileName;
    document.getElementById("tmdbSeRow").style.display = "flex";
    const initialQuery = item.tmdb?.title || item.parsedSeriesTitle || item.title;
    document.getElementById("tmdbSearchInput").value = initialQuery;
    document.getElementById("tmdbSeasonInput").value = item.tmdb?.seasonNumber ?? item.parsedSeason ?? "";
    document.getElementById("tmdbEpisodeInput").value = item.tmdb?.episodeNumber ?? item.parsedEpisode ?? "";
    document.getElementById("tmdbResults").innerHTML = "";
    document.getElementById("tmdbModal").classList.add("open");
    postIpc("search_tmdb", { query: initialQuery });
  }

  function openSeriesTmdbModal(series) {
    state.tmdbTargetId = null;
    state.tmdbSeriesIds = series.episodes.map((e) => e.item.id);
    state.tmdbCandidates = [];
    document.getElementById("tmdbModalHeading").textContent = "Corriger la série sur TMDB";
    document.getElementById("tmdbTargetName").textContent =
      `Appliquera la série choisie à tous les ${series.episodes.length} épisode(s) en conservant leurs saisons et numéros d'épisode.`;
    document.getElementById("tmdbSeRow").style.display = "none";
    document.getElementById("tmdbSearchInput").value = series.title;
    document.getElementById("tmdbResults").innerHTML = "";
    document.getElementById("tmdbModal").classList.add("open");
    postIpc("search_tmdb", { query: series.title });
  }

  // Event listeners (zero inline onclick handlers)
  document.getElementById("btnPickFiles").addEventListener("click", () => postIpc("pick_files"));
  document.getElementById("btnPickFolder").addEventListener("click", () => postIpc("pick_folder"));
  document.getElementById("btnRescan").addEventListener("click", () => postIpc("rescan"));
  document.getElementById("btnRefreshTmdb").addEventListener("click", () => postIpc("refresh_missing_tmdb"));
  document.getElementById("btnRefreshAllTmdb").addEventListener("click", () => {
    document.getElementById("settingsModal").classList.remove("open");
    postIpc("refresh_all_tmdb");
  });

  document.getElementById("btnTogglePin").addEventListener("click", () => {
    state.pinRevealed = !state.pinRevealed;
    renderHeaderAndConnection();
  });

  document.getElementById("btnCopyPin").addEventListener("click", () => {
    if (!state.pin) return;
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(state.pin).then(() => showToast("Code PIN copié !")).catch(() => showToast(`PIN : ${state.pin}`));
    } else {
      showToast(`PIN : ${state.pin}`);
    }
  });

  document.getElementById("btnRegenPin").addEventListener("click", () => {
    state.pinRevealed = true;
    postIpc("regenerate_pin");
  });

  let searchTimer = null;
  document.getElementById("searchInput").addEventListener("input", (e) => {
    state.search = e.target.value;
    if (searchTimer) clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      searchTimer = null;
      renderCatalog();
    }, 120);
  });

  document.querySelectorAll(".chip[data-filter]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.filter = btn.dataset.filter || "all";
      document.querySelectorAll(".chip[data-filter]").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      renderCatalog();
    });
  });

  document.getElementById("catalogList").addEventListener("click", (e) => {
    const actionBtn = e.target.closest("button[data-action]");
    if (actionBtn) {
      e.stopPropagation();
      const action = actionBtn.dataset.action;
      if (action === "play") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("play_item", { id, startFromBeginning: false });
      } else if (action === "play-restart") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("play_item", { id, startFromBeginning: true });
      } else if (action === "remove") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("remove_item", { id });
      } else if (action === "tmdb") {
        const id = actionBtn.dataset.id;
        const item = state.items.find((i) => i.id === id);
        if (item) openSingleTmdbModal(item);
      } else if (action === "tmdb-series") {
        const key = actionBtn.dataset.seriesKey;
        const series = lastBuiltCatalog.seriesMap.get(key);
        if (series) openSeriesTmdbModal(series);
      }
      return;
    }

    const rootBtn = e.target.closest("[data-nav-root]");
    if (rootBtn) {
      state.nav = { mode: "root" };
      renderCatalog();
      return;
    }

    const seasonEl = e.target.closest("[data-open-season]");
    if (seasonEl) {
      const seriesKey = seasonEl.dataset.seriesKey;
      const seasonNumber = Number(seasonEl.dataset.openSeason);
      if (seriesKey && Number.isFinite(seasonNumber)) {
        state.nav = { mode: "season", seriesKey, seasonNumber };
        renderCatalog();
      }
      return;
    }

    const seriesEl = e.target.closest("[data-open-series]");
    if (seriesEl) {
      const seriesKey = seriesEl.dataset.openSeries;
      if (seriesKey) {
        state.nav = { mode: "series", seriesKey };
        renderCatalog();
      }
      return;
    }

    const movieEl = e.target.closest("[data-open-movie]");
    if (movieEl) {
      const itemId = movieEl.dataset.openMovie;
      if (itemId) {
        state.nav = { mode: "detail", itemId };
        renderCatalog();
      }
      return;
    }

    const epEl = e.target.closest("[data-open-episode]");
    if (epEl) {
      const itemId = epEl.dataset.openEpisode;
      const backSeriesKey = epEl.dataset.seriesKey;
      const backSeasonNumber = Number(epEl.dataset.seasonNum);
      if (itemId) {
        state.nav = {
          mode: "detail",
          itemId,
          backSeriesKey,
          backSeasonNumber: Number.isFinite(backSeasonNumber) ? backSeasonNumber : undefined,
        };
        renderCatalog();
      }
    }
  });

  // External link buttons (validated & opened natively via ShellExecuteW in Rust)
  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-open-url]");
    if (!btn) return;
    const url = btn.dataset.openUrl;
    if (url && url.startsWith("https://")) {
      postIpc("open_external_url", { url });
    }
  });

  // Settings modal
  const settingsModal = document.getElementById("settingsModal");
  document.getElementById("btnSettings").addEventListener("click", () => {
    document.getElementById("cfgServerName").value = state.serverName || "Zakiev Bridge";
    document.getElementById("cfgPin").value = "";
    document.getElementById("cfgTmdb").value = "";
    document.getElementById("cfgTmdbHint").textContent = state.hasCustomTmdb
      ? "Clé TMDB personnelle chiffrée active (laisser vide pour la conserver, ou saisir « - » pour revenir à la clé officielle)."
      : state.hasBuiltInTmdb
      ? "Clé TMDB officielle intégrée active. Chiffrée au repos via Windows DPAPI."
      : "Saisis ta clé API TMDB v3 personnelle (chiffrée via Windows DPAPI).";
    settingsModal.classList.add("open");
  });
  document.getElementById("btnCloseSettings").addEventListener("click", () => settingsModal.classList.remove("open"));
  document.getElementById("btnSaveSettings").addEventListener("click", () => {
    const serverName = document.getElementById("cfgServerName").value.trim();
    const newPin = document.getElementById("cfgPin").value.trim();
    const newTmdb = document.getElementById("cfgTmdb").value.trim();
    postIpc("save_settings", { serverName, newPin, newTmdb });
    settingsModal.classList.remove("open");
  });

  document.getElementById("btnCheckUpdateModal").addEventListener("click", () => {
    document.getElementById("cfgUpdateStatus").textContent = "Vérification en cours sur GitHub...";
    postIpc("check_update");
  });
  document.getElementById("btnInstallUpdate").addEventListener("click", () => {
    document.getElementById("btnInstallUpdate").disabled = true;
    document.getElementById("updateProgressWrap").classList.add("visible");
    postIpc("install_update");
  });
  document.getElementById("btnReleasePage").addEventListener("click", () => {
    const url = state.updateInfo?.releaseUrl || `https://github.com/${state.officialRepo}/releases`;
    postIpc("open_external_url", { url });
  });

  // TMDB modal
  const tmdbModal = document.getElementById("tmdbModal");
  document.getElementById("btnCloseTmdb").addEventListener("click", () => tmdbModal.classList.remove("open"));
  document.getElementById("btnTmdbSearch").addEventListener("click", () => {
    const q = document.getElementById("tmdbSearchInput").value.trim();
    if (q.length >= 2) postIpc("search_tmdb", { query: q });
  });
  document.getElementById("tmdbSearchInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      const q = e.target.value.trim();
      if (q.length >= 2) postIpc("search_tmdb", { query: q });
    }
  });
  document.getElementById("tmdbResults").addEventListener("click", (e) => {
    const row = e.target.closest(".tmdb-item");
    if (!row) return;
    const idx = Number(row.dataset.tmdbIdx);
    const cand = state.tmdbCandidates[idx];
    if (!cand) return;

    if (Array.isArray(state.tmdbSeriesIds) && state.tmdbSeriesIds.length > 0) {
      postIpc("apply_tmdb_series", {
        ids: state.tmdbSeriesIds,
        tmdbId: cand.tmdbId,
      });
      tmdbModal.classList.remove("open");
      return;
    }

    if (!state.tmdbTargetId) return;
    const sRaw = document.getElementById("tmdbSeasonInput").value.trim();
    const eRaw = document.getElementById("tmdbEpisodeInput").value.trim();
    postIpc("apply_tmdb", {
      id: state.tmdbTargetId,
      tmdbId: cand.tmdbId,
      mediaType: cand.mediaType,
      season: sRaw ? Number(sRaw) : null,
      episode: eRaw ? Number(eRaw) : null,
    });
    tmdbModal.classList.remove("open");
  });

  // About & Engine modals
  const aboutModal = document.getElementById("aboutModal");
  document.getElementById("btnAbout").addEventListener("click", () => aboutModal.classList.add("open"));
  document.getElementById("footerAboutBtn").addEventListener("click", () => aboutModal.classList.add("open"));
  document.getElementById("btnCloseAbout").addEventListener("click", () => aboutModal.classList.remove("open"));

  const engineModal = document.getElementById("engineModal");
  document.getElementById("btnCancelEngine").addEventListener("click", () => {
    engineModal.classList.remove("open");
    state.pendingPlayItemId = null;
  });
  document.getElementById("btnConfirmEngine").addEventListener("click", () => {
    document.getElementById("btnConfirmEngine").disabled = true;
    document.getElementById("btnCancelEngine").disabled = true;
    document.getElementById("engineErrorText").style.display = "none";
    document.getElementById("engineProgressWrap").style.display = "block";
    document.getElementById("engineProgressLabel").textContent = "Préparation du téléchargement...";
    document.getElementById("engineProgressFill").style.width = "2%";
    postIpc("install_engine", { pendingItemId: state.pendingPlayItemId || null });
  });

  // Close modals on backdrop click
  [settingsModal, tmdbModal, aboutModal].forEach((m) => {
    m.addEventListener("click", (e) => {
      if (e.target === m) m.classList.remove("open");
    });
  });

  // Rust -> JS bridge callback
  window.__zakievPush = (evt) => {
    if (!evt || typeof evt !== "object") return;
    switch (evt.type) {
      case "state":
        state.serverName = evt.serverName ?? state.serverName;
        state.version = evt.version ?? state.version;
        state.port = evt.port ?? state.port;
        state.lanUrls = Array.isArray(evt.lanUrls) ? evt.lanUrls : [];
        state.pin = evt.pin ?? "";
        state.hasBuiltInTmdb = Boolean(evt.hasBuiltInTmdb);
        state.hasCustomTmdb = Boolean(evt.hasCustomTmdb);
        state.officialRepo = evt.officialRepo || state.officialRepo;
        state.items = Array.isArray(evt.items) ? evt.items : [];
        rebuildCatalogCache();
        renderHeaderAndConnection();
        renderCatalog();
        break;
      case "progress_update":
        applyProgressUpdates(evt.updates);
        break;
      case "toast":
        if (evt.message) showToast(evt.message);
        break;
      case "drag":
        document.getElementById("dropOverlay").classList.toggle("visible", Boolean(evt.active));
        break;
      case "tmdb_results":
        state.tmdbCandidates = Array.isArray(evt.results) ? evt.results : [];
        renderTmdbResults();
        break;
      case "update_info":
        state.updateInfo = evt.info || null;
        renderUpdateBanner();
        break;
      case "update_progress":
        document.getElementById("updateProgressWrap").classList.add("visible");
        document.getElementById("updateProgressLabel").textContent = `${evt.label || "Mise à jour..."} (${evt.percent || 0}%)`;
        document.getElementById("updateProgressFill").style.width = `${Math.min(100, Math.max(0, evt.percent || 0))}%`;
        break;
      case "update_error":
        document.getElementById("btnInstallUpdate").disabled = false;
        document.getElementById("updateProgressWrap").classList.remove("visible");
        showToast(evt.message || "Erreur lors de la mise à jour.");
        break;
      case "engine_status":
        state.engineStatus = evt.status || null;
        break;
      case "engine_required":
        state.engineStatus = evt.status || null;
        state.pendingPlayItemId = evt.itemId || null;
        document.getElementById("engineTargetTitle").textContent = evt.title || "tes films et séries";
        if (evt.status?.installDir) {
          document.getElementById("engineInstallDir").textContent = evt.status.installDir;
        }
        document.getElementById("btnConfirmEngine").disabled = false;
        document.getElementById("btnCancelEngine").disabled = false;
        document.getElementById("engineProgressWrap").style.display = "none";
        document.getElementById("engineErrorText").style.display = "none";
        engineModal.classList.add("open");
        break;
      case "engine_progress":
        document.getElementById("engineProgressWrap").style.display = "block";
        document.getElementById("engineProgressLabel").textContent = `${evt.label || "Installation..."} (${evt.percent || 0}%)`;
        document.getElementById("engineProgressFill").style.width = `${Math.min(100, Math.max(0, evt.percent || 0))}%`;
        break;
      case "engine_installed":
        state.engineStatus = evt.status || null;
        state.pendingPlayItemId = null;
        document.getElementById("btnConfirmEngine").disabled = false;
        document.getElementById("btnCancelEngine").disabled = false;
        engineModal.classList.remove("open");
        showToast("Moteur vidéo libmpv installé !");
        break;
      case "engine_error":
        document.getElementById("btnConfirmEngine").disabled = false;
        document.getElementById("btnCancelEngine").disabled = false;
        document.getElementById("engineErrorText").textContent = evt.message || "Erreur lors de l'installation du moteur vidéo.";
        document.getElementById("engineErrorText").style.display = "block";
        break;
    }
  };

  // Request initial state + silent update check once DOM is ready
  postIpc("init");
})();

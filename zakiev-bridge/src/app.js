(() => {
  "use strict";

  const state = {
    serverName: "Zakiev Bridge",
    version: "1.3.0",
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
    updateInfo: null,
    tmdbTargetId: null,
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

  function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return "";
    const gb = bytes / (1024 * 1024 * 1024);
    if (gb >= 1) return `${gb.toFixed(2)} Go`;
    const mb = bytes / (1024 * 1024);
    return `${mb.toFixed(0)} Mo`;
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

  function renderCatalog() {
    const listEl = document.getElementById("catalogList");
    const q = state.search.trim().toLowerCase();

    const filtered = state.items.filter((item) => {
      if (state.filter === "online" && !item.isAvailable) return false;
      if (state.filter === "offline" && item.isAvailable) return false;
      if (state.filter === "notmdb" && item.tmdb) return false;
      if (!q) return true;
      const t = (item.tmdb?.title || item.title || "").toLowerCase();
      const f = (item.folderName || "").toLowerCase();
      const fn = (item.fileName || "").toLowerCase();
      return t.includes(q) || f.includes(q) || fn.includes(q);
    });

    if (filtered.length === 0) {
      listEl.innerHTML = "";
      const empty = document.createElement("div");
      empty.className = "empty-state";
      const h3 = document.createElement("h3");
      h3.textContent = state.items.length === 0
        ? "Ta bibliothèque Zakiev Bridge est vide"
        : "Aucun média ne correspond à ce filtre";
      const p = document.createElement("p");
      p.textContent = state.items.length === 0
        ? "Glisse-dépose des fichiers vidéo ou dossiers ici, ou clique sur « + Fichiers » / « + Dossier »."
        : "Modifie ta recherche ou réinitialise les filtres.";
      empty.appendChild(h3);
      empty.appendChild(p);
      listEl.appendChild(empty);
      return;
    }

    const html = filtered.map((item) => {
      const m = item.tmdb;
      let displayTitle = m?.title || item.title;
      if (m?.isEpisode && m.seasonNumber != null && m.episodeNumber != null) {
        const s = String(m.seasonNumber).padStart(2, "0");
        const e = String(m.episodeNumber).padStart(2, "0");
        displayTitle = `${m.title} — S${s}E${e}${m.episodeTitle ? ` • ${m.episodeTitle}` : ""}`;
      }
      const poster = m?.posterUrl && m.posterUrl.startsWith("https://image.tmdb.org/t/p/")
        ? `<img src="${escapeHtml(m.posterUrl)}" alt="" loading="lazy" />`
        : escapeHtml(item.extension || "VID");

      const statusBadge = item.isAvailable
        ? `<span class="badge badge-online">En ligne</span>`
        : `<span class="badge badge-offline">Hors ligne${item.driveLabel ? ` (${escapeHtml(item.driveLabel)})` : ""}</span>`;

      const ratingBadge = m?.rating
        ? `<span class="badge badge-rating">★ ${Number(m.rating).toFixed(1)}</span>`
        : "";

      const metaParts = [];
      if (m?.year) metaParts.push(m.year);
      if (item.folderName) metaParts.push(item.folderName);
      if (item.sizeBytes > 0) metaParts.push(formatBytes(item.sizeBytes));
      if (item.subtitleCount > 0) metaParts.push(`${item.subtitleCount} sous-titre(s)`);

      return `
        <article class="media-card ${item.isAvailable ? "" : "offline"}">
          <div class="poster">${poster}</div>
          <div class="media-info">
            <div class="media-title-row">
              <div class="media-title">${escapeHtml(displayTitle)}</div>
              ${statusBadge}
              <span class="badge badge-ext">${escapeHtml(item.extension)}</span>
              ${ratingBadge}
            </div>
            <div class="media-meta">${escapeHtml(metaParts.join(" • "))}</div>
            <div class="media-path">${escapeHtml(item.filePath)}</div>
          </div>
          <div class="media-actions">
            <button class="btn btn-sm" data-action="tmdb" data-id="${escapeHtml(item.id)}">TMDB</button>
            <button class="btn btn-sm btn-danger" data-action="remove" data-id="${escapeHtml(item.id)}">Retirer</button>
          </div>
        </article>
      `;
    }).join("");

    listEl.innerHTML = html;
  }

  function renderTmdbResults() {
    const wrap = document.getElementById("tmdbResults");
    if (state.tmdbCandidates.length === 0) {
      wrap.innerHTML = `<div style="font-size:12px;color:var(--muted);padding:10px 0;">Aucun résultat.</div>`;
      return;
    }
    wrap.innerHTML = state.tmdbCandidates.map((c, idx) => {
      const img = c.posterUrl && c.posterUrl.startsWith("https://image.tmdb.org/t/p/")
        ? `<img src="${escapeHtml(c.posterUrl)}" alt="" />`
        : `<div style="width:40px;height:58px;border-radius:6px;background:#0f1116;"></div>`;
      const typeLabel = c.mediaType === "tv" ? "Série" : "Film";
      return `
        <div class="tmdb-item" data-tmdb-idx="${idx}">
          ${img}
          <div style="flex:1;min-width:0;">
            <div style="font-weight:700;font-size:13px;">${escapeHtml(c.title)} ${c.year ? `(${escapeHtml(c.year)})` : ""}</div>
            <div style="font-size:11.5px;color:var(--muted);">${typeLabel}${c.rating ? ` • ★ ${Number(c.rating).toFixed(1)}` : ""}</div>
          </div>
        </div>
      `;
    }).join("");
  }

  // Event listeners (zero inline onclick handlers)
  document.getElementById("btnPickFiles").addEventListener("click", () => postIpc("pick_files"));
  document.getElementById("btnPickFolder").addEventListener("click", () => postIpc("pick_folder"));
  document.getElementById("btnRescan").addEventListener("click", () => postIpc("rescan"));
  document.getElementById("btnRefreshTmdb").addEventListener("click", () => postIpc("refresh_missing_tmdb"));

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

  document.getElementById("searchInput").addEventListener("input", (e) => {
    state.search = e.target.value;
    renderCatalog();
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
    const btn = e.target.closest("button[data-action]");
    if (!btn) return;
    const id = btn.dataset.id;
    if (!id) return;
    if (btn.dataset.action === "remove") {
      postIpc("remove_item", { id });
    } else if (btn.dataset.action === "tmdb") {
      const item = state.items.find((i) => i.id === id);
      if (!item) return;
      state.tmdbTargetId = id;
      state.tmdbCandidates = [];
      document.getElementById("tmdbTargetName").textContent = item.fileName;
      document.getElementById("tmdbSearchInput").value = item.tmdb?.title || item.title;
      document.getElementById("tmdbSeasonInput").value = item.tmdb?.seasonNumber ?? "";
      document.getElementById("tmdbEpisodeInput").value = item.tmdb?.episodeNumber ?? "";
      document.getElementById("tmdbResults").innerHTML = "";
      document.getElementById("tmdbModal").classList.add("open");
      postIpc("search_tmdb", { query: item.tmdb?.title || item.title });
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
  document.getElementById("tmdbResults").addEventListener("click", (e) => {
    const row = e.target.closest(".tmdb-item");
    if (!row) return;
    const idx = Number(row.dataset.tmdbIdx);
    const cand = state.tmdbCandidates[idx];
    if (!cand || !state.tmdbTargetId) return;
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

  // About modal
  const aboutModal = document.getElementById("aboutModal");
  document.getElementById("btnAbout").addEventListener("click", () => aboutModal.classList.add("open"));
  document.getElementById("footerAboutBtn").addEventListener("click", () => aboutModal.classList.add("open"));
  document.getElementById("btnCloseAbout").addEventListener("click", () => aboutModal.classList.remove("open"));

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
        renderHeaderAndConnection();
        renderCatalog();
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
    }
  };

  // Request initial state + silent update check once DOM is ready
  postIpc("init");
})();

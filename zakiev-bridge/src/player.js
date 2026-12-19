(() => {
  const $ = (id) => document.getElementById(id);

  function ipc(cmd, payload = {}) {
    try {
      window.ipc.postMessage(JSON.stringify({ cmd, ...payload }));
    } catch (_) {}
  }

  function escapeHtml(str) {
    return String(str ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function isSafeTmdbImg(url) {
    return typeof url === "string" && url.startsWith("https://image.tmdb.org/");
  }

  function formatTime(secs) {
    if (!Number.isFinite(secs) || secs < 0) return "00:00";
    const total = Math.floor(secs);
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    const pad = (n) => String(n).padStart(2, "0");
    return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
  }

  function formatLangLabel(code) {
    const c = (code || "").toLowerCase();
    const map = {
      fr: "Français", fre: "Français", fra: "Français",
      en: "Anglais", eng: "Anglais",
      ja: "Japonais", jpn: "Japonais",
      es: "Espagnol", spa: "Espagnol",
      de: "Allemand", deu: "Allemand", ger: "Allemand",
      it: "Italien", ita: "Italien",
      pt: "Portugais", por: "Portugais",
      ar: "Arabe", ara: "Arabe",
      ko: "Coréen", kor: "Coréen",
      zh: "Chinois", zho: "Chinois", chi: "Chinois",
      und: "Inconnu",
    };
    return map[c] || (code ? code.toUpperCase() : "");
  }

  const pState = {
    media: null,       // { id, title, subtitle, tmdb, playlist: [...] }
    mpv: {
      active: false,
      paused: false,
      buffering: false,
      eof: false,
      positionSecs: 0,
      durationSecs: 0,
      volume: 100,
      muted: false,
      speed: 1,
      aspectMode: "fit",
      subVisible: true,
      audioTracks: [],
      subtitleTracks: [],
      activeAudioId: null,
      activeSubId: null,
      error: null,
    },
    fullscreen: false,
    drawerMode: null, // null | "episodes" | "info" | "settings" | "subtitles"
    selectedSeason: null,
    draggingSeek: false,
    dragSecs: 0,
    controlsHidden: false,
    hideTimer: null,
    hudTimer: null,
    clickTimer: null,
    nextCountdownTimer: null,
    nextCountdownRemaining: 0,
    hold2xTimer: null,
    hold2xActive: false,
    savedSpeedBeforeHold: 1,
  };

  function showHud(text, ms = 1100) {
    const el = $("hudPill");
    el.textContent = text;
    el.classList.add("show");
    clearTimeout(pState.hudTimer);
    if (ms > 0) {
      pState.hudTimer = setTimeout(() => el.classList.remove("show"), ms);
    }
  }

  function showControls(autoHide = true) {
    pState.controlsHidden = false;
    $("stage").classList.remove("controls-hidden", "cursor-hidden");
    clearTimeout(pState.hideTimer);
    if (autoHide && !pState.mpv.paused && !pState.drawerMode && !pState.draggingSeek) {
      pState.hideTimer = setTimeout(() => {
        if (!pState.mpv.paused && !pState.drawerMode && !pState.draggingSeek) {
          pState.controlsHidden = true;
          $("stage").classList.add("controls-hidden", "cursor-hidden");
        }
      }, 2600);
    }
  }

  function cancelNextCountdown() {
    clearInterval(pState.nextCountdownTimer);
    pState.nextCountdownTimer = null;
    $("nextEpToast").classList.remove("show");
  }

  function findPlaylistNeighbors() {
    const list = pState.media?.playlist || [];
    if (!pState.media || list.length <= 1) return { prev: null, next: null, index: -1 };
    const idx = list.findIndex((e) => e.id === pState.media.id);
    if (idx < 0) return { prev: null, next: null, index: -1 };
    let prev = null;
    for (let i = idx - 1; i >= 0; i--) {
      if (list[i].isAvailable) { prev = list[i]; break; }
    }
    let next = null;
    for (let i = idx + 1; i < list.length; i++) {
      if (list[i].isAvailable) { next = list[i]; break; }
    }
    return { prev, next, index: idx };
  }

  function startNextEpisodeCountdown() {
    const { next } = findPlaylistNeighbors();
    if (!next) return;
    cancelNextCountdown();
    pState.nextCountdownRemaining = 5;
    $("nextEpTitle").textContent = `${next.code ? next.code + " — " : ""}${next.title}`;
    $("nextEpCountdown").textContent = `Épisode suivant dans ${pState.nextCountdownRemaining} s`;
    $("nextEpToast").classList.add("show");
    showControls(false);

    pState.nextCountdownTimer = setInterval(() => {
      pState.nextCountdownRemaining -= 1;
      if (pState.nextCountdownRemaining <= 0) {
        cancelNextCountdown();
        ipc("switch_item", { id: next.id });
      } else {
        $("nextEpCountdown").textContent = `Épisode suivant dans ${pState.nextCountdownRemaining} s`;
      }
    }, 1000);
  }

  function updateHeaderAndPlaylistButtons() {
    const m = pState.media;
    $("videoTitle").textContent = m?.title || "Zakiev Player";
    $("videoSub").textContent = m?.subtitle || "";

    const hasPlaylist = (m?.playlist?.length || 0) > 1;
    $("btnMoreEpisodes").classList.toggle("hidden", !hasPlaylist);
    $("btnPrevEp").classList.toggle("hidden", !hasPlaylist);
    $("btnNextEp").classList.toggle("hidden", !hasPlaylist);

    const { prev, next } = findPlaylistNeighbors();
    $("btnPrevEp").disabled = !prev;
    $("btnNextEp").disabled = !next;
  }

  function updatePlaybackChrome() {
    const s = pState.mpv;
    // Play/Pause icon
    $("playPauseIcon").innerHTML = s.paused || s.eof
      ? '<path d="M8 5v14l11-7z"/>'
      : '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>';

    // Spinner
    $("spinner").classList.toggle("show", Boolean(s.buffering && !s.paused && !s.error));

    // Error banner
    if (s.error) {
      $("errorText").textContent = s.error;
      $("errorBanner").classList.add("show");
    } else {
      $("errorBanner").classList.remove("show");
    }

    // Time & seekbar
    const pos = pState.draggingSeek ? pState.dragSecs : (s.positionSecs || 0);
    const dur = s.durationSecs || 0;
    $("timeCur").textContent = formatTime(pos);
    $("timeDur").textContent = formatTime(dur);
    const pct = dur > 0 ? Math.max(0, Math.min(100, (pos / dur) * 100)) : 0;
    $("seekFill").style.width = `${pct.toFixed(2)}%`;
    $("seekThumb").style.left = `${pct.toFixed(2)}%`;

    // Volume & mute
    const vol = Math.round(s.volume ?? 100);
    if (document.activeElement !== $("volSlider")) {
      $("volSlider").value = String(vol);
    }
    $("volIcon").innerHTML = s.muted || vol === 0
      ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/>'
      : vol < 50
      ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/>'
      : '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/>';

    // Speed chip
    const sp = Number(s.speed || 1);
    $("btnSpeedChip").textContent = `${sp % 1 === 0 ? sp.toFixed(0) : sp.toFixed(2).replace(/0$/, "")}×`;
    $("btnSpeedChip").classList.toggle("active", Math.abs(sp - 1) > 0.01);

    // Subtitles active highlight
    const subOn = Boolean(s.subVisible && s.activeSubId != null);
    $("btnSubtitles").classList.toggle("active", subOn || pState.drawerMode === "subtitles");

    // Fullscreen icon + minimize visibility
    $("btnMinimize").classList.toggle("hidden", pState.fullscreen);
    $("fsIcon").innerHTML = pState.fullscreen
      ? '<path d="M8 3v3a2 2 0 0 1-2 2H3"/><path d="M21 8h-3a2 2 0 0 1-2-2V3"/><path d="M3 16h3a2 2 0 0 1 2 2v3"/><path d="M16 21v-3a2 2 0 0 1 2-2h3"/>'
      : '<path d="M8 3H5a2 2 0 0 0-2 2v3"/><path d="M21 8V5a2 2 0 0 0-2-2h-3"/><path d="M3 16v3a2 2 0 0 0 2 2h3"/><path d="M16 21h3a2 2 0 0 0 2-2v-3"/>';

    if (s.paused) {
      showControls(false);
    }

    if (pState.drawerMode === "settings" || pState.drawerMode === "subtitles") {
      renderDrawer();
    }
  }

  function openDrawer(mode) {
    if (pState.drawerMode === mode) {
      closeDrawer();
      return;
    }
    pState.drawerMode = mode;
    if (mode === "episodes" && pState.selectedSeason == null) {
      const cur = (pState.media?.playlist || []).find((e) => e.id === pState.media?.id);
      pState.selectedSeason = cur?.seasonNumber ?? null;
    }
    $("btnMoreEpisodes").classList.toggle("active", mode === "episodes");
    $("btnInfo").classList.toggle("active", mode === "info");
    $("btnSettings").classList.toggle("active", mode === "settings");
    $("btnSubtitles").classList.toggle("active", mode === "subtitles" || Boolean(pState.mpv.subVisible && pState.mpv.activeSubId != null));
    renderDrawer();
    $("drawer").classList.add("open");
    showControls(false);
  }

  function closeDrawer() {
    pState.drawerMode = null;
    $("drawer").classList.remove("open");
    $("btnMoreEpisodes").classList.remove("active");
    $("btnInfo").classList.remove("active");
    $("btnSettings").classList.remove("active");
    $("btnSubtitles").classList.toggle("active", Boolean(pState.mpv.subVisible && pState.mpv.activeSubId != null));
    showControls(true);
  }

  function renderDrawer() {
    const mode = pState.drawerMode;
    if (!mode) return;
    const body = $("drawerBody");

    if (mode === "episodes") {
      $("drawerTitle").textContent = "Plus d'épisodes";
      const list = pState.media?.playlist || [];
      const seasons = [...new Set(list.map((e) => e.seasonNumber).filter((n) => n != null))].sort((a, b) => a - b);
      if (seasons.length > 0 && (pState.selectedSeason == null || !seasons.includes(pState.selectedSeason))) {
        const cur = list.find((e) => e.id === pState.media?.id);
        pState.selectedSeason = cur?.seasonNumber ?? seasons[0];
      }

      const pillsHtml = seasons.length > 1
        ? `<div class="season-pills">${seasons.map((s) => `<button class="season-chip ${s === pState.selectedSeason ? "active" : ""}" data-season="${s}">S${s}</button>`).join("")}</div>`
        : "";

      const visible = seasons.length > 0
        ? list.filter((e) => e.seasonNumber === pState.selectedSeason)
        : list;

      const rowsHtml = visible.map((ep) => {
        const isCurrent = ep.id === pState.media?.id;
        const thumbHtml = isSafeTmdbImg(ep.thumbUrl)
          ? `<img src="${escapeHtml(ep.thumbUrl)}" alt="" loading="lazy" />`
          : escapeHtml(ep.code || "ÉP");
        const pct = ep.durationMs > 0 ? Math.min(100, Math.round((ep.positionMs / ep.durationMs) * 100)) : 0;
        const progHtml = pct > 1 ? `<div class="ep-row-prog"><div style="width:${pct}%"></div></div>` : "";
        const metaParts = [];
        if (isCurrent) metaParts.push('<span class="playing-tag">En cours</span>');
        else if (!ep.isAvailable) metaParts.push("Hors ligne");
        if (ep.runtimeMinutes) metaParts.push(`${ep.runtimeMinutes} min`);
        if (ep.extension) metaParts.push(escapeHtml(ep.extension));

        return `
          <button class="ep-row ${isCurrent ? "current" : ""} ${ep.isAvailable ? "" : "offline"}" data-switch-ep="${escapeHtml(ep.id)}" ${ep.isAvailable ? "" : "disabled"}>
            <div class="ep-row-thumb">
              ${thumbHtml}
              ${ep.code ? `<span class="ep-row-code">${escapeHtml(ep.code)}</span>` : ""}
              ${progHtml}
            </div>
            <div class="ep-row-info">
              <div class="ep-row-name">${escapeHtml(ep.title)}</div>
              <div class="ep-row-meta">${metaParts.join(" • ")}</div>
            </div>
          </button>
        `;
      }).join("");

      body.innerHTML = `${pillsHtml}<div class="choice-list">${rowsHtml}</div>`;
      return;
    }

    if (mode === "info") {
      $("drawerTitle").textContent = "Infos TMDB";
      const m = pState.media;
      const t = m?.tmdb;
      if (!t) {
        body.innerHTML = `<div style="color:var(--muted);font-size:13px;">Aucune fiche TMDB associée à cette vidéo.</div>`;
        return;
      }
      const poster = isSafeTmdbImg(t.posterUrl) ? `<img src="${escapeHtml(t.posterUrl)}" alt="" />` : "";
      const metaParts = [];
      if (t.year) metaParts.push(escapeHtml(t.year));
      if (t.runtimeMinutes) metaParts.push(`${t.runtimeMinutes} min`);
      if (t.rating) metaParts.push(`★ ${Number(t.rating).toFixed(1)}`);
      if (t.genres?.length) metaParts.push(t.genres.map(escapeHtml).join(", "));

      body.innerHTML = `
        <div class="tmdb-head">
          ${poster ? `<div class="tmdb-poster">${poster}</div>` : ""}
          <div>
            <div class="tmdb-title">${escapeHtml(t.title || m.title)}</div>
            ${m.subtitle ? `<div class="tmdb-sub">${escapeHtml(m.subtitle)}</div>` : ""}
            <div class="tmdb-meta">${metaParts.join(" • ")}</div>
          </div>
        </div>
        ${t.overview ? `<div class="tmdb-overview">${escapeHtml(t.overview)}</div>` : ""}
        ${t.director ? `<div class="tmdb-credits"><strong>Réalisation :</strong> ${escapeHtml(t.director)}</div>` : ""}
        ${t.cast?.length ? `<div class="tmdb-credits"><strong>Avec :</strong> ${escapeHtml(t.cast.join(", "))}</div>` : ""}
      `;
      return;
    }

    if (mode === "subtitles") {
      $("drawerTitle").textContent = "Sous-titres";
      const s = pState.mpv;
      const subs = s.subtitleTracks || [];
      const noneActive = !s.subVisible || s.activeSubId == null;
      const itemsHtml = [
        `<button class="choice-btn ${noneActive ? "active" : ""}" data-set-sub="none"><span>Désactivés</span>${noneActive ? "<span>✓</span>" : ""}</button>`,
        ...subs.map((tr) => {
          const active = s.subVisible && s.activeSubId === tr.id;
          const labelParts = [];
          const lang = formatLangLabel(tr.lang);
          if (lang) labelParts.push(lang);
          if (tr.title) labelParts.push(tr.title);
          if (labelParts.length === 0) labelParts.push(`Piste ${tr.id}`);
          const subMeta = [tr.codec, tr.external ? "Externe" : "MKV"].filter(Boolean).join(" • ");
          return `
            <button class="choice-btn ${active ? "active" : ""}" data-set-sub="${tr.id}">
              <span>${escapeHtml(labelParts.join(" — "))} <span class="choice-sub">${escapeHtml(subMeta)}</span></span>
              ${active ? "<span>✓</span>" : ""}
            </button>
          `;
        }),
      ].join("");

      body.innerHTML = `
        <div class="choice-list">${itemsHtml}</div>
        <button class="pill-btn" data-action="pick-sub" style="margin-top:6px;">+ Charger un fichier sous-titres (.srt, .ass, .vtt)</button>
      `;
      return;
    }

    if (mode === "settings") {
      $("drawerTitle").textContent = "Paramètres lecteur";
      const s = pState.mpv;
      const audios = s.audioTracks || [];
      const subs = s.subtitleTracks || [];

      const audioHtml = audios.length
        ? audios.map((tr) => {
            const active = s.activeAudioId === tr.id;
            const parts = [];
            const lang = formatLangLabel(tr.lang);
            if (lang) parts.push(lang);
            if (tr.title) parts.push(tr.title);
            if (!parts.length) parts.push(`Piste audio ${tr.id}`);
            return `
              <button class="choice-btn ${active ? "active" : ""}" data-set-audio="${tr.id}">
                <span>${escapeHtml(parts.join(" — "))} <span class="choice-sub">${escapeHtml(tr.codec)}</span></span>
                ${active ? "<span>✓</span>" : ""}
              </button>
            `;
          }).join("")
        : `<div style="font-size:12px;color:var(--muted);">Piste audio unique par défaut</div>`;

      const speeds = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];
      const speedHtml = speeds.map((sp) => {
        const active = Math.abs((s.speed || 1) - sp) < 0.02;
        return `<button class="season-chip ${active ? "active" : ""}" data-set-speed="${sp}">${sp}×</button>`;
      }).join("");

      const aspects = [
        { id: "fit", label: "Adapter" },
        { id: "fill", label: "Remplir (Zoom)" },
        { id: "stretch", label: "Étirer" },
      ];
      const aspectHtml = aspects.map((a) => {
        const active = (s.aspectMode || "fit") === a.id;
        return `<button class="season-chip ${active ? "active" : ""}" data-set-aspect="${a.id}">${a.label}</button>`;
      }).join("");

      const subCount = subs.length;
      body.innerHTML = `
        <div class="sec-label">Piste audio</div>
        <div class="choice-list">${audioHtml}</div>
        <div class="sec-label">Sous-titres (${subCount})</div>
        <button class="choice-btn" data-open-sub-drawer="1">
          <span>Choisir ou charger des sous-titres</span>
          <span class="choice-sub">→</span>
        </button>
        <div class="sec-label">Vitesse de lecture</div>
        <div class="chip-grid">${speedHtml}</div>
        <div class="sec-label">Format &amp; recadrage</div>
        <div class="chip-grid">${aspectHtml}</div>
        <div class="sec-label">Raccourcis clavier</div>
        <div style="font-size:11.5px;color:var(--muted);line-height:1.55;">
          <strong>Espace</strong> Pause • <strong>← / →</strong> ±10 s • <strong>↑ / ↓</strong> Volume • <strong>F</strong> Plein écran • <strong>C</strong> Sous-titres • <strong>E</strong> Épisodes • <strong>M</strong> Muet • <strong>Échap</strong> Fermer
        </div>
      `;
    }
  }

  // =========================================================================
  // Event handlers
  // =========================================================================

  $("stage").addEventListener("mousemove", () => showControls(true));

  // Click on video surface: single click toggles play/pause (or closes drawer); double click toggles fullscreen; press-and-hold -> 2x speed!
  const surface = $("clickSurface");
  surface.addEventListener("mousedown", (e) => {
    if (e.button !== 0) return;
    if (pState.drawerMode) return;
    clearTimeout(pState.hold2xTimer);
    pState.hold2xActive = false;
    pState.hold2xTimer = setTimeout(() => {
      if (!pState.mpv.paused) {
        pState.hold2xActive = true;
        pState.savedSpeedBeforeHold = pState.mpv.speed || 1;
        ipc("set_speed", { speed: 2.0 });
        showHud("Vitesse 2×", 0);
      }
    }, 420);
  });

  function releaseHold2x() {
    clearTimeout(pState.hold2xTimer);
    if (pState.hold2xActive) {
      pState.hold2xActive = false;
      ipc("set_speed", { speed: pState.savedSpeedBeforeHold || 1.0 });
      showHud(`${pState.savedSpeedBeforeHold || 1}×`, 700);
      return true;
    }
    return false;
  }

  window.addEventListener("mouseup", () => {
    if (pState.draggingSeek) {
      pState.draggingSeek = false;
      $("seekWrap").classList.remove("dragging");
      ipc("seek_absolute", { secs: pState.dragSecs });
      showControls(true);
    }
    releaseHold2x();
  });

  surface.addEventListener("click", (e) => {
    if (e.button !== 0) return;
    if (releaseHold2x()) return;
    if (pState.drawerMode) {
      closeDrawer();
      return;
    }
    if (pState.clickTimer) {
      clearTimeout(pState.clickTimer);
      pState.clickTimer = null;
      ipc("toggle_fullscreen");
    } else {
      pState.clickTimer = setTimeout(() => {
        pState.clickTimer = null;
        ipc("toggle_pause");
        showControls(true);
      }, 210);
    }
  });

  // Mouse wheel volume control
  $("stage").addEventListener("wheel", (e) => {
    if (e.target.closest(".drawer")) return;
    e.preventDefault();
    const delta = e.deltaY < 0 ? 5 : -5;
    const next = Math.max(0, Math.min(150, Math.round((pState.mpv.volume ?? 100) + delta)));
    ipc("set_volume", { volume: next });
    showHud(`Volume ${next} %`);
    showControls(true);
  }, { passive: false });

  // Seekbar scrubbing
  function seekSecsFromEvent(e) {
    const rect = $("seekWrap").getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / Math.max(1, rect.width)));
    return { ratio, secs: ratio * (pState.mpv.durationSecs || 0) };
  }

  $("seekWrap").addEventListener("mousemove", (e) => {
    const { ratio, secs } = seekSecsFromEvent(e);
    $("seekTooltip").style.left = `${(ratio * 100).toFixed(2)}%`;
    $("seekTooltip").textContent = formatTime(secs);
    if (pState.draggingSeek) {
      pState.dragSecs = secs;
      updatePlaybackChrome();
    }
  });

  $("seekWrap").addEventListener("mousedown", (e) => {
    if (e.button !== 0) return;
    const { secs } = seekSecsFromEvent(e);
    pState.draggingSeek = true;
    pState.dragSecs = secs;
    $("seekWrap").classList.add("dragging");
    updatePlaybackChrome();
    showControls(false);
  });

  window.addEventListener("mousemove", (e) => {
    if (!pState.draggingSeek) return;
    const { ratio, secs } = seekSecsFromEvent(e);
    pState.dragSecs = secs;
    $("seekTooltip").style.left = `${(ratio * 100).toFixed(2)}%`;
    $("seekTooltip").textContent = formatTime(secs);
    updatePlaybackChrome();
  });

  // Buttons
  $("btnBack").addEventListener("click", () => { cancelNextCountdown(); ipc("close_player"); });
  $("btnCloseVideo").addEventListener("click", () => { cancelNextCountdown(); ipc("close_player"); });
  $("btnMinimize").addEventListener("click", () => ipc("minimize_window"));
  $("topDragZone").addEventListener("mousedown", (e) => {
    if (e.button !== 0 || pState.fullscreen) return;
    if (e.detail >= 2) {
      ipc("toggle_fullscreen");
      return;
    }
    ipc("drag_window");
  });
  $("btnErrorClose").addEventListener("click", () => { cancelNextCountdown(); ipc("close_player"); });
  $("btnPlayPause").addEventListener("click", () => { cancelNextCountdown(); ipc("toggle_pause"); showControls(true); });
  $("btnBack10").addEventListener("click", () => { ipc("seek_relative", { delta: -10 }); showHud("-10 s"); showControls(true); });
  $("btnFwd10").addEventListener("click", () => { ipc("seek_relative", { delta: 10 }); showHud("+10 s"); showControls(true); });
  $("btnPrevEp").addEventListener("click", () => {
    const { prev } = findPlaylistNeighbors();
    if (prev) { cancelNextCountdown(); ipc("switch_item", { id: prev.id }); }
  });
  $("btnNextEp").addEventListener("click", () => {
    const { next } = findPlaylistNeighbors();
    if (next) { cancelNextCountdown(); ipc("switch_item", { id: next.id }); }
  });
  $("btnPlayNextNow").addEventListener("click", () => {
    const { next } = findPlaylistNeighbors();
    cancelNextCountdown();
    if (next) ipc("switch_item", { id: next.id });
  });
  $("btnCancelNext").addEventListener("click", cancelNextCountdown);

  $("btnMute").addEventListener("click", () => { ipc("toggle_mute"); showControls(true); });
  $("volSlider").addEventListener("input", (e) => {
    const v = Number(e.target.value);
    ipc("set_volume", { volume: v });
    showHud(`Volume ${v} %`);
  });

  $("btnSubtitles").addEventListener("click", () => openDrawer("subtitles"));
  $("btnInfo").addEventListener("click", () => openDrawer("info"));
  $("btnSettings").addEventListener("click", () => openDrawer("settings"));
  $("btnSpeedChip").addEventListener("click", () => openDrawer("settings"));
  $("btnMoreEpisodes").addEventListener("click", () => openDrawer("episodes"));
  $("btnFullscreen").addEventListener("click", () => ipc("toggle_fullscreen"));
  $("btnCloseDrawer").addEventListener("click", closeDrawer);

  // Delegated drawer clicks
  $("drawerBody").addEventListener("click", (e) => {
    const btn = e.target.closest("button");
    if (!btn) return;
    if (btn.dataset.season != null) {
      pState.selectedSeason = Number(btn.dataset.season);
      renderDrawer();
      return;
    }
    if (btn.dataset.switchEp) {
      cancelNextCountdown();
      ipc("switch_item", { id: btn.dataset.switchEp });
      closeDrawer();
      return;
    }
    if (btn.dataset.setAudio != null) {
      ipc("set_audio_track", { id: Number(btn.dataset.setAudio) });
      return;
    }
    if (btn.dataset.setSub != null) {
      if (btn.dataset.setSub === "none") {
        ipc("set_subtitle_track", { id: null });
      } else {
        ipc("set_subtitle_track", { id: Number(btn.dataset.setSub) });
      }
      return;
    }
    if (btn.dataset.action === "pick-sub") {
      ipc("pick_external_subtitle");
      return;
    }
    if (btn.dataset.openSubDrawer) {
      openDrawer("subtitles");
      return;
    }
    if (btn.dataset.setSpeed != null) {
      const sp = Number(btn.dataset.setSpeed);
      ipc("set_speed", { speed: sp });
      showHud(`Vitesse ${sp}×`);
      return;
    }
    if (btn.dataset.setAspect) {
      ipc("set_aspect_mode", { mode: btn.dataset.setAspect });
      const labels = { fit: "Adapter", fill: "Remplir", stretch: "Étirer" };
      showHud(labels[btn.dataset.setAspect] || btn.dataset.setAspect);
      return;
    }
  });

  // Keyboard shortcuts
  window.addEventListener("keydown", (e) => {
    if (e.altKey || e.ctrlKey || e.metaKey) return;
    const key = e.key;
    if (key === "Escape") {
      e.preventDefault();
      if (pState.drawerMode) closeDrawer();
      else if (pState.fullscreen) ipc("toggle_fullscreen");
      else { cancelNextCountdown(); ipc("close_player"); }
      return;
    }
    if (key === " " || key === "k" || key === "K") {
      e.preventDefault();
      cancelNextCountdown();
      ipc("toggle_pause");
      showControls(true);
      return;
    }
    if (key === "ArrowLeft" || key === "j" || key === "J") {
      e.preventDefault();
      const d = e.shiftKey ? -30 : -10;
      ipc("seek_relative", { delta: d });
      showHud(`${d} s`);
      showControls(true);
      return;
    }
    if (key === "ArrowRight" || key === "l" || key === "L") {
      e.preventDefault();
      const d = e.shiftKey ? 30 : 10;
      ipc("seek_relative", { delta: d });
      showHud(`+${d} s`);
      showControls(true);
      return;
    }
    if (key === "ArrowUp") {
      e.preventDefault();
      const next = Math.min(150, Math.round((pState.mpv.volume ?? 100) + 5));
      ipc("set_volume", { volume: next });
      showHud(`Volume ${next} %`);
      showControls(true);
      return;
    }
    if (key === "ArrowDown") {
      e.preventDefault();
      const next = Math.max(0, Math.round((pState.mpv.volume ?? 100) - 5));
      ipc("set_volume", { volume: next });
      showHud(`Volume ${next} %`);
      showControls(true);
      return;
    }
    if (key === "m" || key === "M") {
      e.preventDefault();
      ipc("toggle_mute");
      showHud(pState.mpv.muted ? "Son activé" : "Muet");
      showControls(true);
      return;
    }
    if (key === "f" || key === "F") {
      e.preventDefault();
      ipc("toggle_fullscreen");
      return;
    }
    if (key === "c" || key === "C") {
      e.preventDefault();
      ipc("toggle_subtitles");
      showHud(pState.mpv.subVisible ? "Sous-titres masqués" : "Sous-titres affichés");
      showControls(true);
      return;
    }
    if (key === "e" || key === "E") {
      if ((pState.media?.playlist?.length || 0) > 1) {
        e.preventDefault();
        openDrawer("episodes");
      }
      return;
    }
    if (key === "i" || key === "I") {
      e.preventDefault();
      openDrawer("info");
      return;
    }
    if (key === "n" || key === "N") {
      const { next } = findPlaylistNeighbors();
      if (next) { e.preventDefault(); cancelNextCountdown(); ipc("switch_item", { id: next.id }); }
      return;
    }
    if (key === "p" || key === "P") {
      const { prev } = findPlaylistNeighbors();
      if (prev) { e.preventDefault(); cancelNextCountdown(); ipc("switch_item", { id: prev.id }); }
    }
  });

  // Push channel from Rust
  window.__zakievPlayerPush = (msg) => {
    if (!msg || typeof msg !== "object") return;
    switch (msg.type) {
      case "media":
        cancelNextCountdown();
        pState.media = msg.media || null;
        pState.selectedSeason = null;
        pState.mpv.error = null;
        pState.mpv.eof = false;
        updateHeaderAndPlaylistButtons();
        if (pState.drawerMode) renderDrawer();
        showControls(true);
        break;
      case "state":
        if (msg.state) {
          pState.mpv = { ...pState.mpv, ...msg.state };
          updatePlaybackChrome();
        }
        break;
      case "fullscreen":
        pState.fullscreen = Boolean(msg.fullscreen);
        updatePlaybackChrome();
        break;
      case "eof":
        startNextEpisodeCountdown();
        break;
      case "error":
        pState.mpv.error = msg.message || "Erreur de lecture.";
        updatePlaybackChrome();
        break;
      case "reset":
        cancelNextCountdown();
        closeDrawer();
        pState.media = null;
        pState.mpv.error = null;
        $("errorBanner").classList.remove("show");
        break;
    }
  };

  ipc("ready");
})();

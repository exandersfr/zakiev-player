(() => {
  const $ = (id) => document.getElementById(id);

  const SUPPORTED_LANGS = new Set(["fr", "en", "es", "pt", "de", "it"]);

  function detectLang() {
    const langs = Array.isArray(navigator.languages) && navigator.languages.length > 0
      ? navigator.languages
      : [navigator.language || "en"];
    const primary = String(langs[0] || "en").toLowerCase().split(/[-_]/)[0];
    return SUPPORTED_LANGS.has(primary) ? primary : "en";
  }

  let currentLang = detectLang();

  const I18N = {
    fr: {
      errorTitle: "Erreur de lecture",
      errorFallback: "Erreur de lecture.",
      btnBackLibrary: "Retour à la bibliothèque",
      nextEpDefault: "Épisode suivant dans 5 s",
      nextEpIn: "Épisode suivant dans {sec} s",
      btnWatchNow: "Regarder maintenant",
      btnCancel: "Annuler",
      titleBack: "Retour à la bibliothèque (Échap)",
      titleDragZone: "Glisser pour déplacer • Double-clic pour plein écran",
      titleSubtitles: "Sous-titres (C)",
      titleChapters: "Chapitres (H)",
      chaptersTitle: "Chapitres",
      noChapters: "Aucun chapitre dans cette vidéo.",
      chapterFallback: "Chapitre {num}",
      titleInfo: "Infos TMDB (I)",
      titleSettings: "Audio, sous-titres, vitesse & format",
      titleFullscreen: "Plein écran (F)",
      titleMinimize: "Réduire la fenêtre",
      titleCloseVideo: "Fermer la vidéo et revenir à la bibliothèque (Échap)",
      titlePrevEp: "Épisode précédent (P)",
      titleBack10: "Reculer de 10 s (←)",
      titlePlayPause: "Lecture / Pause (Espace)",
      titleFwd10: "Avancer de 10 s (→)",
      titleNextEp: "Épisode suivant (N)",
      titleMute: "Muet (M)",
      titleVolume: "Volume",
      titleSpeed: "Vitesse de lecture",
      titleMoreEpisodes: "Plus d'épisodes (E)",
      titleCloseDrawer: "Fermer (Échap)",
      moreEpisodes: "Plus d'épisodes",
      epPlaceholder: "ÉP",
      playingNow: "En cours",
      offline: "Hors ligne",
      tmdbInfoTitle: "Infos TMDB",
      noTmdbInfo: "Aucune fiche TMDB associée à cette vidéo.",
      directorLabel: "Réalisation :",
      castLabel: "Avec :",
      subtitlesTitle: "Sous-titres",
      subtitlesOff: "Désactivés",
      trackFallback: "Piste {id}",
      subExternal: "Externe",
      btnLoadSubFile: "+ Charger un fichier sous-titres (.srt, .ass, .vtt)",
      playerSettingsTitle: "Paramètres lecteur",
      audioTrackSec: "Piste audio",
      audioTrackFallback: "Piste audio {id}",
      audioDefaultOnly: "Piste audio unique par défaut",
      subtitlesCountSec: "Sous-titres ({count})",
      btnChooseOrLoadSubs: "Choisir ou charger des sous-titres",
      speedSec: "Vitesse de lecture",
      aspectSec: "Format & recadrage",
      aspectFit: "Adapter",
      aspectFillZoom: "Remplir (Zoom)",
      aspectFill: "Remplir",
      aspectStretch: "Étirer",
      shortcutsSec: "Raccourcis clavier",
      shortcutsHtml: "<strong>Espace</strong> Pause • <strong>← / →</strong> ±10 s • <strong>↑ / ↓</strong> Volume • <strong>F</strong> Plein écran • <strong>C</strong> Sous-titres • <strong>H</strong> Chapitres • <strong>E</strong> Épisodes • <strong>M</strong> Muet • <strong>Échap</strong> Fermer",
      hudSpeed: "Vitesse {sp}×",
      hudVolume: "Volume {vol} %",
      hudSeekNeg: "{sec} s",
      hudSeekPos: "+{sec} s",
      hudUnmuted: "Son activé",
      hudMuted: "Muet",
      hudSubsHidden: "Sous-titres masqués",
      hudSubsShown: "Sous-titres affichés",
      skipIntro: "Passer le générique",
      upNextEpisode: "Épisode suivant",
      subDelaySec: "Synchronisation sous-titres",
      subDelayReset: "Réinitialiser à 0 ms",
      hudSubDelay: "Décalage ST : {val}",
      autoPlayNextSec: "Lecture auto épisode suivant",
      autoPlayNextOn: "Activée",
      autoPlayNextOff: "Désactivée",
      hudSkipIntro: "Générique passé",
      dismissTitle: "Masquer",
      titleShortcuts: "Raccourcis clavier (?)",
      subSizeSec: "Taille des sous-titres",
      subSizeSmall: "Petit",
      subSizeNormal: "Normal",
      subSizeLarge: "Grand",
      subSizeXLarge: "Très grand",
      hudSubSize: "Sous-titres : {size}",
      scPlayPause: "Lecture / Pause",
      scSeek: "Reculer / Avancer (Shift = ±30 s)",
      scHold2x: "Maintenir clic gauche",
      scHold2xDesc: "Vitesse 2× temporaire",
      scVolume: "Volume (ou molette)",
      scFullscreen: "Plein écran (ou double-clic)",
      scSubtitles: "Afficher / Masquer les sous-titres",
      scMute: "Muet",
      scChapters: "Ouvrir les chapitres",
      scEpisodes: "Ouvrir la liste des épisodes",
      scPrevNext: "Épisode précédent / suivant",
      scInfo: "Infos TMDB",
      scClose: "Fermer le panneau / Quitter",
    },
    en: {
      errorTitle: "Playback error",
      errorFallback: "Playback error.",
      btnBackLibrary: "Back to library",
      nextEpDefault: "Next episode in 5s",
      nextEpIn: "Next episode in {sec}s",
      btnWatchNow: "Watch now",
      btnCancel: "Cancel",
      titleBack: "Back to library (Esc)",
      titleDragZone: "Drag to move • Double-click for fullscreen",
      titleSubtitles: "Subtitles (C)",
      titleChapters: "Chapters (H)",
      chaptersTitle: "Chapters",
      noChapters: "No chapters in this video.",
      chapterFallback: "Chapter {num}",
      titleInfo: "TMDB Info (I)",
      titleSettings: "Audio, subtitles, speed & aspect",
      titleFullscreen: "Fullscreen (F)",
      titleMinimize: "Minimize window",
      titleCloseVideo: "Close video and return to library (Esc)",
      titlePrevEp: "Previous episode (P)",
      titleBack10: "Rewind 10s (←)",
      titlePlayPause: "Play / Pause (Space)",
      titleFwd10: "Forward 10s (→)",
      titleNextEp: "Next episode (N)",
      titleMute: "Mute (M)",
      titleVolume: "Volume",
      titleSpeed: "Playback speed",
      titleMoreEpisodes: "More episodes (E)",
      titleCloseDrawer: "Close (Esc)",
      moreEpisodes: "More episodes",
      epPlaceholder: "EP",
      playingNow: "Playing",
      offline: "Offline",
      tmdbInfoTitle: "TMDB Info",
      noTmdbInfo: "No TMDB metadata matched for this video.",
      directorLabel: "Director:",
      castLabel: "Cast:",
      subtitlesTitle: "Subtitles",
      subtitlesOff: "Off",
      trackFallback: "Track {id}",
      subExternal: "External",
      btnLoadSubFile: "+ Load subtitle file (.srt, .ass, .vtt)",
      playerSettingsTitle: "Player settings",
      audioTrackSec: "Audio track",
      audioTrackFallback: "Audio track {id}",
      audioDefaultOnly: "Single default audio track",
      subtitlesCountSec: "Subtitles ({count})",
      btnChooseOrLoadSubs: "Choose or load subtitles",
      speedSec: "Playback speed",
      aspectSec: "Aspect & framing",
      aspectFit: "Fit",
      aspectFillZoom: "Fill (Zoom)",
      aspectFill: "Fill",
      aspectStretch: "Stretch",
      shortcutsSec: "Keyboard shortcuts",
      shortcutsHtml: "<strong>Space</strong> Pause • <strong>← / →</strong> ±10s • <strong>↑ / ↓</strong> Volume • <strong>F</strong> Fullscreen • <strong>C</strong> Subtitles • <strong>H</strong> Chapters • <strong>E</strong> Episodes • <strong>M</strong> Mute • <strong>Esc</strong> Close",
      hudSpeed: "Speed {sp}×",
      hudVolume: "Volume {vol}%",
      hudSeekNeg: "{sec}s",
      hudSeekPos: "+{sec}s",
      hudUnmuted: "Unmuted",
      hudMuted: "Muted",
      hudSubsHidden: "Subtitles hidden",
      hudSubsShown: "Subtitles shown",
      skipIntro: "Skip intro",
      upNextEpisode: "Next episode",
      subDelaySec: "Subtitle sync",
      subDelayReset: "Reset to 0 ms",
      hudSubDelay: "Sub delay: {val}",
      autoPlayNextSec: "Auto-play next episode",
      autoPlayNextOn: "On",
      autoPlayNextOff: "Off",
      hudSkipIntro: "Intro skipped",
      dismissTitle: "Dismiss",
      titleShortcuts: "Keyboard shortcuts (?)",
      subSizeSec: "Subtitle size",
      subSizeSmall: "Small",
      subSizeNormal: "Normal",
      subSizeLarge: "Large",
      subSizeXLarge: "Extra large",
      hudSubSize: "Subtitles: {size}",
      scPlayPause: "Play / Pause",
      scSeek: "Rewind / Forward (Shift = ±30s)",
      scHold2x: "Hold left click",
      scHold2xDesc: "Temporary 2× speed",
      scVolume: "Volume (or scroll wheel)",
      scFullscreen: "Fullscreen (or double-click)",
      scSubtitles: "Toggle subtitles",
      scMute: "Mute",
      scChapters: "Open chapters",
      scEpisodes: "Open episodes list",
      scPrevNext: "Previous / Next episode",
      scInfo: "TMDB Info",
      scClose: "Close panel / Exit",
    },
    es: {
      errorTitle: "Error de reproducción",
      errorFallback: "Error de reproducción.",
      btnBackLibrary: "Volver a la biblioteca",
      nextEpDefault: "Siguiente episodio en 5 s",
      nextEpIn: "Siguiente episodio en {sec} s",
      btnWatchNow: "Ver ahora",
      btnCancel: "Cancelar",
      titleBack: "Volver a la biblioteca (Esc)",
      titleDragZone: "Arrastra para mover • Doble clic para pantalla completa",
      titleSubtitles: "Subtítulos (C)",
      titleChapters: "Capítulos (H)",
      chaptersTitle: "Capítulos",
      noChapters: "No hay capítulos en este vídeo.",
      chapterFallback: "Capítulo {num}",
      titleInfo: "Info TMDB (I)",
      titleSettings: "Audio, subtítulos, velocidad y formato",
      titleFullscreen: "Pantalla completa (F)",
      titleMinimize: "Minimizar ventana",
      titleCloseVideo: "Cerrar vídeo y volver a la biblioteca (Esc)",
      titlePrevEp: "Episodio anterior (P)",
      titleBack10: "Retroceder 10 s (←)",
      titlePlayPause: "Reproducir / Pausa (Espacio)",
      titleFwd10: "Avanzar 10 s (→)",
      titleNextEp: "Episodio siguiente (N)",
      titleMute: "Silenciar (M)",
      titleVolume: "Volumen",
      titleSpeed: "Velocidad de reproducción",
      titleMoreEpisodes: "Más episodios (E)",
      titleCloseDrawer: "Cerrar (Esc)",
      moreEpisodes: "Más episodios",
      epPlaceholder: "EP",
      playingNow: "En curso",
      offline: "Sin conexión",
      tmdbInfoTitle: "Info TMDB",
      noTmdbInfo: "No hay ficha TMDB asociada a este vídeo.",
      directorLabel: "Dirección:",
      castLabel: "Reparto:",
      subtitlesTitle: "Subtítulos",
      subtitlesOff: "Desactivados",
      trackFallback: "Pista {id}",
      subExternal: "Externo",
      btnLoadSubFile: "+ Cargar archivo de subtítulos (.srt, .ass, .vtt)",
      playerSettingsTitle: "Ajustes del reproductor",
      audioTrackSec: "Pista de audio",
      audioTrackFallback: "Pista de audio {id}",
      audioDefaultOnly: "Pista de audio única predeterminada",
      subtitlesCountSec: "Subtítulos ({count})",
      btnChooseOrLoadSubs: "Elegir o cargar subtítulos",
      speedSec: "Velocidad de reproducción",
      aspectSec: "Formato y encuadre",
      aspectFit: "Ajustar",
      aspectFillZoom: "Rellenar (Zoom)",
      aspectFill: "Rellenar",
      aspectStretch: "Estirar",
      shortcutsSec: "Atajos de teclado",
      shortcutsHtml: "<strong>Espacio</strong> Pausa • <strong>← / →</strong> ±10 s • <strong>↑ / ↓</strong> Volumen • <strong>F</strong> Pantalla completa • <strong>C</strong> Subtítulos • <strong>H</strong> Capítulos • <strong>E</strong> Episodios • <strong>M</strong> Silencio • <strong>Esc</strong> Cerrar",
      hudSpeed: "Velocidad {sp}×",
      hudVolume: "Volumen {vol} %",
      hudSeekNeg: "{sec} s",
      hudSeekPos: "+{sec} s",
      hudUnmuted: "Sonido activado",
      hudMuted: "Silenciado",
      hudSubsHidden: "Subtítulos ocultos",
      hudSubsShown: "Subtítulos visibles",
      skipIntro: "Saltar intro",
      upNextEpisode: "Siguiente episodio",
      subDelaySec: "Sincronización de subtítulos",
      subDelayReset: "Restablecer a 0 ms",
      hudSubDelay: "Retraso ST: {val}",
      autoPlayNextSec: "Reproducción automática (series)",
      autoPlayNextOn: "Activada",
      autoPlayNextOff: "Desactivada",
      hudSkipIntro: "Intro omitida",
      dismissTitle: "Ocultar",
      titleShortcuts: "Atajos de teclado (?)",
      subSizeSec: "Tamaño de subtítulos",
      subSizeSmall: "Pequeño",
      subSizeNormal: "Normal",
      subSizeLarge: "Grande",
      subSizeXLarge: "Muy grande",
      hudSubSize: "Subtítulos: {size}",
      scPlayPause: "Reproducir / Pausa",
      scSeek: "Retroceder / Avanzar (Shift = ±30 s)",
      scHold2x: "Mantener clic izquierdo",
      scHold2xDesc: "Velocidad 2× temporal",
      scVolume: "Volumen (o rueda)",
      scFullscreen: "Pantalla completa (o doble clic)",
      scSubtitles: "Mostrar / Ocultar subtítulos",
      scMute: "Silenciar",
      scChapters: "Abrir capítulos",
      scEpisodes: "Abrir lista de episodios",
      scPrevNext: "Episodio anterior / siguiente",
      scInfo: "Info TMDB",
      scClose: "Cerrar panel / Salir",
    },
    pt: {
      errorTitle: "Erro de reprodução",
      errorFallback: "Erro de reprodução.",
      btnBackLibrary: "Voltar à biblioteca",
      nextEpDefault: "Próximo episódio em 5 s",
      nextEpIn: "Próximo episódio em {sec} s",
      btnWatchNow: "Assistir agora",
      btnCancel: "Cancelar",
      titleBack: "Voltar à biblioteca (Esc)",
      titleDragZone: "Arraste para mover • Clique duplo para tela cheia",
      titleSubtitles: "Legendas (C)",
      titleChapters: "Capítulos (H)",
      chaptersTitle: "Capítulos",
      noChapters: "Nenhum capítulo neste vídeo.",
      chapterFallback: "Capítulo {num}",
      titleInfo: "Info TMDB (I)",
      titleSettings: "Áudio, legendas, velocidade e formato",
      titleFullscreen: "Tela cheia (F)",
      titleMinimize: "Minimizar janela",
      titleCloseVideo: "Fechar vídeo e voltar à biblioteca (Esc)",
      titlePrevEp: "Episódio anterior (P)",
      titleBack10: "Voltar 10 s (←)",
      titlePlayPause: "Reproduzir / Pausar (Espaço)",
      titleFwd10: "Avançar 10 s (→)",
      titleNextEp: "Próximo episódio (N)",
      titleMute: "Mudo (M)",
      titleVolume: "Volume",
      titleSpeed: "Velocidade de reprodução",
      titleMoreEpisodes: "Mais episódios (E)",
      titleCloseDrawer: "Fechar (Esc)",
      moreEpisodes: "Mais episódios",
      epPlaceholder: "EP",
      playingNow: "Reproduzindo",
      offline: "Offline",
      tmdbInfoTitle: "Info TMDB",
      noTmdbInfo: "Nenhuma ficha TMDB associada a este vídeo.",
      directorLabel: "Direção:",
      castLabel: "Elenco:",
      subtitlesTitle: "Legendas",
      subtitlesOff: "Desativadas",
      trackFallback: "Faixa {id}",
      subExternal: "Externo",
      btnLoadSubFile: "+ Carregar arquivo de legenda (.srt, .ass, .vtt)",
      playerSettingsTitle: "Configurações do player",
      audioTrackSec: "Faixa de áudio",
      audioTrackFallback: "Faixa de áudio {id}",
      audioDefaultOnly: "Faixa de áudio única padrão",
      subtitlesCountSec: "Legendas ({count})",
      btnChooseOrLoadSubs: "Escolher ou carregar legendas",
      speedSec: "Velocidade de reprodução",
      aspectSec: "Formato e enquadramento",
      aspectFit: "Ajustar",
      aspectFillZoom: "Preencher (Zoom)",
      aspectFill: "Preencher",
      aspectStretch: "Esticar",
      shortcutsSec: "Atalhos de teclado",
      shortcutsHtml: "<strong>Espaço</strong> Pausa • <strong>← / →</strong> ±10 s • <strong>↑ / ↓</strong> Volume • <strong>F</strong> Tela cheia • <strong>C</strong> Legendas • <strong>H</strong> Capítulos • <strong>E</strong> Episódios • <strong>M</strong> Mudo • <strong>Esc</strong> Fechar",
      hudSpeed: "Velocidade {sp}×",
      hudVolume: "Volume {vol}%",
      hudSeekNeg: "{sec}s",
      hudSeekPos: "+{sec}s",
      hudUnmuted: "Som ativado",
      hudMuted: "Mudo",
      hudSubsHidden: "Legendas ocultas",
      hudSubsShown: "Legendas exibidas",
      skipIntro: "Pular abertura",
      upNextEpisode: "Próximo episódio",
      subDelaySec: "Sincronização de legendas",
      subDelayReset: "Redefinir para 0 ms",
      hudSubDelay: "Atraso leg.: {val}",
      autoPlayNextSec: "Reprodução automática (séries)",
      autoPlayNextOn: "Ativada",
      autoPlayNextOff: "Desativada",
      hudSkipIntro: "Abertura pulada",
      dismissTitle: "Ocultar",
      titleShortcuts: "Atalhos de teclado (?)",
      subSizeSec: "Tamanho das legendas",
      subSizeSmall: "Pequeno",
      subSizeNormal: "Normal",
      subSizeLarge: "Grande",
      subSizeXLarge: "Muito grande",
      hudSubSize: "Legendas: {size}",
      scPlayPause: "Reproduzir / Pausar",
      scSeek: "Voltar / Avançar (Shift = ±30 s)",
      scHold2x: "Segurar clique esquerdo",
      scHold2xDesc: "Velocidade 2× temporária",
      scVolume: "Volume (ou roda do mouse)",
      scFullscreen: "Tela cheia (ou clique duplo)",
      scSubtitles: "Mostrar / Ocultar legendas",
      scMute: "Mudo",
      scChapters: "Abrir capítulos",
      scEpisodes: "Abrir lista de episódios",
      scPrevNext: "Episódio anterior / próximo",
      scInfo: "Info TMDB",
      scClose: "Fechar painel / Sair",
    },
    de: {
      errorTitle: "Wiedergabefehler",
      errorFallback: "Wiedergabefehler.",
      btnBackLibrary: "Zurück zur Bibliothek",
      nextEpDefault: "Nächste Episode in 5 s",
      nextEpIn: "Nächste Episode in {sec} s",
      btnWatchNow: "Jetzt ansehen",
      btnCancel: "Abbrechen",
      titleBack: "Zurück zur Bibliothek (Esc)",
      titleDragZone: "Ziehen zum Verschieben • Doppelklick für Vollbild",
      titleSubtitles: "Untertitel (C)",
      titleChapters: "Kapitel (H)",
      chaptersTitle: "Kapitel",
      noChapters: "Keine Kapitel in diesem Video.",
      chapterFallback: "Kapitel {num}",
      titleInfo: "TMDB-Infos (I)",
      titleSettings: "Audio, Untertitel, Geschwindigkeit & Format",
      titleFullscreen: "Vollbild (F)",
      titleMinimize: "Fenster minimieren",
      titleCloseVideo: "Video schließen und zur Bibliothek zurückkehren (Esc)",
      titlePrevEp: "Vorherige Episode (P)",
      titleBack10: "10 s zurück (←)",
      titlePlayPause: "Wiedergabe / Pause (Leertaste)",
      titleFwd10: "10 s vor (→)",
      titleNextEp: "Nächste Episode (N)",
      titleMute: "Stumm (M)",
      titleVolume: "Lautstärke",
      titleSpeed: "Wiedergabegeschwindigkeit",
      titleMoreEpisodes: "Weitere Episoden (E)",
      titleCloseDrawer: "Schließen (Esc)",
      moreEpisodes: "Weitere Episoden",
      epPlaceholder: "EP",
      playingNow: "Läuft",
      offline: "Offline",
      tmdbInfoTitle: "TMDB-Infos",
      noTmdbInfo: "Kein TMDB-Eintrag für dieses Video vorhanden.",
      directorLabel: "Regie:",
      castLabel: "Besetzung:",
      subtitlesTitle: "Untertitel",
      subtitlesOff: "Aus",
      trackFallback: "Spur {id}",
      subExternal: "Extern",
      btnLoadSubFile: "+ Untertiteldatei laden (.srt, .ass, .vtt)",
      playerSettingsTitle: "Player-Einstellungen",
      audioTrackSec: "Audiospur",
      audioTrackFallback: "Audiospur {id}",
      audioDefaultOnly: "Einzelne Standard-Audiospur",
      subtitlesCountSec: "Untertitel ({count})",
      btnChooseOrLoadSubs: "Untertitel wählen oder laden",
      speedSec: "Wiedergabegeschwindigkeit",
      aspectSec: "Format & Zuschnitt",
      aspectFit: "Anpassen",
      aspectFillZoom: "Ausfüllen (Zoom)",
      aspectFill: "Ausfüllen",
      aspectStretch: "Strecken",
      shortcutsSec: "Tastenkürzel",
      shortcutsHtml: "<strong>Leertaste</strong> Pause • <strong>← / →</strong> ±10 s • <strong>↑ / ↓</strong> Lautstärke • <strong>F</strong> Vollbild • <strong>C</strong> Untertitel • <strong>H</strong> Kapitel • <strong>E</strong> Episoden • <strong>M</strong> Stumm • <strong>Esc</strong> Schließen",
      hudSpeed: "Tempo {sp}×",
      hudVolume: "Lautstärke {vol} %",
      hudSeekNeg: "{sec} s",
      hudSeekPos: "+{sec} s",
      hudUnmuted: "Ton an",
      hudMuted: "Stumm",
      hudSubsHidden: "Untertitel ausgeblendet",
      hudSubsShown: "Untertitel eingeblendet",
      skipIntro: "Intro überspringen",
      upNextEpisode: "Nächste Episode",
      subDelaySec: "Untertitel-Sync",
      subDelayReset: "Auf 0 ms zurücksetzen",
      hudSubDelay: "UT-Versatz: {val}",
      autoPlayNextSec: "Auto-Wiedergabe nächste Episode",
      autoPlayNextOn: "An",
      autoPlayNextOff: "Aus",
      hudSkipIntro: "Intro übersprungen",
      dismissTitle: "Ausblenden",
      titleShortcuts: "Tastenkürzel (?)",
      subSizeSec: "Untertitelgröße",
      subSizeSmall: "Klein",
      subSizeNormal: "Normal",
      subSizeLarge: "Groß",
      subSizeXLarge: "Sehr groß",
      hudSubSize: "Untertitel: {size}",
      scPlayPause: "Wiedergabe / Pause",
      scSeek: "Zurück / Vor (Shift = ±30 s)",
      scHold2x: "Linksklick halten",
      scHold2xDesc: "Temporäres 2×-Tempo",
      scVolume: "Lautstärke (oder Mausrad)",
      scFullscreen: "Vollbild (oder Doppelklick)",
      scSubtitles: "Untertitel ein-/ausblenden",
      scMute: "Stumm",
      scChapters: "Kapitel öffnen",
      scEpisodes: "Episodenliste öffnen",
      scPrevNext: "Vorherige / Nächste Episode",
      scInfo: "TMDB-Infos",
      scClose: "Panel schließen / Beenden",
    },
    it: {
      errorTitle: "Errore di riproduzione",
      errorFallback: "Errore di riproduzione.",
      btnBackLibrary: "Torna alla libreria",
      nextEpDefault: "Prossimo episodio tra 5 s",
      nextEpIn: "Prossimo episodio tra {sec} s",
      btnWatchNow: "Guarda ora",
      btnCancel: "Annulla",
      titleBack: "Torna alla libreria (Esc)",
      titleDragZone: "Trascina per spostare • Doppio clic per schermo intero",
      titleSubtitles: "Sottotitoli (C)",
      titleChapters: "Capitoli (H)",
      chaptersTitle: "Capitoli",
      noChapters: "Nessun capitolo in questo video.",
      chapterFallback: "Capitolo {num}",
      titleInfo: "Info TMDB (I)",
      titleSettings: "Audio, sottotitoli, velocità e formato",
      titleFullscreen: "Schermo intero (F)",
      titleMinimize: "Riduci finestra",
      titleCloseVideo: "Chiudi video e torna alla libreria (Esc)",
      titlePrevEp: "Episodio precedente (P)",
      titleBack10: "Indietro 10 s (←)",
      titlePlayPause: "Riproduci / Pausa (Spazio)",
      titleFwd10: "Avanti 10 s (→)",
      titleNextEp: "Episodio successivo (N)",
      titleMute: "Muto (M)",
      titleVolume: "Volume",
      titleSpeed: "Velocità di riproduzione",
      titleMoreEpisodes: "Altri episodi (E)",
      titleCloseDrawer: "Chiudi (Esc)",
      moreEpisodes: "Altri episodi",
      epPlaceholder: "EP",
      playingNow: "In corso",
      offline: "Offline",
      tmdbInfoTitle: "Info TMDB",
      noTmdbInfo: "Nessuna scheda TMDB associata a questo video.",
      directorLabel: "Regia:",
      castLabel: "Cast:",
      subtitlesTitle: "Sottotitoli",
      subtitlesOff: "Disattivati",
      trackFallback: "Traccia {id}",
      subExternal: "Esterno",
      btnLoadSubFile: "+ Carica file sottotitoli (.srt, .ass, .vtt)",
      playerSettingsTitle: "Impostazioni lettore",
      audioTrackSec: "Traccia audio",
      audioTrackFallback: "Traccia audio {id}",
      audioDefaultOnly: "Singola traccia audio predefinita",
      subtitlesCountSec: "Sottotitoli ({count})",
      btnChooseOrLoadSubs: "Scegli o carica sottotitoli",
      speedSec: "Velocità di riproduzione",
      aspectSec: "Formato e ritaglio",
      aspectFit: "Adatta",
      aspectFillZoom: "Riempi (Zoom)",
      aspectFill: "Riempi",
      aspectStretch: "Estendi",
      shortcutsSec: "Scorciatoie da tastiera",
      shortcutsHtml: "<strong>Spazio</strong> Pausa • <strong>← / →</strong> ±10 s • <strong>↑ / ↓</strong> Volume • <strong>F</strong> Schermo intero • <strong>C</strong> Sottotitoli • <strong>H</strong> Capitoli • <strong>E</strong> Episodi • <strong>M</strong> Muto • <strong>Esc</strong> Chiudi",
      hudSpeed: "Velocità {sp}×",
      hudVolume: "Volume {vol}%",
      hudSeekNeg: "{sec} s",
      hudSeekPos: "+{sec} s",
      hudUnmuted: "Audio attivo",
      hudMuted: "Muto",
      hudSubsHidden: "Sottotitoli nascosti",
      hudSubsShown: "Sottotitoli mostrati",
      skipIntro: "Salta intro",
      upNextEpisode: "Prossimo episodio",
      subDelaySec: "Sincronizzazione sottotitoli",
      subDelayReset: "Ripristina a 0 ms",
      hudSubDelay: "Ritardo ST: {val}",
      autoPlayNextSec: "Riproduzione automatica episodio",
      autoPlayNextOn: "Attiva",
      autoPlayNextOff: "Disattiva",
      hudSkipIntro: "Intro saltata",
      dismissTitle: "Nascondi",
      titleShortcuts: "Scorciatoie da tastiera (?)",
      subSizeSec: "Dimensione sottotitoli",
      subSizeSmall: "Piccolo",
      subSizeNormal: "Normale",
      subSizeLarge: "Grande",
      subSizeXLarge: "Molto grande",
      hudSubSize: "Sottotitoli: {size}",
      scPlayPause: "Riproduci / Pausa",
      scSeek: "Indietro / Avanti (Shift = ±30 s)",
      scHold2x: "Tieni premuto clic sinistro",
      scHold2xDesc: "Velocità 2× temporanea",
      scVolume: "Volume (o rotellina)",
      scFullscreen: "Schermo intero (o doppio clic)",
      scSubtitles: "Mostra / Nascondi sottotitoli",
      scMute: "Muto",
      scChapters: "Apri capitoli",
      scEpisodes: "Apri lista episodi",
      scPrevNext: "Episodio precedente / successivo",
      scInfo: "Info TMDB",
      scClose: "Chiudi pannello / Esci",
    },
  };

  function tr(key, vars = null) {
    const dict = I18N[currentLang] || I18N.en;
    let out = dict[key] ?? I18N.en[key] ?? I18N.fr[key] ?? key;
    if (vars) {
      for (const [k, v] of Object.entries(vars)) {
        out = out.replaceAll(`{${k}}`, String(v));
      }
    }
    return out;
  }

  function applyStaticI18n() {
    document.documentElement.lang = currentLang;
    document.querySelectorAll("[data-i18n]").forEach((el) => {
      el.textContent = tr(el.dataset.i18n);
    });
    document.querySelectorAll("[data-i18n-title]").forEach((el) => {
      el.title = tr(el.dataset.i18nTitle);
    });
  }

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

  const ISO3_TO_ISO2 = {
    fre: "fr", fra: "fr", eng: "en", jpn: "ja", spa: "es", deu: "de", ger: "de",
    ita: "it", por: "pt", kor: "ko", zho: "zh", chi: "zh", rus: "ru", ara: "ar",
    nld: "nl", dut: "nl", pol: "pl", tur: "tr",
  };
  const UND_LABELS = {
    fr: "Inconnu", en: "Unknown", es: "Desconocido", pt: "Desconhecido", de: "Unbekannt", it: "Sconosciuto",
  };
  let cachedDisplayNamesLang = "";
  let cachedDisplayNames = null;

  function formatLangLabel(code) {
    const c = (code || "").trim().toLowerCase();
    if (!c) return "";
    if (c === "und") return UND_LABELS[currentLang] || UND_LABELS.en;
    const base = c.split(/[-_]/)[0];
    const iso = ISO3_TO_ISO2[base] || (base.length === 2 ? base : null);
    if (iso && typeof Intl !== "undefined" && typeof Intl.DisplayNames === "function") {
      try {
        if (cachedDisplayNamesLang !== currentLang) {
          cachedDisplayNames = new Intl.DisplayNames([currentLang], { type: "language" });
          cachedDisplayNamesLang = currentLang;
        }
        const label = cachedDisplayNames.of(iso);
        if (label) return label.charAt(0).toUpperCase() + label.slice(1);
      } catch (_) {}
    }
    return code.toUpperCase();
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
      subDelaySecs: 0,
      subScale: 1,
      markers: { intro: null, outro: null },
      chapters: [],
      audioTracks: [],
      subtitleTracks: [],
      activeAudioId: null,
      activeSubId: null,
      error: null,
    },
    autoPlayNextEpisode: true,
    uiError: null,
    uiErrorTimer: null,
    introDismissed: false,
    upNextDismissed: false,
    fullscreen: false,
    drawerMode: null, // null | "episodes" | "chapters" | "info" | "settings" | "subtitles"
    selectedSeason: null,
    draggingSeek: false,
    dragSecs: 0,
    controlsHidden: false,
    hideTimer: null,
    lastMouseX: -1,
    lastMouseY: -1,
    hudTimer: null,
    clickTimer: null,
    nextCountdownTimer: null,
    nextCountdownRemaining: 0,
    hold2xTimer: null,
    hold2xActive: false,
    suppressNextClick: false,
    savedSpeedBeforeHold: 1,
    lastDrawerKey: "",
    lastChaptersKey: "",
    lastPlayIconKey: "",
    lastVolIconKey: "",
    lastFsIconKey: "",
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

  function clearHideTimer() {
    if (pState.hideTimer != null) {
      clearTimeout(pState.hideTimer);
      pState.hideTimer = null;
    }
  }

  function showControls(autoHide = true) {
    pState.controlsHidden = false;
    $("stage").classList.remove("controls-hidden", "cursor-hidden");
    clearHideTimer();
    if (
      autoHide &&
      !pState.mpv.paused &&
      !pState.drawerMode &&
      !pState.draggingSeek &&
      !pState.nextCountdownTimer
    ) {
      pState.hideTimer = setTimeout(() => {
        pState.hideTimer = null;
        if (
          !pState.mpv.paused &&
          !pState.drawerMode &&
          !pState.draggingSeek &&
          !pState.nextCountdownTimer
        ) {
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
    if (!pState.mpv.paused && !pState.controlsHidden && pState.hideTimer == null) {
      showControls(true);
    }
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

  function formatSubDelay(secs) {
    const ms = Math.round((Number(secs) || 0) * 1000);
    if (ms === 0) return "0 ms";
    const sign = ms > 0 ? "+" : "";
    if (Math.abs(ms) >= 1000 && Math.abs(ms) % 100 === 0) {
      return `${sign}${(ms / 1000).toFixed(1)} s`;
    }
    return `${sign}${ms} ms`;
  }

  function updateSmartOverlays() {
    const s = pState.mpv;
    const pos = s.positionSecs || 0;
    const dur = s.durationSecs || 0;

    // 1. Skip Intro pill (MKV/MP4 chapter markers)
    const intro = s.markers?.intro || null;
    const showIntro = Boolean(
      !pState.introDismissed &&
      !s.eof &&
      !s.error &&
      intro &&
      Number.isFinite(intro.startSecs) &&
      Number.isFinite(intro.endSecs) &&
      pos >= intro.startSecs &&
      pos < intro.endSecs - 0.5
    );
    $("skipIntroWrap").classList.toggle("show", showIntro);

    // 2. Discreet Next Episode pill (series only, Outro chapter or last 30s fallback, never cuts early)
    const isSeries = Boolean(pState.media?.isSeries);
    const { next } = findPlaylistNeighbors();
    const outro = s.markers?.outro || null;
    const inOutro = Boolean(
      outro &&
      Number.isFinite(outro.startSecs) &&
      Number.isFinite(outro.endSecs) &&
      pos >= outro.startSecs &&
      pos <= outro.endSecs
    );
    const inFallback = Boolean(!outro && dur >= 120 && pos >= dur - 30 && pos < dur - 0.5);
    const showUpNext = Boolean(
      isSeries &&
      next &&
      !pState.upNextDismissed &&
      !s.eof &&
      !s.error &&
      !pState.nextCountdownTimer &&
      (inOutro || inFallback)
    );
    if (showUpNext && next) {
      $("btnUpNext").textContent = `▶ ${tr("upNextEpisode")}${next.code ? ` (${next.code})` : ""}`;
    }
    $("upNextWrap").classList.toggle("show", showUpNext);
  }

  function startNextEpisodeCountdown() {
    if (!pState.media?.isSeries || !pState.autoPlayNextEpisode) return;
    const { next } = findPlaylistNeighbors();
    if (!next) return;
    cancelNextCountdown();
    pState.nextCountdownRemaining = 5;
    $("nextEpTitle").textContent = `${next.code ? next.code + " — " : ""}${next.title}`;
    $("nextEpCountdown").textContent = tr("nextEpIn", { sec: pState.nextCountdownRemaining });
    $("nextEpToast").classList.add("show");
    showControls(false);

    pState.nextCountdownTimer = setInterval(() => {
      pState.nextCountdownRemaining -= 1;
      if (pState.nextCountdownRemaining <= 0) {
        cancelNextCountdown();
        ipc("switch_item", { id: next.id });
      } else {
        $("nextEpCountdown").textContent = tr("nextEpIn", { sec: pState.nextCountdownRemaining });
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

  function findActiveChapterIndex(secs) {
    const chapters = pState.mpv.chapters || [];
    if (!chapters.length) return -1;
    let activeIdx = 0;
    for (let i = 0; i < chapters.length; i++) {
      if (secs + 0.25 >= chapters[i].timeSecs) activeIdx = i;
      else break;
    }
    return activeIdx;
  }

  function chapterDisplayName(ch, idx) {
    const raw = (ch?.title || "").trim();
    return raw || tr("chapterFallback", { num: idx + 1 });
  }

  function renderChapterTicks() {
    const chapters = pState.mpv.chapters || [];
    const dur = pState.mpv.durationSecs || 0;
    const key = dur > 1 && chapters.length > 1
      ? `${Math.round(dur)}|${chapters.map((c) => Math.round(c.timeSecs)).join(",")}`
      : "none";
    if (key === pState.lastChaptersKey) return;
    pState.lastChaptersKey = key;

    const wrap = $("chapterTicks");
    if (!wrap) return;
    if (key === "none") {
      wrap.innerHTML = "";
      return;
    }
    const ticks = [];
    for (let i = 1; i < chapters.length; i++) {
      const pct = (chapters[i].timeSecs / dur) * 100;
      if (pct > 0.5 && pct < 99.5) {
        ticks.push(`<div class="chapter-tick" style="left:${pct.toFixed(2)}%"></div>`);
      }
    }
    wrap.innerHTML = ticks.join("");
  }

  function updatePlaybackChrome() {
    const s = pState.mpv;
    // Play/Pause icon (cached to avoid 220ms SVG DOM thrashing)
    const playIconKey = s.paused || s.eof ? "play" : "pause";
    if (playIconKey !== pState.lastPlayIconKey) {
      pState.lastPlayIconKey = playIconKey;
      $("playPauseIcon").innerHTML = playIconKey === "play"
        ? '<path d="M8 5v14l11-7z"/>'
        : '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>';
    }

    // Spinner
    $("spinner").classList.toggle("show", Boolean(s.buffering && !s.paused && !s.error));

    // Error banner (separate uiError field prevents 220ms state ticks from erasing switch errors, PLY-02)
    const activeErr = pState.uiError || s.error;
    if (activeErr) {
      $("errorText").textContent = activeErr;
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

    // Chapters button & seekbar ticks
    const hasChapters = (s.chapters?.length || 0) > 0;
    $("btnChapters").classList.toggle("hidden", !hasChapters);
    renderChapterTicks();

    // Volume & mute (cached icon)
    const vol = Math.round(s.volume ?? 100);
    if (document.activeElement !== $("volSlider")) {
      $("volSlider").value = String(vol);
    }
    const volIconKey = s.muted || vol === 0 ? "mute" : vol < 50 ? "low" : "high";
    if (volIconKey !== pState.lastVolIconKey) {
      pState.lastVolIconKey = volIconKey;
      $("volIcon").innerHTML = volIconKey === "mute"
        ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/>'
        : volIconKey === "low"
        ? '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/>'
        : '<polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/>';
    }

    // Speed chip
    const sp = Number(s.speed || 1);
    $("btnSpeedChip").textContent = `${sp % 1 === 0 ? sp.toFixed(0) : sp.toFixed(2).replace(/0$/, "")}×`;
    $("btnSpeedChip").classList.toggle("active", Math.abs(sp - 1) > 0.01);

    // Subtitles active highlight
    const subOn = Boolean(s.subVisible && s.activeSubId != null);
    $("btnSubtitles").classList.toggle("active", subOn || pState.drawerMode === "subtitles");

    // Fullscreen icon + minimize visibility (cached)
    $("btnMinimize").classList.toggle("hidden", pState.fullscreen);
    const fsIconKey = pState.fullscreen ? "exit" : "enter";
    if (fsIconKey !== pState.lastFsIconKey) {
      pState.lastFsIconKey = fsIconKey;
      $("fsIcon").innerHTML = fsIconKey === "exit"
        ? '<path d="M8 3v3a2 2 0 0 1-2 2H3"/><path d="M21 8h-3a2 2 0 0 1-2-2V3"/><path d="M3 16h3a2 2 0 0 1 2 2v3"/><path d="M16 21v-3a2 2 0 0 1 2-2h3"/>'
        : '<path d="M8 3H5a2 2 0 0 0-2 2v3"/><path d="M21 8V5a2 2 0 0 0-2-2h-3"/><path d="M3 16v3a2 2 0 0 0 2 2h3"/><path d="M16 21h3a2 2 0 0 0 2-2v-3"/>';
    }

    if (s.paused) {
      showControls(false);
    } else if (
      !pState.controlsHidden &&
      pState.hideTimer == null &&
      !pState.drawerMode &&
      !pState.draggingSeek &&
      !pState.nextCountdownTimer
    ) {
      showControls(true);
    }

    updateSmartOverlays();

    if (pState.drawerMode === "settings" || pState.drawerMode === "subtitles" || pState.drawerMode === "chapters") {
      renderDrawer(false);
    }
  }

  function openDrawer(mode) {
    if (pState.drawerMode === mode) {
      closeDrawer();
      return;
    }
    pState.drawerMode = mode;
    pState.lastDrawerKey = "";
    if (mode === "episodes" && pState.selectedSeason == null) {
      const cur = (pState.media?.playlist || []).find((e) => e.id === pState.media?.id);
      pState.selectedSeason = cur?.seasonNumber ?? null;
    }
    $("btnMoreEpisodes").classList.toggle("active", mode === "episodes");
    $("btnChapters").classList.toggle("active", mode === "chapters");
    $("btnInfo").classList.toggle("active", mode === "info");
    $("btnShortcuts").classList.toggle("active", mode === "shortcuts");
    $("btnSettings").classList.toggle("active", mode === "settings");
    $("btnSubtitles").classList.toggle("active", mode === "subtitles" || Boolean(pState.mpv.subVisible && pState.mpv.activeSubId != null));
    renderDrawer(true);
    $("drawer").classList.add("open");
    showControls(false);
  }

  function closeDrawer() {
    pState.drawerMode = null;
    pState.lastDrawerKey = "";
    $("drawer").classList.remove("open");
    $("btnMoreEpisodes").classList.remove("active");
    $("btnChapters").classList.remove("active");
    $("btnInfo").classList.remove("active");
    $("btnShortcuts").classList.remove("active");
    $("btnSettings").classList.remove("active");
    $("btnSubtitles").classList.toggle("active", Boolean(pState.mpv.subVisible && pState.mpv.activeSubId != null));
    showControls(true);
  }

  function computeDrawerRenderKey(mode) {
    const s = pState.mpv;
    if (mode === "chapters") {
      const ch = s.chapters || [];
      const activeIdx = findActiveChapterIndex(s.positionSecs || 0);
      return `chapters|${currentLang}|${activeIdx}|${ch.map((c) => `${c.index}:${Math.round(c.timeSecs)}:${c.title}`).join(",")}`;
    }
    if (mode === "subtitles") {
      const subs = (s.subtitleTracks || []).map((t) => `${t.id}:${t.lang}:${t.title}:${t.external}`).join(",");
      return `subtitles|${currentLang}|${s.subVisible}|${s.activeSubId}|${Math.round((s.subDelaySecs || 0) * 1000)}|${Number(s.subScale || 1).toFixed(2)}|${subs}`;
    }
    if (mode === "settings") {
      const auds = (s.audioTracks || []).map((t) => `${t.id}:${t.lang}:${t.title}`).join(",");
      const subCnt = (s.subtitleTracks || []).length;
      return `settings|${currentLang}|${s.activeAudioId}|${subCnt}|${Number(s.speed || 1).toFixed(2)}|${s.aspectMode}|${pState.autoPlayNextEpisode}|${auds}`;
    }
    if (mode === "episodes") {
      return `episodes|${currentLang}|${pState.media?.id || ""}|${pState.selectedSeason}|${(pState.media?.playlist || []).length}`;
    }
    return `${mode}|${currentLang}|${pState.media?.id || ""}`;
  }

  function renderDrawer(force = false) {
    const mode = pState.drawerMode;
    if (!mode) return;
    // Avoid rebuilding drawer innerHTML every 220ms when state hasn't changed (`BUG-B4`)
    const key = computeDrawerRenderKey(mode);
    if (!force && key === pState.lastDrawerKey) return;
    pState.lastDrawerKey = key;

    const body = $("drawerBody");

    if (mode === "chapters") {
      $("drawerTitle").textContent = tr("chaptersTitle");
      const chapters = pState.mpv.chapters || [];
      if (!chapters.length) {
        body.innerHTML = `<div style="color:var(--muted);font-size:13px;">${escapeHtml(tr("noChapters"))}</div>`;
        return;
      }
      const activeIdx = findActiveChapterIndex(pState.mpv.positionSecs || 0);
      const rowsHtml = chapters.map((ch, idx) => {
        const active = idx === activeIdx;
        const name = chapterDisplayName(ch, idx);
        return `
          <button class="choice-btn ${active ? "active" : ""}" data-jump-chapter="${Number(ch.timeSecs || 0)}">
            <span style="min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${escapeHtml(name)}</span>
            <span class="chapter-time">${escapeHtml(formatTime(ch.timeSecs))}</span>
          </button>
        `;
      }).join("");
      body.innerHTML = `<div class="choice-list">${rowsHtml}</div>`;
      return;
    }

    if (mode === "episodes") {
      $("drawerTitle").textContent = tr("moreEpisodes");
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
          : escapeHtml(ep.code || tr("epPlaceholder"));
        const pct = ep.durationMs > 0 ? Math.min(100, Math.round((ep.positionMs / ep.durationMs) * 100)) : 0;
        const progHtml = pct > 1 ? `<div class="ep-row-prog"><div style="width:${pct}%"></div></div>` : "";
        const metaParts = [];
        if (isCurrent) metaParts.push(`<span class="playing-tag">${escapeHtml(tr("playingNow"))}</span>`);
        else if (!ep.isAvailable) metaParts.push(escapeHtml(tr("offline")));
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
      $("drawerTitle").textContent = tr("tmdbInfoTitle");
      const m = pState.media;
      const t = m?.tmdb;
      if (!t) {
        body.innerHTML = `<div style="color:var(--muted);font-size:13px;">${escapeHtml(tr("noTmdbInfo"))}</div>`;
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
        ${t.director ? `<div class="tmdb-credits"><strong>${escapeHtml(tr("directorLabel"))}</strong> ${escapeHtml(t.director)}</div>` : ""}
        ${t.cast?.length ? `<div class="tmdb-credits"><strong>${escapeHtml(tr("castLabel"))}</strong> ${escapeHtml(t.cast.join(", "))}</div>` : ""}
      `;
      return;
    }

    if (mode === "shortcuts") {
      $("drawerTitle").textContent = tr("shortcutsSec");
      const rows = [
        ["Space / K", tr("scPlayPause")],
        ["← / →  (J / L)", tr("scSeek")],
        [tr("scHold2x"), tr("scHold2xDesc")],
        ["↑ / ↓", tr("scVolume")],
        ["M", tr("scMute")],
        ["F", tr("scFullscreen")],
        ["C", tr("scSubtitles")],
        ["H", tr("scChapters")],
        ["E", tr("scEpisodes")],
        ["P / N", tr("scPrevNext")],
        ["I", tr("scInfo")],
        ["? / F1", tr("shortcutsSec")],
        ["Esc", tr("scClose")],
      ];
      body.innerHTML = `<div class="shortcut-list">${rows.map(([k, d]) => `
        <div class="shortcut-row">
          <span class="shortcut-kbd">${escapeHtml(k)}</span>
          <span class="shortcut-desc">${escapeHtml(d)}</span>
        </div>
      `).join("")}</div>`;
      return;
    }

    if (mode === "subtitles") {
      $("drawerTitle").textContent = tr("subtitlesTitle");
      const s = pState.mpv;
      const subs = s.subtitleTracks || [];
      const noneActive = !s.subVisible || s.activeSubId == null;
      const itemsHtml = [
        `<button class="choice-btn ${noneActive ? "active" : ""}" data-set-sub="none"><span>${escapeHtml(tr("subtitlesOff"))}</span>${noneActive ? "<span>✓</span>" : ""}</button>`,
        ...subs.map((trItem) => {
          const active = s.subVisible && s.activeSubId === trItem.id;
          const labelParts = [];
          const lang = formatLangLabel(trItem.lang);
          if (lang) labelParts.push(lang);
          if (trItem.title) labelParts.push(trItem.title);
          if (labelParts.length === 0) labelParts.push(tr("trackFallback", { id: trItem.id }));
          const subMeta = [trItem.codec, trItem.external ? tr("subExternal") : "MKV"].filter(Boolean).join(" • ");
          return `
            <button class="choice-btn ${active ? "active" : ""}" data-set-sub="${trItem.id}">
              <span>${escapeHtml(labelParts.join(" — "))} <span class="choice-sub">${escapeHtml(subMeta)}</span></span>
              ${active ? "<span>✓</span>" : ""}
            </button>
          `;
        }),
      ].join("");

      const delaySecs = Number(s.subDelaySecs || 0);
      const delayNonZero = Math.abs(delaySecs) > 0.005;
      const curScale = Number(s.subScale || 1);
      const scales = [
        { val: 0.75, label: tr("subSizeSmall") },
        { val: 1.0, label: tr("subSizeNormal") },
        { val: 1.25, label: tr("subSizeLarge") },
        { val: 1.5, label: tr("subSizeXLarge") },
      ];
      const scaleHtml = scales.map((opt) => {
        const active = Math.abs(curScale - opt.val) < 0.06;
        return `<button class="season-chip ${active ? "active" : ""}" data-set-sub-scale="${opt.val}">${escapeHtml(opt.label)}</button>`;
      }).join("");

      body.innerHTML = `
        <div class="sec-label">${escapeHtml(tr("subSizeSec"))}</div>
        <div class="chip-grid">${scaleHtml}</div>
        <div class="sec-label">${escapeHtml(tr("subDelaySec"))}</div>
        <div class="sub-delay-box">
          <button class="sub-delay-btn" data-sub-delay="-0.5">-0.5s</button>
          <button class="sub-delay-btn" data-sub-delay="-0.1">-0.1s</button>
          <button class="sub-delay-val ${delayNonZero ? "nonzero" : ""}" data-sub-delay-reset="1" title="${escapeHtml(tr("subDelayReset"))}">${escapeHtml(formatSubDelay(delaySecs))}</button>
          <button class="sub-delay-btn" data-sub-delay="0.1">+0.1s</button>
          <button class="sub-delay-btn" data-sub-delay="0.5">+0.5s</button>
        </div>
        <div class="choice-list">${itemsHtml}</div>
        <button class="pill-btn" data-action="pick-sub" style="margin-top:6px;">${escapeHtml(tr("btnLoadSubFile"))}</button>
      `;
      return;
    }

    if (mode === "settings") {
      $("drawerTitle").textContent = tr("playerSettingsTitle");
      const s = pState.mpv;
      const audios = s.audioTracks || [];
      const subs = s.subtitleTracks || [];

      const audioHtml = audios.length
        ? audios.map((trItem) => {
            const active = s.activeAudioId === trItem.id;
            const parts = [];
            const lang = formatLangLabel(trItem.lang);
            if (lang) parts.push(lang);
            if (trItem.title) parts.push(trItem.title);
            if (!parts.length) parts.push(tr("audioTrackFallback", { id: trItem.id }));
            return `
              <button class="choice-btn ${active ? "active" : ""}" data-set-audio="${trItem.id}">
                <span>${escapeHtml(parts.join(" — "))} <span class="choice-sub">${escapeHtml(trItem.codec)}</span></span>
                ${active ? "<span>✓</span>" : ""}
              </button>
            `;
          }).join("")
        : `<div style="font-size:12px;color:var(--muted);">${escapeHtml(tr("audioDefaultOnly"))}</div>`;

      const speeds = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];
      const speedHtml = speeds.map((sp) => {
        const active = Math.abs((s.speed || 1) - sp) < 0.02;
        return `<button class="season-chip ${active ? "active" : ""}" data-set-speed="${sp}">${sp}×</button>`;
      }).join("");

      const aspects = [
        { id: "fit", label: tr("aspectFit") },
        { id: "fill", label: tr("aspectFillZoom") },
        { id: "stretch", label: tr("aspectStretch") },
      ];
      const aspectHtml = aspects.map((a) => {
        const active = (s.aspectMode || "fit") === a.id;
        return `<button class="season-chip ${active ? "active" : ""}" data-set-aspect="${a.id}">${escapeHtml(a.label)}</button>`;
      }).join("");

      const subCount = subs.length;
      const autoNextOn = Boolean(pState.autoPlayNextEpisode);
      body.innerHTML = `
        <div class="sec-label">${escapeHtml(tr("audioTrackSec"))}</div>
        <div class="choice-list">${audioHtml}</div>
        <div class="sec-label">${escapeHtml(tr("subtitlesCountSec", { count: subCount }))}</div>
        <button class="choice-btn" data-open-sub-drawer="1">
          <span>${escapeHtml(tr("btnChooseOrLoadSubs"))}</span>
          <span class="choice-sub">→</span>
        </button>
        <div class="sec-label">${escapeHtml(tr("speedSec"))}</div>
        <div class="chip-grid">${speedHtml}</div>
        <div class="sec-label">${escapeHtml(tr("aspectSec"))}</div>
        <div class="chip-grid">${aspectHtml}</div>
        <button class="choice-btn" data-toggle-auto-next="1" style="margin-top:4px;">
          <span>${escapeHtml(tr("autoPlayNextSec"))}</span>
          <span class="toggle-badge ${autoNextOn ? "on" : ""}">${escapeHtml(autoNextOn ? tr("autoPlayNextOn") : tr("autoPlayNextOff"))}</span>
        </button>
        <div class="sec-label">${escapeHtml(tr("shortcutsSec"))}</div>
        <div style="font-size:11.5px;color:var(--muted);line-height:1.55;">
          ${tr("shortcutsHtml")}
        </div>
      `;
    }
  }

  // =========================================================================
  // Event handlers
  // =========================================================================

  // Ignore stationary synthetic mousemove events fired by WebView2/Blink on DOM updates
  $("stage").addEventListener("mousemove", (e) => {
    if (e.clientX === pState.lastMouseX && e.clientY === pState.lastMouseY) return;
    pState.lastMouseX = e.clientX;
    pState.lastMouseY = e.clientY;
    showControls(true);
  });

  // Click on video surface: single click toggles play/pause (or closes drawer); double click toggles fullscreen; press-and-hold -> 2x speed!
  const surface = $("clickSurface");
  surface.addEventListener("mousedown", (e) => {
    if (e.button !== 0) return;
    pState.suppressNextClick = false;
    if (pState.drawerMode) return;
    clearTimeout(pState.hold2xTimer);
    pState.hold2xActive = false;
    pState.hold2xTimer = setTimeout(() => {
      if (!pState.mpv.paused) {
        pState.hold2xActive = true;
        pState.savedSpeedBeforeHold = pState.mpv.speed || 1;
        ipc("set_speed", { speed: 2.0 });
        showHud(tr("hudSpeed", { sp: 2 }), 0);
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
    if (releaseHold2x()) {
      // Prevent the subsequent click event from toggling pause (`BUG-B2`)
      pState.suppressNextClick = true;
    }
  });

  window.addEventListener("blur", () => {
    if (pState.draggingSeek) {
      pState.draggingSeek = false;
      $("seekWrap").classList.remove("dragging");
    }
    releaseHold2x();
    pState.suppressNextClick = false;
  });

  surface.addEventListener("click", (e) => {
    if (e.button !== 0) return;
    if (pState.suppressNextClick) {
      pState.suppressNextClick = false;
      return;
    }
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
        cancelNextCountdown();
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
    showHud(tr("hudVolume", { vol: next }));
    showControls(true);
  }, { passive: false });

  // Seekbar scrubbing with edge-clamped tooltip + chapter label
  function seekSecsFromEvent(e) {
    const rect = $("seekWrap").getBoundingClientRect();
    const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / Math.max(1, rect.width)));
    return { ratio, rect, secs: ratio * (pState.mpv.durationSecs || 0) };
  }

  function updateSeekTooltip(ratio, rect, secs) {
    const tip = $("seekTooltip");
    const chIdx = findActiveChapterIndex(secs);
    const ch = chIdx >= 0 ? (pState.mpv.chapters || [])[chIdx] : null;
    tip.textContent = ch
      ? `${formatTime(secs)} • ${chapterDisplayName(ch, chIdx)}`
      : formatTime(secs);
    const halfW = Math.min(tip.offsetWidth / 2 || 32, rect.width / 2);
    const rawX = ratio * rect.width;
    const clampedX = Math.max(halfW, Math.min(rect.width - halfW, rawX));
    tip.style.left = `${clampedX.toFixed(1)}px`;
  }

  $("seekWrap").addEventListener("mousemove", (e) => {
    const { ratio, rect, secs } = seekSecsFromEvent(e);
    updateSeekTooltip(ratio, rect, secs);
    if (pState.draggingSeek) {
      pState.dragSecs = secs;
      updatePlaybackChrome();
    }
  });

  $("seekWrap").addEventListener("mousedown", (e) => {
    if (e.button !== 0) return;
    cancelNextCountdown();
    const { ratio, rect, secs } = seekSecsFromEvent(e);
    pState.draggingSeek = true;
    pState.dragSecs = secs;
    $("seekWrap").classList.add("dragging");
    updateSeekTooltip(ratio, rect, secs);
    updatePlaybackChrome();
    showControls(false);
  });

  window.addEventListener("mousemove", (e) => {
    if (!pState.draggingSeek) return;
    const { ratio, rect, secs } = seekSecsFromEvent(e);
    pState.dragSecs = secs;
    updateSeekTooltip(ratio, rect, secs);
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
  $("btnBack10").addEventListener("click", () => { cancelNextCountdown(); ipc("seek_relative", { delta: -10 }); showHud(tr("hudSeekNeg", { sec: -10 })); showControls(true); });
  $("btnFwd10").addEventListener("click", () => { cancelNextCountdown(); ipc("seek_relative", { delta: 10 }); showHud(tr("hudSeekPos", { sec: 10 })); showControls(true); });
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
  $("btnSkipIntro").addEventListener("click", () => {
    pState.introDismissed = true;
    $("skipIntroWrap").classList.remove("show");
    ipc("skip_intro");
    showHud(tr("hudSkipIntro"));
  });
  $("btnDismissIntro").addEventListener("click", () => {
    pState.introDismissed = true;
    $("skipIntroWrap").classList.remove("show");
  });
  $("btnUpNext").addEventListener("click", () => {
    const { next } = findPlaylistNeighbors();
    pState.upNextDismissed = true;
    $("upNextWrap").classList.remove("show");
    cancelNextCountdown();
    if (next) ipc("switch_item", { id: next.id });
  });
  $("btnDismissUpNext").addEventListener("click", () => {
    pState.upNextDismissed = true;
    $("upNextWrap").classList.remove("show");
  });

  $("btnMute").addEventListener("click", () => { ipc("toggle_mute"); showControls(true); });
  $("volSlider").addEventListener("input", (e) => {
    const v = Number(e.target.value);
    ipc("set_volume", { volume: v });
    showHud(tr("hudVolume", { vol: v }));
  });
  $("volSlider").addEventListener("change", (e) => {
    e.target.blur();
  });

  $("btnSubtitles").addEventListener("click", () => openDrawer("subtitles"));
  $("btnChapters").addEventListener("click", () => openDrawer("chapters"));
  $("btnInfo").addEventListener("click", () => openDrawer("info"));
  $("btnShortcuts").addEventListener("click", () => openDrawer("shortcuts"));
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
      renderDrawer(true);
      return;
    }
    if (btn.dataset.jumpChapter != null) {
      const secs = Number(btn.dataset.jumpChapter);
      if (Number.isFinite(secs)) {
        cancelNextCountdown();
        ipc("jump_chapter", { secs });
      }
      closeDrawer();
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
    if (btn.dataset.setSubScale != null) {
      const scale = Number(btn.dataset.setSubScale);
      if (Number.isFinite(scale)) {
        pState.mpv.subScale = scale;
        ipc("set_sub_scale", { scale });
        const sizeMap = {
          0.75: tr("subSizeSmall"),
          1: tr("subSizeNormal"),
          1.25: tr("subSizeLarge"),
          1.5: tr("subSizeXLarge"),
        };
        showHud(tr("hudSubSize", { size: sizeMap[scale] || `${Math.round(scale * 100)}%` }));
        renderDrawer(true);
      }
      return;
    }
    if (btn.dataset.subDelay != null) {
      const deltaSecs = Number(btn.dataset.subDelay);
      if (Number.isFinite(deltaSecs)) {
        const nextDelay = (Number(pState.mpv.subDelaySecs) || 0) + deltaSecs;
        pState.mpv.subDelaySecs = nextDelay;
        ipc("adjust_sub_delay", { deltaSecs });
        showHud(tr("hudSubDelay", { val: formatSubDelay(nextDelay) }));
        renderDrawer();
      }
      return;
    }
    if (btn.dataset.subDelayReset) {
      pState.mpv.subDelaySecs = 0;
      ipc("reset_sub_delay");
      showHud(tr("hudSubDelay", { val: formatSubDelay(0) }));
      renderDrawer();
      return;
    }
    if (btn.dataset.toggleAutoNext) {
      const nextVal = !pState.autoPlayNextEpisode;
      pState.autoPlayNextEpisode = nextVal;
      ipc("set_auto_play_next", { enabled: nextVal });
      renderDrawer();
      return;
    }
    if (btn.dataset.openSubDrawer) {
      openDrawer("subtitles");
      return;
    }
    if (btn.dataset.setSpeed != null) {
      const sp = Number(btn.dataset.setSpeed);
      ipc("set_speed", { speed: sp });
      showHud(tr("hudSpeed", { sp }));
      return;
    }
    if (btn.dataset.setAspect) {
      ipc("set_aspect_mode", { mode: btn.dataset.setAspect });
      const labels = { fit: tr("aspectFit"), fill: tr("aspectFill"), stretch: tr("aspectStretch") };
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
      if (e.repeat) return;
      cancelNextCountdown();
      ipc("toggle_pause");
      showControls(true);
      return;
    }
    if (key === "ArrowLeft" || key === "j" || key === "J") {
      e.preventDefault();
      cancelNextCountdown();
      const d = e.shiftKey ? -30 : -10;
      ipc("seek_relative", { delta: d });
      showHud(tr("hudSeekNeg", { sec: d }));
      showControls(true);
      return;
    }
    if (key === "ArrowRight" || key === "l" || key === "L") {
      e.preventDefault();
      cancelNextCountdown();
      const d = e.shiftKey ? 30 : 10;
      ipc("seek_relative", { delta: d });
      showHud(tr("hudSeekPos", { sec: d }));
      showControls(true);
      return;
    }
    if (key === "ArrowUp") {
      e.preventDefault();
      const next = Math.min(150, Math.round((pState.mpv.volume ?? 100) + 5));
      ipc("set_volume", { volume: next });
      showHud(tr("hudVolume", { vol: next }));
      showControls(true);
      return;
    }
    if (key === "ArrowDown") {
      e.preventDefault();
      const next = Math.max(0, Math.round((pState.mpv.volume ?? 100) - 5));
      ipc("set_volume", { volume: next });
      showHud(tr("hudVolume", { vol: next }));
      showControls(true);
      return;
    }
    if (key === "m" || key === "M") {
      e.preventDefault();
      if (e.repeat) return;
      ipc("toggle_mute");
      showHud(pState.mpv.muted ? tr("hudUnmuted") : tr("hudMuted"));
      showControls(true);
      return;
    }
    if (key === "f" || key === "F") {
      e.preventDefault();
      if (e.repeat) return;
      ipc("toggle_fullscreen");
      return;
    }
    if (key === "c" || key === "C") {
      e.preventDefault();
      if (e.repeat) return;
      ipc("toggle_subtitles");
      showHud(pState.mpv.subVisible ? tr("hudSubsHidden") : tr("hudSubsShown"));
      showControls(true);
      return;
    }
    if (key === "e" || key === "E") {
      if (e.repeat) return;
      if ((pState.media?.playlist?.length || 0) > 1) {
        e.preventDefault();
        openDrawer("episodes");
      }
      return;
    }
    if (key === "h" || key === "H") {
      if (e.repeat) return;
      if ((pState.mpv.chapters?.length || 0) > 0) {
        e.preventDefault();
        openDrawer("chapters");
      }
      return;
    }
    if (key === "i" || key === "I") {
      e.preventDefault();
      if (e.repeat) return;
      openDrawer("info");
      return;
    }
    if (key === "?" || key === "F1") {
      e.preventDefault();
      if (e.repeat) return;
      openDrawer("shortcuts");
      return;
    }
    if (key === "n" || key === "N") {
      if (e.repeat) return;
      const { next } = findPlaylistNeighbors();
      if (next) { e.preventDefault(); cancelNextCountdown(); ipc("switch_item", { id: next.id }); }
      return;
    }
    if (key === "p" || key === "P") {
      if (e.repeat) return;
      const { prev } = findPlaylistNeighbors();
      if (prev) { e.preventDefault(); cancelNextCountdown(); ipc("switch_item", { id: prev.id }); }
    }
  });

  // Push channel from Rust
  window.__zakievPlayerPush = (msg) => {
    if (!msg || typeof msg !== "object") return;
    if (SUPPORTED_LANGS.has(msg.lang)) {
      if (msg.lang !== currentLang) {
        currentLang = msg.lang;
        applyStaticI18n();
        updateSmartOverlays();
        if (pState.drawerMode) renderDrawer(true);
      }
    }
    switch (msg.type) {
      case "lang":
        break;
      case "auto_play_next":
        pState.autoPlayNextEpisode = Boolean(msg.enabled);
        if (pState.drawerMode === "settings") renderDrawer(true);
        break;
      case "sub_scale":
        if (Number.isFinite(Number(msg.scale))) {
          pState.mpv.subScale = Number(msg.scale);
          if (pState.drawerMode === "subtitles") renderDrawer(true);
        }
        break;
      case "media":
        cancelNextCountdown();
        clearTimeout(pState.clickTimer);
        pState.clickTimer = null;
        clearTimeout(pState.uiErrorTimer);
        pState.uiErrorTimer = null;
        pState.uiError = null;
        pState.media = msg.media || null;
        pState.autoPlayNextEpisode = msg.media?.autoPlayNextEpisode !== false;
        pState.mpv.subScale = Number.isFinite(Number(msg.media?.subtitleScale))
          ? Number(msg.media.subtitleScale)
          : 1;
        pState.introDismissed = false;
        pState.upNextDismissed = false;
        pState.selectedSeason = null;
        pState.lastDrawerKey = "";
        pState.lastChaptersKey = "";
        pState.mpv.positionSecs = 0;
        pState.mpv.durationSecs = 0;
        pState.mpv.error = null;
        pState.mpv.eof = false;
        pState.mpv.subDelaySecs = 0;
        pState.mpv.markers = { intro: null, outro: null };
        pState.mpv.chapters = [];
        updateHeaderAndPlaylistButtons();
        updatePlaybackChrome();
        updateSmartOverlays();
        renderChapterTicks();
        $("btnChapters").classList.add("hidden");
        if (pState.drawerMode) renderDrawer(true);
        showControls(true);
        break;
      case "state":
        if (msg.state) {
          const wasPaused = Boolean(pState.mpv.paused);
          pState.mpv = { ...pState.mpv, ...msg.state };
          if (msg.state.eof === false && pState.nextCountdownTimer) {
            cancelNextCountdown();
          }
          updatePlaybackChrome();
          if (wasPaused && !pState.mpv.paused) {
            showControls(true);
          }
        }
        break;
      case "fullscreen":
        pState.fullscreen = Boolean(msg.fullscreen);
        updatePlaybackChrome();
        break;
      case "eof":
        updateSmartOverlays();
        startNextEpisodeCountdown();
        break;
      case "error":
        clearTimeout(pState.uiErrorTimer);
        pState.uiError = msg.message || tr("errorFallback");
        pState.uiErrorTimer = setTimeout(() => {
          pState.uiError = null;
          pState.uiErrorTimer = null;
          updatePlaybackChrome();
        }, 8000);
        updatePlaybackChrome();
        break;
      case "reset":
        cancelNextCountdown();
        clearTimeout(pState.clickTimer);
        pState.clickTimer = null;
        clearTimeout(pState.uiErrorTimer);
        pState.uiErrorTimer = null;
        pState.uiError = null;
        closeDrawer();
        pState.media = null;
        pState.introDismissed = false;
        pState.upNextDismissed = false;
        pState.lastChaptersKey = "";
        pState.mpv.positionSecs = 0;
        pState.mpv.durationSecs = 0;
        pState.mpv.error = null;
        pState.mpv.subDelaySecs = 0;
        pState.mpv.markers = { intro: null, outro: null };
        pState.mpv.chapters = [];
        $("chapterTicks").innerHTML = "";
        $("btnChapters").classList.add("hidden");
        $("skipIntroWrap").classList.remove("show");
        $("upNextWrap").classList.remove("show");
        $("errorBanner").classList.remove("show");
        break;
    }
  };

  applyStaticI18n();
  ipc("ready");
})();

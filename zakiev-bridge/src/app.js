(() => {
  "use strict";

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
      brandSub: "Passerelle PC Windows pour Zakiev Player",
      brandHomeTitle: "Retour à l'accueil de la bibliothèque",
      btnPickFiles: "+ Fichiers",
      btnPickFolder: "+ Dossier",
      btnRescan: "Actualiser",
      btnSettings: "Paramètres",
      btnAbout: "À propos",
      updateAvailable: "Mise à jour disponible",
      updateAvailableDyn: "Mise à jour {latest} disponible (actuelle : v{current})",
      updatePatchAvailableDyn: "Correctif disponible pour v{current} (patch #{patch})",
      updateSubtitle: "Mise à jour officielle vérifiée (SHA-256) • Redémarrage automatique.",
      btnInstallUpdate: "Installer maintenant",
      btnInstallAnyway: "Installer quand même",
      updateConnectedWarnOne: "⚠ 1 appareil connecté. Installer maintenant interrompra sa connexion.",
      updateConnectedWarnMany: "⚠ {count} appareils connectés. Installer maintenant interrompra leurs connexions.",
      cfgUpdateAutoInstalling: "Mise à jour détectée — téléchargement et installation automatiques...",
      cfgSubLangLabel: "Langue des sous-titres préférée (lecteur PC)",
      cfgSubLangHint: "Choisit automatiquement la piste sous-titres correspondante à l'ouverture, sans écraser tes choix manuels.",
      subLangOff: "Désactivés",
      subLangForced: "Forcés uniquement",
      subLangFr: "Français (FR)",
      cfgAutoScanLabel: "Détection auto des nouveaux fichiers (toutes les 5 min)",
      cfgAutoScanHint: "Ajoute automatiquement les nouveaux films et épisodes de tes dossiers de bibliothèque en arrière-plan.",
      cfgWatchedFoldersLabel: "Dossiers de la bibliothèque",
      cfgWatchedFoldersHint: "Retirer un dossier enlève ses vidéos de Zakiev Bridge et arrête la détection automatique, sans rien supprimer de ton disque.",
      cfgWatchedFoldersEmpty: "Aucun dossier ajouté pour l'instant (ajoute-en via + Dossier).",
      btnRemoveFolderTitle: "Retirer ce dossier et ses vidéos du logiciel",
      btnClearLibrary: "Vider toute la bibliothèque",
      btnClearLibraryConfirm: "Cliquer à nouveau pour confirmer (fichiers disque intacts)",
      continueWatchingTitle: "Reprendre la lecture",
      continueRemaining: "Reste {time}",
      btnOpenFolder: "Ouvrir le dossier",
      btnReleasePage: "Voir sur GitHub",
      preparing: "Préparation...",
      lanStatusActive: "Serveur LAN actif — prêt pour Zakiev Player",
      lanStatusOffline: "Port LAN {port} indisponible — ferme l'autre instance et relance",
      lanHint: "Détection automatique en Wi-Fi (UDP 8766) ou saisis cette adresse dans Zakiev Player :",
      pinLabel: "Code PIN d'accès",
      pinShow: "Afficher",
      pinHide: "Masquer",
      pinToggleTitle: "Afficher ou masquer",
      pinCopy: "Copier",
      pinCopyTitle: "Copier le PIN",
      pinNew: "Nouveau",
      pinNewTitle: "Générer un nouveau PIN",
      pinCopiedToast: "Code PIN copié !",
      pinFallbackToast: "PIN : {pin}",
      statOnline: "En ligne",
      statOffline: "Hors ligne",
      clientsZero: "0 appareil connecté",
      clientsOne: "1 appareil connecté",
      clientsMany: "{count} appareils connectés",
      headerCollapse: "▲ Réduire",
      headerExpand: "▼ Déplier",
      headerCollapseTitle: "Passer en affichage réduit",
      headerExpandTitle: "Déplier le panneau de connexion",
      compactTmdbBtn: "TMDB",
      dropHintHtml: "<strong>Glisser-Déposer actif :</strong> glisse tes films, séries ou dossiers directement dans cette fenêtre. Aucun fichier n'est copié.",
      btnRefreshTmdb: "Compléter TMDB",
      searchPlaceholder: "Rechercher un film, une série, un dossier...",
      filterAll: "Tous",
      filterMovies: "Films",
      filterSeries: "Séries",
      filterOnline: "En ligne",
      filterOffline: "Hors ligne",
      filterNoTmdb: "Sans TMDB",
      sortTitle: "Trier par",
      sortTitleAz: "Titre A–Z",
      sortRecent: "Récents",
      sortRating: "Note TMDB",
      sortYear: "Année",
      footerPrefix: "Un projet",
      footerMid: "• par",
      footerAbout: "Zakiev Bridge • À propos & mentions légales",
      dropOverlayTitle: "Dépose tes films ou dossiers ici",
      dropOverlayDesc: "Importation instantanée sans copie sur le disque + métadonnées TMDB automatiques.",
      settingsTitle: "Paramètres — Zakiev Bridge",
      cfgServerNameLabel: "Nom affiché sur le réseau Wi-Fi",
      cfgPinLabel: "Nouveau code PIN (laisser vide pour conserver l'actuel)",
      cfgPinPlaceholder: "Minimum 6 caractères",
      cfgPinHint: "Stocké hashé (Argon2id) et chiffré localement via Windows DPAPI.",
      cfgSessionsLabel: "Sessions connectées (Zakiev Player)",
      cfgSessionsHint: "Révoque immédiatement tous les appareils appairés sans changer ton PIN.",
      btnRevokeSessions: "Déconnecter tous les appareils",
      cfgUiLangLabel: "Langue de l'interface",
      cfgUiLangHint: "S'applique immédiatement à Zakiev Bridge, au lecteur PC et aux fiches TMDB.",
      uiLangAuto: "Auto (langue de Windows)",
      cfgAudioLangLabel: "Langue audio préférée (lecteur PC)",
      cfgAudioLangHint: "Sélectionne automatiquement la piste préférée sur les vidéos multi-audio, sans écraser tes choix manuels.",
      audioLangAuto: "Auto (langue de Windows)",
      audioLangFrVff: "Français (VFF prioritaire)",
      audioLangFrVfq: "Français (VFQ prioritaire)",
      audioLangEn: "Anglais (EN)",
      audioLangEs: "Espagnol (ES)",
      audioLangPt: "Portugais (PT)",
      audioLangDe: "Allemand (DE)",
      audioLangIt: "Italien (IT)",
      audioLangJa: "Japonais (JA)",
      audioLangDefault: "Défaut du fichier",
      cfgAutoPlayNextLabel: "Lecture auto de l'épisode suivant (séries)",
      cfgAutoPlayNextHint: "Enchaîne automatiquement les épisodes d'une série (jamais les films).",
      cfgMinimizeToTrayLabel: "Réduire dans la barre des tâches à la fermeture",
      cfgMinimizeToTrayHint: "Garde le serveur LAN actif en arrière-plan (clic droit sur l'icône pour quitter).",
      cfgLaunchAtStartupLabel: "Lancer avec Windows",
      cfgLaunchAtStartupHint: "Démarre réduit dans la barre des tâches à l'ouverture de session.",
      cfgTmdbLabel: "Clé API TMDB personnelle (optionnelle)",
      cfgTmdbPlaceholder: "Laisser vide pour utiliser la clé officielle intégrée",
      cfgTmdbHintDefault: "Chiffrée au repos via Windows DPAPI.",
      cfgTmdbHintCustom: "Clé TMDB personnelle chiffrée active (laisser vide pour la conserver, ou saisir « - » pour revenir à la clé officielle).",
      cfgTmdbHintBuiltIn: "Clé TMDB officielle intégrée active. Chiffrée au repos via Windows DPAPI.",
      cfgTmdbHintEmpty: "Saisis ta clé API TMDB v3 personnelle (chiffrée via Windows DPAPI).",
      btnRefreshAllTmdb: "Tout ré-analyser TMDB (corriger anciennes fiches)",
      cfgUpdatesLabel: "Mises à jour GitHub (source officielle vérifiée)",
      btnCheckUpdate: "Vérifier maintenant",
      cfgUpdateHintDefault: "Zéro token requis • Vérification SHA-256 avant installation.",
      cfgUpdateChecking: "Vérification en cours sur GitHub...",
      cfgUpdateNewAvailable: "Nouvelle version {latest} disponible !",
      cfgUpdateUpToDate: "Zakiev Bridge est à jour (v{current}).",
      btnCancel: "Annuler",
      btnSave: "Enregistrer",
      btnClose: "Fermer",
      btnSearch: "Chercher",
      tmdbModalTitle: "Associer une fiche TMDB",
      tmdbModalSeriesTitle: "Corriger la série sur TMDB",
      tmdbSeriesDesc: "Appliquera la série choisie à tous les {count} épisode(s) en conservant leurs saisons et numéros d'épisode.",
      tmdbSearchPlaceholder: "Titre du film ou de la série...",
      tmdbSeasonPlaceholder: "Saison (optionnel)",
      tmdbEpisodePlaceholder: "Épisode (optionnel)",
      tmdbNoResults: "Aucun résultat.",
      typeSeries: "Série",
      typeMovie: "Film",
      aboutRepoLabel: "Dépôt officiel :",
      aboutPrivacy: "Politique de confidentialité",
      aboutLegal: "Mentions légales",
      aboutUsageTitle: "Clause d'usage",
      aboutUsageBody: "Zakiev Bridge est une passerelle locale personnelle destinée à indexer et diffuser vos propres fichiers vidéo sur votre réseau local (LAN) vers Zakiev Player. Il ne fournit, n'héberge et ne distribue aucun contenu audiovisuel.",
      aboutTmdbTitle: "Attribution TMDB",
      aboutTmdbBody: "Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.",
      aboutLicensesTitle: "Licences open-source",
      aboutLicensesHtml: "• Zakiev Bridge &amp; Zakiev Player — Licence MIT<br />• libmpv (moteur vidéo PC téléchargé à la demande) — GNU LGPL v3 (<button class=\"link-btn muted\" data-open-url=\"https://mpv.io/\">mpv.io</button>)<br />• Axum, Tokio, Tower, Reqwest, Serde — MIT / Apache-2.0<br />• Rustls &amp; WebPKI Roots — Apache-2.0 / ISC / MIT / MPL-2.0<br />• Tao &amp; Wry (WebView2) — Apache-2.0 / MIT<br />• Argon2, HMAC, SHA-2, Subtle, libloading, sevenz-rust2, Windows-Sys — MIT / Apache-2.0 / ISC",
      engineTitle: "Activer le lecteur vidéo intégré",
      engineDefaultTarget: "tes films et séries",
      engineDescHtml: "Pour lire <strong id=\"engineTargetTitle\" style=\"color:var(--text);\">tes films et séries</strong> (MKV 4K HDR, multi-audio, sous-titres internes) directement dans Zakiev Bridge, le moteur open-source <strong>libmpv (LGPL)</strong> doit être téléchargé une seule fois (~28,4 Mo).",
      engineCleanTitle: "Installation propre & vérifiée",
      engineCleanHtml: "• Vérification cryptographique <strong>SHA-256</strong> stricte avant chargement<br />• Aucune demande administrateur (UAC) et aucun fichier créé à côté du <code>.exe</code><br />• Emplacement : <code id=\"engineInstallDir\" style=\"word-break:break-all;\">%APPDATA%\\Zakiev Bridge\\engine</code>",
      btnConfirmEngine: "▶ Télécharger et regarder",
      enginePrepDownload: "Préparation du téléchargement...",
      engineInstalling: "Installation...",
      engineInstalledToast: "Moteur vidéo libmpv installé !",
      engineInstallError: "Erreur lors de l'installation du moteur vidéo.",
      updatingFallback: "Mise à jour...",
      updateErrorFallback: "Erreur lors de la mise à jour.",
      unitGb: "Go",
      unitMb: "Mo",
      watchedTitle: "Vu (≥ 95 %)",
      inProgressTitle: "En cours ({pct} %)",
      emptyLibraryTitle: "Ta bibliothèque Zakiev Bridge est vide",
      emptyLibraryDesc: "Glisse-dépose des fichiers vidéo ou dossiers ici, ou clique sur « + Fichiers » / « + Dossier ».",
      emptyFilterTitle: "Aucun média ne correspond à ce filtre",
      emptyFilterDesc: "Modifie ta recherche ou réinitialise les filtres.",
      badgeSeriesPlaceholder: "SÉRIE",
      badgeOfflineCount: "{count} hors ligne",
      seasonCountOne: "1 saison",
      seasonCountMany: "{count} saisons",
      epShort: "{count} ép.",
      watchTitle: "Regarder",
      playWatch: "▶ Regarder",
      playWatchAgain: "▶ Revoir",
      playResume: "▶ Reprendre",
      playResumeAt: "▶ Reprendre ({time})",
      playWatchCode: "▶ Regarder {code}",
      playRewatchCode: "▶ Revoir {code}",
      playResumeCodeAt: "▶ Reprendre {code} ({time})",
      navBackLibrary: "← Bibliothèque",
      navBackMosaic: "← Retour à la mosaïque",
      btnFixTmdbSeries: "Corriger fiche TMDB (toute la série)",
      btnTmdbSeriesShort: "TMDB série",
      seasonHeading: "Saison {num}",
      episodeCountOne: "1 épisode",
      episodeCountMany: "{count} épisodes",
      onlineRatio: "{online}/{total} en ligne",
      subShort: "{count} ST",
      btnRemove: "Retirer",
      noTmdbYet: "Aucune fiche TMDB associée pour le moment.",
      directorLabel: "Réalisation :",
      castLabel: "Avec :",
      fileLabel: "Fichier :",
      subtitlesCount: "{count} sous-titre(s)",
      driveOffline: "Disque hors ligne",
      btnFromStart: "Depuis le début",
      btnFixTmdb: "Corriger la fiche TMDB",
      btnRemoveCatalog: "Retirer du catalogue",
      btnMarkWatched: "Marquer vu",
      btnResetProgress: "Réinitialiser la progression",
      btnPeers: "Autres PC",
      pcAll: "Tous ({count})",
      pcThisPc: "Ce PC",
      badgePcMerged: "{count} PC · fusionné",
      peersMergedNote: "Bibliothèques fusionnées",
      peersOneOfflineNote: "{name} hors ligne",
      peersManyOfflineNote: "{count} PC hors ligne",
      peerOfflineTitle: "{name} est hors ligne",
      peerOfflineDesc: "Impossible de joindre {url} sur le réseau local. Vérifie que Zakiev Bridge est ouvert sur ce PC.",
      btnRetryConnection: "↻ Réessayer la connexion",
      btnReconnectPeer: "Reconnecter (PIN)",
      peerStreamTechHint: "Sur {name} • streaming LAN direct via libmpv",
      peersModalTitle: "Autres PC Zakiev Bridge",
      peersModalSub: "Fusionne les bibliothèques de tes autres PC Windows sur le réseau local (lecture directe LAN).",
      peersEmptyList: "Aucun autre PC enregistré. Connecte un Zakiev Bridge détecté ci-dessous ou ajoute une adresse IP.",
      peerStatusOnline: "En ligne",
      peerStatusOffline: "Hors ligne",
      peerStatusAuthReq: "PIN requis",
      peerVideoCount: "{count} vidéo(s)",
      peerSessionActive: "Session active",
      peerUnreachable: "Inaccessible",
      peerBtnRetry: "Réessayer",
      peerBtnReconnect: "Reconnecter",
      peerVisibleShown: "Affiché",
      peerVisibleHidden: "Masqué",
      peerMenuRefresh: "↻ Actualiser",
      peerMenuRename: "✎ Renommer",
      peerMenuEdit: "⚙ Modifier adresse / PIN",
      peerMenuRemove: "✕ Supprimer",
      peerDiscoveryScanning: "Recherche sur le réseau local...",
      peerDiscoveryFound: "{count} Zakiev Bridge détecté(s) sur le réseau",
      peerDiscoveryNone: "Aucun autre Zakiev Bridge détecté sur le Wi-Fi / LAN",
      peerBtnScan: "Scanner",
      peerAlreadyAdded: "Déjà connecté",
      peerBtnConnect: "+ Connecter",
      peerPinPlaceholder: "Code PIN affiché sur {name}...",
      peerBtnValidate: "Valider",
      peerGuardNoteHtml: "<strong>Sécurité anti-boucle :</strong> les vidéos des autres PC restent strictement locales à cette fenêtre (jamais relayées dans ton propre serveur LAN). Sessions chiffrées via Windows DPAPI.",
      peerBtnAddManual: "+ Ajouter un PC manuellement",
      peerManualUrlPlaceholder: "Ex. 192.168.1.42:8765",
      peerManualPinPlaceholder: "Code PIN",
      peerManualNamePlaceholder: "Nom (optionnel)",
      peerBtnAdd: "Ajouter",
      peerRenamePlaceholder: "Nouveau nom du PC...",
      peerEditPinPlaceholder: "Nouveau PIN (optionnel)",
      peerConnecting: "Connexion...",
      btnDone: "Terminer",
      cfgTmdbEnabledLabel: "Activer les affiches et infos TMDB",
      cfgTmdbEnabledHint: "Récupère automatiquement les affiches, résumés et titres d'épisodes depuis TMDB.",
      portableTipBadge: "Lancé depuis Téléchargements",
      portableTipTitle: "Bon à savoir : aucune installation nécessaire",
      portableTipBodyHtml: "Le fichier que vous venez de télécharger <strong>est directement l'application Zakiev Bridge</strong> (et non un installeur) : c'est lui que vous lancerez à chaque utilisation.",
      portableTipPathLabel: "Emplacement actuel",
      portableTipHintHtml: "<strong>Astuce :</strong> pour une utilisation plus simple (et si vous videz parfois vos Téléchargements), vous pouvez le déplacer où vous voulez, par exemple sur votre <strong>Bureau</strong> ou dans <strong>Documents</strong>.",
      portableTipOnce: "Affiché une seule fois",
      portableTipOpenFolder: "Ouvrir son dossier",
      portableTipDismiss: "C'est noté",
      netSignalWifiTitle: "Signal Wi-Fi du serveur : {detail}",
      netSignalEthTitle: "Connexion câble Ethernet ({detail})",
      netSignalEthShort: "Câble",
      netSignalOfflineTitle: "Aucun réseau local détecté",
    },
    en: {
      brandSub: "Windows PC bridge for Zakiev Player",
      brandHomeTitle: "Back to library home",
      btnPickFiles: "+ Files",
      btnPickFolder: "+ Folder",
      btnRescan: "Refresh",
      btnSettings: "Settings",
      btnAbout: "About",
      updateAvailable: "Update available",
      updateAvailableDyn: "Update {latest} available (current: v{current})",
      updatePatchAvailableDyn: "Hotfix available for v{current} (patch #{patch})",
      updateSubtitle: "Verified official update (SHA-256) • Automatic restart.",
      btnInstallUpdate: "Install now",
      btnInstallAnyway: "Install anyway",
      updateConnectedWarnOne: "⚠ 1 device connected. Installing now will interrupt its connection.",
      updateConnectedWarnMany: "⚠ {count} devices connected. Installing now will interrupt their connections.",
      cfgUpdateAutoInstalling: "Update found — downloading and installing automatically...",
      cfgSubLangLabel: "Preferred subtitle language (PC player)",
      cfgSubLangHint: "Automatically selects the matching subtitle track on open without overriding manual picks.",
      subLangOff: "Off",
      subLangForced: "Forced only",
      subLangFr: "French (FR)",
      cfgAutoScanLabel: "Auto-detect new files (every 5 min)",
      cfgAutoScanHint: "Automatically adds new movies and episodes from your library folders in the background.",
      cfgWatchedFoldersLabel: "Library folders",
      cfgWatchedFoldersHint: "Removing a folder removes its videos from Zakiev Bridge and stops automatic detection, without deleting anything from your disk.",
      cfgWatchedFoldersEmpty: "No library folders added yet (add one via + Folder).",
      btnRemoveFolderTitle: "Remove this folder and its videos from the app",
      btnClearLibrary: "Clear entire library",
      btnClearLibraryConfirm: "Click again to confirm (files on disk untouched)",
      continueWatchingTitle: "Continue watching",
      continueRemaining: "{time} left",
      btnOpenFolder: "Open folder",
      btnReleasePage: "View on GitHub",
      preparing: "Preparing...",
      lanStatusActive: "LAN server active — ready for Zakiev Player",
      lanStatusOffline: "LAN port {port} unavailable — close other instance and restart",
      lanHint: "Auto-discovered on Wi-Fi (UDP 8766) or enter this address in Zakiev Player:",
      pinLabel: "Access PIN",
      pinShow: "Show",
      pinHide: "Hide",
      pinToggleTitle: "Show or hide",
      pinCopy: "Copy",
      pinCopyTitle: "Copy PIN",
      pinNew: "New",
      pinNewTitle: "Generate a new PIN",
      pinCopiedToast: "PIN copied!",
      pinFallbackToast: "PIN: {pin}",
      statOnline: "Online",
      statOffline: "Offline",
      clientsZero: "0 connected devices",
      clientsOne: "1 connected device",
      clientsMany: "{count} connected devices",
      headerCollapse: "▲ Collapse",
      headerExpand: "▼ Expand",
      headerCollapseTitle: "Switch to compact header",
      headerExpandTitle: "Expand connection panel",
      compactTmdbBtn: "TMDB",
      dropHintHtml: "<strong>Drag &amp; Drop active:</strong> drop your movies, series, or folders right into this window. No files are copied.",
      btnRefreshTmdb: "Fetch missing TMDB",
      searchPlaceholder: "Search a movie, series, or folder...",
      filterAll: "All",
      filterMovies: "Movies",
      filterSeries: "Series",
      filterOnline: "Online",
      filterOffline: "Offline",
      filterNoTmdb: "No TMDB",
      sortTitle: "Sort by",
      sortTitleAz: "Title A–Z",
      sortRecent: "Recent",
      sortRating: "TMDB Rating",
      sortYear: "Year",
      footerPrefix: "A project by",
      footerMid: "• via",
      footerAbout: "Zakiev Bridge • About & legal notices",
      dropOverlayTitle: "Drop your movies or folders here",
      dropOverlayDesc: "Instant zero-copy import + automatic TMDB metadata.",
      settingsTitle: "Settings — Zakiev Bridge",
      cfgServerNameLabel: "Display name on Wi-Fi network",
      cfgPinLabel: "New PIN code (leave empty to keep current)",
      cfgPinPlaceholder: "At least 6 characters",
      cfgPinHint: "Stored hashed (Argon2id) and encrypted locally via Windows DPAPI.",
      cfgSessionsLabel: "Connected sessions (Zakiev Player)",
      cfgSessionsHint: "Immediately disconnects all paired devices without changing your PIN.",
      btnRevokeSessions: "Disconnect all devices",
      cfgUiLangLabel: "Interface language",
      cfgUiLangHint: "Applies immediately to Zakiev Bridge, the PC player, and TMDB metadata.",
      uiLangAuto: "Auto (Windows language)",
      cfgAudioLangLabel: "Preferred audio language (PC player)",
      cfgAudioLangHint: "Automatically selects your preferred track on multi-audio videos without overriding manual choices.",
      audioLangAuto: "Auto (Windows language)",
      audioLangFrVff: "French (VFF priority)",
      audioLangFrVfq: "French (VFQ priority)",
      audioLangEn: "English (EN)",
      audioLangEs: "Spanish (ES)",
      audioLangPt: "Portuguese (PT)",
      audioLangDe: "German (DE)",
      audioLangIt: "Italian (IT)",
      audioLangJa: "Japanese (JA)",
      audioLangDefault: "File default",
      cfgAutoPlayNextLabel: "Auto-play next episode (series)",
      cfgAutoPlayNextHint: "Automatically chains series episodes (never movies).",
      cfgMinimizeToTrayLabel: "Minimize to System Tray on close",
      cfgMinimizeToTrayHint: "Keeps the LAN server running in the background (right-click tray icon to quit).",
      cfgLaunchAtStartupLabel: "Launch with Windows",
      cfgLaunchAtStartupHint: "Starts minimized in the System Tray when you sign in.",
      cfgTmdbLabel: "Personal TMDB API key (optional)",
      cfgTmdbPlaceholder: "Leave empty to use built-in official key",
      cfgTmdbHintDefault: "Encrypted at rest via Windows DPAPI.",
      cfgTmdbHintCustom: "Encrypted personal TMDB key active (leave empty to keep it, or enter \"-\" to revert to the official key).",
      cfgTmdbHintBuiltIn: "Built-in official TMDB key active. Encrypted at rest via Windows DPAPI.",
      cfgTmdbHintEmpty: "Enter your personal TMDB v3 API key (encrypted via Windows DPAPI).",
      btnRefreshAllTmdb: "Re-scan all TMDB metadata (fix old entries)",
      cfgUpdatesLabel: "GitHub Updates (verified official source)",
      btnCheckUpdate: "Check now",
      cfgUpdateHintDefault: "No token required • SHA-256 verified before install.",
      cfgUpdateChecking: "Checking GitHub for updates...",
      cfgUpdateNewAvailable: "New version {latest} available!",
      cfgUpdateUpToDate: "Zakiev Bridge is up to date (v{current}).",
      btnCancel: "Cancel",
      btnSave: "Save",
      btnClose: "Close",
      btnSearch: "Search",
      tmdbModalTitle: "Match TMDB entry",
      tmdbModalSeriesTitle: "Fix series on TMDB",
      tmdbSeriesDesc: "Will apply the selected series to all {count} episode(s) while keeping their season and episode numbers.",
      tmdbSearchPlaceholder: "Movie or series title...",
      tmdbSeasonPlaceholder: "Season (optional)",
      tmdbEpisodePlaceholder: "Episode (optional)",
      tmdbNoResults: "No results.",
      typeSeries: "Series",
      typeMovie: "Movie",
      aboutRepoLabel: "Official repository:",
      aboutPrivacy: "Privacy Policy",
      aboutLegal: "Legal Notices",
      aboutUsageTitle: "Usage Notice",
      aboutUsageBody: "Zakiev Bridge is a personal local gateway designed to index and stream your own video files over your local network (LAN) to Zakiev Player. It does not provide, host, or distribute any audiovisual content.",
      aboutTmdbTitle: "TMDB Attribution",
      aboutTmdbBody: "This product uses the TMDB API but is not endorsed or certified by TMDB.",
      aboutLicensesTitle: "Open-source licenses",
      aboutLicensesHtml: "• Zakiev Bridge &amp; Zakiev Player — MIT License<br />• libmpv (on-demand PC video engine) — GNU LGPL v3 (<button class=\"link-btn muted\" data-open-url=\"https://mpv.io/\">mpv.io</button>)<br />• Axum, Tokio, Tower, Reqwest, Serde — MIT / Apache-2.0<br />• Rustls &amp; WebPKI Roots — Apache-2.0 / ISC / MIT / MPL-2.0<br />• Tao &amp; Wry (WebView2) — Apache-2.0 / MIT<br />• Argon2, HMAC, SHA-2, Subtle, libloading, sevenz-rust2, Windows-Sys — MIT / Apache-2.0 / ISC",
      engineTitle: "Enable built-in video player",
      engineDefaultTarget: "your movies and series",
      engineDescHtml: "To play <strong id=\"engineTargetTitle\" style=\"color:var(--text);\">your movies and series</strong> (4K HDR MKV, multi-audio, embedded subtitles) directly in Zakiev Bridge, the open-source <strong>libmpv (LGPL)</strong> engine must be downloaded once (~28.4 MB).",
      engineCleanTitle: "Clean & verified installation",
      engineCleanHtml: "• Strict <strong>SHA-256</strong> cryptographic verification before loading<br />• No administrator prompt (UAC) and no files created next to the <code>.exe</code><br />• Location: <code id=\"engineInstallDir\" style=\"word-break:break-all;\">%APPDATA%\\Zakiev Bridge\\engine</code>",
      btnConfirmEngine: "▶ Download & watch",
      enginePrepDownload: "Preparing download...",
      engineInstalling: "Installing...",
      engineInstalledToast: "libmpv video engine installed!",
      engineInstallError: "Failed to install video engine.",
      updatingFallback: "Updating...",
      updateErrorFallback: "Update failed.",
      unitGb: "GB",
      unitMb: "MB",
      watchedTitle: "Watched (≥ 95%)",
      inProgressTitle: "In progress ({pct}%)",
      emptyLibraryTitle: "Your Zakiev Bridge library is empty",
      emptyLibraryDesc: "Drag & drop video files or folders here, or click \"+ Files\" / \"+ Folder\".",
      emptyFilterTitle: "No media matches this filter",
      emptyFilterDesc: "Adjust your search or reset the filters.",
      badgeSeriesPlaceholder: "SERIES",
      badgeOfflineCount: "{count} offline",
      seasonCountOne: "1 season",
      seasonCountMany: "{count} seasons",
      epShort: "{count} ep.",
      watchTitle: "Watch",
      playWatch: "▶ Watch",
      playWatchAgain: "▶ Watch again",
      playResume: "▶ Resume",
      playResumeAt: "▶ Resume ({time})",
      playWatchCode: "▶ Watch {code}",
      playRewatchCode: "▶ Watch {code} again",
      playResumeCodeAt: "▶ Resume {code} ({time})",
      navBackLibrary: "← Library",
      navBackMosaic: "← Back to library",
      btnFixTmdbSeries: "Fix TMDB match (entire series)",
      btnTmdbSeriesShort: "Series TMDB",
      seasonHeading: "Season {num}",
      episodeCountOne: "1 episode",
      episodeCountMany: "{count} episodes",
      onlineRatio: "{online}/{total} online",
      subShort: "{count} SUB",
      btnRemove: "Remove",
      noTmdbYet: "No TMDB metadata matched yet.",
      directorLabel: "Director:",
      castLabel: "Cast:",
      fileLabel: "File:",
      subtitlesCount: "{count} subtitle(s)",
      driveOffline: "Drive offline",
      btnFromStart: "From start",
      btnFixTmdb: "Fix TMDB match",
      btnRemoveCatalog: "Remove from library",
      btnMarkWatched: "Mark as watched",
      btnResetProgress: "Reset progress",
      btnPeers: "Other PCs",
      pcAll: "All ({count})",
      pcThisPc: "This PC",
      badgePcMerged: "{count} PCs · merged",
      peersMergedNote: "Merged libraries",
      peersOneOfflineNote: "{name} offline",
      peersManyOfflineNote: "{count} PCs offline",
      peerOfflineTitle: "{name} is offline",
      peerOfflineDesc: "Unable to reach {url} on the local network. Make sure Zakiev Bridge is running on this PC.",
      btnRetryConnection: "↻ Retry connection",
      btnReconnectPeer: "Reconnect (PIN)",
      peerStreamTechHint: "On {name} • direct LAN streaming via libmpv",
      peersModalTitle: "Other Zakiev Bridge PCs",
      peersModalSub: "Merge libraries from your other Windows PCs on the local network (direct LAN streaming).",
      peersEmptyList: "No other PC configured. Connect a detected Zakiev Bridge below or add an IP address.",
      peerStatusOnline: "Online",
      peerStatusOffline: "Offline",
      peerStatusAuthReq: "PIN required",
      peerVideoCount: "{count} video(s)",
      peerSessionActive: "Active session",
      peerUnreachable: "Unreachable",
      peerBtnRetry: "Retry",
      peerBtnReconnect: "Reconnect",
      peerVisibleShown: "Shown",
      peerVisibleHidden: "Hidden",
      peerMenuRefresh: "↻ Refresh",
      peerMenuRename: "✎ Rename",
      peerMenuEdit: "⚙ Edit address / PIN",
      peerMenuRemove: "✕ Remove",
      peerDiscoveryScanning: "Scanning local network...",
      peerDiscoveryFound: "{count} Zakiev Bridge detected on the network",
      peerDiscoveryNone: "No other Zakiev Bridge detected on Wi-Fi / LAN",
      peerBtnScan: "Scan",
      peerAlreadyAdded: "Already connected",
      peerBtnConnect: "+ Connect",
      peerPinPlaceholder: "PIN shown on {name}...",
      peerBtnValidate: "Confirm",
      peerGuardNoteHtml: "<strong>Anti-loop security:</strong> videos from other PCs stay strictly local to this window (never relayed on your own LAN server). Sessions encrypted via Windows DPAPI.",
      peerBtnAddManual: "+ Add a PC manually",
      peerManualUrlPlaceholder: "e.g. 192.168.1.42:8765",
      peerManualPinPlaceholder: "PIN code",
      peerManualNamePlaceholder: "Name (optional)",
      peerBtnAdd: "Add",
      peerRenamePlaceholder: "New PC name...",
      peerEditPinPlaceholder: "New PIN (optional)",
      peerConnecting: "Connecting...",
      btnDone: "Done",
      cfgTmdbEnabledLabel: "Enable TMDB posters & info",
      cfgTmdbEnabledHint: "Automatically fetch posters, summaries, and episode titles from TMDB.",
      portableTipBadge: "Running from Downloads",
      portableTipTitle: "Good to know: no installation needed",
      portableTipBodyHtml: "The file you just downloaded <strong>is the Zakiev Bridge app itself</strong> (not an installer): this is the file you will open whenever you want to use it.",
      portableTipPathLabel: "Current location",
      portableTipHintHtml: "<strong>Tip:</strong> for simpler everyday use (and if you occasionally clear your Downloads folder), you can move it anywhere you like, such as your <strong>Desktop</strong> or <strong>Documents</strong>.",
      portableTipOnce: "Shown once",
      portableTipOpenFolder: "Open its folder",
      portableTipDismiss: "Got it",
      netSignalWifiTitle: "Server Wi-Fi signal: {detail}",
      netSignalEthTitle: "Wired Ethernet connection ({detail})",
      netSignalEthShort: "Wired",
      netSignalOfflineTitle: "No local network detected",
    },
    es: {
      brandSub: "Pasarela PC Windows para Zakiev Player",
      brandHomeTitle: "Volver al inicio de la biblioteca",
      btnPickFiles: "+ Archivos",
      btnPickFolder: "+ Carpeta",
      btnRescan: "Actualizar",
      btnSettings: "Ajustes",
      btnAbout: "Acerca de",
      updateAvailable: "Actualización disponible",
      updateAvailableDyn: "Actualización {latest} disponible (actual: v{current})",
      updatePatchAvailableDyn: "Corrección disponible para v{current} (parche #{patch})",
      updateSubtitle: "Actualización oficial verificada (SHA-256) • Reinicio automático.",
      btnInstallUpdate: "Instalar ahora",
      btnInstallAnyway: "Instalar de todos modos",
      updateConnectedWarnOne: "⚠ 1 dispositivo conectado. Instalar ahora interrumpirá su conexión.",
      updateConnectedWarnMany: "⚠ {count} dispositivos conectados. Instalar ahora interrumpirá sus conexiones.",
      cfgUpdateAutoInstalling: "Actualización detectada — descargando e instalando automáticamente...",
      cfgSubLangLabel: "Idioma de subtítulos preferido (reproductor PC)",
      cfgSubLangHint: "Selecciona automáticamente la pista de subtítulos correspondiente al abrir, sin sobrescribir tu elección.",
      subLangOff: "Desactivados",
      subLangForced: "Solo forzados",
      subLangFr: "Francés (FR)",
      cfgAutoScanLabel: "Detección automática de nuevos archivos (cada 5 min)",
      cfgAutoScanHint: "Añade automáticamente las nuevas películas y episodios de tus carpetas de biblioteca en segundo plano.",
      cfgWatchedFoldersLabel: "Carpetas de la biblioteca",
      cfgWatchedFoldersHint: "Quitar una carpeta elimina sus vídeos de Zakiev Bridge y detiene la detección automática, sin borrar nada de tu disco.",
      cfgWatchedFoldersEmpty: "Aún no hay carpetas añadidas (añade una con + Carpeta).",
      btnRemoveFolderTitle: "Quitar esta carpeta y sus vídeos de la app",
      btnClearLibrary: "Vaciar toda la biblioteca",
      btnClearLibraryConfirm: "Haz clic de nuevo para confirmar (archivos intactos)",
      continueWatchingTitle: "Seguir viendo",
      continueRemaining: "{time} restantes",
      btnOpenFolder: "Abrir carpeta",
      btnReleasePage: "Ver en GitHub",
      preparing: "Preparando...",
      lanStatusActive: "Servidor LAN activo — listo para Zakiev Player",
      lanStatusOffline: "Puerto LAN {port} no disponible — cierra la otra instancia y reinicia",
      lanHint: "Detección automática por Wi-Fi (UDP 8766) o introduce esta dirección en Zakiev Player:",
      pinLabel: "Código PIN de acceso",
      pinShow: "Mostrar",
      pinHide: "Ocultar",
      pinToggleTitle: "Mostrar u ocultar",
      pinCopy: "Copiar",
      pinCopyTitle: "Copiar PIN",
      pinNew: "Nuevo",
      pinNewTitle: "Generar nuevo PIN",
      pinCopiedToast: "¡Código PIN copiado!",
      pinFallbackToast: "PIN: {pin}",
      statOnline: "En línea",
      statOffline: "Sin conexión",
      clientsZero: "0 dispositivos conectados",
      clientsOne: "1 dispositivo conectado",
      clientsMany: "{count} dispositivos conectados",
      headerCollapse: "▲ Contraer",
      headerExpand: "▼ Expandir",
      headerCollapseTitle: "Cambiar a vista compacta",
      headerExpandTitle: "Expandir panel de conexión",
      compactTmdbBtn: "TMDB",
      dropHintHtml: "<strong>Arrastrar y soltar activo:</strong> suelta tus películas, series o carpetas aquí. No se copia ningún archivo.",
      btnRefreshTmdb: "Completar TMDB",
      searchPlaceholder: "Buscar película, serie o carpeta...",
      filterAll: "Todos",
      filterMovies: "Películas",
      filterSeries: "Series",
      filterOnline: "En línea",
      filterOffline: "Sin conexión",
      filterNoTmdb: "Sin TMDB",
      sortTitle: "Ordenar por",
      sortTitleAz: "Título A–Z",
      sortRecent: "Recientes",
      sortRating: "Nota TMDB",
      sortYear: "Año",
      footerPrefix: "Un proyecto",
      footerMid: "• por",
      footerAbout: "Zakiev Bridge • Acerca de y avisos legales",
      dropOverlayTitle: "Suelta tus películas o carpetas aquí",
      dropOverlayDesc: "Importación instantánea sin copiar al disco + metadatos TMDB automáticos.",
      settingsTitle: "Ajustes — Zakiev Bridge",
      cfgServerNameLabel: "Nombre mostrado en la red Wi-Fi",
      cfgPinLabel: "Nuevo código PIN (dejar vacío para mantener el actual)",
      cfgPinPlaceholder: "Mínimo 6 caracteres",
      cfgPinHint: "Guardado con hash (Argon2id) y cifrado localmente mediante Windows DPAPI.",
      cfgSessionsLabel: "Sesiones conectadas (Zakiev Player)",
      cfgSessionsHint: "Desconecta de inmediato todos los dispositivos vinculados sin cambiar tu PIN.",
      btnRevokeSessions: "Desconectar todos los dispositivos",
      cfgUiLangLabel: "Idioma de la interfaz",
      cfgUiLangHint: "Se aplica al instante a Zakiev Bridge, al reproductor PC y a las fichas TMDB.",
      uiLangAuto: "Auto (idioma de Windows)",
      cfgAudioLangLabel: "Idioma de audio preferido (reproductor PC)",
      cfgAudioLangHint: "Selecciona automáticamente la pista preferida en vídeos multiaudio sin sobrescribir tus elecciones manuales.",
      audioLangAuto: "Auto (idioma de Windows)",
      audioLangFrVff: "Francés (prioridad VFF)",
      audioLangFrVfq: "Francés (prioridad VFQ)",
      audioLangEn: "Inglés (EN)",
      audioLangEs: "Español (ES)",
      audioLangPt: "Portugués (PT)",
      audioLangDe: "Alemán (DE)",
      audioLangIt: "Italiano (IT)",
      audioLangJa: "Japonés (JA)",
      audioLangDefault: "Predeterminado del archivo",
      cfgAutoPlayNextLabel: "Reproducción automática del siguiente episodio (series)",
      cfgAutoPlayNextHint: "Encadena automáticamente los episodios de una serie (nunca películas).",
      cfgMinimizeToTrayLabel: "Minimizar a la bandeja del sistema al cerrar",
      cfgMinimizeToTrayHint: "Mantiene el servidor LAN activo en segundo plano (clic derecho en el icono para salir).",
      cfgLaunchAtStartupLabel: "Iniciar con Windows",
      cfgLaunchAtStartupHint: "Se inicia minimizado en la bandeja del sistema al iniciar sesión.",
      cfgTmdbLabel: "Clave API TMDB personal (opcional)",
      cfgTmdbPlaceholder: "Dejar vacío para usar la clave oficial integrada",
      cfgTmdbHintDefault: "Cifrada en reposo mediante Windows DPAPI.",
      cfgTmdbHintCustom: "Clave TMDB personal cifrada activa (deja vacío para conservarla o escribe \"-\" para volver a la clave oficial).",
      cfgTmdbHintBuiltIn: "Clave TMDB oficial integrada activa. Cifrada en reposo mediante Windows DPAPI.",
      cfgTmdbHintEmpty: "Introduce tu clave API TMDB v3 personal (cifrada mediante Windows DPAPI).",
      btnRefreshAllTmdb: "Reanalizar todo TMDB (corregir fichas antiguas)",
      cfgUpdatesLabel: "Actualizaciones GitHub (fuente oficial verificada)",
      btnCheckUpdate: "Comprobar ahora",
      cfgUpdateHintDefault: "Sin token • Verificación SHA-256 antes de instalar.",
      cfgUpdateChecking: "Comprobando actualizaciones en GitHub...",
      cfgUpdateNewAvailable: "¡Nueva versión {latest} disponible!",
      cfgUpdateUpToDate: "Zakiev Bridge está actualizado (v{current}).",
      btnCancel: "Cancelar",
      btnSave: "Guardar",
      btnClose: "Cerrar",
      btnSearch: "Buscar",
      tmdbModalTitle: "Asociar ficha TMDB",
      tmdbModalSeriesTitle: "Corregir serie en TMDB",
      tmdbSeriesDesc: "Aplicará la serie elegida a los {count} episodio(s) manteniendo sus temporadas y números de episodio.",
      tmdbSearchPlaceholder: "Título de la película o serie...",
      tmdbSeasonPlaceholder: "Temporada (opcional)",
      tmdbEpisodePlaceholder: "Episodio (opcional)",
      tmdbNoResults: "Sin resultados.",
      typeSeries: "Serie",
      typeMovie: "Película",
      aboutRepoLabel: "Repositorio oficial:",
      aboutPrivacy: "Política de privacidad",
      aboutLegal: "Aviso legal",
      aboutUsageTitle: "Condiciones de uso",
      aboutUsageBody: "Zakiev Bridge es una pasarela local personal para indexar y transmitir tus propios archivos de vídeo en tu red local (LAN) hacia Zakiev Player. No proporciona, aloja ni distribuye contenido audiovisual.",
      aboutTmdbTitle: "Atribución TMDB",
      aboutTmdbBody: "Este producto utiliza la API de TMDB pero no está respaldado ni certificado por TMDB.",
      aboutLicensesTitle: "Licencias de código abierto",
      aboutLicensesHtml: "• Zakiev Bridge &amp; Zakiev Player — Licencia MIT<br />• libmpv (motor de vídeo PC bajo demanda) — GNU LGPL v3 (<button class=\"link-btn muted\" data-open-url=\"https://mpv.io/\">mpv.io</button>)<br />• Axum, Tokio, Tower, Reqwest, Serde — MIT / Apache-2.0<br />• Rustls &amp; WebPKI Roots — Apache-2.0 / ISC / MIT / MPL-2.0<br />• Tao &amp; Wry (WebView2) — Apache-2.0 / MIT<br />• Argon2, HMAC, SHA-2, Subtle, libloading, sevenz-rust2, Windows-Sys — MIT / Apache-2.0 / ISC",
      engineTitle: "Activar el reproductor de vídeo integrado",
      engineDefaultTarget: "tus películas y series",
      engineDescHtml: "Para reproducir <strong id=\"engineTargetTitle\" style=\"color:var(--text);\">tus películas y series</strong> (MKV 4K HDR, multiaudio, subtítulos internos) directamente en Zakiev Bridge, el motor open-source <strong>libmpv (LGPL)</strong> debe descargarse una sola vez (~28,4 MB).",
      engineCleanTitle: "Instalación limpia y verificada",
      engineCleanHtml: "• Verificación criptográfica <strong>SHA-256</strong> estricta antes de cargar<br />• Sin permisos de administrador (UAC) y sin archivos junto al <code>.exe</code><br />• Ubicación: <code id=\"engineInstallDir\" style=\"word-break:break-all;\">%APPDATA%\\Zakiev Bridge\\engine</code>",
      btnConfirmEngine: "▶ Descargar y ver",
      enginePrepDownload: "Preparando descarga...",
      engineInstalling: "Instalando...",
      engineInstalledToast: "¡Motor de vídeo libmpv instalado!",
      engineInstallError: "Error al instalar el motor de vídeo.",
      updatingFallback: "Actualizando...",
      updateErrorFallback: "Error durante la actualización.",
      unitGb: "GB",
      unitMb: "MB",
      watchedTitle: "Visto (≥ 95 %)",
      inProgressTitle: "En curso ({pct} %)",
      emptyLibraryTitle: "Tu biblioteca de Zakiev Bridge está vacía",
      emptyLibraryDesc: "Arrastra y suelta archivos de vídeo o carpetas aquí, o haz clic en «+ Archivos» / «+ Carpeta».",
      emptyFilterTitle: "Ningún medio coincide con este filtro",
      emptyFilterDesc: "Modifica tu búsqueda o restablece los filtros.",
      badgeSeriesPlaceholder: "SERIE",
      badgeOfflineCount: "{count} sin conexión",
      seasonCountOne: "1 temporada",
      seasonCountMany: "{count} temporadas",
      epShort: "{count} ep.",
      watchTitle: "Ver",
      playWatch: "▶ Ver",
      playWatchAgain: "▶ Ver de nuevo",
      playResume: "▶ Reanudar",
      playResumeAt: "▶ Reanudar ({time})",
      playWatchCode: "▶ Ver {code}",
      playRewatchCode: "▶ Ver {code} de nuevo",
      playResumeCodeAt: "▶ Reanudar {code} ({time})",
      navBackLibrary: "← Biblioteca",
      navBackMosaic: "← Volver al catálogo",
      btnFixTmdbSeries: "Corregir ficha TMDB (toda la serie)",
      btnTmdbSeriesShort: "TMDB serie",
      seasonHeading: "Temporada {num}",
      episodeCountOne: "1 episodio",
      episodeCountMany: "{count} episodios",
      onlineRatio: "{online}/{total} en línea",
      subShort: "{count} SUB",
      btnRemove: "Quitar",
      noTmdbYet: "Ninguna ficha TMDB asociada por ahora.",
      directorLabel: "Dirección:",
      castLabel: "Reparto:",
      fileLabel: "Archivo:",
      subtitlesCount: "{count} subtítulo(s)",
      driveOffline: "Disco desconectado",
      btnFromStart: "Desde el principio",
      btnFixTmdb: "Corregir ficha TMDB",
      btnRemoveCatalog: "Quitar del catálogo",
      btnMarkWatched: "Marcar como visto",
      btnResetProgress: "Restablecer progreso",
      btnPeers: "Otros PC",
      pcAll: "Todos ({count})",
      pcThisPc: "Este PC",
      badgePcMerged: "{count} PC · fusionado",
      peersMergedNote: "Bibliotecas fusionadas",
      peersOneOfflineNote: "{name} sin conexión",
      peersManyOfflineNote: "{count} PC sin conexión",
      peerOfflineTitle: "{name} está sin conexión",
      peerOfflineDesc: "No se puede conectar con {url} en la red local. Verifica que Zakiev Bridge esté abierto en ese PC.",
      btnRetryConnection: "↻ Reintentar conexión",
      btnReconnectPeer: "Reconectar (PIN)",
      peerStreamTechHint: "En {name} • transmisión LAN directa vía libmpv",
      peersModalTitle: "Otros PC con Zakiev Bridge",
      peersModalSub: "Fusiona las bibliotecas de tus otros PC Windows en la red local (reproducción LAN directa).",
      peersEmptyList: "Ningún otro PC registrado. Conecta un Zakiev Bridge detectado abajo o añade una dirección IP.",
      peerStatusOnline: "En línea",
      peerStatusOffline: "Sin conexión",
      peerStatusAuthReq: "PIN requerido",
      peerVideoCount: "{count} vídeo(s)",
      peerSessionActive: "Sesión activa",
      peerUnreachable: "Inaccesible",
      peerBtnRetry: "Reintentar",
      peerBtnReconnect: "Reconectar",
      peerVisibleShown: "Visible",
      peerVisibleHidden: "Oculto",
      peerMenuRefresh: "↻ Actualizar",
      peerMenuRename: "✎ Renombrar",
      peerMenuEdit: "⚙ Editar dirección / PIN",
      peerMenuRemove: "✕ Eliminar",
      peerDiscoveryScanning: "Buscando en la red local...",
      peerDiscoveryFound: "{count} Zakiev Bridge detectado(s) en la red",
      peerDiscoveryNone: "No se detectó otro Zakiev Bridge en Wi-Fi / LAN",
      peerBtnScan: "Buscar",
      peerAlreadyAdded: "Ya conectado",
      peerBtnConnect: "+ Conectar",
      peerPinPlaceholder: "Código PIN en {name}...",
      peerBtnValidate: "Validar",
      peerGuardNoteHtml: "<strong>Seguridad antibucle:</strong> los vídeos de otros PC son estrictamente locales a esta ventana (nunca se retransmiten en tu servidor LAN). Sesiones cifradas con Windows DPAPI.",
      peerBtnAddManual: "+ Añadir un PC manualmente",
      peerManualUrlPlaceholder: "Ej. 192.168.1.42:8765",
      peerManualPinPlaceholder: "Código PIN",
      peerManualNamePlaceholder: "Nombre (opcional)",
      peerBtnAdd: "Añadir",
      peerRenamePlaceholder: "Nuevo nombre del PC...",
      peerEditPinPlaceholder: "Nuevo PIN (opcional)",
      peerConnecting: "Conectando...",
      btnDone: "Listo",
      cfgTmdbEnabledLabel: "Activar pósteres e info de TMDB",
      cfgTmdbEnabledHint: "Obtiene automáticamente pósteres, sinopsis y títulos de episodios desde TMDB.",
      portableTipBadge: "Ejecutado desde Descargas",
      portableTipTitle: "Bueno saberlo: no requiere instalación",
      portableTipBodyHtml: "El archivo que acabas de descargar <strong>es directamente la aplicación Zakiev Bridge</strong> (no un instalador): es el archivo que abrirás cada vez que quieras usarla.",
      portableTipPathLabel: "Ubicación actual",
      portableTipHintHtml: "<strong>Consejo:</strong> para un uso más sencillo (y si a veces vacías tus Descargas), puedes moverlo donde prefieras, por ejemplo al <strong>Escritorio</strong> o a <strong>Documentos</strong>.",
      portableTipOnce: "Se muestra una sola vez",
      portableTipOpenFolder: "Abrir su carpeta",
      portableTipDismiss: "Entendido",
      netSignalWifiTitle: "Señal Wi-Fi del servidor: {detail}",
      netSignalEthTitle: "Conexión por cable Ethernet ({detail})",
      netSignalEthShort: "Cable",
      netSignalOfflineTitle: "No se detectó red local",
    },
    pt: {
      brandSub: "Ponte PC Windows para o Zakiev Player",
      brandHomeTitle: "Voltar ao início da biblioteca",
      btnPickFiles: "+ Arquivos",
      btnPickFolder: "+ Pasta",
      btnRescan: "Atualizar",
      btnSettings: "Configurações",
      btnAbout: "Sobre",
      updateAvailable: "Atualização disponível",
      updateAvailableDyn: "Atualização {latest} disponível (atual: v{current})",
      updatePatchAvailableDyn: "Correção disponível para v{current} (patch #{patch})",
      updateSubtitle: "Atualização oficial verificada (SHA-256) • Reinício automático.",
      btnInstallUpdate: "Instalar agora",
      btnInstallAnyway: "Instalar mesmo assim",
      updateConnectedWarnOne: "⚠ 1 dispositivo conectado. Instalar agora interromperá a conexão.",
      updateConnectedWarnMany: "⚠ {count} dispositivos conectados. Instalar agora interromperá as conexões.",
      cfgUpdateAutoInstalling: "Atualização detectada — baixando e instalando automaticamente...",
      cfgSubLangLabel: "Idioma de legendas preferido (player PC)",
      cfgSubLangHint: "Seleciona automaticamente a faixa de legenda correspondente ao abrir, sem sobrescrever escolhas manuais.",
      subLangOff: "Desativadas",
      subLangForced: "Somente forçadas",
      subLangFr: "Francês (FR)",
      cfgAutoScanLabel: "Detecção automática de novos arquivos (a cada 5 min)",
      cfgAutoScanHint: "Adiciona automaticamente novos filmes e episódios das suas pastas da biblioteca em segundo plano.",
      cfgWatchedFoldersLabel: "Pastas da biblioteca",
      cfgWatchedFoldersHint: "Remover uma pasta retira seus vídeos do Zakiev Bridge e interrompe a detecção automática, sem apagar nada do disco.",
      cfgWatchedFoldersEmpty: "Nenhuma pasta adicionada ainda (adicione via + Pasta).",
      btnRemoveFolderTitle: "Remover esta pasta e seus vídeos do app",
      btnClearLibrary: "Limpar toda a biblioteca",
      btnClearLibraryConfirm: "Clique novamente para confirmar (arquivos intactos)",
      continueWatchingTitle: "Continuar assistindo",
      continueRemaining: "{time} restantes",
      btnOpenFolder: "Abrir pasta",
      btnReleasePage: "Ver no GitHub",
      preparing: "Preparando...",
      lanStatusActive: "Servidor LAN ativo — pronto para o Zakiev Player",
      lanStatusOffline: "Porta LAN {port} indisponível — feche a outra instância e reinicie",
      lanHint: "Descoberta automática no Wi-Fi (UDP 8766) ou digite este endereço no Zakiev Player:",
      pinLabel: "Código PIN de acesso",
      pinShow: "Mostrar",
      pinHide: "Ocultar",
      pinToggleTitle: "Mostrar ou ocultar",
      pinCopy: "Copiar",
      pinCopyTitle: "Copiar PIN",
      pinNew: "Novo",
      pinNewTitle: "Gerar novo PIN",
      pinCopiedToast: "Código PIN copiado!",
      pinFallbackToast: "PIN: {pin}",
      statOnline: "Online",
      statOffline: "Offline",
      clientsZero: "0 dispositivos conectados",
      clientsOne: "1 dispositivo conectado",
      clientsMany: "{count} dispositivos conectados",
      headerCollapse: "▲ Recolher",
      headerExpand: "▼ Expandir",
      headerCollapseTitle: "Alternar para visualização compacta",
      headerExpandTitle: "Expandir painel de conexão",
      compactTmdbBtn: "TMDB",
      dropHintHtml: "<strong>Arrastar e soltar ativo:</strong> solte seus filmes, séries ou pastas aqui. Nenhum arquivo é copiado.",
      btnRefreshTmdb: "Completar TMDB",
      searchPlaceholder: "Pesquisar filme, série ou pasta...",
      filterAll: "Todos",
      filterMovies: "Filmes",
      filterSeries: "Séries",
      filterOnline: "Online",
      filterOffline: "Offline",
      filterNoTmdb: "Sem TMDB",
      sortTitle: "Ordenar por",
      sortTitleAz: "Título A–Z",
      sortRecent: "Recentes",
      sortRating: "Nota TMDB",
      sortYear: "Ano",
      footerPrefix: "Um projeto",
      footerMid: "• por",
      footerAbout: "Zakiev Bridge • Sobre e avisos legais",
      dropOverlayTitle: "Solte seus filmes ou pastas aqui",
      dropOverlayDesc: "Importação instantânea sem cópia no disco + metadados TMDB automáticos.",
      settingsTitle: "Configurações — Zakiev Bridge",
      cfgServerNameLabel: "Nome exibido na rede Wi-Fi",
      cfgPinLabel: "Novo código PIN (deixe vazio para manter o atual)",
      cfgPinPlaceholder: "Mínimo 6 caracteres",
      cfgPinHint: "Armazenado com hash (Argon2id) e criptografado localmente via Windows DPAPI.",
      cfgSessionsLabel: "Sessões conectadas (Zakiev Player)",
      cfgSessionsHint: "Desconecta imediatamente todos os dispositivos pareados sem alterar seu PIN.",
      btnRevokeSessions: "Desconectar todos os dispositivos",
      cfgUiLangLabel: "Idioma da interface",
      cfgUiLangHint: "Aplica-se imediatamente ao Zakiev Bridge, ao player PC e às fichas TMDB.",
      uiLangAuto: "Auto (idioma do Windows)",
      cfgAudioLangLabel: "Idioma de áudio preferido (player PC)",
      cfgAudioLangHint: "Seleciona automaticamente a faixa preferida em vídeos multiáudio sem sobrescrever escolhas manuais.",
      audioLangAuto: "Auto (idioma do Windows)",
      audioLangFrVff: "Francês (prioridade VFF)",
      audioLangFrVfq: "Francês (prioridade VFQ)",
      audioLangEn: "Inglês (EN)",
      audioLangEs: "Espanhol (ES)",
      audioLangPt: "Português (PT)",
      audioLangDe: "Alemão (DE)",
      audioLangIt: "Italiano (IT)",
      audioLangJa: "Japonês (JA)",
      audioLangDefault: "Padrão do arquivo",
      cfgAutoPlayNextLabel: "Reprodução automática do próximo episódio (séries)",
      cfgAutoPlayNextHint: "Encadeia automaticamente os episódios de uma série (nunca filmes).",
      cfgMinimizeToTrayLabel: "Minimizar para a bandeja do sistema ao fechar",
      cfgMinimizeToTrayHint: "Mantém o servidor LAN ativo em segundo plano (clique com o botão direito no ícone para sair).",
      cfgLaunchAtStartupLabel: "Iniciar com o Windows",
      cfgLaunchAtStartupHint: "Inicia minimizado na bandeja do sistema ao fazer login.",
      cfgTmdbLabel: "Chave API TMDB pessoal (opcional)",
      cfgTmdbPlaceholder: "Deixe vazio para usar a chave oficial integrada",
      cfgTmdbHintDefault: "Criptografada em repouso via Windows DPAPI.",
      cfgTmdbHintCustom: "Chave TMDB pessoal criptografada ativa (deixe vazio para manter ou digite \"-\" para voltar à chave oficial).",
      cfgTmdbHintBuiltIn: "Chave TMDB oficial integrada ativa. Criptografada em repouso via Windows DPAPI.",
      cfgTmdbHintEmpty: "Insira sua chave API TMDB v3 pessoal (criptografada via Windows DPAPI).",
      btnRefreshAllTmdb: "Reanalisar todo TMDB (corrigir fichas antigas)",
      cfgUpdatesLabel: "Atualizações GitHub (fonte oficial verificada)",
      btnCheckUpdate: "Verificar agora",
      cfgUpdateHintDefault: "Zero token necessário • Verificação SHA-256 antes de instalar.",
      cfgUpdateChecking: "Verificando atualizações no GitHub...",
      cfgUpdateNewAvailable: "Nova versão {latest} disponível!",
      cfgUpdateUpToDate: "Zakiev Bridge está atualizado (v{current}).",
      btnCancel: "Cancelar",
      btnSave: "Salvar",
      btnClose: "Fechar",
      btnSearch: "Pesquisar",
      tmdbModalTitle: "Associar ficha TMDB",
      tmdbModalSeriesTitle: "Corrigir série no TMDB",
      tmdbSeriesDesc: "Aplicará a série escolhida a todos os {count} episódio(s), mantendo temporadas e números.",
      tmdbSearchPlaceholder: "Título do filme ou série...",
      tmdbSeasonPlaceholder: "Temporada (opcional)",
      tmdbEpisodePlaceholder: "Episódio (opcional)",
      tmdbNoResults: "Nenhum resultado.",
      typeSeries: "Série",
      typeMovie: "Filme",
      aboutRepoLabel: "Repositório oficial:",
      aboutPrivacy: "Política de privacidade",
      aboutLegal: "Avisos legais",
      aboutUsageTitle: "Termos de uso",
      aboutUsageBody: "Zakiev Bridge é uma ponte local pessoal para indexar e transmitir seus próprios arquivos de vídeo na rede local (LAN) para o Zakiev Player. Não fornece, hospeda nem distribui conteúdo audiovisual.",
      aboutTmdbTitle: "Atribuição TMDB",
      aboutTmdbBody: "Este produto usa a API do TMDB, mas não é endossado nem certificado pelo TMDB.",
      aboutLicensesTitle: "Licenças open-source",
      aboutLicensesHtml: "• Zakiev Bridge &amp; Zakiev Player — Licença MIT<br />• libmpv (motor de vídeo PC sob demanda) — GNU LGPL v3 (<button class=\"link-btn muted\" data-open-url=\"https://mpv.io/\">mpv.io</button>)<br />• Axum, Tokio, Tower, Reqwest, Serde — MIT / Apache-2.0<br />• Rustls &amp; WebPKI Roots — Apache-2.0 / ISC / MIT / MPL-2.0<br />• Tao &amp; Wry (WebView2) — Apache-2.0 / MIT<br />• Argon2, HMAC, SHA-2, Subtle, libloading, sevenz-rust2, Windows-Sys — MIT / Apache-2.0 / ISC",
      engineTitle: "Ativar player de vídeo integrado",
      engineDefaultTarget: "seus filmes e séries",
      engineDescHtml: "Para reproduzir <strong id=\"engineTargetTitle\" style=\"color:var(--text);\">seus filmes e séries</strong> (MKV 4K HDR, multiáudio, legendas embutidas) diretamente no Zakiev Bridge, o motor open-source <strong>libmpv (LGPL)</strong> precisa ser baixado uma única vez (~28,4 MB).",
      engineCleanTitle: "Instalação limpa e verificada",
      engineCleanHtml: "• Verificação criptográfica <strong>SHA-256</strong> rigorosa antes do carregamento<br />• Sem solicitação de administrador (UAC) e nenhum arquivo criado ao lado do <code>.exe</code><br />• Local: <code id=\"engineInstallDir\" style=\"word-break:break-all;\">%APPDATA%\\Zakiev Bridge\\engine</code>",
      btnConfirmEngine: "▶ Baixar e assistir",
      enginePrepDownload: "Preparando download...",
      engineInstalling: "Instalando...",
      engineInstalledToast: "Motor de vídeo libmpv instalado!",
      engineInstallError: "Erro ao instalar o motor de vídeo.",
      updatingFallback: "Atualizando...",
      updateErrorFallback: "Erro na atualização.",
      unitGb: "GB",
      unitMb: "MB",
      watchedTitle: "Assistido (≥ 95%)",
      inProgressTitle: "Em andamento ({pct}%)",
      emptyLibraryTitle: "Sua biblioteca Zakiev Bridge está vazia",
      emptyLibraryDesc: "Arraste e solte vídeos ou pastas aqui, ou clique em «+ Arquivos» / «+ Pasta».",
      emptyFilterTitle: "Nenhuma mídia corresponde a este filtro",
      emptyFilterDesc: "Ajuste sua pesquisa ou redefina os filtros.",
      badgeSeriesPlaceholder: "SÉRIE",
      badgeOfflineCount: "{count} offline",
      seasonCountOne: "1 temporada",
      seasonCountMany: "{count} temporadas",
      epShort: "{count} ep.",
      watchTitle: "Assistir",
      playWatch: "▶ Assistir",
      playWatchAgain: "▶ Assistir novamente",
      playResume: "▶ Retomar",
      playResumeAt: "▶ Retomar ({time})",
      playWatchCode: "▶ Assistir {code}",
      playRewatchCode: "▶ Rever {code}",
      playResumeCodeAt: "▶ Retomar {code} ({time})",
      navBackLibrary: "← Biblioteca",
      navBackMosaic: "← Voltar ao catálogo",
      btnFixTmdbSeries: "Corrigir ficha TMDB (série inteira)",
      btnTmdbSeriesShort: "TMDB série",
      seasonHeading: "Temporada {num}",
      episodeCountOne: "1 episódio",
      episodeCountMany: "{count} episódios",
      onlineRatio: "{online}/{total} online",
      subShort: "{count} LEG",
      btnRemove: "Remover",
      noTmdbYet: "Nenhuma ficha TMDB associada ainda.",
      directorLabel: "Direção:",
      castLabel: "Elenco:",
      fileLabel: "Arquivo:",
      subtitlesCount: "{count} legenda(s)",
      driveOffline: "Disco offline",
      btnFromStart: "Do início",
      btnFixTmdb: "Corrigir ficha TMDB",
      btnRemoveCatalog: "Remover do catálogo",
      btnMarkWatched: "Marcar como assistido",
      btnResetProgress: "Redefinir progresso",
      btnPeers: "Outros PCs",
      pcAll: "Todos ({count})",
      pcThisPc: "Este PC",
      badgePcMerged: "{count} PCs · mesclado",
      peersMergedNote: "Bibliotecas mescladas",
      peersOneOfflineNote: "{name} offline",
      peersManyOfflineNote: "{count} PCs offline",
      peerOfflineTitle: "{name} está offline",
      peerOfflineDesc: "Não foi possível conectar a {url} na rede local. Verifique se o Zakiev Bridge está aberto neste PC.",
      btnRetryConnection: "↻ Tentar reconectar",
      btnReconnectPeer: "Reconectar (PIN)",
      peerStreamTechHint: "Em {name} • streaming LAN direto via libmpv",
      peersModalTitle: "Outros PCs Zakiev Bridge",
      peersModalSub: "Mescle as bibliotecas dos seus outros PCs Windows na rede local (reprodução LAN direta).",
      peersEmptyList: "Nenhum outro PC salvo. Conecte um Zakiev Bridge detectado abaixo ou adicione um endereço IP.",
      peerStatusOnline: "Online",
      peerStatusOffline: "Offline",
      peerStatusAuthReq: "PIN necessário",
      peerVideoCount: "{count} vídeo(s)",
      peerSessionActive: "Sessão ativa",
      peerUnreachable: "Inacessível",
      peerBtnRetry: "Tentar",
      peerBtnReconnect: "Reconectar",
      peerVisibleShown: "Exibido",
      peerVisibleHidden: "Oculto",
      peerMenuRefresh: "↻ Atualizar",
      peerMenuRename: "✎ Renomear",
      peerMenuEdit: "⚙ Editar endereço / PIN",
      peerMenuRemove: "✕ Remover",
      peerDiscoveryScanning: "Procurando na rede local...",
      peerDiscoveryFound: "{count} Zakiev Bridge detectado(s) na rede",
      peerDiscoveryNone: "Nenhum outro Zakiev Bridge detectado no Wi-Fi / LAN",
      peerBtnScan: "Procurar",
      peerAlreadyAdded: "Já conectado",
      peerBtnConnect: "+ Conectar",
      peerPinPlaceholder: "Código PIN em {name}...",
      peerBtnValidate: "Confirmar",
      peerGuardNoteHtml: "<strong>Segurança antiloop:</strong> os vídeos de outros PCs ficam estritamente locais a esta janela (nunca retransmitidos no seu servidor LAN). Sessões criptografadas via Windows DPAPI.",
      peerBtnAddManual: "+ Adicionar PC manualmente",
      peerManualUrlPlaceholder: "Ex.: 192.168.1.42:8765",
      peerManualPinPlaceholder: "Código PIN",
      peerManualNamePlaceholder: "Nome (opcional)",
      peerBtnAdd: "Adicionar",
      peerRenamePlaceholder: "Novo nome do PC...",
      peerEditPinPlaceholder: "Novo PIN (opcional)",
      peerConnecting: "Conectando...",
      btnDone: "Concluir",
      cfgTmdbEnabledLabel: "Ativar pôsteres e dados do TMDB",
      cfgTmdbEnabledHint: "Busca automaticamente pôsteres, sinopses e títulos de episódios no TMDB.",
      portableTipBadge: "Executado de Downloads",
      portableTipTitle: "Bom saber: nenhuma instalação necessária",
      portableTipBodyHtml: "O arquivo que você acabou de baixar <strong>é diretamente o aplicativo Zakiev Bridge</strong> (e não um instalador): é ele que você abrirá sempre que quiser usar o programa.",
      portableTipPathLabel: "Local atual",
      portableTipHintHtml: "<strong>Dica:</strong> para um uso mais simples (e se você costuma limpar sua pasta Downloads), pode movê-lo para onde quiser, por exemplo para a <strong>Área de Trabalho</strong> ou <strong>Documentos</strong>.",
      portableTipOnce: "Exibido uma única vez",
      portableTipOpenFolder: "Abrir sua pasta",
      portableTipDismiss: "Entendi",
      netSignalWifiTitle: "Sinal Wi-Fi do servidor: {detail}",
      netSignalEthTitle: "Conexão via cabo Ethernet ({detail})",
      netSignalEthShort: "Cabo",
      netSignalOfflineTitle: "Nenhuma rede local detectada",
    },
    de: {
      brandSub: "Windows-PC-Bridge für Zakiev Player",
      brandHomeTitle: "Zurück zur Bibliotheks-Startseite",
      btnPickFiles: "+ Dateien",
      btnPickFolder: "+ Ordner",
      btnRescan: "Aktualisieren",
      btnSettings: "Einstellungen",
      btnAbout: "Über",
      updateAvailable: "Update verfügbar",
      updateAvailableDyn: "Update {latest} verfügbar (aktuell: v{current})",
      updatePatchAvailableDyn: "Hotfix für v{current} verfügbar (Patch #{patch})",
      updateSubtitle: "Verifiziertes offizielles Update (SHA-256) • Automatischer Neustart.",
      btnInstallUpdate: "Jetzt installieren",
      btnInstallAnyway: "Trotzdem installieren",
      updateConnectedWarnOne: "⚠ 1 Gerät verbunden. Eine Installation unterbricht die Verbindung.",
      updateConnectedWarnMany: "⚠ {count} Geräte verbunden. Eine Installation unterbricht ihre Verbindungen.",
      cfgUpdateAutoInstalling: "Update gefunden — wird automatisch heruntergeladen und installiert...",
      cfgSubLangLabel: "Bevorzugte Untertitelsprache (PC-Player)",
      cfgSubLangHint: "Wählt beim Öffnen automatisch die passende Untertitelspur, ohne manuelle Auswahl zu überschreiben.",
      subLangOff: "Aus",
      subLangForced: "Nur erzwungene",
      subLangFr: "Französisch (FR)",
      cfgAutoScanLabel: "Neue Dateien automatisch erkennen (alle 5 Min.)",
      cfgAutoScanHint: "Fügt neue Filme und Episoden aus deinen Bibliotheksordnern automatisch im Hintergrund hinzu.",
      cfgWatchedFoldersLabel: "Bibliotheksordner",
      cfgWatchedFoldersHint: "Das Entfernen eines Ordners entfernt seine Videos aus Zakiev Bridge und stoppt die automatische Erkennung, ohne etwas von der Festplatte zu löschen.",
      cfgWatchedFoldersEmpty: "Noch keine Bibliotheksordner hinzugefügt (über + Ordner hinzufügen).",
      btnRemoveFolderTitle: "Diesen Ordner und seine Videos aus der App entfernen",
      btnClearLibrary: "Gesamte Bibliothek leeren",
      btnClearLibraryConfirm: "Erneut klicken zum Bestätigen (Dateien bleiben erhalten)",
      continueWatchingTitle: "Weiterschauen",
      continueRemaining: "{time} verbleibend",
      btnOpenFolder: "Ordner öffnen",
      btnReleasePage: "Auf GitHub ansehen",
      preparing: "Vorbereitung...",
      lanStatusActive: "LAN-Server aktiv — bereit für Zakiev Player",
      lanStatusOffline: "LAN-Port {port} nicht verfügbar — andere Instanz schließen und neu starten",
      lanHint: "Automatische Erkennung im WLAN (UDP 8766) oder gib diese Adresse in Zakiev Player ein:",
      pinLabel: "Zugangs-PIN",
      pinShow: "Anzeigen",
      pinHide: "Ausblenden",
      pinToggleTitle: "Anzeigen oder ausblenden",
      pinCopy: "Kopieren",
      pinCopyTitle: "PIN kopieren",
      pinNew: "Neu",
      pinNewTitle: "Neue PIN generieren",
      pinCopiedToast: "PIN kopiert!",
      pinFallbackToast: "PIN: {pin}",
      statOnline: "Online",
      statOffline: "Offline",
      clientsZero: "0 verbundene Geräte",
      clientsOne: "1 verbundenes Gerät",
      clientsMany: "{count} verbundene Geräte",
      headerCollapse: "▲ Einklappen",
      headerExpand: "▼ Ausklappen",
      headerCollapseTitle: "Zur kompakten Ansicht wechseln",
      headerExpandTitle: "Verbindungsbereich ausklappen",
      compactTmdbBtn: "TMDB",
      dropHintHtml: "<strong>Drag &amp; Drop aktiv:</strong> Ziehe Filme, Serien oder Ordner direkt in dieses Fenster. Keine Datei wird kopiert.",
      btnRefreshTmdb: "TMDB ergänzen",
      searchPlaceholder: "Film, Serie oder Ordner suchen...",
      filterAll: "Alle",
      filterMovies: "Filme",
      filterSeries: "Serien",
      filterOnline: "Online",
      filterOffline: "Offline",
      filterNoTmdb: "Ohne TMDB",
      sortTitle: "Sortieren nach",
      sortTitleAz: "Titel A–Z",
      sortRecent: "Neueste",
      sortRating: "TMDB-Wertung",
      sortYear: "Jahr",
      footerPrefix: "Projekt",
      footerMid: "• von",
      footerAbout: "Zakiev Bridge • Über & rechtliche Hinweise",
      dropOverlayTitle: "Filme oder Ordner hier ablegen",
      dropOverlayDesc: "Sofortiger Import ohne Kopieren + automatische TMDB-Metadaten.",
      settingsTitle: "Einstellungen — Zakiev Bridge",
      cfgServerNameLabel: "Anzeigename im WLAN",
      cfgPinLabel: "Neuer PIN-Code (leer lassen, um aktuellen zu behalten)",
      cfgPinPlaceholder: "Mindestens 6 Zeichen",
      cfgPinHint: "Gehasht (Argon2id) und lokal per Windows DPAPI verschlüsselt.",
      cfgSessionsLabel: "Verbundene Sitzungen (Zakiev Player)",
      cfgSessionsHint: "Trennt sofort alle gekoppelten Geräte, ohne deine PIN zu ändern.",
      btnRevokeSessions: "Alle Geräte trennen",
      cfgUiLangLabel: "Sprache der Oberfläche",
      cfgUiLangHint: "Gilt sofort für Zakiev Bridge, den PC-Player und TMDB-Einträge.",
      uiLangAuto: "Auto (Windows-Sprache)",
      cfgAudioLangLabel: "Bevorzugte Audiosprache (PC-Player)",
      cfgAudioLangHint: "Wählt bei mehrsprachigen Videos automatisch die bevorzugte Spur, ohne manuelle Änderungen zu überschreiben.",
      audioLangAuto: "Auto (Windows-Sprache)",
      audioLangFrVff: "Französisch (VFF bevorzugt)",
      audioLangFrVfq: "Französisch (VFQ bevorzugt)",
      audioLangEn: "Englisch (EN)",
      audioLangEs: "Spanisch (ES)",
      audioLangPt: "Portugiesisch (PT)",
      audioLangDe: "Deutsch (DE)",
      audioLangIt: "Italienisch (IT)",
      audioLangJa: "Japanisch (JA)",
      audioLangDefault: "Dateistandard",
      cfgAutoPlayNextLabel: "Nächste Episode automatisch abspielen (Serien)",
      cfgAutoPlayNextHint: "Spielt Serienepisoden automatisch nacheinander ab (niemals Filme).",
      cfgMinimizeToTrayLabel: "Beim Schließen in den Infobereich minimieren",
      cfgMinimizeToTrayHint: "Hält den LAN-Server im Hintergrund aktiv (Rechtsklick auf das Symbol zum Beenden).",
      cfgLaunchAtStartupLabel: "Mit Windows starten",
      cfgLaunchAtStartupHint: "Startet bei der Anmeldung minimiert im Infobereich.",
      cfgTmdbLabel: "Persönlicher TMDB-API-Schlüssel (optional)",
      cfgTmdbPlaceholder: "Leer lassen für integrierten offiziellen Schlüssel",
      cfgTmdbHintDefault: "Im Ruhezustand per Windows DPAPI verschlüsselt.",
      cfgTmdbHintCustom: "Verschlüsselter persönlicher TMDB-Schlüssel aktiv (leer lassen zum Beibehalten oder \"-\" eingeben für offiziellen Schlüssel).",
      cfgTmdbHintBuiltIn: "Integrierter offizieller TMDB-Schlüssel aktiv. Per Windows DPAPI verschlüsselt.",
      cfgTmdbHintEmpty: "Gib deinen persönlichen TMDB-v3-API-Schlüssel ein (verschlüsselt per Windows DPAPI).",
      btnRefreshAllTmdb: "Alle TMDB-Daten neu laden (alte Einträge korrigieren)",
      cfgUpdatesLabel: "GitHub-Updates (verifizierte offizielle Quelle)",
      btnCheckUpdate: "Jetzt prüfen",
      cfgUpdateHintDefault: "Kein Token erforderlich • SHA-256-Prüfung vor Installation.",
      cfgUpdateChecking: "Suche auf GitHub nach Updates...",
      cfgUpdateNewAvailable: "Neue Version {latest} verfügbar!",
      cfgUpdateUpToDate: "Zakiev Bridge ist aktuell (v{current}).",
      btnCancel: "Abbrechen",
      btnSave: "Speichern",
      btnClose: "Schließen",
      btnSearch: "Suchen",
      tmdbModalTitle: "TMDB-Eintrag zuordnen",
      tmdbModalSeriesTitle: "Serie auf TMDB korrigieren",
      tmdbSeriesDesc: "Wendet die gewählte Serie auf alle {count} Episode(n) an und behält Staffeln und Episodennummern bei.",
      tmdbSearchPlaceholder: "Film- oder Serientitel...",
      tmdbSeasonPlaceholder: "Staffel (optional)",
      tmdbEpisodePlaceholder: "Episode (optional)",
      tmdbNoResults: "Keine Ergebnisse.",
      typeSeries: "Serie",
      typeMovie: "Film",
      aboutRepoLabel: "Offizielles Repository:",
      aboutPrivacy: "Datenschutz",
      aboutLegal: "Impressum",
      aboutUsageTitle: "Nutzungshinweis",
      aboutUsageBody: "Zakiev Bridge ist ein persönliches lokales Gateway zum Indexieren und Streamen eigener Videodateien im Heimnetz (LAN) an Zakiev Player. Es stellt keine audiovisuellen Inhalte bereit, hostet oder verbreitet sie nicht.",
      aboutTmdbTitle: "TMDB-Hinweis",
      aboutTmdbBody: "Dieses Produkt verwendet die TMDB-API, wird jedoch weder von TMDB unterstützt noch zertifiziert.",
      aboutLicensesTitle: "Open-Source-Lizenzen",
      aboutLicensesHtml: "• Zakiev Bridge &amp; Zakiev Player — MIT-Lizenz<br />• libmpv (PC-Video-Engine bei Bedarf) — GNU LGPL v3 (<button class=\"link-btn muted\" data-open-url=\"https://mpv.io/\">mpv.io</button>)<br />• Axum, Tokio, Tower, Reqwest, Serde — MIT / Apache-2.0<br />• Rustls &amp; WebPKI Roots — Apache-2.0 / ISC / MIT / MPL-2.0<br />• Tao &amp; Wry (WebView2) — Apache-2.0 / MIT<br />• Argon2, HMAC, SHA-2, Subtle, libloading, sevenz-rust2, Windows-Sys — MIT / Apache-2.0 / ISC",
      engineTitle: "Integrierten Videoplayer aktivieren",
      engineDefaultTarget: "deine Filme und Serien",
      engineDescHtml: "Um <strong id=\"engineTargetTitle\" style=\"color:var(--text);\">deine Filme und Serien</strong> (4K HDR MKV, mehrere Audiospuren, interne Untertitel) direkt in Zakiev Bridge abzuspielen, muss die Open-Source-Engine <strong>libmpv (LGPL)</strong> einmalig heruntergeladen werden (~28,4 MB).",
      engineCleanTitle: "Saubere & verifizierte Installation",
      engineCleanHtml: "• Strenge kryptografische <strong>SHA-256</strong>-Prüfung vor dem Laden<br />• Keine Administratorrechte (UAC) und keine Dateien neben der <code>.exe</code><br />• Speicherort: <code id=\"engineInstallDir\" style=\"word-break:break-all;\">%APPDATA%\\Zakiev Bridge\\engine</code>",
      btnConfirmEngine: "▶ Laden & ansehen",
      enginePrepDownload: "Download wird vorbereitet...",
      engineInstalling: "Installation...",
      engineInstalledToast: "libmpv-Video-Engine installiert!",
      engineInstallError: "Fehler bei der Installation der Video-Engine.",
      updatingFallback: "Aktualisiere...",
      updateErrorFallback: "Update fehlgeschlagen.",
      unitGb: "GB",
      unitMb: "MB",
      watchedTitle: "Gesehen (≥ 95 %)",
      inProgressTitle: "Wird geschaut ({pct} %)",
      emptyLibraryTitle: "Deine Zakiev Bridge-Bibliothek ist leer",
      emptyLibraryDesc: "Ziehe Videodateien oder Ordner hierher oder klicke auf «+ Dateien» / «+ Ordner».",
      emptyFilterTitle: "Keine Medien entsprechen diesem Filter",
      emptyFilterDesc: "Passe deine Suche an oder setze die Filter zurück.",
      badgeSeriesPlaceholder: "SERIE",
      badgeOfflineCount: "{count} offline",
      seasonCountOne: "1 Staffel",
      seasonCountMany: "{count} Staffeln",
      epShort: "{count} Ep.",
      watchTitle: "Ansehen",
      playWatch: "▶ Ansehen",
      playWatchAgain: "▶ Erneut ansehen",
      playResume: "▶ Fortsetzen",
      playResumeAt: "▶ Fortsetzen ({time})",
      playWatchCode: "▶ {code} ansehen",
      playRewatchCode: "▶ {code} erneut ansehen",
      playResumeCodeAt: "▶ {code} fortsetzen ({time})",
      navBackLibrary: "← Bibliothek",
      navBackMosaic: "← Zurück zur Übersicht",
      btnFixTmdbSeries: "TMDB-Eintrag korrigieren (ganze Serie)",
      btnTmdbSeriesShort: "Serien-TMDB",
      seasonHeading: "Staffel {num}",
      episodeCountOne: "1 Episode",
      episodeCountMany: "{count} Episoden",
      onlineRatio: "{online}/{total} online",
      subShort: "{count} UT",
      btnRemove: "Entfernen",
      noTmdbYet: "Noch kein TMDB-Eintrag zugeordnet.",
      directorLabel: "Regie:",
      castLabel: "Besetzung:",
      fileLabel: "Datei:",
      subtitlesCount: "{count} Untertitel",
      driveOffline: "Laufwerk offline",
      btnFromStart: "Von Anfang an",
      btnFixTmdb: "TMDB korrigieren",
      btnRemoveCatalog: "Aus Bibliothek entfernen",
      btnMarkWatched: "Als gesehen markieren",
      btnResetProgress: "Fortschritt zurücksetzen",
      btnPeers: "Andere PCs",
      pcAll: "Alle ({count})",
      pcThisPc: "Dieser PC",
      badgePcMerged: "{count} PCs · vereint",
      peersMergedNote: "Vereinte Bibliotheken",
      peersOneOfflineNote: "{name} offline",
      peersManyOfflineNote: "{count} PCs offline",
      peerOfflineTitle: "{name} ist offline",
      peerOfflineDesc: "{url} ist im lokalen Netzwerk nicht erreichbar. Prüfe, ob Zakiev Bridge auf diesem PC läuft.",
      btnRetryConnection: "↻ Verbindung erneut prüfen",
      btnReconnectPeer: "Neu verbinden (PIN)",
      peerStreamTechHint: "Auf {name} • direktes LAN-Streaming via libmpv",
      peersModalTitle: "Andere Zakiev Bridge-PCs",
      peersModalSub: "Vereine Bibliotheken deiner anderen Windows-PCs im Heimnetz (direkte LAN-Wiedergabe).",
      peersEmptyList: "Kein anderer PC gespeichert. Verbinde einen erkannten Zakiev Bridge unten oder füge eine IP-Adresse hinzu.",
      peerStatusOnline: "Online",
      peerStatusOffline: "Offline",
      peerStatusAuthReq: "PIN erforderlich",
      peerVideoCount: "{count} Video(s)",
      peerSessionActive: "Sitzung aktiv",
      peerUnreachable: "Nicht erreichbar",
      peerBtnRetry: "Erneut",
      peerBtnReconnect: "Verbinden",
      peerVisibleShown: "Angezeigt",
      peerVisibleHidden: "Ausgeblendet",
      peerMenuRefresh: "↻ Aktualisieren",
      peerMenuRename: "✎ Umbenennen",
      peerMenuEdit: "⚙ Adresse / PIN ändern",
      peerMenuRemove: "✕ Entfernen",
      peerDiscoveryScanning: "Suche im lokalen Netzwerk...",
      peerDiscoveryFound: "{count} Zakiev Bridge im Netzwerk erkannt",
      peerDiscoveryNone: "Kein anderer Zakiev Bridge im WLAN / LAN erkannt",
      peerBtnScan: "Suchen",
      peerAlreadyAdded: "Bereits verbunden",
      peerBtnConnect: "+ Verbinden",
      peerPinPlaceholder: "PIN von {name}...",
      peerBtnValidate: "Bestätigen",
      peerGuardNoteHtml: "<strong>Anti-Loop-Schutz:</strong> Videos anderer PCs bleiben strikt lokal in diesem Fenster (werden nie über deinen eigenen LAN-Server weitergeleitet). Sitzungen per Windows DPAPI verschlüsselt.",
      peerBtnAddManual: "+ PC manuell hinzufügen",
      peerManualUrlPlaceholder: "z. B. 192.168.1.42:8765",
      peerManualPinPlaceholder: "PIN-Code",
      peerManualNamePlaceholder: "Name (optional)",
      peerBtnAdd: "Hinzufügen",
      peerRenamePlaceholder: "Neuer PC-Name...",
      peerEditPinPlaceholder: "Neue PIN (optional)",
      peerConnecting: "Verbinde...",
      btnDone: "Fertig",
      cfgTmdbEnabledLabel: "TMDB-Poster & Infos aktivieren",
      cfgTmdbEnabledHint: "Lädt automatisch Poster, Beschreibungen und Episodentitel von TMDB.",
      portableTipBadge: "Aus Downloads gestartet",
      portableTipTitle: "Gut zu wissen: keine Installation nötig",
      portableTipBodyHtml: "Die gerade heruntergeladene Datei <strong>ist direkt die Zakiev-Bridge-App</strong> (kein Installer): Öffne einfach diese Datei, wenn du das Programm nutzen möchtest.",
      portableTipPathLabel: "Aktueller Speicherort",
      portableTipHintHtml: "<strong>Tipp:</strong> Für eine einfachere Nutzung (und falls du deinen Downloads-Ordner gelegentlich leerst) kannst du sie an einen beliebigen Ort verschieben, z. B. auf den <strong>Desktop</strong> oder in <strong>Dokumente</strong>.",
      portableTipOnce: "Wird nur einmal angezeigt",
      portableTipOpenFolder: "Ordner öffnen",
      portableTipDismiss: "Verstanden",
      netSignalWifiTitle: "WLAN-Signal des Servers: {detail}",
      netSignalEthTitle: "Kabelgebundene Ethernet-Verbindung ({detail})",
      netSignalEthShort: "Kabel",
      netSignalOfflineTitle: "Kein lokales Netzwerk erkannt",
    },
    it: {
      brandSub: "Bridge PC Windows per Zakiev Player",
      brandHomeTitle: "Torna alla home della libreria",
      btnPickFiles: "+ File",
      btnPickFolder: "+ Cartella",
      btnRescan: "Aggiorna",
      btnSettings: "Impostazioni",
      btnAbout: "Info",
      updateAvailable: "Aggiornamento disponibile",
      updateAvailableDyn: "Aggiornamento {latest} disponibile (attuale: v{current})",
      updatePatchAvailableDyn: "Correzione disponibile per v{current} (patch #{patch})",
      updateSubtitle: "Aggiornamento ufficiale verificato (SHA-256) • Riavvio automatico.",
      btnInstallUpdate: "Installa ora",
      btnInstallAnyway: "Installa comunque",
      updateConnectedWarnOne: "⚠ 1 dispositivo connesso. Installare ora interromperà la connessione.",
      updateConnectedWarnMany: "⚠ {count} dispositivi connessi. Installare ora interromperà le connessioni.",
      cfgUpdateAutoInstalling: "Aggiornamento trovato — download e installazione automatici...",
      cfgSubLangLabel: "Lingua sottotitoli preferita (lettore PC)",
      cfgSubLangHint: "Seleziona automaticamente la traccia sottotitoli corrispondente all'apertura, senza sovrascrivere le scelte manuali.",
      subLangOff: "Disattivati",
      subLangForced: "Solo forzati",
      subLangFr: "Francese (FR)",
      cfgAutoScanLabel: "Rilevamento automatico nuovi file (ogni 5 min)",
      cfgAutoScanHint: "Aggiunge automaticamente i nuovi film ed episodi dalle cartelle della libreria in background.",
      cfgWatchedFoldersLabel: "Cartelle della libreria",
      cfgWatchedFoldersHint: "Rimuovere una cartella rimuove i suoi video da Zakiev Bridge e interrompe il rilevamento automatico, senza eliminare nulla dal disco.",
      cfgWatchedFoldersEmpty: "Nessuna cartella aggiunta al momento (aggiungine una con + Cartella).",
      btnRemoveFolderTitle: "Rimuovi questa cartella e i suoi video dall'app",
      btnClearLibrary: "Svuota tutta la libreria",
      btnClearLibraryConfirm: "Clicca di nuovo per confermare (file su disco intatti)",
      continueWatchingTitle: "Continua a guardare",
      continueRemaining: "{time} rimanenti",
      btnOpenFolder: "Apri cartella",
      btnReleasePage: "Vedi su GitHub",
      preparing: "Preparazione...",
      lanStatusActive: "Server LAN attivo — pronto per Zakiev Player",
      lanStatusOffline: "Porta LAN {port} non disponibile — chiudi l'altra istanza e riavvia",
      lanHint: "Rilevamento automatico su Wi-Fi (UDP 8766) oppure inserisci questo indirizzo in Zakiev Player:",
      pinLabel: "Codice PIN di accesso",
      pinShow: "Mostra",
      pinHide: "Nascondi",
      pinToggleTitle: "Mostra o nascondi",
      pinCopy: "Copia",
      pinCopyTitle: "Copia PIN",
      pinNew: "Nuovo",
      pinNewTitle: "Genera nuovo PIN",
      pinCopiedToast: "Codice PIN copiato!",
      pinFallbackToast: "PIN: {pin}",
      statOnline: "Online",
      statOffline: "Offline",
      clientsZero: "0 dispositivi connessi",
      clientsOne: "1 dispositivo connesso",
      clientsMany: "{count} dispositivi connessi",
      headerCollapse: "▲ Riduci",
      headerExpand: "▼ Espandi",
      headerCollapseTitle: "Passa alla vista compatta",
      headerExpandTitle: "Espandi pannello di connessione",
      compactTmdbBtn: "TMDB",
      dropHintHtml: "<strong>Trascinamento attivo:</strong> trascina film, serie o cartelle in questa finestra. Nessun file viene copiato.",
      btnRefreshTmdb: "Completa TMDB",
      searchPlaceholder: "Cerca film, serie o cartella...",
      filterAll: "Tutti",
      filterMovies: "Film",
      filterSeries: "Serie",
      filterOnline: "Online",
      filterOffline: "Offline",
      filterNoTmdb: "Senza TMDB",
      sortTitle: "Ordina per",
      sortTitleAz: "Titolo A–Z",
      sortRecent: "Recenti",
      sortRating: "Voto TMDB",
      sortYear: "Anno",
      footerPrefix: "Un progetto",
      footerMid: "• di",
      footerAbout: "Zakiev Bridge • Info e note legali",
      dropOverlayTitle: "Rilascia qui i tuoi film o cartelle",
      dropOverlayDesc: "Importazione istantanea senza copie su disco + metadati TMDB automatici.",
      settingsTitle: "Impostazioni — Zakiev Bridge",
      cfgServerNameLabel: "Nome mostrato sulla rete Wi-Fi",
      cfgPinLabel: "Nuovo codice PIN (lascia vuoto per mantenere l'attuale)",
      cfgPinPlaceholder: "Minimo 6 caratteri",
      cfgPinHint: "Archiviato con hash (Argon2id) e crittografato localmente via Windows DPAPI.",
      cfgSessionsLabel: "Sessioni connesse (Zakiev Player)",
      cfgSessionsHint: "Disconnette subito tutti i dispositivi associati senza cambiare il PIN.",
      btnRevokeSessions: "Disconnetti tutti i dispositivi",
      cfgUiLangLabel: "Lingua dell'interfaccia",
      cfgUiLangHint: "Si applica subito a Zakiev Bridge, al lettore PC e alle schede TMDB.",
      uiLangAuto: "Auto (lingua di Windows)",
      cfgAudioLangLabel: "Lingua audio preferita (lettore PC)",
      cfgAudioLangHint: "Seleziona automaticamente la traccia preferita nei video multi-audio senza sovrascrivere le scelte manuali.",
      audioLangAuto: "Auto (lingua di Windows)",
      audioLangFrVff: "Francese (priorità VFF)",
      audioLangFrVfq: "Francese (priorità VFQ)",
      audioLangEn: "Inglese (EN)",
      audioLangEs: "Spagnolo (ES)",
      audioLangPt: "Portoghese (PT)",
      audioLangDe: "Tedesco (DE)",
      audioLangIt: "Italiano (IT)",
      audioLangJa: "Giapponese (JA)",
      audioLangDefault: "Predefinito del file",
      cfgAutoPlayNextLabel: "Riproduzione automatica episodio successivo (serie)",
      cfgAutoPlayNextHint: "Avvia automaticamente l'episodio successivo nelle serie (mai nei film).",
      cfgMinimizeToTrayLabel: "Riduci nell'area di notifica alla chiusura",
      cfgMinimizeToTrayHint: "Mantiene attivo il server LAN in background (clic destro sull'icona per uscire).",
      cfgLaunchAtStartupLabel: "Avvia con Windows",
      cfgLaunchAtStartupHint: "Si avvia ridotto nell'area di notifica all'accesso.",
      cfgTmdbLabel: "Chiave API TMDB personale (opzionale)",
      cfgTmdbPlaceholder: "Lascia vuoto per usare la chiave ufficiale integrata",
      cfgTmdbHintDefault: "Crittografata a riposo via Windows DPAPI.",
      cfgTmdbHintCustom: "Chiave TMDB personale crittografata attiva (lascia vuoto per mantenerla o inserisci \"-\" per tornare alla chiave ufficiale).",
      cfgTmdbHintBuiltIn: "Chiave TMDB ufficiale integrata attiva. Crittografata a riposo via Windows DPAPI.",
      cfgTmdbHintEmpty: "Inserisci la tua chiave API TMDB v3 personale (crittografata via Windows DPAPI).",
      btnRefreshAllTmdb: "Riscansiona tutto TMDB (correggi vecchie schede)",
      cfgUpdatesLabel: "Aggiornamenti GitHub (fonte ufficiale verificata)",
      btnCheckUpdate: "Controlla ora",
      cfgUpdateHintDefault: "Nessun token richiesto • Verifica SHA-256 prima dell'installazione.",
      cfgUpdateChecking: "Controllo aggiornamenti su GitHub...",
      cfgUpdateNewAvailable: "Nuova versione {latest} disponibile!",
      cfgUpdateUpToDate: "Zakiev Bridge è aggiornato (v{current}).",
      btnCancel: "Annulla",
      btnSave: "Salva",
      btnClose: "Chiudi",
      btnSearch: "Cerca",
      tmdbModalTitle: "Associa scheda TMDB",
      tmdbModalSeriesTitle: "Correggi serie su TMDB",
      tmdbSeriesDesc: "Applicherà la serie scelta a tutti i {count} episodio/i mantenendo stagioni e numeri di episodio.",
      tmdbSearchPlaceholder: "Titolo del film o della serie...",
      tmdbSeasonPlaceholder: "Stagione (opzionale)",
      tmdbEpisodePlaceholder: "Episodio (opzionale)",
      tmdbNoResults: "Nessun risultato.",
      typeSeries: "Serie",
      typeMovie: "Film",
      aboutRepoLabel: "Repository ufficiale:",
      aboutPrivacy: "Informativa sulla privacy",
      aboutLegal: "Note legali",
      aboutUsageTitle: "Condizioni d'uso",
      aboutUsageBody: "Zakiev Bridge è un gateway locale personale per indicizzare e trasmettere i tuoi file video sulla rete locale (LAN) verso Zakiev Player. Non fornisce, ospita né distribuisce contenuti audiovisivi.",
      aboutTmdbTitle: "Attribuzione TMDB",
      aboutTmdbBody: "Questo prodotto utilizza l'API TMDB ma non è approvato né certificato da TMDB.",
      aboutLicensesTitle: "Licenze open-source",
      aboutLicensesHtml: "• Zakiev Bridge &amp; Zakiev Player — Licenza MIT<br />• libmpv (motore video PC on-demand) — GNU LGPL v3 (<button class=\"link-btn muted\" data-open-url=\"https://mpv.io/\">mpv.io</button>)<br />• Axum, Tokio, Tower, Reqwest, Serde — MIT / Apache-2.0<br />• Rustls &amp; WebPKI Roots — Apache-2.0 / ISC / MIT / MPL-2.0<br />• Tao &amp; Wry (WebView2) — Apache-2.0 / MIT<br />• Argon2, HMAC, SHA-2, Subtle, libloading, sevenz-rust2, Windows-Sys — MIT / Apache-2.0 / ISC",
      engineTitle: "Attiva il lettore video integrato",
      engineDefaultTarget: "i tuoi film e serie",
      engineDescHtml: "Per riprodurre <strong id=\"engineTargetTitle\" style=\"color:var(--text);\">i tuoi film e serie</strong> (MKV 4K HDR, multi-audio, sottotitoli interni) direttamente in Zakiev Bridge, il motore open-source <strong>libmpv (LGPL)</strong> va scaricato una sola volta (~28,4 MB).",
      engineCleanTitle: "Installazione pulita e verificata",
      engineCleanHtml: "• Verifica crittografica <strong>SHA-256</strong> rigorosa prima del caricamento<br />• Nessun permesso amministratore (UAC) e nessun file creato accanto all'<code>.exe</code><br />• Percorso: <code id=\"engineInstallDir\" style=\"word-break:break-all;\">%APPDATA%\\Zakiev Bridge\\engine</code>",
      btnConfirmEngine: "▶ Scarica e guarda",
      enginePrepDownload: "Preparazione download...",
      engineInstalling: "Installazione...",
      engineInstalledToast: "Motore video libmpv installato!",
      engineInstallError: "Errore durante l'installazione del motore video.",
      updatingFallback: "Aggiornamento...",
      updateErrorFallback: "Errore di aggiornamento.",
      unitGb: "GB",
      unitMb: "MB",
      watchedTitle: "Visto (≥ 95%)",
      inProgressTitle: "In corso ({pct}%)",
      emptyLibraryTitle: "La tua libreria Zakiev Bridge è vuota",
      emptyLibraryDesc: "Trascina file video o cartelle qui, oppure fai clic su «+ File» / «+ Cartella».",
      emptyFilterTitle: "Nessun elemento corrisponde a questo filtro",
      emptyFilterDesc: "Modifica la ricerca o reimposta i filtri.",
      badgeSeriesPlaceholder: "SERIE",
      badgeOfflineCount: "{count} offline",
      seasonCountOne: "1 stagione",
      seasonCountMany: "{count} stagioni",
      epShort: "{count} ep.",
      watchTitle: "Guarda",
      playWatch: "▶ Guarda",
      playWatchAgain: "▶ Guarda di nuovo",
      playResume: "▶ Riprendi",
      playResumeAt: "▶ Riprendi ({time})",
      playWatchCode: "▶ Guarda {code}",
      playRewatchCode: "▶ Rivedi {code}",
      playResumeCodeAt: "▶ Riprendi {code} ({time})",
      navBackLibrary: "← Libreria",
      navBackMosaic: "← Torna alla libreria",
      btnFixTmdbSeries: "Correggi scheda TMDB (intera serie)",
      btnTmdbSeriesShort: "TMDB serie",
      seasonHeading: "Stagione {num}",
      episodeCountOne: "1 episodio",
      episodeCountMany: "{count} episodi",
      onlineRatio: "{online}/{total} online",
      subShort: "{count} SUB",
      btnRemove: "Rimuovi",
      noTmdbYet: "Nessuna scheda TMDB associata al momento.",
      directorLabel: "Regia:",
      castLabel: "Cast:",
      fileLabel: "File:",
      subtitlesCount: "{count} sottotitolo/i",
      driveOffline: "Disco offline",
      btnFromStart: "Dall'inizio",
      btnFixTmdb: "Correggi scheda TMDB",
      btnRemoveCatalog: "Rimuovi dalla libreria",
      btnMarkWatched: "Segna come visto",
      btnResetProgress: "Azzera avanzamento",
      btnPeers: "Altri PC",
      pcAll: "Tutti ({count})",
      pcThisPc: "Questo PC",
      badgePcMerged: "{count} PC · uniti",
      peersMergedNote: "Librerie unite",
      peersOneOfflineNote: "{name} offline",
      peersManyOfflineNote: "{count} PC offline",
      peerOfflineTitle: "{name} è offline",
      peerOfflineDesc: "Impossibile raggiungere {url} sulla rete locale. Verifica che Zakiev Bridge sia aperto su questo PC.",
      btnRetryConnection: "↻ Riprova connessione",
      btnReconnectPeer: "Riconnetti (PIN)",
      peerStreamTechHint: "Su {name} • streaming LAN diretto via libmpv",
      peersModalTitle: "Altri PC Zakiev Bridge",
      peersModalSub: "Unisci le librerie degli altri tuoi PC Windows sulla rete locale (streaming LAN diretto).",
      peersEmptyList: "Nessun altro PC salvato. Connetti un Zakiev Bridge rilevato qui sotto o aggiungi un indirizzo IP.",
      peerStatusOnline: "Online",
      peerStatusOffline: "Offline",
      peerStatusAuthReq: "PIN richiesto",
      peerVideoCount: "{count} video",
      peerSessionActive: "Sessione attiva",
      peerUnreachable: "Irraggiungibile",
      peerBtnRetry: "Riprova",
      peerBtnReconnect: "Riconnetti",
      peerVisibleShown: "Visibile",
      peerVisibleHidden: "Nascosto",
      peerMenuRefresh: "↻ Aggiorna",
      peerMenuRename: "✎ Rinomina",
      peerMenuEdit: "⚙ Modifica indirizzo / PIN",
      peerMenuRemove: "✕ Rimuovi",
      peerDiscoveryScanning: "Ricerca sulla rete locale...",
      peerDiscoveryFound: "{count} Zakiev Bridge rilevato/i in rete",
      peerDiscoveryNone: "Nessun altro Zakiev Bridge rilevato su Wi-Fi / LAN",
      peerBtnScan: "Scansiona",
      peerAlreadyAdded: "Già connesso",
      peerBtnConnect: "+ Connetti",
      peerPinPlaceholder: "Codice PIN su {name}...",
      peerBtnValidate: "Conferma",
      peerGuardNoteHtml: "<strong>Sicurezza anti-loop:</strong> i video degli altri PC restano strettamente locali a questa finestra (mai ritrasmessi nel tuo server LAN). Sessioni crittografate via Windows DPAPI.",
      peerBtnAddManual: "+ Aggiungi PC manualmente",
      peerManualUrlPlaceholder: "Es. 192.168.1.42:8765",
      peerManualPinPlaceholder: "Codice PIN",
      peerManualNamePlaceholder: "Nome (opzionale)",
      peerBtnAdd: "Aggiungi",
      peerRenamePlaceholder: "Nuovo nome PC...",
      peerEditPinPlaceholder: "Nuovo PIN (opzionale)",
      peerConnecting: "Connessione...",
      btnDone: "Fine",
      cfgTmdbEnabledLabel: "Attiva locandine e info TMDB",
      cfgTmdbEnabledHint: "Scarica automaticamente locandine, trame e titoli degli episodi da TMDB.",
      portableTipBadge: "Avviato da Download",
      portableTipTitle: "Buono a sapersi: nessuna installazione necessaria",
      portableTipBodyHtml: "Il file che hai appena scaricato <strong>è direttamente l'app Zakiev Bridge</strong> (non un programma di installazione): è questo il file da aprire ogni volta che vuoi usarlo.",
      portableTipPathLabel: "Posizione attuale",
      portableTipHintHtml: "<strong>Suggerimento:</strong> per un utilizzo più semplice (e se a volte svuoti la cartella Download), puoi spostarlo dove preferisci, ad esempio sul <strong>Desktop</strong> o in <strong>Documenti</strong>.",
      portableTipOnce: "Mostrato una sola volta",
      portableTipOpenFolder: "Apri la sua cartella",
      portableTipDismiss: "Capito",
      netSignalWifiTitle: "Segnale Wi-Fi del server: {detail}",
      netSignalEthTitle: "Connessione cavo Ethernet ({detail})",
      netSignalEthShort: "Cavo",
      netSignalOfflineTitle: "Nessuna rete locale rilevata",
    },
  };

  function t(key, vars = null) {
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
      el.textContent = t(el.dataset.i18n);
    });
    document.querySelectorAll("[data-i18n-html]").forEach((el) => {
      el.innerHTML = t(el.dataset.i18nHtml);
    });
    document.querySelectorAll("[data-i18n-placeholder]").forEach((el) => {
      el.placeholder = t(el.dataset.i18nPlaceholder);
    });
    document.querySelectorAll("[data-i18n-title]").forEach((el) => {
      el.title = t(el.dataset.i18nTitle);
    });
  }

  const VALID_SORTS = new Set(["title", "recent", "rating", "year"]);
  let savedSort = "title";
  try {
    const s = localStorage.getItem("zakiev_sort_by");
    if (s && VALID_SORTS.has(s)) savedSort = s;
  } catch (_) {}

  const state = {
    serverName: "Zakiev Bridge",
    version: "2.5.0",
    patchRev: 0,
    port: 8765,
    lanOnline: true,
    lanUrls: [],
    netSignal: null,
    connectedClients: 0,
    compactHeaderMode: null, // null = auto-collapse on first connected device, boolean = user pinned
    headerCompact: false,
    pin: "",
    pinRevealed: false,
    pinUserToggled: false,
    hasBuiltInTmdb: false,
    hasCustomTmdb: false,
    tmdbEnabled: true,
    uiLanguage: "auto",
    preferredAudioLang: "auto",
    preferredSubtitleLang: "default",
    autoPlayNextEpisode: true,
    autoScanFolders: true,
    watchedFolders: [],
    minimizeToTray: true,
    launchAtStartup: false,
    officialRepo: "exandersfr/zakiev-player",
    items: [],
    peers: [],
    peerItems: [],
    selectedPc: "all", // "all" | "local" | <peerId>
    discoveredPeers: [],
    discoveringPeers: false,
    openKebabPeerId: null,
    peerInlineMode: null, // null | { type: "rename" | "edit", peerId: string }
    discoveredPinServerId: null,
    peerBusy: false,
    peerError: "",
    filter: "all",
    sortBy: savedSort,
    search: "",
    // Navigation drill-down:
    // { mode: "root" }
    // { mode: "series", seriesKey: string }
    // { mode: "season", seriesKey: string, seasonNumber: number }
    // { mode: "detail", itemId: string, backSeriesKey?: string, backSeasonNumber?: number }
    nav: { mode: "root" },
    updateInfo: null,
    updateAutoInstalling: false,
    updateConnectedWarn: 0,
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

  let titleCollator = new Intl.Collator(currentLang, { sensitivity: "base", numeric: true });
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
    if (gb >= 1) return `${gb.toFixed(2)} ${t("unitGb")}`;
    const mb = bytes / (1024 * 1024);
    return `${mb.toFixed(0)} ${t("unitMb")}`;
  }

  function renderWatchProgressBar(progress) {
    const pos = Number(progress?.positionMs || 0);
    const dur = Number(progress?.durationMs || 0);
    if (pos <= 0) return "";
    if (dur > 0 && pos / dur >= 0.95) {
      return `<div class="watch-progress-track" title="${escapeHtml(t("watchedTitle"))}"><div class="watch-progress-fill completed" style="width:100%"></div></div>`;
    }
    const startThreshold = dur > 0 ? Math.max(1000, Math.min(dur * 0.05, 180000)) : 180000;
    if (pos < startThreshold) return "";
    const pct = dur > 0 ? Math.min(100, Math.max(4, (pos / dur) * 100)) : 8;
    return `<div class="watch-progress-track" title="${escapeHtml(t("inProgressTitle", { pct: Math.round(pct) }))}"><div class="watch-progress-fill in-progress" style="width:${pct.toFixed(1)}%"></div></div>`;
  }

  function normalizeSeriesTitleKey(raw) {
    const base = String(raw || "")
      .normalize("NFD")
      .replace(/[\u0300-\u036f]/g, "")
      .toLowerCase()
      .replace(/[^\p{L}\p{N}]+/gu, " ")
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
          latestAddedAt: Number(item.addedAt || 0),
          seasonsMap: new Map(),
          episodes: [],
          sourceIds: new Set(),
          sourceNames: new Map(),
          hasLocalItems: false,
        };
        seriesMap.set(key, group);
      }
      const srcId = item.sourcePeerId || "local";
      const srcName = item.sourcePeerName || t("pcThisPc");
      group.sourceIds.add(srcId);
      group.sourceNames.set(srcId, srcName);
      if (!item.sourcePeerId) group.hasLocalItems = true;
      const itemAdded = Number(item.addedAt || 0);
      if (itemAdded > group.latestAddedAt) group.latestAddedAt = itemAdded;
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
      const sortedEpisodes = seasons.flatMap((sec) => sec.episodes);
      const onlineCount = sortedEpisodes.filter((e) => e.item.isAvailable).length;
      const offlineCount = sortedEpisodes.length - onlineCount;
      const hasAnyNoTmdb = sortedEpisodes.some((e) => !e.item.tmdb);
      const firstSrcId = s.sourceIds.values().next().value || "local";
      const singleSourceName = s.sourceNames.get(firstSrcId) || t("pcThisPc");
      return {
        ...s,
        episodes: sortedEpisodes,
        seasons,
        onlineCount,
        offlineCount,
        hasAnyNoTmdb,
        isAnyOnline: onlineCount > 0,
        singleSourceId: firstSrcId,
        singleSourceName,
      };
    });

    const allEntries = [...seriesList, ...movies];
    allEntries.sort((a, b) => {
      const ta = a.type === "series" ? a.title : (a.item.tmdb?.title || a.item.title);
      const tb = b.type === "series" ? b.title : (b.item.tmdb?.title || b.item.title);
      if (state.sortBy === "recent") {
        const ra = a.type === "series" ? (a.latestAddedAt || 0) : Number(a.item.addedAt || 0);
        const rb = b.type === "series" ? (b.latestAddedAt || 0) : Number(b.item.addedAt || 0);
        if (rb !== ra) return rb - ra;
      } else if (state.sortBy === "rating") {
        const ra = Number(a.type === "series" ? (a.rating || 0) : (a.item.tmdb?.rating || 0));
        const rb = Number(b.type === "series" ? (b.rating || 0) : (b.item.tmdb?.rating || 0));
        if (rb !== ra) return rb - ra;
      } else if (state.sortBy === "year") {
        const ya = parseInt(a.type === "series" ? (a.year || "0") : (a.item.tmdb?.year || "0"), 10) || 0;
        const yb = parseInt(b.type === "series" ? (b.year || "0") : (b.item.tmdb?.year || "0"), 10) || 0;
        if (yb !== ya) return yb - ya;
      }
      return titleCollator.compare(ta, tb);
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

  function formatClientsLabel(count) {
    const n = Number(count || 0);
    if (n <= 0) return t("clientsZero");
    if (n === 1) return t("clientsOne");
    return t("clientsMany", { count: n });
  }

  function formatLinkSpeed(mbps) {
    const n = Number(mbps || 0);
    if (n >= 1000) {
      const gbps = n / 1000;
      return `${Number.isInteger(gbps) ? gbps : gbps.toFixed(1)} Gbps`;
    }
    return n > 0 ? `${n} Mbps` : "";
  }

  function renderNetSignalPill() {
    const el = document.getElementById("netSignalPill");
    if (!el) return;
    const sig = state.netSignal;
    if (!sig || !sig.kind) {
      el.className = "net-signal-pill";
      el.innerHTML = "";
      el.title = "";
      return;
    }
    const speedStr = formatLinkSpeed(sig.linkMbps);
    if (sig.kind === "ethernet") {
      const label = speedStr || t("netSignalEthShort");
      el.className = "net-signal-pill visible good";
      el.title = t("netSignalEthTitle", { detail: speedStr || t("netSignalEthShort") });
      el.innerHTML = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="4" width="18" height="12" rx="2"/><path d="M7 8v2M10 8v2M14 8v2M17 8v2M12 16v4M8 20h8"/></svg><span>${escapeHtml(label)}</span>`;
      return;
    }
    if (sig.kind === "wifi") {
      const hasPct = typeof sig.signalPct === "number" && Number.isFinite(sig.signalPct);
      const pct = hasPct ? Math.max(0, Math.min(100, Math.round(sig.signalPct))) : null;
      let levelClass = "good";
      let bars = 3;
      if (pct !== null) {
        if (pct < 40) { levelClass = "bad"; bars = 1; }
        else if (pct < 70) { levelClass = "warn"; bars = 2; }
        else { levelClass = "good"; bars = 3; }
      } else if (sig.linkMbps > 0 && sig.linkMbps < 72) {
        levelClass = "warn";
        bars = 2;
      }
      const op2 = bars >= 2 ? "1" : "0.28";
      const op3 = bars >= 3 ? "1" : "0.28";
      const text = pct !== null ? `${pct}%` : (speedStr || "Wi-Fi");
      const detail = pct !== null
        ? (speedStr ? `${pct}% (${speedStr})` : `${pct}%`)
        : (speedStr || "Wi-Fi");
      el.className = `net-signal-pill visible ${levelClass}`;
      el.title = t("netSignalWifiTitle", { detail });
      el.innerHTML = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 8.82a15 15 0 0 1 20 0" opacity="${op3}"/><path d="M5 12.86a10 10 0 0 1 14 0" opacity="${op2}"/><path d="M8.5 16.43a5 5 0 0 1 7 0"/><circle cx="12" cy="20" r="1.2" fill="currentColor" stroke="none"/></svg><span>${escapeHtml(text)}</span>`;
      return;
    }
    el.className = "net-signal-pill visible bad";
    el.title = t("netSignalOfflineTitle");
    el.innerHTML = `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 2l20 20"/><path d="M8.5 16.43a5 5 0 0 1 7 0"/><circle cx="12" cy="20" r="1.2" fill="currentColor" stroke="none"/></svg>`;
  }

  function renderHeaderAndConnection() {
    document.getElementById("brandServerName").textContent = state.serverName || "Zakiev Bridge";
    document.getElementById("versionPill").textContent = `v${state.version}`;
    renderNetSignalPill();
    document.getElementById("aboutVersion").textContent = state.patchRev > 0
      ? `Version ${state.version} (patch #${state.patchRev})`
      : `Version ${state.version}`;
    document.getElementById("cfgOfficialRepo").textContent = state.officialRepo;

    const lanLed = document.getElementById("lanLed");
    const lanText = document.getElementById("lanStatusText");
    if (lanLed && lanText) {
      lanLed.classList.toggle("offline", !state.lanOnline);
      lanText.textContent = state.lanOnline
        ? t("lanStatusActive")
        : t("lanStatusOffline", { port: state.port });
    }
    const compactLanLed = document.getElementById("compactLanLed");
    if (compactLanLed) {
      compactLanLed.classList.toggle("offline", !state.lanOnline);
    }

    const lanWrap = document.getElementById("lanUrls");
    lanWrap.innerHTML = "";
    const urls = state.lanUrls.length > 0 ? state.lanUrls : [`http://127.0.0.1:${state.port}`];
    urls.forEach((u) => {
      const span = document.createElement("span");
      span.className = "lan-chip";
      span.textContent = u;
      lanWrap.appendChild(span);
    });
    const compactUrlEl = document.getElementById("compactLanUrl");
    if (compactUrlEl) {
      compactUrlEl.textContent = urls[0];
    }

    const pinText = state.pinRevealed
      ? (state.pin || "—")
      : (state.pin ? "•".repeat(state.pin.length) : "—");
    const toggleLabel = state.pinRevealed ? t("pinHide") : t("pinShow");
    document.getElementById("pinDisplay").textContent = pinText;
    document.getElementById("btnTogglePin").textContent = toggleLabel;
    const compactPinEl = document.getElementById("compactPinDisplay");
    const compactToggleEl = document.getElementById("btnCompactTogglePin");
    if (compactPinEl) compactPinEl.textContent = pinText;
    if (compactToggleEl) compactToggleEl.textContent = toggleLabel;

    const clientsText = formatClientsLabel(state.connectedClients);
    const hasClients = Number(state.connectedClients || 0) > 0;
    ["clientsBadge", "compactClientsBadge"].forEach((id) => {
      const el = document.getElementById(id);
      if (el) {
        el.textContent = clientsText;
        el.classList.toggle("active", hasClients);
      }
    });

    const online = state.items.filter((i) => i.isAvailable).length;
    const offline = state.items.length - online;
    document.getElementById("statOnline").textContent = String(online);
    document.getElementById("statOffline").textContent = String(offline);
    const cOn = document.getElementById("compactStatOnline");
    const cOff = document.getElementById("compactStatOffline");
    if (cOn) cOn.textContent = String(online);
    if (cOff) cOff.textContent = String(offline);

    const compact = Boolean(state.headerCompact);
    const compactBar = document.getElementById("compactHeaderBar");
    const connectCard = document.getElementById("connectCard");
    const dropHint = document.getElementById("dropHint");
    if (compactBar) compactBar.classList.toggle("visible", compact);
    if (connectCard) connectCard.classList.toggle("header-hidden", compact);
    if (dropHint) dropHint.classList.toggle("header-hidden", compact);

    renderPeersTopAndChips();
  }

  function getVisiblePeers() {
    return state.peers.filter((p) => p.visible);
  }

  function getScopedItems() {
    if (state.selectedPc === "local") return state.items;
    if (state.selectedPc === "all") return state.items.concat(state.peerItems);
    return state.peerItems.filter((i) => i.sourcePeerId === state.selectedPc);
  }

  function selectPcSource(pcId) {
    state.selectedPc = pcId || "all";
    state.nav = { mode: "root" };
    rebuildCatalogCache();
    renderPeersTopAndChips();
    renderCatalog();
  }

  function renderPeersTopAndChips() {
    const btnPeers = document.getElementById("btnPeers");
    const pill = document.getElementById("peerCountPill");
    const totalPeers = state.peers.length;
    const visiblePeers = getVisiblePeers();

    if (btnPeers && pill) {
      if (totalPeers === 0) {
        btnPeers.classList.add("zero");
        pill.style.display = "none";
      } else {
        const onlineVisible = visiblePeers.filter((p) => p.online).length;
        btnPeers.classList.remove("zero");
        pill.style.display = "inline-flex";
        pill.classList.toggle("amber", onlineVisible === 0);
        pill.textContent = `${onlineVisible}/${totalPeers}`;
      }
    }

    const compactSep = document.getElementById("compactPcSep");
    const compactChips = document.getElementById("compactPcChips");
    const compactStats = document.getElementById("compactStatsWrap");
    const expStrip = document.getElementById("connectPcStrip");
    const expChips = document.getElementById("expandedPcChips");
    const expNote = document.getElementById("expandedPcNote");

    const showMultiBar = visiblePeers.length > 0;
    if (!showMultiBar) {
      if (compactSep) compactSep.style.display = "none";
      if (compactChips) {
        compactChips.style.display = "none";
        compactChips.innerHTML = "";
      }
      if (compactStats) compactStats.style.display = "inline-flex";
      if (expStrip) expStrip.style.display = "none";
      return;
    }

    if (compactSep) compactSep.style.display = "block";
    if (compactChips) compactChips.style.display = "flex";
    if (compactStats) compactStats.style.display = "none";
    if (expStrip) expStrip.style.display = "flex";

    const totalCount = state.items.length + state.peerItems.length;
    let chipsHtml = `<button type="button" class="pc-chip ${state.selectedPc === "all" ? "active" : ""}" data-select-pc="all">${escapeHtml(t("pcAll", { count: totalCount }))}</button>`;
    chipsHtml += `<button type="button" class="pc-chip ${state.selectedPc === "local" ? "active" : ""}" data-select-pc="local"><span class="dot-sm green"></span>${escapeHtml(t("pcThisPc"))}</button>`;
    visiblePeers.forEach((p) => {
      const cls = `pc-chip ${!p.online ? "offline" : ""} ${state.selectedPc === p.id ? "active" : ""}`;
      const titleText = p.online
        ? `${p.name} — ${t("peerVideoCount", { count: p.itemCount })}`
        : `${p.name} — ${p.authRequired ? t("peerStatusAuthReq") : t("peerStatusOffline")}`;
      chipsHtml += `<button type="button" class="${cls}" data-select-pc="${escapeHtml(p.id)}" title="${escapeHtml(titleText)}"><span class="dot-sm ${p.online ? "green" : "amber"}"></span>${escapeHtml(p.name)}</button>`;
    });

    if (compactChips) compactChips.innerHTML = chipsHtml;
    if (expChips) expChips.innerHTML = chipsHtml;

    if (expNote) {
      const offlinePeers = visiblePeers.filter((p) => !p.online);
      if (offlinePeers.length === 0) {
        expNote.style.color = "#86efac";
        expNote.textContent = t("peersMergedNote");
      } else if (offlinePeers.length === 1) {
        expNote.style.color = "var(--amber)";
        expNote.textContent = t("peersOneOfflineNote", { name: offlinePeers[0].name });
      } else {
        expNote.style.color = "var(--amber)";
        expNote.textContent = t("peersManyOfflineNote", { count: offlinePeers.length });
      }
    }
  }

  function renderUpdateBanner() {
    const banner = document.getElementById("updateBanner");
    const info = state.updateInfo;
    const statusEl = document.getElementById("cfgUpdateStatus");
    const subtitleEl = document.getElementById("updateSubtitle");
    const installBtn = document.getElementById("btnInstallUpdate");
    const warnBox = document.getElementById("cfgUpdateWarnBox");
    const warnText = document.getElementById("cfgUpdateWarnText");
    const modalInstallBtn = document.getElementById("btnInstallUpdateModal");
    if (!info) {
      banner.classList.remove("visible");
      if (warnBox) warnBox.classList.remove("visible");
      return;
    }
    if (info.hasUpdate) {
      banner.classList.add("visible");
      const titleText = info.isMicroPatch && info.latestPatchRev
        ? t("updatePatchAvailableDyn", {
            current: info.currentVersion,
            patch: info.latestPatchRev,
          })
        : t("updateAvailableDyn", {
            latest: info.latestVersion,
            current: info.currentVersion,
          });
      document.getElementById("updateTitle").textContent = titleText;
      const canSilent = Boolean(info.downloadUrl && info.checksumsUrl);
      installBtn.style.display = canSilent ? "inline-flex" : "none";
      const connectedWarn = Number(state.updateConnectedWarn || 0);
      const showWarn = canSilent && !state.updateAutoInstalling && connectedWarn > 0;
      if (showWarn) {
        const msg = connectedWarn === 1
          ? t("updateConnectedWarnOne")
          : t("updateConnectedWarnMany", { count: connectedWarn });
        subtitleEl.textContent = msg;
        subtitleEl.style.color = "#fde68a";
        subtitleEl.style.fontWeight = "600";
        installBtn.textContent = t("btnInstallAnyway");
        if (warnBox && warnText) {
          warnText.textContent = msg;
          warnBox.classList.add("visible");
        }
        if (modalInstallBtn) modalInstallBtn.disabled = false;
      } else {
        subtitleEl.textContent = t("updateSubtitle");
        subtitleEl.style.color = "#d6dce8";
        subtitleEl.style.fontWeight = "";
        installBtn.textContent = t("btnInstallUpdate");
        if (warnBox) warnBox.classList.remove("visible");
      }
      if (state.updateAutoInstalling) {
        installBtn.disabled = true;
        document.getElementById("updateProgressWrap").classList.add("visible");
        statusEl.textContent = t("cfgUpdateAutoInstalling");
      } else {
        statusEl.textContent = info.isMicroPatch && info.latestPatchRev
          ? titleText
          : t("cfgUpdateNewAvailable", { latest: info.latestVersion });
      }
    } else {
      banner.classList.remove("visible");
      if (warnBox) warnBox.classList.remove("visible");
      statusEl.textContent = info.error
        ? info.error
        : t("cfgUpdateUpToDate", { current: info.currentVersion });
    }
  }

  let clearLibraryConfirmTimer = null;
  let clearLibraryArmed = false;

  function resetClearLibraryConfirm() {
    clearLibraryArmed = false;
    if (clearLibraryConfirmTimer) {
      clearTimeout(clearLibraryConfirmTimer);
      clearLibraryConfirmTimer = null;
    }
    const btn = document.getElementById("btnClearLibrary");
    if (!btn) return;
    btn.classList.remove("confirming");
    btn.textContent = t("btnClearLibrary");
    const hasLocalContent =
      (Array.isArray(state.items) && state.items.length > 0) ||
      (Array.isArray(state.watchedFolders) && state.watchedFolders.length > 0);
    btn.disabled = !hasLocalContent;
  }

  function renderWatchedFoldersList() {
    const el = document.getElementById("cfgWatchedFolders");
    if (!el) return;
    const list = Array.isArray(state.watchedFolders) ? state.watchedFolders : [];
    if (list.length === 0) {
      el.innerHTML = `<div class="field-hint" style="margin-top:0;">${escapeHtml(t("cfgWatchedFoldersEmpty"))}</div>`;
    } else {
      el.innerHTML = list.map((folder) => `
      <div class="watched-folder-row">
        <span class="watched-folder-path" title="${escapeHtml(folder)}">${escapeHtml(folder)}</span>
        <button type="button" class="watched-folder-remove" data-remove-folder="${escapeHtml(folder)}" title="${escapeHtml(t("btnRemoveFolderTitle"))}">&times;</button>
      </div>
    `).join("");
    }
    resetClearLibraryConfirm();
  }

  function renderContinueWatchingRow() {
    if (state.search.trim() || state.filter !== "all") return "";
    const scoped = getScopedItems();
    const inProgress = scoped
      .filter((item) => {
        if (!item.isAvailable) return false;
        const p = item.progress;
        if (!p || !p.positionMs || p.positionMs <= 5000) return false;
        if (p.durationMs > 0 && p.positionMs / p.durationMs >= 0.95) return false;
        return true;
      })
      .sort((a, b) => (b.progress?.updatedAt || 0) - (a.progress?.updatedAt || 0))
      .slice(0, 12);

    if (inProgress.length === 0) return "";
    const showPcBadges = getVisiblePeers().length > 0 && state.selectedPc === "all";

    const cards = inProgress.map((item) => {
      const m = item.tmdb;
      const baseTitle = m?.title || item.parsedSeriesTitle || item.title;
      const sn = m?.seasonNumber ?? item.parsedSeason;
      const en = m?.episodeNumber ?? item.parsedEpisode;
      const code = sn != null && en != null
        ? `S${String(sn).padStart(2, "0")}E${String(en).padStart(2, "0")}`
        : "";
      const thumbUrl = isSafeTmdbImg(m?.stillUrl)
        ? m.stillUrl
        : (isSafeTmdbImg(m?.backdropUrl) ? m.backdropUrl : toGridPosterUrl(m?.posterUrl));
      const thumb = thumbUrl
        ? `<img src="${escapeHtml(thumbUrl)}" alt="" loading="lazy" decoding="async" />`
        : escapeHtml(code || item.extension || "VID");
      const p = item.progress;
      const remMs = p.durationMs > p.positionMs ? p.durationMs - p.positionMs : 0;
      const subParts = [];
      if (code) subParts.push(code);
      if (remMs > 0) subParts.push(t("continueRemaining", { time: formatClockMs(remMs) }));
      else subParts.push(formatClockMs(p.positionMs));
      if (showPcBadges) subParts.push(item.sourcePeerId ? item.sourcePeerName : t("pcThisPc"));
      return `
        <article class="continue-card" data-continue-play="${escapeHtml(item.id)}" title="${escapeHtml(baseTitle)}">
          <div class="continue-thumb">
            ${thumb}
            <div class="poster-scrim"></div>
            <div class="continue-play-pill">▶</div>
          </div>
          <div data-progress-slot="${escapeHtml(item.id)}">${renderWatchProgressBar(item.progress)}</div>
          <div class="continue-body">
            <div class="continue-card-title">${escapeHtml(baseTitle)}</div>
            <div class="continue-card-sub">${escapeHtml(subParts.join(" • "))}</div>
          </div>
        </article>
      `;
    }).join("");

    return `
      <section class="continue-section" id="continueWatchingSection">
        <div class="continue-header">
          <div class="continue-title">${escapeHtml(t("continueWatchingTitle"))}</div>
        </div>
        <div class="continue-row">${cards}</div>
      </section>
    `;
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
      const isLibraryEmpty = state.items.length === 0 && state.peerItems.length === 0;
      return `
        <div class="empty-state">
          <h3>${escapeHtml(isLibraryEmpty ? t("emptyLibraryTitle") : t("emptyFilterTitle"))}</h3>
          <p>${escapeHtml(isLibraryEmpty ? t("emptyLibraryDesc") : t("emptyFilterDesc"))}</p>
        </div>
      `;
    }

    const showPcBadges = getVisiblePeers().length > 0 && state.selectedPc === "all";

    const cards = filtered.map((entry) => {
      if (entry.type === "series") {
        const gridPoster = toGridPosterUrl(entry.posterUrl);
        const posterImg = gridPoster
          ? `<img src="${escapeHtml(gridPoster)}" alt="" loading="lazy" decoding="async" />`
          : `<div class="poster-placeholder"><span class="poster-placeholder-ext">${escapeHtml(t("badgeSeriesPlaceholder"))}</span><span>${escapeHtml(entry.title)}</span></div>`;

        const seasonCount = entry.seasons.length;
        const seasonBadge = seasonCount > 1
          ? `S${entry.seasons[0].seasonNumber}–S${entry.seasons[seasonCount - 1].seasonNumber}`
          : `S${entry.seasons[0].seasonNumber}`;
        const ratingBadge = entry.rating
          ? `<span class="badge badge-rating">★ ${Number(entry.rating).toFixed(1)}</span>`
          : "";
        const statusBadge = entry.onlineCount === 0
          ? `<span class="badge badge-offline">${escapeHtml(t("statOffline"))}</span>`
          : entry.offlineCount > 0
          ? `<span class="badge badge-offline">${escapeHtml(t("badgeOfflineCount", { count: entry.offlineCount }))}</span>`
          : "";
        let pcBadge = "";
        if (showPcBadges) {
          if (entry.sourceIds.size >= 2) {
            pcBadge = `<span class="badge badge-pc-merged">${escapeHtml(t("badgePcMerged", { count: entry.sourceIds.size }))}</span>`;
          } else if (entry.singleSourceId === "local") {
            pcBadge = `<span class="badge badge-pc-local">${escapeHtml(t("pcThisPc"))}</span>`;
          } else {
            pcBadge = `<span class="badge badge-pc-remote">${escapeHtml(entry.singleSourceName)}</span>`;
          }
        }
        const subParts = [];
        if (entry.year) subParts.push(entry.year);
        subParts.push(seasonCount > 1 ? t("seasonCountMany", { count: seasonCount }) : t("seasonCountOne"));
        subParts.push(t("epShort", { count: entry.episodes.length }));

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
                ${pcBadge}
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
        : `<span class="badge badge-offline">${escapeHtml(t("statOffline"))}</span>`;
      const ratingBadge = m?.rating
        ? `<span class="badge badge-rating">★ ${Number(m.rating).toFixed(1)}</span>`
        : "";
      let moviePcBadge = "";
      if (showPcBadges) {
        moviePcBadge = item.sourcePeerId
          ? `<span class="badge badge-pc-remote">${escapeHtml(item.sourcePeerName)}</span>`
          : `<span class="badge badge-pc-local">${escapeHtml(t("pcThisPc"))}</span>`;
      }
      const subParts = [];
      if (m?.year) subParts.push(m.year);
      if (m?.runtimeMinutes) subParts.push(`${m.runtimeMinutes} min`);
      if (item.sizeBytes > 0) subParts.push(formatBytes(item.sizeBytes));
      const hoverPlayBtn = item.isAvailable
        ? `<button class="poster-play-fab" data-action="play" data-id="${escapeHtml(item.id)}" title="${escapeHtml(t("watchTitle"))}">▶</button>`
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
            ${moviePcBadge ? `<div class="card-badges-bottom">${moviePcBadge}</div>` : ""}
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

  function isItemWatched(item) {
    const p = item?.progress;
    return Boolean(p && p.positionMs > 0 && p.durationMs > 0 && p.positionMs / p.durationMs >= 0.95);
  }

  function hasItemProgress(item) {
    return Number(item?.progress?.positionMs || 0) > 0;
  }

  function getResumeInfo(item) {
    const p = item?.progress;
    if (!p || !p.positionMs || p.positionMs <= 5000) {
      return { isResume: false, label: t("playWatch"), shortLabel: t("playWatch") };
    }
    if (p.durationMs > 0 && p.positionMs / p.durationMs >= 0.95) {
      return { isResume: false, label: t("playWatchAgain"), shortLabel: t("playWatchAgain") };
    }
    return {
      isResume: true,
      label: t("playResumeAt", { time: formatClockMs(p.positionMs) }),
      shortLabel: t("playResume"),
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
      const done = p.durationMs > 0 && p.positionMs / p.durationMs >= 0.95;
      if (done) {
        // Skip duplicate copies of the exact same (season, episode) across merged PCs (`P1-2`)
        const next = onlineEps
          .slice(bestIdx + 1)
          .find((e) => e.seasonNumber !== bestWatched.seasonNumber || e.episodeNumber !== bestWatched.episodeNumber);
        if (next) {
          const code = `S${String(next.seasonNumber).padStart(2, "0")}E${String(next.episodeNumber).padStart(2, "0")}`;
          return { item: next.item, label: t("playWatchCode", { code }) };
        }
      }
      const code = `S${String(bestWatched.seasonNumber).padStart(2, "0")}E${String(bestWatched.episodeNumber).padStart(2, "0")}`;
      return {
        item: bestWatched.item,
        label: done
          ? t("playRewatchCode", { code })
          : t("playResumeCodeAt", { code, time: formatClockMs(p.positionMs) }),
      };
    }

    const first = onlineEps[0];
    const code = `S${String(first.seasonNumber).padStart(2, "0")}E${String(first.episodeNumber).padStart(2, "0")}`;
    return { item: first.item, label: t("playWatchCode", { code }) };
  }

  function renderSeriesSeasonsView(series) {
    const posterImg = isSafeTmdbImg(series.posterUrl)
      ? `<img src="${escapeHtml(series.posterUrl)}" alt="" />`
      : escapeHtml(t("badgeSeriesPlaceholder"));

    const genresHtml = (series.genres || [])
      .map((g) => `<span class="badge badge-genre">${escapeHtml(g)}</span>`)
      .join("");

    const startPick = pickSeriesStartEpisode(series);
    const seriesPlayBtn = startPick
      ? `<button class="btn btn-play" data-action="play" data-id="${escapeHtml(startPick.item.id)}">${escapeHtml(startPick.label)}</button>`
      : `<button class="btn btn-play" disabled>${escapeHtml(t("statOffline"))}</button>`;

    const seasonCards = series.seasons.map((season) => {
      const thumb = isSafeTmdbImg(season.previewImage)
        ? `<img src="${escapeHtml(season.previewImage)}" alt="" loading="lazy" decoding="async" />`
        : "";
      const statusBadge = season.onlineCount === 0
        ? `<span class="badge badge-offline">${escapeHtml(t("statOffline"))}</span>`
        : `<span class="badge badge-online">${escapeHtml(t("onlineRatio", { online: season.onlineCount, total: season.episodes.length }))}</span>`;
      const epLabel = season.episodes.length > 1
        ? t("episodeCountMany", { count: season.episodes.length })
        : t("episodeCountOne");
      return `
        <article class="season-card" data-open-season="${season.seasonNumber}" data-series-key="${escapeHtml(series.seriesKey)}">
          <div class="season-thumb">
            ${thumb}
            <div class="season-big-label">S${season.seasonNumber}</div>
          </div>
          <div class="season-body">
            <div>
              <div class="season-name">${escapeHtml(t("seasonHeading", { num: season.seasonNumber }))}</div>
              <div class="season-count">${escapeHtml(epLabel)}</div>
            </div>
            ${statusBadge}
          </div>
        </article>
      `;
    }).join("");

    const seasonSummary = series.seasons.length > 1
      ? t("seasonCountMany", { count: series.seasons.length })
      : t("seasonCountOne");
    const epSummary = series.episodes.length > 1
      ? t("episodeCountMany", { count: series.episodes.length })
      : t("episodeCountOne");

    const mergedBadge = series.sourceIds && series.sourceIds.size >= 2
      ? `<span class="badge badge-pc-merged">${escapeHtml(t("badgePcMerged", { count: series.sourceIds.size }))}</span>`
      : (!series.hasLocalItems && series.singleSourceName
        ? `<span class="badge badge-pc-remote">${escapeHtml(series.singleSourceName)}</span>`
        : "");
    const fixSeriesBtn = series.hasLocalItems
      ? `<button class="btn btn-sm btn-green" data-action="tmdb-series" data-series-key="${escapeHtml(series.seriesKey)}">${escapeHtml(t("btnFixTmdbSeries"))}</button>`
      : "";

    return `
      <div class="breadcrumb-bar">
        <div class="breadcrumb-trail">
          <button class="btn btn-sm" data-nav-root="1">${escapeHtml(t("navBackLibrary"))}</button>
          <span class="crumb-sep">/</span>
          <span class="crumb-current">${escapeHtml(series.title)}</span>
          ${mergedBadge}
        </div>
        ${fixSeriesBtn}
      </div>

      <section class="series-hero">
        <div class="series-hero-poster">${posterImg}</div>
        <div class="series-hero-info">
          <div class="series-hero-title">${escapeHtml(series.title)}</div>
          <div class="series-hero-meta">
            ${series.year ? `<span>${escapeHtml(series.year)}</span>` : ""}
            ${series.rating ? `<span class="badge badge-rating">★ ${Number(series.rating).toFixed(1)}</span>` : ""}
            <span>${escapeHtml(seasonSummary)} • ${escapeHtml(epSummary)}</span>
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
        ? `<span class="badge badge-online">${escapeHtml(t("statOnline"))}</span>`
        : `<span class="badge badge-offline">${escapeHtml(t("statOffline"))}</span>`;
      const isRemote = Boolean(item.sourcePeerId);
      const showEpSource = series.sourceIds && series.sourceIds.size >= 2;
      const metaParts = [];
      if (showEpSource) metaParts.push(isRemote ? item.sourcePeerName : t("pcThisPc"));
      if (m?.runtimeMinutes) metaParts.push(`${m.runtimeMinutes} min`);
      if (item.sizeBytes > 0) metaParts.push(formatBytes(item.sizeBytes));
      if (item.subtitleCount > 0) metaParts.push(t("subShort", { count: item.subtitleCount }));
      metaParts.push(item.extension);

      const resumeInfo = getResumeInfo(item);
      const epHoverPlay = item.isAvailable
        ? `<button class="episode-play-hover" data-action="play" data-id="${escapeHtml(item.id)}" title="${escapeHtml(resumeInfo.shortLabel)}">▶</button>`
        : "";
      const epPlayBtn = item.isAvailable
        ? `<button class="btn btn-play btn-sm" data-action="play" data-id="${escapeHtml(item.id)}">${escapeHtml(resumeInfo.shortLabel)}</button>`
        : `<button class="btn btn-sm" disabled>${escapeHtml(t("statOffline"))}</button>`;
      const epWatchBtn = !isItemWatched(item)
        ? `<button class="btn btn-sm" data-action="mark-watched" data-id="${escapeHtml(item.id)}" title="${escapeHtml(t("btnMarkWatched"))}">✓</button>`
        : "";
      const epResetBtn = hasItemProgress(item)
        ? `<button class="btn btn-sm" data-action="reset-progress" data-id="${escapeHtml(item.id)}" title="${escapeHtml(t("btnResetProgress"))}">↺</button>`
        : "";
      const epLocalOnlyActions = isRemote
        ? ""
        : `<button class="btn btn-sm" data-action="tmdb" data-id="${escapeHtml(item.id)}">TMDB</button>
           <button class="btn btn-sm btn-danger" data-action="remove" data-id="${escapeHtml(item.id)}">${escapeHtml(t("btnRemove"))}</button>`;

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
              ${epWatchBtn}
              ${epResetBtn}
              ${epLocalOnlyActions}
            </div>
          </div>
        </article>
      `;
    }).join("");

    const fixSeriesShortBtn = series.hasLocalItems
      ? `<button class="btn btn-sm btn-green" data-action="tmdb-series" data-series-key="${escapeHtml(series.seriesKey)}">${escapeHtml(t("btnTmdbSeriesShort"))}</button>`
      : "";

    return `
      <div class="breadcrumb-bar">
        <div class="breadcrumb-trail">
          <button class="btn btn-sm" data-nav-root="1">${escapeHtml(t("navBackLibrary"))}</button>
          <span class="crumb-sep">/</span>
          <button class="btn btn-sm" data-open-series="${escapeHtml(series.seriesKey)}">${escapeHtml(series.title)}</button>
          <span class="crumb-sep">/</span>
          <span class="crumb-current">S${season.seasonNumber} (${escapeHtml(t("epShort", { count: season.episodes.length }))})</span>
        </div>
        <div class="season-pills">
          ${seasonPills}
          ${fixSeriesShortBtn}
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
      ? `<span class="badge badge-online">${escapeHtml(t("statOnline"))}</span>`
      : `<span class="badge badge-offline">${escapeHtml(t("statOffline"))}${item.driveLabel ? ` (${escapeHtml(item.driveLabel)})` : ""}</span>`;
    const genresHtml = (m?.genres || []).map((g) => `<span class="badge badge-genre">${escapeHtml(g)}</span>`).join("");

    const backTrail = backSeries
      ? `
        <button class="btn btn-sm" data-nav-root="1">${escapeHtml(t("navBackLibrary"))}</button>
        <span class="crumb-sep">/</span>
        <button class="btn btn-sm" data-open-series="${escapeHtml(backSeries.seriesKey)}">${escapeHtml(backSeries.title)}</button>
        ${backSeasonNumber != null ? `<span class="crumb-sep">/</span><button class="btn btn-sm" data-open-season="${backSeasonNumber}" data-series-key="${escapeHtml(backSeries.seriesKey)}">S${backSeasonNumber}</button>` : ""}
        <span class="crumb-sep">/</span>
        <span class="crumb-current">${escapeHtml(subtitle || title)}</span>
      `
      : `
        <button class="btn btn-sm" data-nav-root="1">${escapeHtml(t("navBackMosaic"))}</button>
        <span class="crumb-sep">/</span>
        <span class="crumb-current">${escapeHtml(title)}</span>
      `;

    const isRemote = Boolean(item.sourcePeerId);
    const remoteSourceBadge = isRemote
      ? `<span class="badge badge-pc-remote">${escapeHtml(item.sourcePeerName)}</span>`
      : "";
    const detailPathHtml = isRemote
      ? `<div class="detail-path">${escapeHtml(t("peerStreamTechHint", { name: item.sourcePeerName }))}</div>`
      : `<div class="detail-path">${escapeHtml(item.filePath)}</div>`;
    const localDetailBtns = isRemote
      ? ""
      : `${item.isAvailable ? `<button class="btn btn-sm" data-action="open-folder" data-id="${escapeHtml(item.id)}">${escapeHtml(t("btnOpenFolder"))}</button>` : ""}
         <button class="btn btn-sm" data-action="tmdb" data-id="${escapeHtml(item.id)}">${escapeHtml(t("btnFixTmdb"))}</button>
         <button class="btn btn-danger btn-sm" data-action="remove" data-id="${escapeHtml(item.id)}">${escapeHtml(t("btnRemoveCatalog"))}</button>`;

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
              ${remoteSourceBadge}
              ${statusBadge}
              <span class="badge badge-ext">${escapeHtml(item.extension)}</span>
              ${m?.year ? `<span class="badge badge-ext">${escapeHtml(m.year)}</span>` : ""}
              ${m?.runtimeMinutes ? `<span class="badge badge-ext">${m.runtimeMinutes} min</span>` : ""}
              ${m?.rating ? `<span class="badge badge-rating">★ ${Number(m.rating).toFixed(1)}</span>` : ""}
              ${genresHtml}
            </div>
            ${m?.overview ? `<div class="detail-overview">${escapeHtml(m.overview)}</div>` : `<div class="detail-overview" style="color:var(--dim);">${escapeHtml(t("noTmdbYet"))}</div>`}
            ${m?.director ? `<div style="font-size:12.5px;color:var(--muted);margin-bottom:4px;"><strong>${escapeHtml(t("directorLabel"))}</strong> ${escapeHtml(m.director)}</div>` : ""}
            ${m?.cast?.length ? `<div style="font-size:12.5px;color:var(--muted);margin-bottom:12px;"><strong>${escapeHtml(t("castLabel"))}</strong> ${escapeHtml(m.cast.join(", "))}</div>` : ""}
            <div class="detail-tech">
              <div><strong>${escapeHtml(t("fileLabel"))}</strong> ${escapeHtml(item.fileName)} ${item.sizeBytes > 0 ? `(${formatBytes(item.sizeBytes)})` : ""} ${item.subtitleCount > 0 ? `• ${escapeHtml(t("subtitlesCount", { count: item.subtitleCount }))}` : ""}</div>
              ${detailPathHtml}
            </div>
            <div class="series-hero-actions">
              ${item.isAvailable
                ? `<button class="btn btn-play" data-action="play" data-id="${escapeHtml(item.id)}">${escapeHtml(getResumeInfo(item).label)}</button>`
                : `<button class="btn btn-play" disabled>${escapeHtml(t("driveOffline"))}</button>`}
              ${item.isAvailable && getResumeInfo(item).isResume
                ? `<button class="btn btn-sm" data-action="play-restart" data-id="${escapeHtml(item.id)}">${escapeHtml(t("btnFromStart"))}</button>`
                : ""}
              ${!isItemWatched(item)
                ? `<button class="btn btn-sm" data-action="mark-watched" data-id="${escapeHtml(item.id)}">✓ ${escapeHtml(t("btnMarkWatched"))}</button>`
                : ""}
              ${hasItemProgress(item)
                ? `<button class="btn btn-sm" data-action="reset-progress" data-id="${escapeHtml(item.id)}">↺ ${escapeHtml(t("btnResetProgress"))}</button>`
                : ""}
              ${localDetailBtns}
            </div>
          </div>
        </div>
      </section>
    `;
  }

  let lastBuiltCatalog = { entries: [], seriesMap: new Map() };
  let itemById = new Map();

  function rebuildCatalogCache() {
    itemById = new Map();
    state.items.forEach((item) => itemById.set(item.id, item));
    state.peerItems.forEach((item) => itemById.set(item.id, item));
    lastBuiltCatalog = buildCatalogEntries(getScopedItems());
  }

  function applyProgressUpdates(updates) {
    if (!updates || typeof updates !== "object") return;
    const rootEl = document.getElementById("catalogList");
    let needFullViewRefresh = false;
    for (const [id, rawProgress] of Object.entries(updates)) {
      const progress = rawProgress && (Number(rawProgress.positionMs || 0) > 0 || Number(rawProgress.durationMs || 0) > 0)
        ? rawProgress
        : null;
      const item = itemById.get(id);
      const wasWatched = item ? isItemWatched(item) : false;
      const hadProgress = item ? hasItemProgress(item) : false;
      if (item) {
        item.progress = progress;
      }
      const nowWatched = item ? isItemWatched(item) : false;
      const nowHasProgress = item ? hasItemProgress(item) : false;

      if (state.nav.mode === "detail" && state.nav.itemId === id) {
        needFullViewRefresh = true;
      } else if (state.nav.mode === "series") {
        needFullViewRefresh = true;
      } else if (state.nav.mode === "season" && (wasWatched !== nowWatched || hadProgress !== nowHasProgress)) {
        // Only rebuild season cards when watch/reset action buttons actually change (`P2-M10`)
        needFullViewRefresh = true;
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
    if (needFullViewRefresh) {
      renderCatalog();
    } else if (state.nav.mode === "root") {
      const cwSlot = document.getElementById("continueWatchingSlot");
      if (cwSlot) cwSlot.innerHTML = renderContinueWatchingRow();
    }
  }

  function renderCatalog() {
    const rootEl = document.getElementById("catalogList");
    const toolbarEl = document.getElementById("toolbar");

    const { entries, seriesMap } = lastBuiltCatalog;

    // Validate current navigation target still exists (`CRASH-B3`)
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
        state.nav = state.nav.backSeriesKey && seriesMap.has(state.nav.backSeriesKey)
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
      if (state.selectedPc !== "all" && state.selectedPc !== "local") {
        const selPeer = state.peers.find((p) => p.id === state.selectedPc);
        if (selPeer && !selPeer.online) {
          const desc = selPeer.lastError || t("peerOfflineDesc", { url: selPeer.baseUrl });
          const actionBtn = selPeer.authRequired
            ? `<button class="btn btn-primary" data-peer-open-edit="${escapeHtml(selPeer.id)}">${escapeHtml(t("btnReconnectPeer"))}</button>`
            : `<button class="btn btn-primary" data-peer-retry="${escapeHtml(selPeer.id)}">${escapeHtml(t("btnRetryConnection"))}</button>`;
          rootEl.innerHTML = `
            <div class="offline-peer-panel">
              <h3>${escapeHtml(t("peerOfflineTitle", { name: selPeer.name }))}</h3>
              <p>${escapeHtml(desc)}</p>
              ${actionBtn}
            </div>
          `;
          return;
        }
      }
      rootEl.innerHTML = `<div id="continueWatchingSlot">${renderContinueWatchingRow()}</div>${renderRootMosaic(entries)}`;
    }
  }

  function renderTmdbResults() {
    const wrap = document.getElementById("tmdbResults");
    const isSeriesMode = Array.isArray(state.tmdbSeriesIds) && state.tmdbSeriesIds.length > 0;
    const list = isSeriesMode
      ? state.tmdbCandidates.filter((c) => c.mediaType === "tv")
      : state.tmdbCandidates;

    if (list.length === 0) {
      wrap.innerHTML = `<div style="font-size:12px;color:var(--muted);padding:10px 0;">${escapeHtml(t("tmdbNoResults"))}</div>`;
      return;
    }
    wrap.innerHTML = list.map((c) => {
      const origIdx = state.tmdbCandidates.indexOf(c);
      const img = isSafeTmdbImg(c.posterUrl)
        ? `<img src="${escapeHtml(c.posterUrl)}" alt="" />`
        : `<div style="width:40px;height:58px;border-radius:6px;background:#0f1116;"></div>`;
      const typeLabel = c.mediaType === "tv" ? t("typeSeries") : t("typeMovie");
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
    document.getElementById("tmdbModalHeading").textContent = t("tmdbModalTitle");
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
    const localIds = series.episodes.filter((e) => !e.item.sourcePeerId).map((e) => e.item.id);
    if (localIds.length === 0) return;
    state.tmdbTargetId = null;
    state.tmdbSeriesIds = localIds;
    state.tmdbCandidates = [];
    document.getElementById("tmdbModalHeading").textContent = t("tmdbModalSeriesTitle");
    document.getElementById("tmdbTargetName").textContent = t("tmdbSeriesDesc", { count: localIds.length });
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
  document.getElementById("btnCompactRefreshTmdb").addEventListener("click", () => postIpc("refresh_missing_tmdb"));
  document.getElementById("btnRefreshAllTmdb").addEventListener("click", () => {
    document.getElementById("settingsModal").classList.remove("open");
    postIpc("refresh_all_tmdb");
  });
  document.getElementById("btnRevokeSessions").addEventListener("click", () => {
    postIpc("revoke_all_sessions");
  });

  function togglePinVisibility() {
    state.pinUserToggled = true;
    state.pinRevealed = !state.pinRevealed;
    renderHeaderAndConnection();
  }
  function copyPinToClipboard() {
    if (!state.pin) return;
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard
        .writeText(state.pin)
        .then(() => showToast(t("pinCopiedToast")))
        .catch(() => showToast(t("pinFallbackToast", { pin: state.pin })));
    } else {
      showToast(t("pinFallbackToast", { pin: state.pin }));
    }
  }

  document.getElementById("btnTogglePin").addEventListener("click", togglePinVisibility);
  document.getElementById("btnCompactTogglePin").addEventListener("click", togglePinVisibility);
  document.getElementById("btnCopyPin").addEventListener("click", copyPinToClipboard);
  document.getElementById("btnCompactCopyPin").addEventListener("click", copyPinToClipboard);

  document.getElementById("btnCollapseHeader").addEventListener("click", () => {
    state.compactHeaderMode = true;
    state.headerCompact = true;
    renderHeaderAndConnection();
    postIpc("set_compact_header", { compact: true });
  });
  document.getElementById("btnExpandHeader").addEventListener("click", () => {
    state.compactHeaderMode = false;
    state.headerCompact = false;
    renderHeaderAndConnection();
    postIpc("set_compact_header", { compact: false });
  });

  document.getElementById("btnRegenPin").addEventListener("click", () => {
    state.pinUserToggled = true;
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

  const brandHomeBtn = document.getElementById("btnBrandHome");
  if (brandHomeBtn) {
    brandHomeBtn.addEventListener("click", () => {
      if (searchTimer) {
        clearTimeout(searchTimer);
        searchTimer = null;
      }
      state.nav = { mode: "root" };
      state.selectedPc = "all";
      state.filter = "all";
      state.search = "";
      const searchEl = document.getElementById("searchInput");
      if (searchEl) searchEl.value = "";
      document.querySelectorAll(".chip[data-filter]").forEach((b) => {
        b.classList.toggle("active", b.dataset.filter === "all");
      });
      rebuildCatalogCache();
      renderPeersTopAndChips();
      renderCatalog();
      window.scrollTo({ top: 0, behavior: "smooth" });
    });
  }

  document.querySelectorAll(".chip[data-filter]").forEach((btn) => {
    btn.addEventListener("click", () => {
      state.filter = btn.dataset.filter || "all";
      document.querySelectorAll(".chip[data-filter]").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      renderCatalog();
    });
  });

  const sortSelectEl = document.getElementById("sortSelect");
  if (sortSelectEl) {
    sortSelectEl.value = state.sortBy;
    sortSelectEl.addEventListener("change", (e) => {
      const next = e.target.value;
      if (VALID_SORTS.has(next)) {
        state.sortBy = next;
        try { localStorage.setItem("zakiev_sort_by", next); } catch (_) {}
        rebuildCatalogCache();
        renderCatalog();
      }
    });
  }

  document.getElementById("catalogList").addEventListener("click", (e) => {
    const retryPeerBtn = e.target.closest("[data-peer-retry]");
    if (retryPeerBtn) {
      const pid = retryPeerBtn.dataset.peerRetry;
      if (pid) postIpc("refresh_peer", { peerId: pid });
      return;
    }
    const openEditPeerBtn = e.target.closest("[data-peer-open-edit]");
    if (openEditPeerBtn) {
      const pid = openEditPeerBtn.dataset.peerOpenEdit;
      if (pid) openPeersModal({ type: "edit", peerId: pid });
      return;
    }

    const continueCard = e.target.closest("[data-continue-play]");
    if (continueCard) {
      const id = continueCard.dataset.continuePlay;
      if (id) postIpc("play_item", { id, startFromBeginning: false });
      return;
    }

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
      } else if (action === "open-folder") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("open_item_folder", { id });
      } else if (action === "mark-watched") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("mark_watched", { id });
      } else if (action === "reset-progress") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("reset_progress", { id });
      } else if (action === "remove") {
        const id = actionBtn.dataset.id;
        if (id) postIpc("remove_item", { id });
      } else if (action === "tmdb") {
        const id = actionBtn.dataset.id;
        const item = itemById.get(id);
        if (item && !item.sourcePeerId) openSingleTmdbModal(item);
      } else if (action === "tmdb-series") {
        const key = actionBtn.dataset.seriesKey;
        const series = lastBuiltCatalog.seriesMap.get(key);
        if (series && series.hasLocalItems) openSeriesTmdbModal(series);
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
        if (!itemId.startsWith("peer:")) {
          postIpc("check_item", { id: itemId });
        }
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
        if (!itemId.startsWith("peer:")) {
          postIpc("check_item", { id: itemId });
        }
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
    document.getElementById("cfgUiLang").value = state.uiLanguage || "auto";
    document.getElementById("cfgAudioLang").value = state.preferredAudioLang || "auto";
    document.getElementById("cfgSubLang").value = state.preferredSubtitleLang || "default";
    document.getElementById("cfgAutoPlayNext").checked = Boolean(state.autoPlayNextEpisode);
    document.getElementById("cfgAutoScanFolders").checked = Boolean(state.autoScanFolders);
    document.getElementById("cfgMinimizeToTray").checked = Boolean(state.minimizeToTray);
    document.getElementById("cfgLaunchAtStartup").checked = Boolean(state.launchAtStartup);
    document.getElementById("cfgTmdbEnabled").checked = state.tmdbEnabled !== false;
    document.getElementById("cfgTmdb").value = "";
    document.getElementById("cfgTmdbHint").textContent = state.hasCustomTmdb
      ? t("cfgTmdbHintCustom")
      : state.hasBuiltInTmdb
      ? t("cfgTmdbHintBuiltIn")
      : t("cfgTmdbHintEmpty");
    renderWatchedFoldersList();
    renderUpdateBanner();
    settingsModal.classList.add("open");
  });
  document.getElementById("cfgWatchedFolders").addEventListener("click", (e) => {
    const rmBtn = e.target.closest("button[data-remove-folder]");
    if (!rmBtn) return;
    const folderPath = rmBtn.dataset.removeFolder;
    if (folderPath) postIpc("remove_watched_folder", { path: folderPath });
  });
  document.getElementById("btnClearLibrary").addEventListener("click", () => {
    const btn = document.getElementById("btnClearLibrary");
    if (!btn || btn.disabled) return;
    if (!clearLibraryArmed) {
      clearLibraryArmed = true;
      btn.classList.add("confirming");
      btn.textContent = t("btnClearLibraryConfirm");
      clearLibraryConfirmTimer = setTimeout(resetClearLibraryConfirm, 6000);
      return;
    }
    resetClearLibraryConfirm();
    postIpc("clear_library");
  });
  document.getElementById("btnCloseSettings").addEventListener("click", () => {
    resetClearLibraryConfirm();
    settingsModal.classList.remove("open");
  });
  document.getElementById("btnSaveSettings").addEventListener("click", () => {
    const serverName = document.getElementById("cfgServerName").value.trim();
    const newPin = document.getElementById("cfgPin").value.trim();
    const newTmdb = document.getElementById("cfgTmdb").value.trim();
    const uiLanguage = document.getElementById("cfgUiLang").value || "auto";
    const preferredAudioLang = document.getElementById("cfgAudioLang").value || "auto";
    const preferredSubtitleLang = document.getElementById("cfgSubLang").value || "default";
    const autoPlayNextEpisode = document.getElementById("cfgAutoPlayNext").checked;
    const autoScanFolders = document.getElementById("cfgAutoScanFolders").checked;
    const minimizeToTray = document.getElementById("cfgMinimizeToTray").checked;
    const launchAtStartup = document.getElementById("cfgLaunchAtStartup").checked;
    const tmdbEnabled = document.getElementById("cfgTmdbEnabled").checked;
    postIpc("save_settings", {
      serverName,
      newPin,
      newTmdb,
      tmdbEnabled,
      uiLanguage,
      preferredAudioLang,
      preferredSubtitleLang,
      autoPlayNextEpisode,
      autoScanFolders,
      minimizeToTray,
      launchAtStartup,
    });
    settingsModal.classList.remove("open");
  });

  // One-time portable Downloads tip modal
  const portableTipModal = document.getElementById("portableTipModal");
  function dismissPortableTipModal() {
    if (!portableTipModal) return;
    portableTipModal.classList.remove("open");
    postIpc("dismiss_portable_tip");
  }
  const btnPortableDismiss = document.getElementById("btnPortableDismiss");
  if (btnPortableDismiss) {
    btnPortableDismiss.addEventListener("click", dismissPortableTipModal);
  }
  const btnPortableOpenFolder = document.getElementById("btnPortableOpenFolder");
  if (btnPortableOpenFolder) {
    btnPortableOpenFolder.addEventListener("click", () => {
      postIpc("open_self_folder");
    });
  }
  if (portableTipModal) {
    portableTipModal.addEventListener("click", (e) => {
      if (e.target === portableTipModal) dismissPortableTipModal();
    });
  }

  function triggerManualUpdateInstall() {
    state.updateAutoInstalling = true;
    document.getElementById("btnInstallUpdate").disabled = true;
    const modalInstallBtn = document.getElementById("btnInstallUpdateModal");
    if (modalInstallBtn) modalInstallBtn.disabled = true;
    const warnBox = document.getElementById("cfgUpdateWarnBox");
    if (warnBox) warnBox.classList.remove("visible");
    document.getElementById("updateProgressWrap").classList.add("visible");
    settingsModal.classList.remove("open");
    postIpc("install_update");
  }

  document.getElementById("btnCheckUpdateModal").addEventListener("click", () => {
    const warnBox = document.getElementById("cfgUpdateWarnBox");
    if (warnBox) warnBox.classList.remove("visible");
    document.getElementById("cfgUpdateStatus").textContent = t("cfgUpdateChecking");
    postIpc("check_update");
  });
  document.getElementById("btnInstallUpdate").addEventListener("click", triggerManualUpdateInstall);
  document.getElementById("btnInstallUpdateModal").addEventListener("click", triggerManualUpdateInstall);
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
    document.getElementById("engineProgressLabel").textContent = t("enginePrepDownload");
    document.getElementById("engineProgressFill").style.width = "2%";
    postIpc("install_engine", { pendingItemId: state.pendingPlayItemId || null });
  });

  // PC source filter chips delegation (compact + expanded headers)
  ["compactPcChips", "expandedPcChips"].forEach((wrapId) => {
    const wrap = document.getElementById(wrapId);
    if (!wrap) return;
    wrap.addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-select-pc]");
      if (!btn) return;
      selectPcSource(btn.dataset.selectPc);
    });
  });

  // Remote PCs Modal (Bridge PC <-> PC)
  const peersModal = document.getElementById("peersModal");

  function setPeerError(msg) {
    state.peerError = msg || "";
    const banner = document.getElementById("peersFormError");
    if (!banner) return;
    banner.textContent = state.peerError;
    banner.classList.toggle("visible", Boolean(state.peerError));
  }

  function capturePeerModalInputs() {
    const ids = ["peerRenameInput", "peerEditUrlInput", "peerEditPinInput", "discPinInput"];
    const values = {};
    let activeId = null;
    let selStart = null;
    let selEnd = null;
    const active = document.activeElement;
    for (const id of ids) {
      const el = document.getElementById(id);
      if (el) {
        values[id] = el.value;
        if (active === el) {
          activeId = id;
          try {
            selStart = el.selectionStart;
            selEnd = el.selectionEnd;
          } catch (_) {}
        }
      }
    }
    return { values, activeId, selStart, selEnd };
  }

  function restorePeerModalInputs(snap) {
    if (!snap) return;
    for (const [id, val] of Object.entries(snap.values)) {
      const el = document.getElementById(id);
      if (el) el.value = val;
    }
    if (snap.activeId) {
      const el = document.getElementById(snap.activeId);
      if (el) {
        el.focus();
        if (snap.selStart != null && snap.selEnd != null) {
          try {
            el.setSelectionRange(snap.selStart, snap.selEnd);
          } catch (_) {}
        }
      }
    }
  }

  function renderPeersModal(opts = {}) {
    const { listOnly = false, discoveryOnly = false, preserveInputs = true } = opts;
    const inputSnap = preserveInputs ? capturePeerModalInputs() : null;
    setPeerError(state.peerError);
    const listWrap = !discoveryOnly ? document.getElementById("peersList") : null;
    if (listWrap) {
      if (state.peers.length === 0) {
        listWrap.innerHTML = `<div style="text-align:center;padding:18px;color:var(--muted);font-size:12.5px;background:var(--elevated);border-radius:10px;border:1px dashed var(--border);">${escapeHtml(t("peersEmptyList"))}</div>`;
      } else {
        listWrap.innerHTML = state.peers.map((p) => {
          const statusLabel = p.online
            ? t("peerStatusOnline")
            : (p.authRequired ? t("peerStatusAuthReq") : t("peerStatusOffline"));
          const shortAddr = (p.baseUrl || "").replace(/^https?:\/\//i, "");
          const metaText = p.online
            ? `${shortAddr} · ${t("peerVideoCount", { count: p.itemCount })} · ${t("peerSessionActive")}`
            : `${shortAddr} · ${p.lastError || t("peerUnreachable")}`;
          const retryBtn = !p.online
            ? (p.authRequired
              ? `<button class="btn btn-sm btn-primary" type="button" data-peer-action="open-edit" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("peerBtnReconnect"))}</button>`
              : `<button class="btn btn-sm" type="button" data-peer-action="refresh" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("peerBtnRetry"))}</button>`)
            : "";

          let inlineHtml = "";
          if (state.peerInlineMode && state.peerInlineMode.peerId === p.id) {
            if (state.peerInlineMode.type === "rename") {
              inlineHtml = `
                <div class="peer-inline-form">
                  <input class="peer-inline-input" id="peerRenameInput" type="text" maxlength="48" value="${escapeHtml(p.name)}" placeholder="${escapeHtml(t("peerRenamePlaceholder"))}" />
                  <button class="btn btn-sm btn-primary" type="button" data-peer-action="save-rename" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("btnSave"))}</button>
                  <button class="btn btn-sm" type="button" data-peer-action="cancel-inline">${escapeHtml(t("btnCancel"))}</button>
                </div>
              `;
            } else if (state.peerInlineMode.type === "edit") {
              inlineHtml = `
                <div class="peer-inline-form">
                  <input class="peer-inline-input" id="peerEditUrlInput" type="text" value="${escapeHtml(p.baseUrl)}" placeholder="${escapeHtml(t("peerManualUrlPlaceholder"))}" />
                  <input class="peer-inline-input" id="peerEditPinInput" type="password" maxlength="32" style="max-width:155px;" placeholder="${escapeHtml(t("peerEditPinPlaceholder"))}" autocomplete="off" />
                  <button class="btn btn-sm btn-primary" type="button" data-peer-action="save-edit" data-peer-id="${escapeHtml(p.id)}" ${state.peerBusy ? "disabled" : ""}>${escapeHtml(state.peerBusy ? t("peerConnecting") : t("btnSave"))}</button>
                  <button class="btn btn-sm" type="button" data-peer-action="cancel-inline">${escapeHtml(t("btnCancel"))}</button>
                </div>
              `;
            }
          }

          return `
            <div class="peer-card ${!p.online ? "is-off" : ""} ${!p.visible ? "is-hidden" : ""}">
              <div class="peer-card-row">
                <div class="peer-icon">
                  <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8M12 17v4"/></svg>
                </div>
                <div class="peer-info">
                  <div class="peer-name-row">
                    <span class="peer-name">${escapeHtml(p.name)}</span>
                    <span class="peer-status-pill">${escapeHtml(statusLabel)}</span>
                  </div>
                  <div class="peer-meta" title="${escapeHtml(metaText)}">${escapeHtml(metaText)}</div>
                </div>
                <div class="peer-actions">
                  ${retryBtn}
                  <button class="vis-btn ${!p.visible ? "masked" : ""}" type="button" data-peer-action="toggle-visible" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(p.visible ? t("peerVisibleShown") : t("peerVisibleHidden"))}</button>
                  <button class="kebab-btn" type="button" data-peer-action="kebab" data-peer-id="${escapeHtml(p.id)}">⋮</button>
                </div>
              </div>
              <div class="kebab-menu ${state.openKebabPeerId === p.id ? "open" : ""}">
                <button class="kebab-item" type="button" data-peer-action="refresh" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("peerMenuRefresh"))}</button>
                <button class="kebab-item" type="button" data-peer-action="open-rename" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("peerMenuRename"))}</button>
                <button class="kebab-item" type="button" data-peer-action="open-edit" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("peerMenuEdit"))}</button>
                <button class="kebab-item danger" type="button" data-peer-action="remove" data-peer-id="${escapeHtml(p.id)}">${escapeHtml(t("peerMenuRemove"))}</button>
              </div>
              ${inlineHtml}
            </div>
          `;
        }).join("");
      }
    }

    const discTitle = !listOnly ? document.getElementById("peersDiscoveryTitle") : null;
    const discList = !listOnly ? document.getElementById("peersDiscoveredList") : null;
    if (discTitle || discList) {
      const configuredSids = new Set(state.peers.map((p) => p.serverId).filter(Boolean));
      const discovered = state.discoveredPeers.map((d) => ({
        ...d,
        alreadyConfigured: d.alreadyConfigured || configuredSids.has(d.serverId),
      }));
      const freshDiscovered = discovered.filter((d) => !d.alreadyConfigured);

      if (discTitle) {
        if (state.discoveringPeers) {
          discTitle.textContent = t("peerDiscoveryScanning");
        } else if (freshDiscovered.length > 0) {
          discTitle.textContent = `● ${t("peerDiscoveryFound", { count: freshDiscovered.length })}`;
        } else {
          discTitle.textContent = t("peerDiscoveryNone");
        }
      }
      if (discList) {
        if (discovered.length === 0) {
          discList.innerHTML = "";
        } else {
          discList.innerHTML = discovered.map((d) => {
            const shortAddr = (d.baseUrl || "").replace(/^https?:\/\//i, "");
            const isOpenPin = state.discoveredPinServerId === d.serverId && !d.alreadyConfigured;
            const rightEl = d.alreadyConfigured
              ? `<span class="peer-status-pill">${escapeHtml(t("peerAlreadyAdded"))}</span>`
              : `<button class="btn btn-sm btn-primary" type="button" data-disc-toggle-pin="${escapeHtml(d.serverId)}">${escapeHtml(t("peerBtnConnect"))}</button>`;
            const pinForm = isOpenPin
              ? `
                <div class="peer-inline-form">
                  <input class="peer-inline-input" id="discPinInput" type="password" maxlength="32" placeholder="${escapeHtml(t("peerPinPlaceholder", { name: d.serverName }))}" autocomplete="off" />
                  <button class="btn btn-sm btn-primary" type="button" data-disc-connect="${escapeHtml(d.serverId)}" ${state.peerBusy ? "disabled" : ""}>${escapeHtml(state.peerBusy ? t("peerConnecting") : t("peerBtnValidate"))}</button>
                </div>
              `
              : "";
            return `
              <div class="peer-disc-row">
                <div class="peer-disc-top">
                  <div style="min-width:0;">
                    <div style="font-size:12.5px;font-weight:700;color:var(--text);">${escapeHtml(d.serverName)}</div>
                    <div style="font-size:11px;color:var(--muted);">${escapeHtml(shortAddr)}${d.version ? ` · v${escapeHtml(d.version)}` : ""}</div>
                  </div>
                  ${rightEl}
                </div>
                ${pinForm}
              </div>
            `;
          }).join("");
        }
      }
    }
    restorePeerModalInputs(inputSnap);
  }

  function openPeersModal(initialInlineMode = null) {
    state.openKebabPeerId = null;
    state.peerInlineMode = initialInlineMode;
    state.discoveredPinServerId = null;
    state.peerBusy = false;
    setPeerError("");
    state.discoveringPeers = true;
    peersModal.classList.add("open");
    renderPeersModal();
    postIpc("discover_peers");
  }

  function closePeersModal() {
    peersModal.classList.remove("open");
    state.openKebabPeerId = null;
    state.peerInlineMode = null;
    state.discoveredPinServerId = null;
    setPeerError("");
  }

  document.getElementById("btnPeers").addEventListener("click", () => openPeersModal());
  document.getElementById("btnClosePeers").addEventListener("click", closePeersModal);
  document.getElementById("btnClosePeersTop").addEventListener("click", closePeersModal);
  document.getElementById("btnScanPeers").addEventListener("click", () => {
    state.discoveringPeers = true;
    renderPeersModal();
    postIpc("discover_peers");
  });
  document.getElementById("btnToggleManualPeer").addEventListener("click", () => {
    const form = document.getElementById("peerManualForm");
    if (form) form.classList.toggle("open");
  });
  document.getElementById("btnConnectManualPeer").addEventListener("click", () => {
    if (state.peerBusy) return;
    const url = (document.getElementById("peerManualUrl").value || "").trim();
    const pin = (document.getElementById("peerManualPin").value || "").trim();
    const name = (document.getElementById("peerManualName").value || "").trim();
    if (!url || !pin) return;
    setPeerError("");
    state.peerBusy = true;
    const btn = document.getElementById("btnConnectManualPeer");
    if (btn) {
      btn.disabled = true;
      btn.textContent = t("peerConnecting");
    }
    postIpc("connect_peer", { url, pin, name: name || null });
  });

  document.getElementById("peersList").addEventListener("click", (e) => {
    const btn = e.target.closest("[data-peer-action]");
    if (!btn) return;
    e.stopPropagation();
    const action = btn.dataset.peerAction;
    const peerId = btn.dataset.peerId;
    if (action === "kebab") {
      state.openKebabPeerId = state.openKebabPeerId === peerId ? null : peerId;
      renderPeersModal();
    } else if (action === "toggle-visible" && peerId) {
      const p = state.peers.find((x) => x.id === peerId);
      if (p) postIpc("toggle_peer_visible", { peerId, visible: !p.visible });
    } else if (action === "refresh" && peerId) {
      state.openKebabPeerId = null;
      renderPeersModal();
      postIpc("refresh_peer", { peerId });
    } else if (action === "open-rename" && peerId) {
      state.openKebabPeerId = null;
      state.peerInlineMode = { type: "rename", peerId };
      setPeerError("");
      renderPeersModal({ preserveInputs: false });
    } else if (action === "open-edit" && peerId) {
      state.openKebabPeerId = null;
      state.peerInlineMode = { type: "edit", peerId };
      setPeerError("");
      renderPeersModal({ preserveInputs: false });
    } else if (action === "cancel-inline") {
      state.peerInlineMode = null;
      setPeerError("");
      renderPeersModal();
    } else if (action === "save-rename" && peerId) {
      const inp = document.getElementById("peerRenameInput");
      const newName = (inp ? inp.value : "").trim();
      if (newName) {
        state.peerInlineMode = null;
        postIpc("rename_peer", { peerId, name: newName });
      }
    } else if (action === "save-edit" && peerId) {
      if (state.peerBusy) return;
      const urlInp = document.getElementById("peerEditUrlInput");
      const pinInp = document.getElementById("peerEditPinInput");
      const url = (urlInp ? urlInp.value : "").trim();
      const pin = (pinInp ? pinInp.value : "").trim();
      if (!url) return;
      setPeerError("");
      state.peerBusy = true;
      renderPeersModal();
      postIpc("update_peer", { peerId, url, pin: pin || null });
    } else if (action === "remove" && peerId) {
      state.openKebabPeerId = null;
      if (state.peerInlineMode && state.peerInlineMode.peerId === peerId) {
        state.peerInlineMode = null;
      }
      postIpc("remove_peer", { peerId });
    }
  });

  document.getElementById("peersDiscoveredList").addEventListener("click", (e) => {
    const toggleBtn = e.target.closest("[data-disc-toggle-pin]");
    if (toggleBtn) {
      const sid = toggleBtn.dataset.discTogglePin;
      state.discoveredPinServerId = state.discoveredPinServerId === sid ? null : sid;
      setPeerError("");
      renderPeersModal();
      return;
    }
    const connectBtn = e.target.closest("[data-disc-connect]");
    if (connectBtn && !state.peerBusy) {
      const sid = connectBtn.dataset.discConnect;
      const d = state.discoveredPeers.find((x) => x.serverId === sid);
      const pinInp = document.getElementById("discPinInput");
      const pin = (pinInp ? pinInp.value : "").trim();
      if (!d || !pin) return;
      setPeerError("");
      state.peerBusy = true;
      renderPeersModal();
      postIpc("connect_peer", {
        url: d.baseUrl,
        pin,
        name: d.serverName,
        expectedServerId: d.serverId,
      });
    }
  });

  peersModal.addEventListener("click", (e) => {
    if (e.target === peersModal) {
      closePeersModal();
      return;
    }
    if (state.openKebabPeerId && !e.target.closest(".kebab-menu") && !e.target.closest(".kebab-btn")) {
      state.openKebabPeerId = null;
      renderPeersModal();
    }
  });
  peersModal.addEventListener("keydown", (e) => {
    if (e.key !== "Enter") return;
    const tEl = e.target;
    if (!tEl || !tEl.id) return;
    if (tEl.id === "peerManualUrl" || tEl.id === "peerManualPin" || tEl.id === "peerManualName") {
      document.getElementById("btnConnectManualPeer")?.click();
    } else if (tEl.id === "peerRenameInput") {
      peersModal.querySelector('[data-peer-action="save-rename"]')?.click();
    } else if (tEl.id === "peerEditUrlInput" || tEl.id === "peerEditPinInput") {
      peersModal.querySelector('[data-peer-action="save-edit"]')?.click();
    } else if (tEl.id === "discPinInput") {
      peersModal.querySelector("[data-disc-connect]")?.click();
    }
  });

  // Close modals on backdrop click or Escape key
  [settingsModal, tmdbModal, aboutModal].forEach((m) => {
    m.addEventListener("click", (e) => {
      if (e.target === m) m.classList.remove("open");
    });
  });
  window.addEventListener("keydown", (e) => {
    if (e.key !== "Escape") return;
    if (peersModal.classList.contains("open")) {
      closePeersModal();
    } else if (settingsModal.classList.contains("open")) {
      settingsModal.classList.remove("open");
    } else if (tmdbModal.classList.contains("open")) {
      tmdbModal.classList.remove("open");
    } else if (aboutModal.classList.contains("open")) {
      aboutModal.classList.remove("open");
    } else if (engineModal.classList.contains("open") && !document.getElementById("btnCancelEngine").disabled) {
      engineModal.classList.remove("open");
      state.pendingPlayItemId = null;
    }
  });

  // Rust -> JS bridge callback
  window.__zakievPush = (evt) => {
    if (!evt || typeof evt !== "object") return;
    switch (evt.type) {
      case "state":
        if (SUPPORTED_LANGS.has(evt.lang)) {
          if (evt.lang !== currentLang) {
            currentLang = evt.lang;
            titleCollator = new Intl.Collator(currentLang, { sensitivity: "base", numeric: true });
            applyStaticI18n();
            renderUpdateBanner();
          }
        }
        state.serverName = evt.serverName ?? state.serverName;
        state.version = evt.version ?? state.version;
        state.patchRev = Number(evt.patchRev || 0);
        state.port = evt.port ?? state.port;
        if (typeof evt.lanOnline === "boolean") state.lanOnline = evt.lanOnline;
        state.lanUrls = Array.isArray(evt.lanUrls) ? evt.lanUrls : [];
        if (evt.netSignal && typeof evt.netSignal === "object") {
          state.netSignal = evt.netSignal;
        }
        if (typeof evt.connectedClients === "number") {
          state.connectedClients = evt.connectedClients;
          if (!state.pinUserToggled) {
            state.pinRevealed = state.connectedClients === 0;
          }
        }
        if (typeof evt.compactHeaderMode === "boolean") {
          state.compactHeaderMode = evt.compactHeaderMode;
          state.headerCompact = evt.compactHeaderMode;
        } else if (evt.compactHeaderMode === null) {
          state.compactHeaderMode = null;
          if (state.connectedClients > 0) {
            state.headerCompact = true;
          }
        }
        state.pin = evt.pin ?? "";
        state.hasBuiltInTmdb = Boolean(evt.hasBuiltInTmdb);
        state.hasCustomTmdb = Boolean(evt.hasCustomTmdb);
        state.tmdbEnabled = evt.tmdbEnabled !== false;
        state.uiLanguage = evt.uiLanguage || "auto";
        state.preferredAudioLang = evt.preferredAudioLang || "auto";
        state.preferredSubtitleLang = evt.preferredSubtitleLang || "default";
        state.autoPlayNextEpisode = evt.autoPlayNextEpisode !== false;
        state.autoScanFolders = evt.autoScanFolders !== false;
        state.watchedFolders = Array.isArray(evt.watchedFolders) ? evt.watchedFolders : [];
        state.minimizeToTray = evt.minimizeToTray !== false;
        state.launchAtStartup = Boolean(evt.launchAtStartup);
        state.officialRepo = evt.officialRepo || state.officialRepo;
        state.items = Array.isArray(evt.items) ? evt.items : [];
        if (Array.isArray(evt.peers)) state.peers = evt.peers;
        if (Array.isArray(evt.peerItems)) state.peerItems = evt.peerItems;
        if (
          state.selectedPc !== "all" &&
          state.selectedPc !== "local" &&
          !state.peers.some((p) => p.id === state.selectedPc && p.visible)
        ) {
          state.selectedPc = "all";
        }
        rebuildCatalogCache();
        renderHeaderAndConnection();
        renderCatalog();
        if (settingsModal.classList.contains("open")) renderWatchedFoldersList();
        if (peersModal.classList.contains("open")) renderPeersModal();
        break;
      case "peers_update":
        state.peers = Array.isArray(evt.peers) ? evt.peers : [];
        state.peerItems = Array.isArray(evt.peerItems) ? evt.peerItems : [];
        if (
          state.selectedPc !== "all" &&
          state.selectedPc !== "local" &&
          !state.peers.some((p) => p.id === state.selectedPc && p.visible)
        ) {
          state.selectedPc = "all";
        }
        rebuildCatalogCache();
        renderPeersTopAndChips();
        renderCatalog();
        if (peersModal.classList.contains("open")) renderPeersModal();
        break;
      case "peers_discovered":
        state.discoveringPeers = false;
        state.discoveredPeers = Array.isArray(evt.peers) ? evt.peers : [];
        // Update ONLY the discovery section so open rename/edit inputs stay untouched (`P2-1`)
        if (peersModal.classList.contains("open")) renderPeersModal({ discoveryOnly: true });
        break;
      case "peer_connect_result": {
        state.peerBusy = false;
        const manualBtn = document.getElementById("btnConnectManualPeer");
        if (manualBtn) {
          manualBtn.disabled = false;
          manualBtn.textContent = t("peerBtnAdd");
        }
        if (evt.ok) {
          setPeerError("");
          state.peerInlineMode = null;
          state.discoveredPinServerId = null;
          const mForm = document.getElementById("peerManualForm");
          if (mForm) mForm.classList.remove("open");
          const mPin = document.getElementById("peerManualPin");
          if (mPin) mPin.value = "";
          const mUrl = document.getElementById("peerManualUrl");
          if (mUrl) mUrl.value = "";
          const mName = document.getElementById("peerManualName");
          if (mName) mName.value = "";
        } else {
          setPeerError(evt.error || t("peerUnreachable"));
        }
        if (peersModal.classList.contains("open")) renderPeersModal();
        break;
      }
      case "lan_status":
        state.lanOnline = Boolean(evt.online);
        renderHeaderAndConnection();
        break;
      case "clients_update":
        if (typeof evt.connectedClients === "number") {
          state.connectedClients = evt.connectedClients;
          if (!state.pinUserToggled) {
            state.pinRevealed = state.connectedClients === 0;
          }
          if (state.updateInfo?.hasUpdate && !state.updateAutoInstalling) {
            state.updateConnectedWarn = evt.connectedClients;
            renderUpdateBanner();
          }
        }
        if (evt.autoCollapse && state.compactHeaderMode === null) {
          state.headerCompact = true;
        }
        renderHeaderAndConnection();
        break;
      case "header_update":
        if (typeof evt.compactHeaderMode === "boolean") {
          state.compactHeaderMode = evt.compactHeaderMode;
          state.headerCompact = evt.compactHeaderMode;
          renderHeaderAndConnection();
        }
        break;
      case "net_signal":
        if (evt.signal && typeof evt.signal === "object") {
          state.netSignal = evt.signal;
          renderNetSignalPill();
        }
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
        state.updateAutoInstalling = Boolean(evt.autoInstalling);
        state.updateConnectedWarn = typeof evt.connectedClients === "number"
          ? evt.connectedClients
          : state.connectedClients;
        if (state.updateAutoInstalling && evt.manualCheck) {
          settingsModal.classList.remove("open");
        }
        renderUpdateBanner();
        break;
      case "update_progress":
        state.updateAutoInstalling = true;
        document.getElementById("updateBanner").classList.add("visible");
        document.getElementById("btnInstallUpdate").disabled = true;
        document.getElementById("updateProgressWrap").classList.add("visible");
        document.getElementById("updateProgressLabel").textContent = `${evt.label || t("updatingFallback")} (${evt.percent || 0}%)`;
        document.getElementById("updateProgressFill").style.width = `${Math.min(100, Math.max(0, evt.percent || 0))}%`;
        break;
      case "update_error":
        state.updateAutoInstalling = false;
        document.getElementById("btnInstallUpdate").disabled = false;
        if (document.getElementById("btnInstallUpdateModal")) {
          document.getElementById("btnInstallUpdateModal").disabled = false;
        }
        document.getElementById("updateProgressWrap").classList.remove("visible");
        document.getElementById("cfgUpdateStatus").textContent = evt.message || t("updateErrorFallback");
        renderUpdateBanner();
        showToast(evt.message || t("updateErrorFallback"));
        break;
      case "engine_status":
        state.engineStatus = evt.status || null;
        break;
      case "portable_tip":
        if (portableTipModal && evt.exePath) {
          const pathEl = document.getElementById("portableTipPath");
          if (pathEl) pathEl.textContent = String(evt.exePath);
          portableTipModal.classList.add("open");
        }
        break;
      case "engine_required":
        state.engineStatus = evt.status || null;
        state.pendingPlayItemId = evt.itemId || null;
        document.getElementById("engineTargetTitle").textContent = evt.title || t("engineDefaultTarget");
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
        document.getElementById("engineProgressLabel").textContent = `${evt.label || t("engineInstalling")} (${evt.percent || 0}%)`;
        document.getElementById("engineProgressFill").style.width = `${Math.min(100, Math.max(0, evt.percent || 0))}%`;
        break;
      case "engine_installed":
        state.engineStatus = evt.status || null;
        state.pendingPlayItemId = null;
        document.getElementById("btnConfirmEngine").disabled = false;
        document.getElementById("btnCancelEngine").disabled = false;
        engineModal.classList.remove("open");
        showToast(t("engineInstalledToast"));
        break;
      case "engine_error":
        document.getElementById("btnConfirmEngine").disabled = false;
        document.getElementById("btnCancelEngine").disabled = false;
        document.getElementById("engineErrorText").textContent = evt.message || t("engineInstallError");
        document.getElementById("engineErrorText").style.display = "block";
        break;
    }
  };

  // Apply detected FR/EN language to static DOM immediately, then request initial state
  applyStaticI18n();
  postIpc("init");
})();

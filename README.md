<p align="center">
  <img src="assets/banner.svg" alt="Zakiev Player &amp; Zakiev Bridge" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/exandersfr/zakiev-player/releases/latest">
    <img src="https://img.shields.io/github/v/release/exandersfr/zakiev-player?label=Latest%20Release&color=ff3b1d&style=for-the-badge" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(LibVLC)-181a1f?style=for-the-badge&logo=android&logoColor=ff3b1d" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Windows-10%2F11%20(Portable%20~5%20MB)-181a1f?style=for-the-badge&logo=windows&logoColor=22c55e" alt="Windows 10/11" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-181a1f?style=for-the-badge" alt="MIT License" />
  </a>
</p>

<p align="center">
  <strong><a href="#english">English</a></strong> &middot; <strong><a href="#fran%C3%A7ais">Français</a></strong> &middot;
  <a href="https://zakiev.fr/player/">Website (zakiev.fr)</a> &middot;
  <a href="SECURITY.md">Security</a> &middot;
  <a href="THIRD_PARTY_NOTICES.md">Third-Party Notices</a>
</p>

---

<a id="english"></a>

## Overview

**Zakiev Player** is a fast, ad-free, open-source Android video player built with **LibVLC** and **Jetpack Compose**, paired with **Zakiev Bridge** — an ultra-lightweight (~5 MB) portable native Windows companion (Rust + WebView2) that streams your PC media library over your local Wi-Fi/Ethernet network **with zero file copying, no media server setup, and no account**.

> **A [Zakiev](https://zakiev.fr/player/) project • by [Exanders.com](https://exanders.com)**

### Screenshots

<p align="center">
  <img src="assets/screenshots/player.jpg" alt="Zakiev Player landscape playback UI" width="76%" />
</p>
<p align="center">
  <img src="assets/screenshots/library.jpg" alt="Zakiev Player local library with TMDB artwork" width="32%" />
  &nbsp;&nbsp;
  <img src="assets/screenshots/bridge-connect.jpg" alt="Zakiev Bridge local Wi-Fi PIN pairing on Android" width="32%" />
</p>

---

### Why Zakiev Player & Bridge?

| | Zakiev Player + Bridge | VLC (local / SMB) | Plex / Jellyfin |
|---|---|---|---|
| **Setup time** | ~30 seconds (portable `.exe`, drag & drop folders, 6-digit PIN) | Manual SMB shares / credentials | Server install, database & port setup |
| **Account / Cloud** | **None** (100% local & private LAN) | None | Account / server admin required |
| **TMDB series grouping & synced resume** | **Built-in** (`Series → Seasons → Episodes`, Android ↔ PC) | Folder browsing only | Built-in |
| **Built-in PC playback + Multi-PC LAN** | **Built-in** (`libmpv` on demand + `PC ↔ PC` fusion) | Separate players | Web / external client |
| **Ads, tracking & license** | **0 ads · 0 trackers · MIT open-source** | Open-source | Freemium / self-hosted |

---

### Download

| Application | Platform | Distribution |
|---|---|---|
| <img src="assets/zakiev-player-icon.svg" width="22" align="absmiddle" /> **Zakiev Player** | Android 8.0+ (phones & tablets) | **Google Play** *(closed testing in progress — public launch targeted for Jan 15, 2027, see [zakiev.fr/player/](https://zakiev.fr/player/))* |
| <img src="assets/zakiev-bridge-icon.svg" width="22" align="absmiddle" /> **Zakiev Bridge** | Windows 10 / 11 (64-bit, portable executable + PC player) | `Zakiev Bridge.exe` + `SHA256SUMS.txt` on **[GitHub Releases](https://github.com/exandersfr/zakiev-player/releases/latest)** |

> [!NOTE]
> **First launch on Windows — 3 quick notes:**
> 1. **Portable executable (no installer):** `Zakiev Bridge.exe` is **the application itself**, not a setup wizard. Move it wherever you prefer (Desktop, Documents, or a dedicated folder) instead of leaving it in `Downloads`.
> 2. **Windows SmartScreen:** Open-source Authenticode code signing (SignPath Foundation) is currently being set up, so Windows may show a SmartScreen prompt on first launch. Click **More info → Run anyway** (100% public source code, built via GitHub Actions with `SHA256SUMS.txt` — verify with `Get-FileHash "Zakiev Bridge.exe" -Algorithm SHA256`).
> 3. **Windows Firewall & PC engine:** Allow access on **Private networks** for local Wi-Fi UDP discovery (`8766`) and LAN streaming (`8765`). The optional `libmpv` PC playback engine (~28.4 MB, GNU LGPL v3) downloads automatically on demand only on your first PC playback.

---

### Key Features (`v2.5.0`)

#### Zakiev Player (Android)
- **LibVLC playback engine**: hardware MediaCodec decoding, fast seek, broad format support (**MKV, MP4, AVI, MOV, WebM, TS**), 10 preferred audio languages (including Japanese/VO, FR VFF/VFQ), MKV/MP4 chapters (list, seekbar markers, scrub tooltip, intro skip), and internal/external subtitles (`.srt`, `.ass`, `.ssa`, `.vtt`) with millisecond sync offset.
- **Comfort & gestures**: double-tap ±10 s, long-press 2× speed, brightness/volume vertical gestures, horizontal scrub, adaptive 4-edge fit + free pinch zoom (100–400%), **touch screen lock**, custom sleep timer (5 min → 4 h or end of video), Picture-in-Picture (PiP), background audio playback, and built-in **Help & gestures guide**.
- **Organized library**: automatic **Movies / Series (`S1/S2/S3 → Episodes`) / Folders** grouping, TMDB artwork & metadata, Resume watching, duration filter, and persistent **Zakiev Bridge** sessions with cross-device progress sync (95% watched threshold).
- **6 languages**: French, English, Spanish, Portuguese, German, Italian.

#### Zakiev Bridge (Windows PC)
- **Zero-copy LAN streaming & portable app (~5 MB)**: native Rust + WebView2 window (no console window, no installer), drag-and-drop folders/files, automatic 5-minute new-file scan, external drive offline state with **`volume_serial` anti-loss guard** (prevents false deletion if Windows reassigns a USB drive letter), and local **Wi-Fi / Ethernet signal indicator**.
- **Built-in PC video player (`libmpv`, GNU LGPL v3)**: downloaded once on demand (~28.4 MB from the official `engine-mpv-v1` GitHub mirror, SHA-256 verified) into `%APPDATA%\Zakiev Bridge\engine` (no UAC prompt). Borderless Windows fullscreen, single-window screen sharing (`WS_EX_TOOLWINDOW` for Discord/OBS), chapters (`H`), subtitle size/language preferences, keyboard shortcuts (`?`), and synced resume with Android.
- **Multi-PC LAN (`PC ↔ PC`)**: merge libraries from your other Windows PCs running Zakiev Bridge over LAN with direct playback and strict non-relay isolation.
- **Automatic micro-patches & Windows integration**: SHA-256-verified auto-updates (never interrupts active PC playback or connected phones), System Tray menu, launch with Windows, optional TMDB opt-out toggle, and 6 languages.

---

### Quick Start (PC → Android in 3 Steps)

1. Download **`Zakiev Bridge.exe`** from [GitHub Releases](https://github.com/exandersfr/zakiev-player/releases/latest), move it out of `Downloads`, and launch it (a random **6-digit PIN** is generated automatically).
2. **Drag and drop** your movie or series folders into Zakiev Bridge (nothing is copied).
3. Open **Zakiev Player** on Android → **`PC (Bridge)`** tab → pick your auto-discovered PC on Wi-Fi (or enter its local IP) and enter the 6-digit PIN.

---

### Security & Privacy

- **100% local / private LAN**: your videos never leave your device or private home network. `Zakiev Bridge` rejects non-private IP addresses (`403 Forbidden`) and exposes **zero admin HTTP routes** (all settings, PIN updates, folder imports, and updates run strictly over local WebView IPC).
- **Hardened auth & encrypted secrets**: 6-digit random PIN hashed with **Argon2id** (IP + subnet rate-limited), exchanged for persistent **HMAC**-signed session tokens; secrets encrypted at rest via **Windows DPAPI** and **Android Keystore** (`allowBackup="false"`).
- **Verified downloads**: updates and the optional `libmpv` archive are fetched over HTTPS strictly from `exandersfr/zakiev-player` Releases and verified against **SHA-256** checksums.
- See [SECURITY.md](SECURITY.md) for private vulnerability reporting and [zakiev.fr/player/privacy/](https://zakiev.fr/player/privacy/) for the full privacy policy.

---

### Build from Source

#### Android (`Zakiev Player`)
Requirements: JDK 21, Android SDK (API 36).
```bash
# Add to local.properties (gitignored):
# sdk.dir=...
# tmdb.apiKey=YOUR_OPTIONAL_TMDB_KEY
# github.repo=exandersfr/zakiev-player
./gradlew testDebugUnitTest assembleDebug
```

#### Windows (`Zakiev Bridge`)
Requirements: Rust stable (`cargo`), WebView2 Runtime (built into Windows 10/11).
```powershell
cd zakiev-bridge
cargo test --locked
cargo build --release --locked
```

---

### Credits, Attribution & Licenses

- **Project**: [zakiev.fr/player/](https://zakiev.fr/player/) • by [Exanders.com](https://exanders.com) (**Exanders - Zakiev**) • Contact: [contact@zakiev.fr](mailto:contact@zakiev.fr)
- **Privacy & Legal**: [Privacy Policy](https://zakiev.fr/player/privacy/) • [Legal & Licenses](https://zakiev.fr/player/legal/)
- **License**: [MIT](LICENSE) — see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party libraries (**LibVLC** under GNU LGPL v2.1+ with GPL v2+ modules, **libmpv** under GNU LGPL v3, AndroidX / Jetpack Compose under Apache 2.0, Rust crates).
- **TMDB**: *This product uses the TMDB API but is not endorsed or certified by TMDB.*
- **Usage disclaimer**: Zakiev Player and Zakiev Bridge are local and personal network (LAN) playback tools only. They do not provide, host, or distribute any audiovisual content.

---

<a id="français"></a>

## Présentation (FR)

**Zakiev Player** est un lecteur vidéo Android rapide, gratuit, open-source et sans publicité basé sur **LibVLC** et **Jetpack Compose**, accompagné de **Zakiev Bridge** — un compagnon Windows natif ultra-léger (~5 Mo, Rust + WebView2, **exécutable portable sans installeur**) permettant de diffuser ta médiathèque PC sur le réseau local Wi-Fi/Ethernet **sans rien copier, sans serveur complexe ni compte**.

### Pourquoi Zakiev Player & Bridge ?

| | Zakiev Player + Bridge | VLC (local / SMB) | Plex / Jellyfin |
|---|---|---|---|
| **Mise en place** | ~30 secondes (`.exe` portable, glisser-déposer, PIN 6 chiffres) | Partages SMB / identifiants manuels | Installation serveur, base de données, ports |
| **Compte / Cloud** | **Aucun** (100 % local & LAN privé) | Aucun | Compte / administration serveur |
| **Mosaïque TMDB & reprise synchro** | **Intégré** (`Séries → Saisons → Épisodes`, Android ↔ PC) | Dossiers bruts uniquement | Intégré |
| **Lecteur PC intégré + Multi-PC LAN** | **Intégré** (`libmpv` à la demande + fusion `PC ↔ PC`) | Lecteurs séparés | Client web / tiers |
| **Pub, suivi & licence** | **0 pub · 0 tracker · Open-source MIT** | Open-source | Freemium / auto-hébergé |

### Téléchargement & premier lancement sur Windows

- **Zakiev Player (Android 8.0+, téléphones & tablettes)** : **Google Play** *(test fermé en cours — sortie publique visée le 15 janvier 2027, voir [zakiev.fr/player/](https://zakiev.fr/player/))*.
- **Zakiev Bridge (Windows 10 / 11, 64 bits)** : **`Zakiev Bridge.exe`** + `SHA256SUMS.txt` dans **[GitHub Releases](https://github.com/exandersfr/zakiev-player/releases/latest)**.

> [!NOTE]
> **Premier lancement sur Windows — 3 points utiles :**
> 1. **Exécutable portable (pas d'installeur) :** `Zakiev Bridge.exe` est **directement le logiciel**, pas un assistant d'installation. Déplace-le où tu veux (Bureau, Documents ou dossier dédié) plutôt que de le laisser dans *Téléchargements*.
> 2. **Windows SmartScreen :** la signature open-source Authenticode (SignPath Foundation) est en cours ; au 1er lancement, clique sur **Informations complémentaires → Exécuter quand même** (code 100 % public, compilation GitHub Actions + vérification `Get-FileHash "Zakiev Bridge.exe" -Algorithm SHA256`).
> 3. **Pare-feu Windows & moteur PC :** autorise l'accès sur **Réseaux privés** pour la découverte Wi-Fi locale (UDP `8766` / TCP `8765`). Le moteur vidéo PC `libmpv` (~28,4 Mo, GNU LGPL v3) est téléchargé automatiquement à la demande uniquement lors de ta première lecture sur PC.

### Fonctionnalités principales (`v2.5.0`)

- **Zakiev Player (Android)** : moteur LibVLC (**MKV, MP4, AVI, MOV, WebM, TS**), 10 langues audio préférées (VFF/VFQ, VO/Japonais…), chapitres MKV/MP4 avec marqueurs, sous-titres internes/externes (`.srt`, `.ass`, `.ssa`, `.vtt`) synchronisables, gestes tactiles, **verrouillage tactile**, zoom adaptatif 4 bords + pincement, minuterie de veille (5 min → 4 h), PiP, lecture en arrière-plan, guide **Aide & gestes**, 6 langues et sessions Bridge persistantes.
- **Zakiev Bridge (Windows PC)** : exécutable portable ~5 Mo sans console, lecteur PC **`libmpv`** (GNU LGPL v3, ~28,4 Mo à la demande vérifié SHA-256), **Multi-PC LAN (`PC ↔ PC`)** direct sans relais, détection auto des nouveaux fichiers (5 min), protection anti-suppression des disques externes (`volume_serial`), voyant signal Wi-Fi/Ethernet, fenêtre unique pour partage d'écran (Discord/OBS), micro-patchs automatiques vérifiés SHA-256, System Tray, opt-out TMDB et 6 langues.

### Démarrage rapide (PC → Android en 3 étapes)

1. Télécharge **`Zakiev Bridge.exe`** depuis [GitHub Releases](https://github.com/exandersfr/zakiev-player/releases/latest), place-le hors de *Téléchargements* et lance-le (un **PIN à 6 chiffres** est généré automatiquement).
2. **Glisse-dépose** tes dossiers de films ou séries dans Zakiev Bridge (zéro copie).
3. Ouvre **Zakiev Player** sur Android → onglet **`PC (Bridge)`** → sélectionne ton PC détecté en Wi-Fi (ou saisis son IP locale) puis entre le code PIN.

### Compilation, sécurité & licences

- **Compiler Android** : `./gradlew testDebugUnitTest assembleDebug` (JDK 21, SDK 36).
- **Compiler Bridge PC** : `cd zakiev-bridge && cargo test --locked && cargo build --release --locked`.
- **Sécurité** : signalement privé via [SECURITY.md](SECURITY.md) ou [contact@zakiev.fr](mailto:contact@zakiev.fr).
- **Licences & TMDB** : licence [MIT](LICENSE) — voir [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md), [Confidentialité](https://zakiev.fr/player/privacy/) et [Mentions légales](https://zakiev.fr/player/legal/). *Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.* Zakiev Player et Zakiev Bridge ne fournissent, n'hébergent et ne distribuent aucun contenu audiovisuel.

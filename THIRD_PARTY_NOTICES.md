# Mentions légales et licences tierces — Zakiev Player & Zakiev Bridge

Un projet [Zakiev](https://zakiev.fr) par [Exanders.com](https://exanders.com).

## Clause d'usage

Zakiev Player (Android) et Zakiev Bridge (Windows) sont des outils de lecture vidéo locale et de diffusion sur réseau personnel (LAN). Ils ne fournissent, n'hébergent et ne distribuent aucun contenu audiovisuel. Chaque utilisateur est seul responsable des fichiers stockés sur ses propres appareils.

---

## Métadonnées — The Movie Database (TMDB)

> Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.
>
> *This product uses the TMDB API but is not endorsed or certified by TMDB.*

Site officiel : https://www.themoviedb.org/

---

## Bibliothèques tierces — Zakiev Player (Android)

| Composant | Licence | Source |
|---|---|---|
| **LibVLC (`org.videolan.android:libvlc-all`)** | GNU LGPL v2.1 ou ultérieure | https://code.videolan.org/videolan/vlc-android |
| **Kotlin & Kotlinx Coroutines** | Apache License 2.0 | https://github.com/JetBrains/kotlin |
| **AndroidX (Core, Activity, Lifecycle, Media, DocumentFile)** | Apache License 2.0 | https://developer.android.com/jetpack/androidx |
| **Jetpack Compose & Material 3** | Apache License 2.0 | https://developer.android.com/jetpack/compose |

Conformément à la licence **GNU LGPL v2.1+**, la bibliothèque LibVLC est liée dynamiquement sous forme de dépendance Gradle officielle (`org.videolan.android:libvlc-all`) et son code source complet est disponible auprès de VideoLAN. Les utilisateurs peuvent recompiler Zakiev Player depuis le présent dépôt avec toute version binaire compatible de LibVLC.

---

## Bibliothèques tierces — Zakiev Bridge (Windows / Rust)

| Composant | Licence | Source |
|---|---|---|
| **Axum, Tokio, Tower-HTTP** | MIT | https://github.com/tokio-rs |
| **Reqwest, Serde, Serde JSON** | MIT / Apache-2.0 | https://crates.io |
| **Rustls & WebPKI Roots** | Apache-2.0 / ISC / MIT / MPL-2.0 | https://github.com/rustls/rustls |
| **Tao & Wry (WebView2)** | Apache-2.0 / MIT | https://github.com/tauri-apps |
| **Argon2, HMAC, SHA-2, Subtle, Rand** | MIT / Apache-2.0 | https://github.com/RustCrypto |
| **RFD (Native File Dialog)** | MIT | https://github.com/PolyMeilex/rfd |
| **Windows-Sys** | MIT / Apache-2.0 | https://github.com/microsoft/windows-rs |
| **Base64, URL Encoding, Directories** | MIT / Apache-2.0 | https://crates.io |
| **libloading & sevenz-rust** | ISC / MIT / Apache-2.0 | https://crates.io |
| **libmpv (optionnel, téléchargé à la demande)** | GNU LGPL v2.1 ou ultérieure | https://mpv.io/ |

Conformément à la licence **GNU LGPL v2.1+**, la bibliothèque `libmpv-2.dll` (build LGPL) est chargée dynamiquement à l'exécution depuis `%APPDATA%\Zakiev Bridge\engine` (ou `%ProgramFiles%\Zakiev Bridge\engine`) sans liaison statique dans l'exécutable `Zakiev Bridge.exe`.

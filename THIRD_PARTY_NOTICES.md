# Third-Party Notices & Open-Source Licenses / Mentions légales et licences tierces

**Zakiev Player** (`fr.zakiev.player`, Android) & **Zakiev Bridge** (Windows PC)  
A [Zakiev](https://zakiev.fr/player/) project by [Exanders.com](https://exanders.com) — Contact: [contact@zakiev.fr](mailto:contact@zakiev.fr)

---

## Usage Disclaimer / Clause d'usage

Zakiev Player (Android) and Zakiev Bridge (Windows) are exclusively local video playback and personal network (LAN) streaming tools. They do not provide, host, index, or distribute any audiovisual content. Each user is solely responsible for the files stored on their own devices and for complying with applicable laws.

*Zakiev Player (Android) et Zakiev Bridge (Windows) sont exclusivement des outils de lecture vidéo locale et de diffusion sur réseau personnel (LAN). Ils ne fournissent, n'hébergent, n'indexent et ne distribuent aucun contenu audiovisuel. Chaque utilisateur est seul responsable des fichiers stockés sur ses propres appareils.*

---

## Metadata — The Movie Database (TMDB)

> This product uses the TMDB API but is not endorsed or certified by TMDB.
>
> *Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.*

Official website / Site officiel : https://www.themoviedb.org/

---

## Project License / Licence du projet

- **Zakiev Player & Zakiev Bridge** — **[MIT License](LICENSE)**  
  Source repository: https://github.com/exandersfr/zakiev-player

---

## Third-Party Libraries — Zakiev Player (Android)

| Component | License | Source |
|---|---|---|
| **LibVLC (`org.videolan.android:libvlc-all`)** | **GNU LGPL v2.1+** *(includes certain modules under **GNU GPL v2+**, such as `libdvdcss`, `libdvdread`, and `libdvdnav`)* | https://code.videolan.org/videolan/vlc-android & https://code.videolan.org/videolan/vlc |
| **Kotlin & Kotlinx Coroutines** | Apache License 2.0 | https://github.com/JetBrains/kotlin |
| **AndroidX (Core, Activity, Lifecycle, Media, DocumentFile)** | Apache License 2.0 | https://developer.android.com/jetpack/androidx |
| **Jetpack Compose & Material 3** | Apache License 2.0 | https://developer.android.com/jetpack/compose |

`org.videolan.android:libvlc-all` is dynamically linked as an official Gradle dependency from VideoLAN. Full VideoLAN source code is publicly available at the links above, and users can rebuild Zakiev Player from this repository against any compatible LibVLC binary.

*`org.videolan.android:libvlc-all` est lié dynamiquement en tant que dépendance Gradle officielle de VideoLAN (GNU LGPL v2.1+, incluant certains modules VideoLAN sous GNU GPL v2+). Le code source complet est disponible chez VideoLAN et tout utilisateur peut recompiler Zakiev Player depuis ce dépôt.*

---

## Third-Party Libraries — Zakiev Bridge (Windows / Rust)

| Component | License | Source |
|---|---|---|
| **libmpv** *(optional PC video engine, ~28.4 MB, downloaded on demand from the official `engine-mpv-v1` GitHub mirror, SHA-256 verified)* | **GNU LGPL v3** | https://mpv.io/ |
| **Axum, Tokio, Tower, Tower-HTTP** | MIT | https://github.com/tokio-rs |
| **Reqwest, Serde, Serde JSON, Bytes, Futures-Util** | MIT / Apache-2.0 | https://crates.io |
| **Rustls & WebPKI Roots** | Apache-2.0 / ISC / MIT / MPL-2.0 | https://github.com/rustls/rustls |
| **Tao & Wry (WebView2)** | Apache-2.0 / MIT | https://github.com/tauri-apps |
| **Argon2, HMAC, SHA-2, Subtle, Rand** | MIT / Apache-2.0 | https://github.com/RustCrypto |
| **RFD (Native File Dialog)** | MIT | https://github.com/PolyMeilex/rfd |
| **Windows-Sys** | MIT / Apache-2.0 | https://github.com/microsoft/windows-rs |
| **Base64, URL Encoding, Directories, Winresource** | MIT / Apache-2.0 | https://crates.io |
| **libloading & sevenz-rust2** | ISC / MIT / Apache-2.0 | https://crates.io |

In accordance with **GNU LGPL v3**, the optional LGPL build of `libmpv-2.dll` is downloaded on demand and loaded dynamically at runtime from `%APPDATA%\Zakiev Bridge\engine` (never statically linked into `Zakiev Bridge.exe`).

**Transitive Cargo dependencies:** all direct and transitive Rust crate versions are pinned in [`zakiev-bridge/Cargo.lock`](zakiev-bridge/Cargo.lock) and distributed under permissive / weak-copyleft OSI-approved licenses (`MIT`, `Apache-2.0`, `BSD-2-Clause`, `BSD-3-Clause`, `ISC`, `MPL-2.0`, `Zlib`, `Unicode-3.0`).

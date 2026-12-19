<p align="center">
  <img src="assets/banner.svg" alt="Zakiev Player &amp; Zakiev Bridge" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/exandersfr/zakiev-player/releases/latest">
    <img src="https://img.shields.io/github/v/release/exandersfr/zakiev-player?label=Dernière%20version&color=ff3b1d&style=for-the-badge" alt="Dernière version" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(LibVLC)-181a1f?style=for-the-badge&logo=android&logoColor=ff3b1d" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Windows-10%2F11%20(Zakiev%20Bridge)-181a1f?style=for-the-badge&logo=windows&logoColor=22c55e" alt="Windows 10/11" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Licence-MIT-181a1f?style=for-the-badge" alt="Licence MIT" />
  </a>
</p>

---

**Zakiev Player** est un lecteur vidéo Android rapide basé sur **LibVLC** et **Jetpack Compose**, conçu pour lire instantanément tes fichiers vidéo locaux (MKV 4K HDR, MP4, AVI, WebM, sous-titres intégrés et externes) et diffuser sans copie ta bibliothèque PC sur le réseau local via son compagnon Windows natif **Zakiev Bridge**.

> **Un projet [Zakiev](https://zakiev.fr) • par [Exanders.com](https://exanders.com)**

---

## Téléchargement

Les versions officielles signées (APK Android + exécutable Windows + fichier d'intégrité `SHA256SUMS.txt`) sont disponibles dans l'onglet **[Releases](https://github.com/exandersfr/zakiev-player/releases/latest)** :

| Application | Plateforme | Fichier |
|---|---|---|
| <img src="assets/zakiev-player-icon.svg" width="22" align="absmiddle" /> **Zakiev Player** | Android 8.0+ (téléphones & TV 64 bits) | `ZakievPlayer-vX.Y.Z-arm64-v8a.apk` |
| <img src="assets/zakiev-player-icon.svg" width="22" align="absmiddle" /> **Zakiev Player** | Android TV / boîtiers 32 bits | `ZakievPlayer-vX.Y.Z-armeabi-v7a.apk` |
| <img src="assets/zakiev-player-icon.svg" width="22" align="absmiddle" /> **Zakiev Player** | Android 8.0+ (universel ARM64 + ARMv7) | `ZakievPlayer-vX.Y.Z-universal.apk` |
| <img src="assets/zakiev-bridge-icon.svg" width="22" align="absmiddle" /> **Zakiev Bridge** | Windows 10 / 11 (64 bits, lecteur PC + passerelle LAN) | `Zakiev Bridge.exe` |

---

## Fonctionnalités principales

### Zakiev Player (Android)
- **Moteur LibVLC optimisé** : décodage matériel MediaCodec, avance/retour quasi instantané (`fast-seek`), support MKV/MP4/AVI/WebM/TS, pistes audio multiples et sous-titres internes ou externes (`.srt`, `.ass`, `.ssa`, `.vtt`).
- **Interface plein écran épurée** :
  - Double-tap cumulatif ±10 s, appui long vitesse 2×, gestes verticaux luminosité/volume, glissement horizontal pour avancer/reculer, pincement pour recadrer.
  - **Rotation automatique intelligente** : passage automatique en paysage pour les vidéos horizontales et retour en portrait à la fermeture.
  - **Tiroir « Plus d'épisodes »** : liste ordonnée des épisodes du dossier ou du serveur PC affichée sur la droite **sans interrompre la lecture**.
  - **Infos TMDB** : affiches, synopsis, notes et épisodes consultables en un clic depuis la bibliothèque ou pendant la lecture.
  - **Picture-in-Picture (PiP)** et lecture en arrière-plan avec contrôles de notification.
- **Affichage en mosaïque & séries par saisons** : grille d'affiches TMDB avec regroupement automatique **Série → S1/S2/S3 → Épisodes** et ouverture directe des films.
- **Vérification des mises à jour** : détection automatique sur GitHub Releases publiques (zéro token, aucune permission `REQUEST_INSTALL_PACKAGES`) avec ouverture directe de GitHub dans le navigateur.

### Zakiev Bridge (Windows PC)
- **Lecteur vidéo PC intégré (`libmpv` LGPL à la demande)** : lis tes films et séries (MKV 4K HDR, HEVC/AV1, AC3/DTS, multi-audio, sous-titres internes et externes `.srt`/`.ass`/`.vtt`) directement dans Zakiev Bridge en mode cinéma sans barre de titre, avec tiroir latéral **« Plus d'épisodes »**, **Infos TMDB**, raccourcis clavier complets et **reprise synchronisée en temps réel** entre PC, Android et Android TV. Le moteur vidéo (~28 Mo) est téléchargé une seule fois à la demande avec double vérification SHA-256 dans `%APPDATA%\Zakiev Bridge\engine` (zéro demande administrateur, zéro fichier créé à côté du `.exe`).
- **Fenêtre Windows native (WebView2)** : aucune fenêtre noire de terminal (ni au lancement, ni pendant les mises à jour).
- **Affichage en mosaïque par séries et saisons** : grille d'affiches avec navigation **Série → S1/S2/S3 → Épisodes**, fiche directe pour les films et correction TMDB par série entière en un clic.
- **Glisser-Déposer natif — zéro copie** : glisse tes films, séries ou dossiers depuis l'Explorateur Windows directement dans Zakiev Bridge ; seul un lien vers le fichier disque est enregistré avec ses métadonnées TMDB automatiques.
- **Gestion des disques durs externes débranchés** : les films/séries restent visibles dans le catalogue PC et sur Android avec un indicateur **Hors ligne**, et redeviennent immédiatement lisibles dès que le disque est rebranché.
- **Mise à jour intégrée** : téléchargement avec barre de progression, vérification `SHA256SUMS.txt` et redémarrage automatique.

---

## Démarrage rapide (PC → Android en 3 étapes)

1. Télécharge et lance **`Zakiev Bridge.exe`** sur ton PC Windows (une fenêtre native s'ouvre avec un code **PIN à 6 chiffres** généré automatiquement).
2. **Glisse-dépose** tes films ou dossiers de séries dans Zakiev Bridge (aucun fichier n'est copié).
3. Ouvre **Zakiev Player** sur Android → onglet **`PC (Bridge)`** → sélectionne ton PC détecté sur le Wi-Fi (ou entre son IP) et saisis le PIN affiché sur Zakiev Bridge.

---

## Sécurité & vie privée

- **100 % local / LAN** : tes vidéos ne quittent jamais ton appareil ou ton réseau local.
- **Séparation stricte sur Zakiev Bridge** : toute l'administration (réglages, import, PIN, clé TMDB, mises à jour) passe exclusivement par l'IPC interne de la fenêtre native — **aucune route d'administration n'est exposée sur le réseau**.
- **Authentification durcie** : PIN aléatoire par défaut (hashé Argon2id, comparaison en temps constant, rate-limit par IP), échangé contre un jeton temporaire signé HMAC (le PIN n'apparaît jamais dans les URLs ni dans l'historique Android).
- **Stockage protégé** : clé TMDB chiffrée via Windows DPAPI sur PC, secrets chiffrés via Android Keystore (`allowBackup="false"`) sur Android, validation stricte HTTPS + `SHA256SUMS.txt` sur les mises à jour.
- **Import sécurisé** : rejet automatique des chemins réseau UNC, liens symboliques/jonctions NTFS et fichiers texte `.ts` (vérification des octets d'en-tête MPEG-TS `0x47`).

---

## Compilation depuis les sources

### Android (`Zakiev Player`)
Prérequis : JDK 21, Android SDK (API 36).
```bash
# Ajouter dans local.properties (ignoré par Git) :
# sdk.dir=...
# tmdb.apiKey=VOTRE_CLE_TMDB_OPTIONNELLE
# github.repo=exandersfr/zakiev-player
./gradlew testDebugUnitTest assembleDebug
```

### Windows (`Zakiev Bridge`)
Prérequis : Rust stable (`cargo`), WebView2 Runtime (inclus dans Windows 10/11).
```powershell
cd zakiev-bridge
cargo test
cargo build --release
```

---

## Crédits & licences

- **Projet** : Un projet [Zakiev](https://zakiev.fr) • par [Exanders.com](https://exanders.com)
- **Licence** : [MIT](LICENSE) — voir [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) pour la liste complète des bibliothèques (LibVLC sous **LGPL v2.1+**, Jetpack Compose / AndroidX sous **Apache 2.0**, crates Rust).
- **TMDB** : *Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.*
- **Clause d'usage** : Zakiev Player et Zakiev Bridge sont des outils de lecture locale et réseau personnel. Ils ne fournissent aucun contenu vidéo.

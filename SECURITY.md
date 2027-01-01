# Security Policy / Politique de sécurité

## Supported Versions / Versions maintenues

| Component | Version | Supported |
|---|---|---|
| **Zakiev Player (Android)** | `2.5.x` | :white_check_mark: Yes |
| **Zakiev Bridge (Windows)** | `2.5.x` (latest micro-patch) | :white_check_mark: Yes |
| Older versions | `< 2.5.0` | :x: No — please update |

---

## Reporting a Vulnerability / Signaler une faille de sécurité

**Please do not report security vulnerabilities through public GitHub issues.**  
*Merci de ne pas signaler de faille de sécurité dans une issue GitHub publique.*

Instead, please report them privately via one of these channels:

1. **GitHub Security Advisories** *(preferred)*: open a private report from the repository's **Security → Advisories → Report a vulnerability** page.
2. **Email**: send details to **[contact@zakiev.fr](mailto:contact@zakiev.fr)** with `[SECURITY]` in the subject line.

### What to include
- Affected component (`Zakiev Player` Android or `Zakiev Bridge` Windows) and exact version / patch revision.
- Clear reproduction steps or proof of concept.
- Potential impact (and suggested mitigation if you have one).

### Response timeline
- **Acknowledgment**: within **72 hours**.
- **Assessment & fix**: validated vulnerabilities in **Zakiev Bridge** can be shipped rapidly via an automated, SHA-256-verified micro-patch (`bridge-patch-*`); Android fixes are shipped via Google Play.
- **Disclosure**: coordinated disclosure once a fix is released (credit given if desired).

---

## Security Architecture Summary

- **Local / Private LAN only**: `Zakiev Bridge` rejects non-private remote IPs (`403 Forbidden`) and exposes zero administration routes over HTTP (all settings, library management, PIN updates, and update triggers are strictly local WebView IPC).
- **Authentication & secrets**: 6-digit random PIN hashed with **Argon2id**, rate-limited per IP and subnet, exchanged for **HMAC**-signed session tokens; secrets encrypted at rest via **Windows DPAPI** and **Android Keystore** (`allowBackup="false"`).
- **Verified downloads**: Windows Bridge updates and the optional on-demand `libmpv` engine (~28.4 MB, LGPL v3) are downloaded exclusively over HTTPS from the official `exandersfr/zakiev-player` GitHub Releases and verified against pinned **SHA-256** checksums before loading or installation.
- **Non-relay isolation**: in `PC ↔ PC` mode, remote peer items are never relayed through the local LAN HTTP server.

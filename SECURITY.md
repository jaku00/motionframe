# Security

## Reporting a problem

Please report security problems privately with GitHub's **Report a vulnerability** button
(Security tab → Advisories) instead of an open issue. You get an answer within a week.

## Design

MotionFrame runs on a dedicated tablet on a **home network** and is usually the device owner (kiosk mode), which
means it can install updates without asking. The protections below follow from that.

- **Updates:** an update is installed only if the downloaded APK is this app (same package name), signed with the
  same key as the installed app and newer than it. The SHA-256 from the server is checked as well. A wrong or
  compromised update server cannot install another app. apkdock additionally pins the signing key per package.
- **Local HTTP server** (Home Assistant API and the optional web remote):
  - optional **access key** (Settings → Home Assistant → Access key): then every request needs
    `Authorization: Bearer KEY` (or the page's cookie after entering the key once);
  - commands (`/api/wake`, `/api/sleep`, `/api/next`, `/api/sync`, `/api/theme`, settings) only as `POST`, and
    cross-site requests from browsers are refused (Origin/Referer check), so a web page cannot control the tablet
    through a visitor's browser;
  - the settings form carries a secret token (CSRF);
  - Host names other than IP addresses and local names are refused (DNS rebinding);
  - at most 8 requests at a time, bounded headers and bodies.
- **Untrusted data:** photo ids from the Immich server must be plain ids before they become file names; downloads
  are size-limited (text 16 MB, photos 80 MB, APK 300 MB).
- **Signing key:** never in the repository. GitHub Actions takes it from secrets, and the build tools are checked
  against known SHA-256 sums before the key is used.
- **Crash log:** the last crash is stored on the device (Settings → System, `/api/status`), never sent anywhere.

Traffic stays plain HTTP on the local network (Immich, apkdock, Home Assistant). Keep the web remote off or set an
access key if other people use the same network.

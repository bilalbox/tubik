# Plan 035: Desktop downloads, background feed refresh, notifications and update check

> **Executor instructions**: as in plan 030.

## Status

- **Priority**: P2
- **Effort**: L
- **Risk**: MEDIUM
- **Depends on**: 031, 034 (offline playback)
- **Category**: feature parity
- **Planned at**: commit `9eeb34476`, 2026-12-02
- **Progress**: providers + portable `DownloadEngine` extracted; desktop process-scoped host + Downloads tab wired (Videos/`Tubik/` default); enqueue-from-video (default quality), Settings download-location (`desktop_download_location`, new downloads only), playlist DOWNLOAD enqueue (in-process), in-app feed refresh + optional tray, desktop-update.json check, offline Downloads playback. Deferred: Series auto-download (029), offline captions. Still needs user: Windows/macOS CI validation and `desktop-v*` tag/push (036).

## Scope

- **Downloads.** Port the platform-neutral parts of `DownloadService`, `SabrDownloadProvider` and `RawByteStreamDownloadProvider` into a shared download engine that keeps resume and `sabrNextSegmentNumber`. Desktop runs it in-process with a coroutine scope that lives as long as the app. On Android, `DownloadService` becomes a thin host over the same engine. Files go under the user's Videos folder (`Tubik/`), and the location can be changed in Settings.
- **Feed refresh / new-video notifications.** Replace `NotificationWorker` on desktop with an in-app scheduler while Tubik runs, plus an optional tray icon with "keep running in background". Notifications use AWT `SystemTray`/`TrayIcon` messages, or a small per-OS notifier if those prove poor.
- **Series auto-download (plan 029)** works on desktop through the same engine once 029 lands.
- **Update check.**
  - Desktop reads its own manifest (`desktop-update.json`, published by the `desktop-v*` workflow in 036).
  - It shows a "new version — download" banner that opens the website.
  - No silent self-install, because there's no signing.
  - It verifies the SHA-256 from the manifest when the user downloads through the app; the host allowlist from plan 003 is reused.

## STOP conditions

- The shared download engine would change Android download behavior beyond hosting. Keep Android's `DownloadService` lifecycle untouched and report.

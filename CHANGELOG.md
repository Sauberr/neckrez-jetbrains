# Changelog

## 0.1.1 — 2026-12-08

- Enter no longer presses Create in the New Server dialog. A server is created only by clicking Create.
- Tool window updates no longer run inside modal dialogs (fixes a "Write-unsafe context" error in the IDE log).

## 0.1.0 — 2026-12-08

First release.

- Servers tool window with status, IP, location and price.
- Context menu: copy IP or SSH command, start, stop, reboot, rename, delete, open in dashboard.
- Create a server from the live catalogue, with an SSH key from `~/.ssh`.
- Balance widget in the status bar.
- Settings page; the API key is stored in the IDE password safe.

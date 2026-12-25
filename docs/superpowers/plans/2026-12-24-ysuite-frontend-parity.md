# YSuite backend-plugin migration

YSuite owns product navigation and actions. Original APKs remain independently installable and ultimately have no daily product UI. Preserve existing APK identity and data. Do not grant YSuite ambient file, Root, or Hook access. Retain Android/system authorization and original execution scope. No route is complete until ordinary user actions work inside YSuite, persist, and are tested on the admitted backend.

## YFiles first flow
Original UI: Files, Transfers, Tools, Settings. Reuse semantics and backend stores; the current Folder access counters belong in Settings only. The first engineering slice is local Android-selected folders: open, list, create and rename. File mutation remains in the plugin. A separately approved, revocable exact grant opens a versioned file-operation endpoint, never the existing settings grant. Scope reads and writes to folders explicitly selected for managed use, with live Android grants; deny everything after revocation. Never accept an arbitrary URI, path, shell command, provider name or operation from the host. Do not ship until cancel, grant, select, open, create, rename, restart, and revoke are validated from YSuite with different signatures. Transfers, tools and other providers remain separately tracked and are not represented by a placeholder.

## Remaining parity
Compare all original user actions for YDiag, YDownload, YEntryCleaner, YFloat, YMiniGuard, YNFC, YNotify, YParam, YPower, and YTaskManager against real YSuite routes, data round-trips and errors. A feature is absent if it is only counted, summarized, or opens standalone UI. User-facing Android system permission/confirmation sheets are not duplicate product UIs. Preserve existing boundaries around sensitive and privileged operations; do not expose a generic privileged broker.

| Plugin | Original surfaces to track | First concrete candidate | What still blocks parity |
| --- | --- | --- | --- |
| YFiles | Browser / Transfers / Tools / Settings | Local selected-folder browse/create/rename | Remaining browser operations and sources; Transfers/Tools/Settings |
| YDownload | Queue, task detail and bulk actions, settings | Existing 4 settings; same-signer list | Interactive queue, controlled import, storage, schedule and privacy boundaries |
| YDiag | Monitor, history, diagnostics, settings | Future session size setting | Monitoring controls, session/history navigation and redacted exports |
| YEntryCleaner | Rules, priority, components/tiles, dashboard | Existing read-only state | Native rules editing and priority; privilege-bound controls remain separate |
| YFloat | Overlay/service, appearance, gestures, app lists, diagnostics | Icon size/opacity and existing snap/vibration | Appearance editor, gesture settings, lifetime and Android prompts |
| YMiniGuard | Status, per-mode app lists, media, diagnostics | Existing read-only state | Workable routes, own persisted settings and official authorization flows |
| YNFC | Status, interactive NFC, diagnosis | Existing read-only adapter state | Normal user-visible NFC surface; authorized data and OS restrictions |
| YNotify | Timeline, apps, settings | Existing read-only state | Ordinary safe preference edits, navigable history with explicit privacy scope |
| YParam | App list/filters, detail/presets, diagnostics | Existing two display filters | Native routes and safe edit actions; existing authorization boundaries |
| YPower | Catalog, per-app pages, diagnostics | Existing read-only count | Native catalog and profile presentation, ordinary edits; privileged operation boundary |
| YTaskManager | Process / Resources / Network / Settings | Display filters and refresh settings | Native telemetry pages/details and existing authorization constraints |

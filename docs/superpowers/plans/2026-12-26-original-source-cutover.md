# Original-source capability cutover

A ZIP with a settings page or a no-code APK is not equivalent to a migrated
feature. Suite must own operation execution and permission grants. Android
system and LSPosed scope controls remain explicit. Until an operational
regression passes, keep the old app and do not ship its replacement as ready.

The first source routes are the original YFiles and YDownload screens and
engines, not the directory/demo/HTTPS-only variants. Their Root/Shizuku/Hook
paths are not wired into the candidate host.

| Remaining plugin | Original source entry to retain | Gate before moving |
|---|---|---|
| YEntryCleaner | rules, priority, component and diagnostic views | Split the ViewModel from root reconciliation and privileged IPC. Verify rules actually persist/apply to an authorised target; do not auto-run component jobs on boot. |
| YDiag | monitor, history, diagnostics and settings from the original Compose hierarchy | Reuse the renderers and session store, bind them to a Suite-owned collector. Verify start, stop, history and explicit export. |
| YNotify | timeline, app list, app history, event detail and settings | Use the user's Suite notification-listener grant for new captures. An explicit data migration is required; old per-app database keys and permissions are not transferable. |
| YPower | recommended apps, safe configuration and diagnostic workflows | Isolate normal workflows. Permission/identity falsification is excluded; do not load the legacy privileged module wholesale. |
| YMiniGuard | engine, app lists, media and diagnostics | Use a single Suite-owned service and user controls. Verify the host UID, permission and media lifecycle; keep private media data out of capability packs. |
| YNFC | original settings, normal foreground tag operations and diagnostics | Use Android-authorised NFC reader routes; do not import emulator/credential or OEM bypass logic. Verify NFC on supported hardware. |
| YTaskManager | original process, resources and network pages and display settings | Split platform reads from the original UI, use allowed owner-scoped operations, and do not expose shell/process control to a pack. |
| YParam | original app list, presets and supported display controls | Isolate ordinary appearance settings; exclude system identity/permission/protection overrides. Do not write a full legacy profile from the new host. |
| YFloat | original floating control, gestures, OCR, appearance and diagnostic screens | Retain owner-approved overlay and media capture, preserve settings and OEM lifecycle. Never auto-grant accessibility or copy private capture bypass paths. |

No row is ready merely because the original Activity can be started. Each row
requires real actions to pass under the Suite UID, original persistence to be
validated, independent package install/update/uninstall to be exercised and
system access to stop when the pack is removed. The declaration APKs remain
free of code and permissions. Common 1.x is a separate verified dependency
migration, not a blind replacement of the pinned 0.x version.

## Latest candidate boundaries

- YNotify uses its original Timeline, Apps, Settings, detail screens, notification
  parser, and history database code under the manager UID. The OS notification
  listener grant is separate from the standalone app. The manager contributes no
  YNotify accessibility service or Xposed receiver, and does not expose the old
  privileged diagnostic export. Existing standalone history is not migrated.
- YNFC shares the original foreground reader transport with the standalone app.
  Suite exposes foreground scanning and redacted export only; card persistence,
  hardware interception and emulation are not part of this integration.
- Capability page availability is rechecked when returning to a page and when an
  installed pack is removed. This does not by itself revoke a system grant or
  prove that feature-owned background work is cancelled. Runtime acceptance
  must include uninstall/reinstall and confirming stale work does not resume.
- The other seven original-source capability integrations are still open.

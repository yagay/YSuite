# Internal plugin pages

1. Pin the isolated Common Page v1 candidate. Keep common-core (wire contract) separate from common-ui (visual widgets). Verify invalid rows, duplicate fields, stale values and the API 29 baseline.
2. Use one YSuite-owned router for opted-in, same-signed providers. No arbitrary action fallback. Prove YDownload reads and writes four real preferences without leaving YSuite. Plugin host checks the installed revision and the repository writes atomically. Verify manifest and same-signer install set before testing on Android.
3. Extend typed pages to navigation/listing and concrete feature actions (not generic remote commands); move each remaining UI, maintaining a per-feature inventory of routes and data owners. Old suite code remains until equivalent routes are available. Normal Android permission screens remain system-owned.
4. Build the whole candidate and check all pages, no duplicated launchers or privileged registrations, installed size by plugin combination, and standalone app compatibility. Do not update or publish existing installs from this branch.

Steps 1–2 deliberately retain the standalone download queue as a legacy path.
The four settings are not evidence that the rest of YDownload or all eleven
extensions have migrated.

## Repository-only catalog expansion

The initial eleven installed-plugin routes are split deliberately:

| Plugin | Candidate host surface | Not evidence of |
|---|---|---|
| YDownload | Real settings and read-only queue | Full internal queue actions |
| YFiles | Folder authorization summary | Internal file browser |
| YNFC | Android NFC availability; optional system settings | Card functionality |
| YEntryCleaner | Saved rule count and diagnostic preference | Applied component changes |
| YFloat | Saved appearance preferences | Active overlay or gesture execution |
| YMiniGuard | Saved guard and media-bridge preferences | Live media or background guard |
| YNotify | Counts of exclusions and redactions | Access to notification content |
| YPower | Saved profile count | Runtime injection or privilege operations |
| YDiag | Existing bounded host diagnostic actions | Full diagnostic workflow |
| YTaskManager | Existing bounded host summary action | Process management |
| YParam | Existing scoped host text-scale trial | Full parameter editor |

The five status APKs are independently installable, contain no activities,
services, receivers, permission requests, or hook metadata, and never request
any capabilities. Their pages show **the isolated trial’s own** local
preferences and defaults. No legacy app data migration is attempted. A
successful status-page smoke test is not evidence of feature parity;
the production privilege migration gate remains unchanged.

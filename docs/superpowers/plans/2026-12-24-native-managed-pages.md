# Internal plugin pages

1. Pin the isolated Common Page v1 candidate. Keep common-core (wire contract) separate from common-ui (visual widgets). Verify invalid rows, duplicate fields, stale values and the API 29 baseline.
2. Use one YSuite-owned router for opted-in, same-signed providers. No arbitrary action fallback. Prove YDownload reads and writes four real preferences without leaving YSuite. Plugin host checks the installed revision and the repository writes atomically. Verify manifest and same-signer install set before testing on Android.
3. Extend typed pages to navigation/listing and concrete feature actions (not generic remote commands); move each remaining UI, maintaining a per-feature inventory of routes and data owners. Old suite code remains until equivalent routes are available. Normal Android permission screens remain system-owned.
4. Build the whole candidate and check all pages, no duplicated launchers or privileged registrations, installed size by plugin combination, and standalone app compatibility. Do not update or publish existing installs from this branch.

Steps 1–2 deliberately retain the standalone download queue as a legacy path.
The four settings are not evidence that the rest of YDownload or all eleven
extensions have migrated.

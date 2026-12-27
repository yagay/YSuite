# YSuite dynamic native plugin development workspace

**Incomplete migration; not ready to replace test or production.**
Base test: 0d3ca2c414dc87e1526794721ecf1b2398ea80fd.
Original main source: 3fe59c48f8fbab4956165e58008a0bc5cfeb84b2.
Read-only YCommon: da73acf9bd43e6c453c567509fe5ec88e68e371e (1.0.0-rc.2).

## Independent real-source ports

All eleven original plugin IDs have separate Android projects and real native pages.
The reference example is disabled. Both SDK dependencies are required. No plugin
declares its own Android permissions or launcher activity. The host discovers
same-signer services at runtime, and owns permissions and typed system operations.

| Plugin | Ported source/functionality | Remaining business/runtime parity |
|---|---|---|
| YDiag | Original parser/models, issue detector and session store; native log import, consented page-scoped snapshot sampling, host-owned live foreground Root stream (15 minutes/4 MiB), problem marks, import and ZIP export; scoped lifecycle/intent/web/network/file hooks | 15-second bounded Perfetto stdout capture and binary trace import/export added; remaining full original evidence, long-duration capture, complete hook parity and runtime tests |
| YDownload | Original retry/models, system download and verified HTTPS range transfer, pause/resume, durable checkpoints, scheduled jobs, explicit HTTPS single-stream fallback, digest-verified mirrors, encrypted Basic/Bearer credentials and metered policy hook | Wi-Fi/unmetered/charging scheduling and bounded configurable retry added; remaining global speed/concurrency settings, advanced engine policies and device verification |
| YEntryCleaner | Original filter/component/intent classification and activity-alias identity; confirmed Root operations; implicit intent filtering, original resolver final-list reordering and opt-in caller-scoped package visibility hook; client discovery for Tile/Shortcut/Widget and exact resolver Direct Share signature | Persistent owner/installation-scoped component ledger, explicit restore/reapply and host uninstall gate added; remaining all system surfaces/OEM/final Direct Share parity |
| YFiles | Original model/conflict policy and remote providers; local navigation and file operations, FTP/FTPS/SFTP/SMB/WebDAV and Google Drive/Dropbox/OneDrive via host; persistent encrypted credential profiles and SFTP private-key import, bounded cloud stream upload/download and private-cache cross-provider copy (four files/128 MiB total) | Cross-account cloud-to-cloud bounded copy added; remaining resumable very large transfers, recursive batch and provider/UI parity |
| YFloat | Original menu settings and Paddle OCR, model/image import, four model bundles via host, local SHA-256 verification, offline OCR and native image region picker, repeatable draggable user-initiated screenshot overlay, bounded multi-page PDF OCR | Editable/appendable OCR document and text export, explicitly remembered floating button restoration after process loss added; remaining vendor-authenticated model hashes, full document formats and system-wide gestures |
| YMiniGuard | Original settings/playback policy, host media session controls and a nonduplicate relay of a reported media session; experimental scoped OPlus STOP, opt-in narrow PAUSE and armed-task service cleanup decisions | Opt-in Root fallback card from exact fresh active media UID (no transport controls or fabricated position) added; remaining complete original keepalive/lock/background/foreground state machine, OEM and physical playback tests |
| YNFC | Original card model/control policy, native card records, host NFC reader, discovery polling hook and strict RF codecs; read-only original NXP HAL log summarizer and controller-epoch evidence invalidation over natural RF writes | Initialization evidence rejects void-only success and stale epochs; remaining complete native controller recovery/reapplication, external physical UID validation and device-specific support |
| YNotify | Original encrypted Room/SQLCipher database; notification posted/removed, accessibility and scoped Toast/Snackbar, SystemUI and scoped system-server Toast hooks; opt-in dialog/popup event metadata, history/filter/dedup | Opt-in standard non-editable non-secure AlertDialog message capture added; remaining OEM coverage, arbitrary popup/content parity and end-to-end tests |
| YParam | Original configuration and EnvironmentHooks via Common modern API; scoped registry, timed config refresh, revoke and cloned display/configuration objects | Host scope approval auto-delivery and remote configuration/registry status added; remaining target execution verification and original edge cases |
| YPower | Original catalog/log parser; native trace analysis, confirmed Doze/standby commands and passive Debug/file/property/package/process/permission/security/exception trace providers | Actual Doze/power-save/standby query added; remaining native trace integration and Root enhancements |
| YTaskManager | Original models, system status, Root/Shizuku process list and force-stop, per-interface aggregate RX/TX and CPU/memory, page-scoped selected-PID/GPU and bounded automatic PID CPU ranking | PID-keyset process paging, estimated GPU unit normalization, bounded explicit UID network stats added; remaining modern pinned eBPF probing and OEM/device verification |

Network connections are in memory; saved network credentials and cloud accounts are encrypted by an
Android Keystore key scoped to the plugin package, ID and first-install epoch.
The host accepts only enabled exact package generations. Cloud account deletion
is explicit; uninstall cleanup is best-effort when the host receives a verified
package removal. Credentials are not shown in prompts or diagnostic output.
The cloud provider is the original Google Drive/Dropbox/OneDrive implementation
adapted to standard Kotlin Result. Cloud responses are bounded to 4 MiB metadata,
16 MiB legacy provider chunks, 2,000 directory entries and 30 pages; explicit host streaming cloud upload/download is bounded to 128/512 MiB respectively, with no upload resume. Remote protocol local transfers are bounded to 512 MiB. SFTP private keys are host-imported (64 KiB limit), encrypted with profile credentials; the original SSHJ loader briefly uses a host-private temporary key file, deleted after connection with startup cleanup after abrupt termination. Profile secrets are not sent back to a plugin. Cloud upload can leave a partial created item; no automatic deletion of a possibly concurrently modified remote file. The repeat capture overlay remains active only while the host process and accessibility/overlay authorizations remain available, not automatically restored after process death. PDF OCR processes at most ten pages per request, using a bounded 64 MiB local cache file and one image at a time. FTPS uses certificate and hostname validation,
SFTP unknown keys need explicit independent fingerprint confirmation, changed keys
are rejected, and WebDAV requires HTTPS. These are source implementations, not
a guarantee of protocol compatibility, conflict-free remote concurrent mutations
or large-file parity. OCR bundle hashes verify transport/storage consistency;
upstream-pinned model checksums are not available in the port. NFC UID response
codes are native-call evidence only, not proof of externally read UID or complete
simulation. The port does not force replay or controller restarts.

The original trees remain untouched in main; the source-inventory tool stages
all 11 exact baselines. The port tool preserves existing migrated ports on rerun.

## Host implementation and gaps

Independent SDK, same-signer discovery, duplicate-ID rejection, ARM64 package
verification, native remote page surface, permission broker, explicit Android
package installation/removal, page disconnect/timeout handling, typed file/log/
network/notification/process/component operations, and single LSPosed entry
with registry and detach handles are implemented in source. APK hot replacement
and remote preference change handling are **not device validated**. Framework
scope and target restart may still be required. In-process hooks cannot promise
crash isolation from a target process; native remote surfaces are isolated
from host UI process. Host now delivers consented notification/Toast events to enabled plugin processes, with bounded queues and repeated-failure suspension, and exports Common redacted host/plugin diagnostics. Shizuku permission and typed operations are added (the legacy process API may be unavailable). Encrypted, bounded 24-hour event journal and acknowledged replay are implemented in source; events lost before journal admission, expiry, queue limits, and OEM restrictions remain possible. Hook event ingress requires the scoped calling UID, per-scope token, installed plugin identity, event capability and explicit capture opt-in. Root in-place downgrade is available after retaining the prior verified APK, optionally attempted once after pre-READY page failure with explicit prior consent; Android can reject downgrades and old database schemas may be incompatible. It never uninstalls or wipes data. Full hook diagnostics and production release lifecycle remain unfinished. Disabling a plugin revokes its private transfer jobs. Range transport requires HTTPS, 206 and a strong ETag; an explicitly enabled single-stream fallback restarts from zero, and mirror failover requires a digest. Unsupported servers do not silently report range success. A narrow crash window before recording an inserted MediaStore row can leave a pending row. The YDownload split algorithm, YTaskManager CPU estimator and partial YDiag/YPower/YDownload hooks are adapted from the original source, not claimed as full replacements. System-server loading is now supported for explicitly declared and confirmed android scope. YMiniGuard has narrow experimental vendor STOP and opt-in PAUSE decision ports, not its original full engine. Its media relay uses real reported session states only. Clearing a disabled scope revokes its remote configuration when LSPosed is connected; a failed detach is quarantined until target restart. No root, system-server, or downgrade behavior has been device validated.

The host and all eleven plugins use their original application IDs in every build. Debug APKs are not production releases: upgrading an existing installation requires its original signing certificate and a compatible version code. No device validation is implied.

## Build host and plugins

    bash rebuild/build-all.sh /absolute/path/to/YCommon

Builds Common pin plus SDK and host and all enabled dynamic plugin projects.
Use the same debug key for the host and plugins (one runner). For release builds
configure one trusted shared signing identity; never check the key in.
The build workflow runs on relevant test-branch push/PR or manually; it never publishes releases. Build failures are recorded per project in build-results.json; after successful SDK prerequisites, other plugin builds continue. Legacy root build workflows have not been cut over.

## Source management

The dual SDK static-contract CI definition applies to test. Release builds are blocked for incomplete migrations. Upstream configuration and snapshots are managed independently; snapshot staging never silently overwrites migrated source. The original YTaskManager UPSTREAM.md records RohitKushvaha01/TaskManager; its default main branch was verified and configured as an upstream reference (no common source ancestry or mapped files claimed). Other upstreams are not guessed. Three-way merge candidates require explicit source-file mappings and paired staged snapshots; clean/conflicting/unmapped changes are separately reported and never overwrite the project. The scheduled review workflow stages snapshots from the test branch only; it creates artifacts, not automatic source commits. The staged revision descriptor and prior snapshot must be retained/adopted for incremental comparisons.

    python3 rebuild/upstream.py configure example owner/repository main
    python3 rebuild/upstream.py check
    python3 rebuild/upstream.py stage example /absolute/path/outside/plugins
    python3 rebuild/upstream.py map-file example upstream/path.kt app/src/main/java/example/path.kt
    python3 rebuild/upstream_candidate.py example /outside/old /outside/new /outside/review
    python3 rebuild/upstream.py sync-all /absolute/path/outside/plugins

Independent release candidate workflow is manual on test, gated by the actual project contract,
completed migration marker, explicit shared signing identity and trusted certificate digest. It
verifies the signed APK package/version/native ABI and emits SHA-256 release metadata. It can
optionally create a GitHub draft release (no automatic publication). Incomplete migrations remain blocked. Configure the plugin-release environment and trusted signing secrets before use. No release
or CI run has been performed here.

    bash rebuild/build-one-release.sh /absolute/path/to/YCommon example /absolute/output

    python3 rebuild/tools.py new example --name Example --package com.yagay.example
    python3 rebuild/tools.py check
    python3 rebuild/tools.py disable example
    python3 rebuild/tools.py archive example /absolute/path/outside/plugins
    python3 rebuild/tools.py restore example /absolute/path/outside/plugins

Original source staging (from repository root):

    python3 tools/rebuild_workspace.py --workspace ../migration-source stage --suite . --source-ref 3fe59c48f8fbab4956165e58008a0bc5cfeb84b2 --common ../common --common-ref da73acf9bd43e6c453c567509fe5ec88e68e371e

Validation in this checkpoint: 64 source-project/port tests (including mocked signing, conflict-aware merge, and fixed-shell fixture tests) + 7 source baseline
tests passed, 132 Java sources parsed at Java 17 syntax level (no type resolution), shell and workflow YAML syntax passed, and exactly eleven enabled plugin projects
were found. These are static/tooling tests, not Android build or device tests.

Background Root diagnostic capture is explicit, foreground-notified and time/size bounded; Common provides a synchronous runner, so the host uses one fixed timeout-wrapped logcat process after Common authorization. No auto restart; host cache is transient and read grants are exact owner/generation scoped. Imported diagnostic evidence may contain private data. NFC lifecycle observation invalidates prior evidence, but does not force RF replay or prove physical UID. Removed-task service protection is experimental, opt-in and limited to armed package/user and an exact signature. Cross-provider copies use private temporary staging, no source deletion; concurrent remote changes, server errors and partial destination creation remain possible.


## Current continuation checkpoint limits

All eleven enabled source projects remain `partial`. The dual-SDK validator now
also checks actual Application initialization and hosted-service source entry, manifest protocol
metadata and independent Xposed entry restrictions. This is a source-contract check, not a guarantee
of compiled/dynamic behavior or CI branch protection. No legacy root tree was deleted, because the
remaining behavior must not be silently removed from the original baseline. No Git commit/push,
Android compile, signing, installation, Actions run or device test was performed. The host remains
separate from the root build. New source additions have not been Android compiled.

Root media fallback is opt-in, reads only exact active media playback rows for an unshared selected
UID, expires cached evidence, has no transport controls, and does not invent a title beyond the app
label, duration or position. OEM output may not match. New downloads enforce JobScheduler network
constraints and recheck the active default network before each range/in streaming; changes between
checks cannot be ruled out. UID network probes are read-only bounded and reject truncated results;
unsupported formats are not represented as device totals. GPU frequency units are estimated from
original normalization heuristics while retaining raw values. OCR text output is capped at 2 MiB;
PDF OCR remains ten pages per request, with manual append across page batches. Floating restoration
is opt-in for an exact installed generation and only restores the manual button, never capture.
Component changes are explicit and retain original state; system/private targets and third-state
conflicts are refused, and Suite uninstall is blocked until managed changes are restored. External
Android uninstall or changed target installation can leave a ledger/state needing manual recovery.

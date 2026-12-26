# YSuite — single application / built-in plugin host

YSuite 2.0.0-alpha.2 is the sole primary Android application (`com.yagay.YSuite`).
Its eleven existing feature libraries are built into one ARM64 APK; their private
Activities use the same app task, process-owned services and settings. The generated
feature catalog controls their independent runtime switches and capability declarations.
The former independent manager at `plugin-host/` is retained as migration source only.

YCommon Core 1.0.0-rc.2 is pinned in `suite/ycommon.lock.json` and loaded once per
unlocked host process. The existing typed YSuite feature service/permission contract
remains the business-facing adapter; no new duplicate Root, notification or accessibility
service is introduced.

Each built-in plugin can query and explicitly request declared capabilities through
the existing host broker. The host shows missing capabilities at entry, supports
continuing without missing optional capabilities, and does not silently grant Android
permissions or assume that a connected LSPosed service proves target hooks succeeded.

The eleven legacy built-in feature plugins are still linked at build time during
migration. The host now also has a real independent extension center: select a signed
APK using Android's document picker, confirm install/update/uninstall through Android,
discover a no-launcher plugin service, enable/disable it, and render its bounded page
inside Suite. The independently packaged diagnostic extension is a reference extension
with its own PID/heap readout and an explicitly user-triggered host diagnostic export;
it does not replace YDiag or grant a plugin Root/LSPosed access. No arbitrary code
is loaded into the privileged host, and legacy packages are not silently replaced.
See [independent extension protocol and migration](docs/INDEPENDENT_EXTENSIONS.md).

## Build the current single app

Publish the pinned YCommon Core to its local Maven repository, then run:

```sh
gradle -p /path/to/YCommon/common-build -PycommonBaseOnly=true :core:publishAllPublicationsToSdkLocalRepository
gradle -PycommonRepository=/path/to/YCommon/common-build/build/sdk-repository :suite:assembleDebug
```

Main CI verifies the generated catalog, one launcher, one LSPosed entry,
all eleven private entry Activities, signing and ARM64 packaging. It builds only
the integrated host; legacy builds are not part of the primary workflow.

## Legacy monorepo reference (retained for migration)

## Repository layout

```text
YSuite/
├── apps/                     # Feature source folders (legacy app shells remain only as migration copies)
│   ├── YDiag/feature/
│   ├── YDownload/feature/
│   ├── YFiles/feature/
│   └── ...
├── libs/
│   ├── yapi/                 # narrow Feature/Host contracts
│   ├── ycore/                # shared host runtime, Root, logging, lifecycle, diagnostics
│   └── yui/                  # shared UI framework
├── suite/
│   └── YSuite/               # the one full production application host
├── standalone/
│   └── host/                 # one generic APK shell for every Feature
├── config/
│   ├── features.toml         # single source of truth
│   └── generated/
├── tools/
└── .github/workflows/
```

## Host ownership

When Features are combined into YSuite, application-level capabilities have one owner. Shared Root, LSPosed entry/routing, logging, crash handling, settings infrastructure, diagnostics and other global services live in the host/core layer. Feature modules consume these capabilities through shared contracts instead of creating another app infrastructure stack.

Android components that genuinely need separate declarations (for example some TileService, AccessibilityService, DocumentsProvider, AppWidgetProvider or VPNService cases) are treated as host-managed slots rather than as independent app infrastructure.

`tools/verify_feature_boundaries.py`, host ownership checks and the integration scanner protect these boundaries in CI.

## Build the full YSuite APK

```bash
gradle :suite:assembleCompact
```

The resulting APK is under `suite/YSuite/build/outputs/apk/compact/`.

## Build one Feature as an APK

The generic standalone host reads the same `config/features.toml` metadata used by YSuite.

```bash
gradle buildFeatureDebug -PySuiteStandaloneFeature=yfiles
```

Output:

```text
build/standalone/YFiles-debug.apk
```

Release example:

```bash
gradle buildFeatureRelease -PySuiteStandaloneFeature=ydownload
```

Output:

```text
build/standalone/YDownload.apk
```

The standalone APK and YSuite both compile the same Feature module. There is no second copy of its business logic, UI or Hook implementation.

## Adding a Feature

The long-term path is:

1. create one Android library Feature;
2. register it once in `config/features.toml`;
3. regenerate/check catalogs;
4. use shared Host API/Core/YUI instead of creating app-level infrastructure;
5. verify both standalone composition and full YSuite composition.

The build system and CI derive the rest from the Feature catalog.

## Project rules

Before changing shared or integrated behavior, check:

- `docs/PRODUCT_REQUIREMENTS.md`
- `docs/MODULE_REQUIREMENTS.md`
- `docs/ARCHITECTURE.md`
- `docs/MONOREPO_MIGRATION.md`

## External extension development

The older [independent APK workspace](plugins/README.md) and [upstream tracking](upstreams/README.md)
are preserved for migration/reference. They do not register independently installed code
in the new privileged host.

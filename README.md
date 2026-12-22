# YSuite — independent integration manager

**YSuite is the management entry point; YCommon is a generic SDK; every plugin is an independent APK.**
The default main-branch CI builds only `plugin-host`, using pinned Common Core, UI and Services.
No embedded feature, LSPosed entry, DexKit, fixed package list, or copied UI framework is included.
Plugins declare their own protocol entry and optional release repository, and may run without YSuite.
Different-signature declarations are visible and can be opened; private status and locale still require authorization/signatures.
The ARM64 Debug package uses `com.yagay.YSuite.plugins` for coexistence. Replacing a signed embedded APK requires migration and signing checks; no automatic replacement or deletion is performed.

Build: `gradle -p plugin-host -PycommonRepository=/path/to/sdk-repository assembleDebug`.
See [manager documentation](plugin-host/README.md). The old monorepo remains available only as a legacy/manual build and migration source; do not run duplicate Hook scopes.

---

## Legacy embedded edition (retained for migration only)


YSuite is the monorepo for the Android/LSPosed projects that share one host runtime, one UI system and one set of platform-facing infrastructure.

## Architecture in one sentence

**YSuite is the only full production app; every product area is a reusable Feature, and any Feature can be packaged into a standalone APK on demand by the generic standalone host.**

Feature business code is never copied between the combined app and standalone builds.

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

## YSuite 1.0 plugin-only manager

See [plugin-host](plugin-host/README.md). The legacy embedded host is retained for non-destructive migration; the new debug host has no embedded Hook code.

## 独立插件开发（主架构）

[plugin-host](plugin-host/README.md) 是 YSuite 管理器；[plugins](plugins/README.md) 是独立插件工作区。
YCommon 仍独立发布，插件目录不参与管理器编译。通过 `tools/plugin_manager.py` 创建、构建、升级
和发布插件，CI 按实际变化发现项目，不维护插件名单。旧根工程保留为兼容构建。

Fork 插件可使用 [独立上游同步机制](upstreams/README.md) 保留上游历史并单独更新。
同步候选分支经检查后创建 PR，不直接覆盖 main。

# YSuite — independent integration manager

**YSuite is the management entry point; YCommon is a generic SDK; every plugin is an independent APK.**
On `test`, the manager CI builds only `plugin-host`, using pinned Common Core, UI and Services. The old eleven integration projects, managed pages and privilege trials were removed from this branch. The original sources under `apps/` and `next/` remain available as references; new independent plugins can be added from scratch.
No embedded feature, LSPosed entry, DexKit, fixed package list, or copied UI framework is included.
Plugins declare their own protocol entry and optional release repository, and may run without YSuite.
Different-signature declarations are visible and can be opened; private status and locale still require authorization/signatures.
The ARM64 Debug package uses `com.yagay.YSuite.plugins` for coexistence. Replacing a signed embedded APK requires migration and signing checks; no automatic replacement or deletion is performed.

Build: `gradle -p plugin-host -PycommonRepository=/path/to/sdk-repository assembleDebug`.
See [manager documentation](plugin-host/README.md). The old monorepo remains available only as a legacy/manual build and migration source; do not run duplicate Hook scopes.


## Start here

- **Manage installed plugins:** [plugin-host](plugin-host/README.md). The independent manager is the supported default APK; the legacy root Gradle project does not build it.
- **Develop and publish a plugin:** [plugins](plugins/README.md). Plugins retain their own application IDs, versions, signing and CI. No fixed list is needed in the manager.
- **Follow an upstream fork:** [upstreams](upstreams/README.md). Sync into a review branch without overwriting local changes or publishing automatically.
- **Maintain or migrate the embedded edition:** [legacy build and migration instructions](docs/LEGACY_EMBEDDED.md). The source is retained; new projects should not use that build path.

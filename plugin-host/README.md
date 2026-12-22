# YSuite manager

The independent manager is the primary main-branch build. YCommon 0.13.1 is pinned by commit.
It depends only on Common Core, UI and Services; it has no Hook or embedded business modules.

- Auto-discover installed APK declarations, including different signatures, without a project list.
- Open an app or Android settings only on explicit user action.
- Display protocol/SDK/dependency/conflict compatibility, historical process observations and host diagnostics.
- Same-signature authorized status/locale queries; private status is never inferred from installation.
- Optional GitHub release declaration from each plugin; explicitly check numeric stable releases and show notes.
  Android compatibility is unknown unless trusted metadata exists. No APK auto-download or installation.
- Global/local language management uses Common; application local choice remains authoritative.
- Debug is com.yagay.YSuite.plugins and can coexist with the old APK. Release package remains com.yagay.YSuite;
  no production signing, data migration or automatic replacement is performed.
- Legacy monorepo source and standalone build workflows remain available manually; no downstream app is migrated in this change.

Build:
```sh
python3 tools/verify_plugin_host.py
gradle -p plugin-host -PycommonRepository=/absolute/path/to/sdk-repository assembleDebug
```

## Independent plugin workspace
New plugins live in [plugins/](../plugins/README.md), outside the manager's build.
Namespaced releases in the shared YSuite repository use a declared per-plugin prefix; legacy
external plugin repositories continue to use numeric stable releases.

## GitHub projects and builds

The home screen's Projects and builds row opens the integrated Hub screen.
The existing YagaYHub project list, Actions/artifact selection, background
download and explicit system installer were adapted from upstream
`yagay/YagaYHub@cbc9bc540d562537fb00fbcd636e4e006793d96a`. GitHub authorization
is performed locally; no secret is injected into the APK. The browser still
opens in YBrowser; users of the legacy browser bind new chats by pasting a
verified ChatGPT URL into the manager, rather than relying on callbacks hardcoded
to the old package. The old repositories and installed APKs need not be removed.

The build catalog is derived from existing `plugins/*/plugin.json` descriptors
only for build selection, never for installed-plugin discovery. Manager and each
plugin match only their own exact Actions artifact name. Package identity and
installed certificate/version are checked before an extracted APK is offered to
the system installer. Plugin release destinations are not changed.

See [legacy export bridge](../hub-migration/README.md) for non-secret data
transfer. YSuite never opens another app's private storage.

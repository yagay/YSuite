# YSuite manager

The independent manager is the primary main-branch build. YCommon is pinned by commit; see [the manager lock](ycommon.lock.json).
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

## GitHub projects

Switch to **GitHub projects** inside the Plugins page. The same manager owns discovery, settings and diagnostics.
Only installed manifest declarations count as installed plugins. Repository entries can exist independently.
Installed candidates join on the declared repository and package, not a name heuristic. Shared YSuite releases retain
their existing plugin-tag policy and stable update UI; Actions builds are separate. Known shared targets use the
declared plugin ID (not repository latest). Status of the latest workflow run is shown separately
from the newest usable artifact. All targets search by exact artifact name instead of scanning unrelated runs,
then confirm the run belongs to the selected workflow and branch and re-check the artifact in that run.
An incomplete lookup is reported separately from an exhausted search.
For external workflows or new installs, add a target with the expected package, workflow, branch, and exact artifact name.

No private credentials, browser cookies or projects are read until the user authorises GitHub. Device flow uses a
GitHub App Client ID (no embedded client secret); a fine-grained read-only token can also be entered locally.

The download runs as a user-started foreground job. Open the plugin project to install its verified APK;
Diagnostics also retains an entry for the last result. A new download for a different target does not replace it
until bounded cache eviction. Installation rechecks the APK against the current target.
An installed app's active signer must match, or, for a first install, the target needs a SHA-256 signer pin obtained
independently. A signed Debug APK cannot replace a differently signed release. Builds are never installed automatically.
The private APK is retained for retry/installation; a user-selected folder can also receive a copy via SAF.
Root cleanup, automatic installation, broad package discovery, and cross-app credential transfer are intentionally excluded.

In legacy Hub, export the YSuite migration JSON without credentials, then choose **Settings → Import from YagaYHub**.
Only bindings and supported sort preferences are imported; re-authorise GitHub and select the download folder again.
ChatGPT links open through YBrowser when available and may also be pasted manually. No exported callback or privileged
cross-app binding is enabled for the old package contract. Keep the old Hub until an in-place migration is tested.

### Optional one-tap GitHub sign-in

Set the YSuite GitHub Actions **repository variable** `YAGAY_GITHUB_CLIENT_ID` to the
public Client ID of a GitHub App with Device Flow enabled. For local builds, use
`-PgithubAppClientId=<public-id>`. Never put a client secret or a token in this variable;
the public ID is visible in the APK. The GitHub App should only have the required repository
access and read-only Actions permissions.

Without a configured Client ID, the first login asks for the public ID; it is remembered after
successful sign-in. With an ID, **Settings → Sign in with GitHub** copies the device code and
opens the official GitHub device page. Paste the code there and approve. YSuite completes sign-in
while waiting; it does not receive your GitHub password. The public build does not enable the code-free callback.

### Personal-only legacy browser login (no device code)

For a private local build, YSuite can use the same flow as YagaYHub: browser login on
GitHub, PKCE callback bound to `127.0.0.1`, token exchange on the phone and return to YSuite.
It sends neither the authorisation code nor a token to the browser return Activity. This path
needs no backend and no ID or device code is typed in the installed app.

Use a GitHub App with read-only Actions access for the repositories you need.
In the GitHub App settings, retain the legacy callback `http://127.0.0.1/oauth/callback`
if the registration accepts the dynamically selected port. If it requires an exact port, add
`http://127.0.0.1:49163/oauth/callback` and set `YSUITE_PRIVATE_GITHUB_CALLBACK_PORT=49163`.

From a **local** PowerShell session with Gradle and the pinned YCommon Maven repository ready:

```powershell
$env:YSUITE_PRIVATE_GITHUB_WEB_LOGIN = '1'
$env:YSUITE_PRIVATE_GITHUB_CLIENT_ID = Read-Host 'GitHub App public Client ID'
$secure = Read-Host 'GitHub App Client Secret (local only)' -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $env:YSUITE_PRIVATE_GITHUB_CLIENT_SECRET = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
    gradle --no-daemon --no-configuration-cache --no-build-cache -p plugin-host '-PycommonRepository=C:/path/to/pinned/sdk-repository' assembleDebug
    if ($LASTEXITCODE -ne 0) { throw 'Private APK build failed' }
} finally {
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
    Remove-Item Env:YSUITE_PRIVATE_GITHUB_CLIENT_SECRET,Env:YSUITE_PRIVATE_GITHUB_CLIENT_ID,Env:YSUITE_PRIVATE_GITHUB_WEB_LOGIN -ErrorAction SilentlyContinue
}
```

Keep the APK and this build's intermediates private: the local build, like legacy YagaYHub,
contains the secret. Never publish or upload them to Actions, Releases, or a public share.
CI refuses these settings and builds the normal APK with the private callback disabled.
Use **Settings → Sign in with GitHub**. If your browser blocks the automatic return,
close the GitHub tab to return to YSuite. The OS still enforces signing compatibility on updates.


### Legacy standalone APKs

All entries in the existing [standalone catalog](../config/generated/standalone-features.tsv) use
the same declared launcher and are discovered only after installing their separate APKs.
Each installed package opens its own GitHub project detail, targeting the exact legacy
`standalone.yml` artifact. Rebuilt APKs declare the artifact and CI branch; earlier standalone APKs
with the matching feature marker and canonical label default to main. Saved per-package overrides
still take precedence. These are Debug Actions builds, not stable release tags. The legacy embedded
suite is not a substitute for installing the standalone APKs, and duplicate Hook scopes should not be enabled.

## Migration acceptance checklist (real device)

1. Keep the old Hub and any embedded YSuite installed. Install the manager Debug
   APK (`com.yagay.YSuite.plugins`) alongside them, not over them.
2. Export the migration JSON from the old Hub; select it in manager **Settings →
   Import from YagaYHub**. Open a migrated binding and import the same JSON again:
   the second import should add zero. Confirm existing bindings are unchanged.
   Re-authorise GitHub and reselect the download folder; neither tokens nor folder access migrate.
3. In a **private local build** only, test the official GitHub browser login and
   return without typing an ID or device code. Verify that cancellation does not sign in
   or replace the active account and retry works; verify a successful sign-in against
   the intended account. Do not upload that private APK.
4. Find a package whose newest run is queued or missing its artifact. Confirm that
   the latest status and the older available build are both shown. Download and
   verify one APK, open the matching project's installer, and cancel at Android's
   confirmation. A mismatched signer must be refused without uninstalling anything.
5. Repeat with a second package on the same repository; each project must only
   offer its own APK. This is an acceptance checklist, not evidence of a passed phone test.

## YCommon updates

`Track YCommon` (`track-ycommon.yml`) checks YCommon main against both manager and
new-plugin template locks. ARM64 Debug for the manager and the generated standard/Hook
fixtures must pass against the exact same SDK commit. On YSuite main, scheduled or manual
runs can then promote only the two verified locks. Pushes preview but do not promote.
Failed builds, changed refs or incompatible SDK contracts keep the old pins. Existing
plugin pins and the legacy root build are not changed, and the workflow never publishes.

<<<<<<< HEAD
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

### Signed manager upgrade

The independent manager uses `com.yagay.YSuite.plugins` for Debug and Release.
It must not replace the legacy embedded application `com.yagay.YSuite`.
The capability pilot is Debug-only and remains separately installed
(`com.yagay.YSuite.capabilitypilot`).

Set `YSUITE_MANAGER_KEYSTORE_PATH`, `YSUITE_MANAGER_KEYSTORE_PASSWORD`,
`YSUITE_MANAGER_KEY_ALIAS`, and `YSUITE_MANAGER_KEY_PASSWORD` in the private
build environment, using the same signing key as the installed manager. No
signing values belong in the repository. Then build `:assembleRelease` with the
normal pinned YCommon Maven repository. The release variant is disabled
without that signing configuration; it cannot fall back to a Debug key.

Before delivering an update, compare the exact previously installed manager
APK with the candidate:

```sh
python3 tools/verify_manager_upgrade.py original-manager.apk candidate.apk \
    "$ANDROID_HOME/build-tools/36.0.0"
```

The verifier requires the intended package, a newer version code, a
non-debuggable candidate and the same verified signer. This conservative gate
does not try to migrate signing keys. If the original key is unavailable, do
not uninstall the existing installation or present a new key as a compatible
upgrade. This gate verifies upgrade identity, not whether any plugin has
implemented its managed settings interface.

## Suite-only desktop entry (test branch)

The manager and all repository plugins are still separate APKs. Rebuild each plugin to remove its
launcher alias, keeping its existing package ID, signature requirements and Common discovery alias.
Installed older plugin APKs are not changed by updating Suite alone.

- **Plugins → Install plugin APK**: user picks a local individual APK with Android DocumentsUI.
  Suite stages and inspects the fixed bytes, then opens Android's package installer.
  Downloaded Hub artifacts continue to require the existing signer checks and trusted pins.
- **Plugins → Permissions**: show reported runtime permission status, then open the selected
  plugin's Android App info. Special access and LSPosed/Root approval remain with their own
  system or manager screens; settings authority and signer checks are unchanged.
- **Plugins → Open plugin features / Uninstall plugin**: only Suite has a desktop entry. The original
  feature Activity is still reachable from Suite, and Android confirms removal. Returning to Suite
  refreshes installed declarations. Uninstalling a plugin does not remove Suite or other plugins.

This does not embed every original plugin screen in Suite, silently make privileged grants, install
split archives, or perform any automatic uninstall. To test on a disposable installation: cancel
a local install, confirm an install, verify the plugin appears in Suite but not the launcher, change
a runtime permission in App info, return and refresh, cancel and confirm uninstall, and verify the
other installed plugins are unchanged.

## Test-line capability pack

The experimental **YFiles Capability** APK declares only the selected-folder
feature. It has no launchable activity, executable code, services, or
permissions. Installing it makes the YFiles capability card available in
YSuite. YSuite itself opens the Android directory picker and keeps the selected
tree grants. The pack neither owns the grants nor sees the selected files.
Uninstalling the pack does not uninstall Suite or the legacy YFiles package.
Installing the pack again requires fresh directory selection.

This is the selected-folder capability, not a replacement for the complete
standalone YFiles app. Other legacy plugins are not migrated by it. The
capability-pack APK is a separate build output, not bundled in the host APK.

### Original-source test route

The separate YFiles declaration still has no code or permission. The candidate
host now opens the original YFilesFeatureScreen from next/feature/yfiles/impl
using the original repository, queue, tools and settings instead of the earlier
handwritten folder screen. Android permissions, SAF grants and the file
provider belong to Suite. The existing Common SDK remains pinned until an
explicit, tested 1.x SDK migration; the product's existing UI dependencies
are reused, not rewritten.

This candidate does not attach Root, Shizuku or LSPosed gateways. The original
external automation receiver and system DocumentsProvider are not exported by
the host; package inventory remains limited. Do not replace legacy YFiles or
mark feature parity until actual storage, transfer, tools, settings, and
install/uninstall behavior is verified. Other standalone plugins are unchanged.

YDownload on this source-reuse branch also uses its original workspace and
engine under the host UID. The separate YDownload declaration is inert.
The candidate does not expose its old external share capture or attach a Hook
backend. Verify scheduling, resume, and cancellation on pack removal before
treating it as a standalone replacement.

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

## GitHub projects

Switch to **GitHub projects** inside the Plugins page. The same manager owns discovery, settings and diagnostics.
Only installed manifest declarations count as installed plugins. Repository entries can exist independently.
Installed candidates join on the declared repository and package, not a name heuristic. Shared YSuite releases retain
their existing plugin-tag policy and stable update UI; Actions builds are separate. Known shared targets use the
declared plugin ID (not repository latest); the shared workflow looks back at up to 15 runs for that exact artifact.
For external workflows or new installs, add a target with the expected package, workflow, branch, and exact artifact name.
No private credentials, browser cookies or projects are read until the user authorises GitHub. Device flow uses a
GitHub App Client ID (no embedded client secret); a fine-grained read-only token can also be entered locally.

The download runs as a user-started foreground job. Verified results appear in **Diagnostics → Open Android installer**.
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
while waiting; it does not receive your GitHub password. A fully code-free OAuth callback is not enabled.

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

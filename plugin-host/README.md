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

# YSuite independent extension platform (2.0.0-alpha.3)

The Suite app stays the only launcher. The independent diagnostics extension
(`com.yagay.ysuite.extension.diagnostics`) is a separate APK with no Activity,
permission requests, native library, LSPosed metadata, or automatic startup.
It is built from `extensions/diagnostics` and is not a dependency of :suite.

## Use
1. Install the Suite and diagnostics APKs built by the **same** CI job, or
   choose the diagnostics APK from Suite > management > Independent plugins.
2. Android may require permission to install packages from Suite and a separate
   confirmation. The user can cancel. Select/update an APK through the same flow.
3. Enable the discovered extension, open it to render the page in Suite, and
   optionally choose to export the host's diagnostics. The extension never
   receives the diagnostic archive or Root access.
4. Disable to prevent new sessions, or uninstall through Android's confirmation.
   The package manager determines whether installation/uninstallation succeeded.

Debug packages must be signed with the same key; different CI runners may
produce different debug signing keys. Production deployment needs an explicit
shared release signing policy. No keystores are checked in, and no release has been
published. Independent package versions are compared separately. Migrated
extensions must use an ID not simultaneously owned by an embedded module.

## V1 transport and trust
An explicit exported service declares action `com.yagay.ysuite.extension.BIND`,
metadata ID and protocol version, and the host's signature-protected permission.
Suite discovers matching services via package visibility, insists on exactly
one compatible service per package/ID, checks current signer sets, rejects
launchable installed packages, and starts no plugin Activity. A bounded Messenger
exchange uses an explicit component, UID verification, a nonce and a five-second
timeout; the extension independently verifies the Suite package and signing
identity. Host actions are limited to diagnostics export and the YParam editor, each initiated by a user action;
there is no general command/Intent/DEX interface. Lifecycle events and rescans
invalidate stale pages. Enabled state is stored by package and plugin ID and is
removed when the package disappears or becomes incompatible; a reinstall gets a new install epoch and requires enabling again. The document
installer stages up to 128 MiB in a private cache and requires compatible metadata
and a matching signing certificate. V1 rejects permission requests, Activity/receiver components, exported providers, multiple services, split packages and independent Xposed metadata before installation and during discovery. Android verifies and confirms installation.
Installed discovery rejects launcher entries; archive service metadata is a
preflight check, not a replacement for Android's package installer verification.
Local files are the initial install source; a trusted signed repository/catalog
and independent release downloading are future work.

## Migration from the eleven embedded modules
The existing FeatureRegistry, feature runtime, configuration and LSPosed owner
are intentionally kept for these modules until their actual business logic is
ported. They cannot currently be added/removed as independent APKs through this
new interface; the independent diagnostics extension does not masquerade as the
existing YDiag. Each module requires a separate migration:
- extract an authenticated, typed, bounded capability adapter for its real Root,
  Shizuku, notification, accessibility, storage or other system operations;
- render its complete settings and operational pages through a host-owned page
  contract rather than an externally launched Activity;
- move the business runtime into the separately installed package while ensuring
  no duplicate system/Hook ownership; verify target-process Hook changes,
  disconnection, disable, config restore and removal on a real device;
- after feature parity, remove its embedded module and permit its canonical ID
  in the independent registry; never activate both copies.
Migration targets: YFloat, YMiniGuard, YEntryCleaner, YNotify, YPower, YDiag, YNFC,
YTaskManager, YParam, YDownload and YFiles. This alpha ships the real installation
and page protocol, not a completed port of these modules.

## First real capability adapter: YParam settings extension

Protocol V2 (V1 diagnostics remains discoverable; old hosts reject V2) provides
the separately installable `com.yagay.ysuite.extension.yparam`, which supplies a complete 26-field
parameter form over the authenticated Messenger page contract. Without its enabled APK,
the independent editor does not accept calls. Suite enumerates applications, filters them,
reads/writes the existing `ConfigRepository`, resets values, and requests LSPosed scope
for the chosen installed package, with strict field/type/range checks and session
revalidation on use. The plugin obtains no root, Android permissions, raw preference keys,
shell access or arbitrary Hook entry. The existing embedded YParam runtime and UI remain
as a transition path; this is a real configuration adapter, not a full removal of YParam
from the host. Plugin uninstall stops the independent editor; it does not clear the embedded
runtime, its stored overrides or its LSPosed scopes. The shared presets and first-saved baseline capture are reused by both editors. Independent
lifecycle ownership for YParam, full diagnostics presentation and the other ten feature ports still require migration.

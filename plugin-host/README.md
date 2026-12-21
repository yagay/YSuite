# YSuite plugin-only host (1.0 preview)

The independent Gradle project is the replacement manager. It uses YCommon Core + UI only, does not depend on libs/yapi, ycore, yui, embedded features, LSPosed or native engines. It does not load foreign APK code. Its Debug application ID is com.yagay.YSuite.plugins; it can coexist with the original monorepo's embedded `:suite` APK. The release application ID is com.yagay.YSuite, but **do not replace the existing signed embedded APK until each plugin is installed, settings/data exported and migrated, and separate LSPosed scopes verified**. No production signing or automated release is configured here.

- Home: installed plugin launch entries. Plugins: catalog, search, official repository releases and Android app settings (system user-confirmed permissions/uninstall).
- Diagnostics: signed optional observation query, host diagnostic ZIP export; legacy APKs are explicitly unknown, never reported as working merely because installed.
- Settings: local YCommon appearance, migration guidance.
- The existing generic standalone host advertises the protocol entry for all 11 features; it retains their existing package IDs, resources, activity, Xposed metadata, permissions and functionality.
- The catalog lists actual known package variants; dynamic discovery adds same-signed APKs that advertise YPlugin API. A legacy entry does not mean that app has implemented the new protocol. YWorkspace/YCoda need a confirmed package or a signed protocol entry before discovery. Separate apps retain their own configuration and logs. Updating a project must not depend on the manager being alive.
- Existing embedded Suite modules continue functioning in the old APK. Running the same feature both embedded and separately may double-hook the same system target: disable the embedded feature/scope during migration, after exporting its data. The new manager itself has no Hook entry. No privileged control, automatic installation, forced scope changes, silent data migration, or arbitrary plugin commands are provided.
- Signed-only status bridge is opt-in per application. Standalone metadata exposes navigation, not proof of status implementation. For real Hook status, wire actual registration/observation events in the plugin owner to the YCommon status publisher. Separate signing identities cannot exchange private status. The manager intentionally does not start other apps just to check their status.

Build with Gradle 9.4.1/JDK17, using the locked YCommon 0.7.0 Maven repository. See .github/workflows/plugin-host.yml for pinned-source publication and APK build.

```sh
python3 tools/verify_plugin_host.py
gradle -p plugin-host -PycommonRepository=/absolute/path/to/sdk-repository assembleDebug
```

## Language management
The manager offers global language selection, optional synchronization and per-package preferences using the read-only, same-signature YCommon locale provider. Compatible plugins pull settings on startup/resume; local choices take priority. Old APKs must integrate the locale adapter before synchronization works. Separate signing identities cannot share preferences.

Foundation SDK declarations are shown only when plugins advertise them. Export includes aggregate host SDK and device capability fields; declarations are not proof of running Hooks. No new privileged service or permission.

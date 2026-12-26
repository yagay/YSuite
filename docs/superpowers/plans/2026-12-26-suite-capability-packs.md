# Suite-owned capability packs on the test line

The Android host stays authoritative. A capability pack declares a version and a
host-owned capability ID. It neither executes code nor receives permissions,
data or callbacks. Keep the old standalone packages available for rollback and
never relabel them as migrated. The host discovery and enablement decision
cannot grant Android or system privileges.

## Implemented in this slice

- Build the YFiles SAF capability as a separate no-code APK. The host checks
  installed package shape (no permission or component declarations), protocol
  and capability ID, then routes solely to a non-exported activity in Suite.
  The installer/uninstaller still delegates to Android with user confirmation.
- Suite presents its own folder browser and takes the user-approved SAF URI
  grants under its own UID. It can browse, create folders, rename supported
  entries and remove folder access. It never calls the old YFiles provider or
  asks for global storage access. A reinstall requires folder selection again.
- Keep legacy standalone YFiles and data intact. Its original transfer manager,
  tools, Root browser and hook integration are not covered by this SAF pack.
  The other ten plugins still use the legacy paths; no central Root/LSPosed
  production backend is enabled by this branch.
- Test both APKs in CI. Check that the capability APK has no code, launcher,
  permissions, services or Xposed metadata. On a device, install the pack
  after the Suite host, open it from the Suite home card, grant a disposable
  directory with SAF, create a folder, reopen and verify persistence. Uninstall
  the capability APK and verify its entry disappears, leaving Suite installed.

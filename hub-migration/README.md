# Legacy YagaYHub binding/preferences export bridge

This is **not** included in YSuite or its output. It is an offline migration
helper for the legacy package `com.yagay.YagaYHub` at versionCode 22 or below.
It exports only ChatGPT URLs/titles/project bindings and list/sort preferences
through the system file picker. GitHub authorization stays with the original
installation; sign in again in YSuite. Choose the download folder again.

Only build/use this as an in-place update after verifying the original APK
certificate. Build `gradle -p hub-migration assembleRelease`, then use the
maintainer's original signing identity and verify both APK certificates with
`apksigner verify --print-certs`. **Do not install a Debug or differently signed
bridge; do not uninstall the old app to force an upgrade.** The bridge replaces
the old UI while it is installed. It does not delete data, read other apps or
access the network. Keep the original app untouched if the original certificate
is unavailable. Do not publish the bridge as a YSuite release.

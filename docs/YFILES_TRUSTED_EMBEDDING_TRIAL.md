# YFiles trusted-embedding trial

This is a separate pair of debug identities. It installs alongside existing
apps without replacing an APK or accessing its private data. YFiles is a
real independent executable APK with the original Workspace, not a
capability declaration and not a launcher app. YSuite opens a dedicated
private host screen in its existing task.

The devices must support trusted cross-application Activity Embedding
(Android 13+ and applicable OEM WindowManager extensions). The host verifies
the explicit Activity, the matching APK signer and the plugin's host
certificate allowlist. The plugin checks the caller and actual embedding
before rendering. No path uses an external launcher fallback. A platform
stack fallback can briefly show a neutral Activity before it closes. The
pilot does not load plugin DEX in Suite. It does not request Root, register
as an LSPosed module, or expose a privileged broker. YFiles needs a fresh SAF
selection under the isolated plugin UID; a Suite or production grant is not
transferred.

## Device acceptance

Install the two compatible artifacts on the same device/user profile, launch
YSuite's YFiles trial link, then:

1. Observe a Suite anchor and a YFiles pane in the same task.
2. Verify Files, Transfers, Tools, and Settings; choose a local folder through
   the Android picker, copy a small file, and observe retained settings after
   reopening. Verify Back returns to Suite, including from a nested view.
3. Repeat after rotating and returning from the picker. If the layout doesn't
   embed, fail closed without exposing the workspace or opening a standalone
   task.
4. Try direct launch, no plugin, mismatched signer and Android < 33: none
   should show the real YFiles workspace. Remove the trial packages only
   when done; never uninstall a production app to install a trial.

Official references: [trusted cross-app embedding](https://developer.android.com/develop/ui/views/layout/activity-embedding#cross-app-embedding).

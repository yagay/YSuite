# Managed settings in the ordinary YSuite app

The 11 independently installed original plugins share the YCommon managed-page
contract at the manager's pinned SDK revision. The ordinary manager opens
approved pages inside YSuite without loading plugin UI code. Each plugin still
owns its package, data, controls and Android permissions. No hosted test
package is used by this path.

| Plugin | What the ordinary manager can read or manage |
| --- | --- |
| YDiag | Read existing per-session storage limit |
| YDownload | Read/update four existing download preferences and page through the read-only queue |
| YEntryCleaner | Read counts and saved diagnostic mode |
| YFiles | Read counts of saved, readable, writable and inactive folder grants |
| YFloat | Read/update auto-snap and vibration in the original settings store |
| YMiniGuard | Read saved master and media bridge settings, not live Hook state |
| YNFC | Read public device NFC availability/state only |
| YNotify | Read ignored-app and redaction rule counts only |
| YParam | Read/update persisted list display filters used by the original list UI |
| YPower | Read the count of enabled saved profiles, no app names |
| YTaskManager | Read refresh and list display preferences, no process data or actions |

The manager distinguishes an old plugin, a different signer, an unavailable
provider and a working endpoint. For functions not on the managed page, the
original plugin remains available separately.

This integration does not change signing. The provider accepts only the
ordinary manager's exact package and signature permission, and disallows
delegated URI grants. YCommon checks the Binder caller signature and the
installed version before a write. Managed settings are separate from LSPosed,
Root operations, Android permissions or a plugin's full interface. These are
not cut over by this change.

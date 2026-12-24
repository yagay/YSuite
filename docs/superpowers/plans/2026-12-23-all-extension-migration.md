# Eleven-extension migration plan

1. Derive the parity inventory from all independent packaging descriptors. Separate embedded/standalone Hook paths from the candidate host route; ensure CI never treats a declaration or catalog row as runtime parity.
2. Establish one reusable host router for read-only observers, exclusive mutation ownership, per-capability authority and uninstall revocation. Keep conflict detection fail closed.
3. Move and verify feature-specific operations individually in the same candidate branch. Do not expose the legacy raw command gateway, and do not load extension bytecode as privileged host code.
4. Build all eleven extension APKs in one candidate delivery only once the functional paths are replaced. Verify only YSuite registers privileged entries, then check total APK size, package identities, preserved user data, and duplicate scope safety. Perform device checks before replacing an active standalone version.

## First routed setting: YParam font scale

The central host accepts one signed, installed, explicitly approved extension as the writer for the fixed Alpha fixture. A second writer blocks both instead of overwriting. The bounded integer input (85–160 percent, 0 to reset) is turned into a cloned configuration's fontScale. Only Alpha's synthetic configuration method is hooked, and an absent/dropped writer restores the original value on its next read. No arbitrary targets, asset or class loading, shell commands, or additional framework scope. This validates the transport and conflict behavior; it is not parity for the existing YParam app. DPI, locale, orientation and its other modes still need individually bounded targets and authenticated config, and its standalone runtime is not removed.

The opt-in YParam Debug APK is a build of the real independent YParam project, using its own MainActivity only to display the hosted font field in this mode. It coexists under a distinct package, has no launcher or Xposed entry and never starts the legacy YParam binder in this mode. Only its signed capability declaration is discovered by the test host. Ordinary builds continue to show/save all normal YParam options; the test UI deliberately does not pretend to cover them. CI verifies package identity, signature compatibility, no duplicate module entry, and no desktop entry.

### Limited real app adapter

The optional branch build can apply YParam's font scale to one already authorized, launchable non-system app. YSuite inspects its own existing LSPosed scope but never expands it, requires a separate confirmation, and publishes a two-minute rule tied to the current device boot. The process-scoped adapter checks package and boot, clones the configuration and emits a single runtime observation. The synthetic target remains available. Old YParam installed, missing service, conflicts, missing boot evidence or expired rules are fail-closed. Changing approval or any observed package transition clears live publication; inability to reach the service still leaves a bounded lease, not a permanent grant. Not parity for the rest of YParam or the other extensions.

### YDiag read-only process summary

The Debug-only hosted YDiag APK declares the process-summary capability and carries no legacy background service, shell interface or LSPosed entry. YSuite accepts it only from the known same-signed trial package and its current approved installation, refuses to run with the legacy YDiag installed, and requires a fresh host-side target selection and confirmation. The target must be a launchable non-system app in the existing scope. The host resolves its numeric UID and runs a fixed Root process-status read, counts only the selected package's exact UID and names, and shows two aggregate values locally. No IPC method starts Root or returns process data. All output is bounded and discarded if authorization or the selected UID changed. This is only one read-only diagnostic operation; continuous monitoring, trace collection, log export and YDiag Hook parity remain pending.

### Limited YDiag lifecycle observation

An independent grant enables a separately confirmed two-minute Activity-resume observation for one already-scoped ordinary app. The existing YSuite activity-resume interception is reused when both display and observation trials are active. It records no class names, arguments, extras, or screen content and leaves the original call intact. At most ten observations per target process are written to LSPosed logs, at least two seconds apart; launch the target afresh after publishing the inaugural lease. Stopping the lease, revoking the grant or a package transition clears the remote preference, with expiry as a fallback. This does not add system scope, continuous collection or the existing app's diagnostic export.

The scoped main process now listens before a trial is active, which lets an already-loaded module apply a later grant on the next resume without ordinarily restarting the target process. Already-running processes that never loaded YSuite must still be restarted manually; no scope is requested. Package changes cancel only the affected extension's rule (or one targeting the changed package), not the other extension; loss of the framework connection still falls back to the two-minute bound.

The live YParam font trial now requests font metrics from a public Android configuration context, so SP conversion is supplied by Android rather than approximated by changing the deprecated linear scalar. It returns copies only to the active Activity's matching Resources and only while the signed lease is current. Different geometry, missing platform metrics, expiry and configuration read recursion all keep original resources. Already measured/cached layouts may require recreating an Activity; this is not verification of rendered text on a device.

### Limited YTaskManager memory summary

The separately installable Debug trial declares one host-side read: the aggregate RAM and swap fields used by YTaskManager's existing system card. The signed package and current grant are checked before execution and again before showing results. Only an explicit YSuite confirmation can use the fixed read; there is no external shell or per-process command, and the old plugin's runtime is not loaded in the test APK. Job and process management, the live dashboard, and YTaskManager Hook behavior remain unmigrated.

The optional YTaskManager page displays the four authorized summary fields through a read-only provider method. It cannot request acquisition. The host retains only one process-local, revision-bound cached result for 60 seconds and rechecks the current grant on read. Disabling the grant or replacing/uninstalling the trial clears the cache; returning from another page re-reads it. No raw kernel output or generic privileged command is sent to the extension.

### One test batch versus replacing installed versions

`verify_hosted_migration.py --require-candidate` requires complete routed behavior (not a partial trial) for every required feature, with the host adapter and regression evidence recorded per Hook/Root path. It does not require a prior physical run so the complete build can be tested as one batch. APK identity, signatures and no duplicate privileged entry must still be checked on the resulting packages. `--require-ready` is separate and requires device evidence and removal of standalone registration before a production replacement. The current pilot remains below either threshold.

YTaskManager's test system card now includes a one-second aggregate CPU sample alongside memory and swap, under a dedicated system-summary grant. Invalid or regressing CPU counters report unavailable without fabricating zero; the memory snapshot may still be usable. This is a bounded read, not the continuous original dashboard or process-control migration.

### Reuse the ordinary file and download screens

The opt-in YFiles and YDownload candidates use the original rebuilt feature screens and repositories, with separate test package identities. They do not package their legacy feature-wrapper modules. YFiles uses the existing no-Root/no-Shizuku/no-Hook environment and keeps file access behind Android's ordinary grants. YDownload uses the existing queue and transfer engine with no Hook delegate. The test APKs do not register external automation, DocumentsUI integration or URL capture; YSuite opens the two same-signed optional extensions through protected aliases. Neither APK can acquire host privileges. These ordinary features do not satisfy parity for legacy privileged file operations or the DownloadProvider integrations.

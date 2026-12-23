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

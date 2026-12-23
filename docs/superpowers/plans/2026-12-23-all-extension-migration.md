# Eleven-extension migration plan

1. Derive the parity inventory from all independent packaging descriptors. Separate embedded/standalone Hook paths from the candidate host route; ensure CI never treats a declaration or catalog row as runtime parity.
2. Establish one reusable host router for read-only observers, exclusive mutation ownership, per-capability authority and uninstall revocation. Keep conflict detection fail closed.
3. Move and verify feature-specific operations individually in the same candidate branch. Do not expose the legacy raw command gateway, and do not load extension bytecode as privileged host code.
4. Build all eleven extension APKs in one candidate delivery only once the functional paths are replaced. Verify only YSuite registers privileged entries, then check total APK size, package identities, preserved user data, and duplicate scope safety. Perform device checks before replacing an active standalone version.

## First routed setting: YParam font scale

The central host accepts one signed, installed, explicitly approved extension as the writer for the fixed Alpha fixture. A second writer blocks both instead of overwriting. The bounded integer input (85–160 percent, 0 to reset) is turned into a cloned configuration's fontScale. Only Alpha's synthetic configuration method is hooked, and an absent/dropped writer restores the original value on its next read. No arbitrary targets, asset or class loading, shell commands, or additional framework scope. This validates the transport and conflict behavior; it is not parity for the existing YParam app. DPI, locale, orientation and its other modes still need individually bounded targets and authenticated config, and its standalone runtime is not removed.

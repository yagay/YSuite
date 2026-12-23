# Eleven-extension migration plan

1. Derive the parity inventory from all independent packaging descriptors. Separate embedded/standalone Hook paths from the candidate host route; ensure CI never treats a declaration or catalog row as runtime parity.
2. Establish one reusable host router for read-only observers, exclusive mutation ownership, per-capability authority and uninstall revocation. Keep conflict detection fail closed.
3. Move and verify feature-specific operations individually in the same candidate branch. Do not expose the legacy raw command gateway, and do not load extension bytecode as privileged host code.
4. Build all eleven extension APKs in one candidate delivery only once the functional paths are replaced. Verify only YSuite registers privileged entries, then check total APK size, package identities, preserved user data, and duplicate scope safety. Perform device checks before replacing an active standalone version.

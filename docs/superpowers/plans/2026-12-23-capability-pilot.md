# Capability pilot implementation plan

1. Test invalid tokens, a version mismatch and no implicit new grant. Implement the Common declaration and reconciliation contract.
2. Integrate an optional debug-only host and two independent extension fixtures. Trust only same-signed declared packages; revocation revalidates current packages on requests.
3. Add first-party fixture-only LSPosed routing and the explicit host-owned UID probe. Verify APK package identities, signature match, sole Hook entry, exact scope and absent fixture launcher.
4. Device smoke: install host alone, add Alpha then Beta, approve observations, scope to the fixtures, run sample, check two subscriptions and one observation per call, revoke/uninstall each while the other remains, and confirm explicit KernelSU consent. CI does not run on a rooted device.

# Native project manager implementation plan

> **For agentic workers:** use executing-plans with bounded, independently verifiable steps.

**Goal:** Fold YagaYHub workflows into the View-based YSuite manager without importing its Activity or Compose.
**Architecture:** Keep the YCommon registry authoritative for installed apps. Add host-local project, Actions, binding, credential and download boundaries. No app-specific registry or credentials in YCommon. Signed system installation is always initiated by the user.
**Tech stack:** Android/Kotlin, pure JVM policies, GitHub REST and Device Flow, Android Keystore, SAF.

- [ ] Implement and test repository/target/path/install selection rules with mixed-project fixtures.
- [ ] Implement device authorization and project/run/artifact queries in a host-local client.
- [ ] Implement bounded background download and explicit verified install; wire existing Plugin/Settings/Diagnostics pages.
- [ ] Implement allowlisted legacy JSON migration (including legacy bindings); preserve YBrowser and legacy app identity.
- [ ] Verify no copied activity/Compose, unchanged plugin discovery, locale strings, focused policy tests and ARM64 CI.

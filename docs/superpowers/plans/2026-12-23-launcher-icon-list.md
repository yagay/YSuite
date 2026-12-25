# Launcher icon list implementation plan

> Use superpowers:executing-plans and verify the manager through its build entry point.

1. Add a failing manager contract check for the unconditional settings route, CheckBox list and removal of the per-card switch.
2. Move manager UI into a scrolling checklist. Restore the list after recreation, keep observed state during confirmation and refresh results through the existing SDK. Preserve the SDK version and plugin APKs.
3. Localize the new copy, update the installation documentation, rerun the contract and existing tests, then build a candidate manager APK in CI.

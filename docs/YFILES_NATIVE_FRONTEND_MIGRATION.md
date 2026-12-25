# Move the original YFiles interface into YSuite

Use the original `YFilesFeatureScreen`, its four routes (Files, Transfers, Tools, Settings), and the same presentation components and resources. Do not substitute the status overview or a separate file browser as the product interface. This branch is based on the existing managed-settings candidate and does not bring the earlier replacement screen into the manager.

Separation checklist:
- File engine: carry the existing `YFilesEngine` contract, then connect a typed adapter to the plugin process. Keep the local factory and original scope intact for the standalone build during migration.
- Screen state: isolate browser and selection state, transfer progress, and action confirmations from concrete storage and services, without changing visible navigation or controls.
- Data: keep document selections, workspace/places, trash, transfer queue, and accounts in YFiles. Transfer only capability-specific data explicitly required to render the original screen, not credentials, private database files, or unrestricted commands.
- Permission-sensitive actions: inject who opens the Android picker after user action; keep existing explicit grants and scope. Do not route standalone-only permission or privileged actions through a generic endpoint.
- Acceptance: compare original and hosted screens for every tab; use the same backend fixture for navigation, copy/move, undo/trash, transfer progress, and settings persistence, and verify no standalone product Activity opens. A compiled interface refactor is not acceptance of the hosted app.

# Android screen recovery

Revision 1 · December 15, 2026 · CouponTracker team

## Product decision

The user asked to fix the remaining gaps in the [Android inventory](../../knowledge-base/ui-state-matrix.md#android-screen-inventory-december-15-2026) and verify them on their phone. Opening a missing coupon left Details loading indefinitely on the phone. A person checking a coupon, adding images, sharing a file or managing a backup needs to distinguish waiting from an empty result, see what failed and choose a safe next step.

## Acceptance

- Wait for a real collection before showing an empty Vault. Retry the read without repeating startup work. Hide stale actions and offer Back when Details gets a missing or hidden record. Continue observing deletion. Retry analytics as a complete set.
- Keep dismissal neutral. Explain blocked files, permissions and links and provide an alternative. Preserve selected images. Show backup, cleanup and policy outcomes in place. Restoring requires a fresh file choice. A failed external delivery offers dismissal and instructions to share again, without retaining or replaying its contents. Distinguish missing, failed, partial and already handled intake.
- Cover all camera entry points including unlinked ones. Retry binding explicitly, release owned resources and ignore stale callbacks. Never replay a barcode or an uncertain save. Show capture and batch progress, preserve photos after failed preparation and navigate once after confirmation. A partial save may have modified the Vault.
- Preserve extraction, trust, automatic save, repository, storage, intake, license, routing and permission policies. Keep messages free of paths, payloads and exception text. Use the existing typography and palettes.
- Verify the state transitions and production controls with synthetic callbacks in both themes including 1.6× type. Run Java 17 focused and full debug tests, both APK assemblies, candidate invariants and diff checks. Independent Tester checks the exact commit and screenshots on the authorized phone. Do not restore data, save test coupons or change the user's settings to exercise a failure.

## Delivery

HIGH risk because retrying an operation can duplicate a capture, claim or write. Limit changes to the affected Android presentation and transient states, tests and audit notes. Scope starts on chetank2/coupontracker, origin branch codex/vault-ticket-states at e211a41bb23de7c94b5d663ae9bd3cccaf630fa1. The target is a local commit on that branch. No publication, PR, CI, merge, release or cleanup is authorized. Preserve all branches. Contain regressions by reverting only the scoped change if authorized. No material intake gaps.

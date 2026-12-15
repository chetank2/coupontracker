# Android screen recovery

Revision 3 · December 15, 2026 · CouponTracker team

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


## Independent review correction

The previous phone run passed 22 checks. Review of the actual callbacks found additional failure paths. Starting from local commit 0a9411ff722d7057cee98a6bdb2f438af159cb1b on the same branch, keep HIGH risk and the existing delivery limits.

- Own photo, crop, fallback and error callbacks and analyzer observations per preview. Replacing a preview, choosing another mode, leaving or retrying must invalidate pending work before navigation. Delayed results from the old preview must neither change the new screen nor trigger a second action.
- A share with no usable content needs the same guidance as a failed share. Ordinary launches remain silent. Retain only the delivery kind while awaiting the existing owner.
- If a provider denies or rejects metadata for any selected batch file, retain the previous selection as a unit. Explain the access problem and reopen a fresh chooser only on request. Never infer the type of an inaccessible file, reuse a failed selection or swallow cancellation.
- Exercise delayed camera results, owner replacement, mode changes, empty shares, mixed selections and fresh recovery at production callback boundaries. Repeat the full checks and independent phone verification. Revert only this corrective commit if authorized.

## Startup correction

The installed app crashed while composing the first Vault layout on the phone. Revision 3 starts at 54de817ab9d609dcb921aeeb2c39cd5f591858b9 with the same HIGH risk, local delivery and scoped rollback. A returning user must reach their coupons or a genuine empty Vault after startup, recreation and relaunch.

- Keep file feedback visible. Render exactly one Home loading or error branch or the resolved Vault. Preserve the existing batch save and shared reading precedence. Show Details actions only when the requested coupon exists.
- Launch the real MainActivity under the isolated QA application ID. Guard that identity before setting the onboarding preference. Verify resolved tabs and content, recreation, relaunch, a missing positive coupon ID with no coupon actions and a safe return to the Vault.
- Keep user preferences and coupons untouched in the installed app. Repeat Java 17 tests, both debug builds, candidate invariants and diff checks. Require independent launch evidence on the authorized phone before acceptance.

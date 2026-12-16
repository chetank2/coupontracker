# Remove unreadable uploads from Vault · revision 1

16 December 2026 · HIGH risk · CouponTracker team

## Request and outcome

The user requested Remove after Retry and the coupon card design for uploads that could not be read. A Vault user can retry or permanently remove one failed upload and its private data. Cancel and Back preserve the upload. Original photos, saved coupons and other uploads stay intact. The owner needs control over retained failed data without affecting other records.

## Scope and constraints

The approved intake covers authoritative failed or review-required queue items with no editable draft or saved links. Show the status, thumbnail when available and guidance in the regular ticket shape. Keep Retry first, then show Remove. Explain the irreversible action and disclose retained uploads of the same image. Hide removal during loading, extraction, review and remaining-area checks. Disable repeat actions while pending. Refresh from Room and report stale, unavailable and incomplete cleanup states. Retry file cleanup separately after a partial failure.

Recheck visibility, revision, timestamps, ownership, active draft eligibility, leases and settled intake links inside a Room transaction. Delete only the confirmed session, its children and its submitted links. Delete empty intake batches but preserve the historical counts of surviving batches so a sibling cannot gain single-image admission. Check references again after commit before removing generated private files. Never follow child symlinks, delete original media or erase shared assets. No schema changes, extraction changes, automatic saving, new telemetry or bulk deletion.

## Evidence and delivery

Use synthetic policy, Room and Compose tests for both retry states, dark and light rendering, large text, confirmation and cancellation, stale actions, shared and original media, retained siblings, queue counts, rollback and cleanup failure. Run Java 17 host tests, both debug assemblies, candidate invariants and whitespace checks. Independent testing covers isolated API 36 UI behavior. No user device or private content required.

The orchestrator accepted the user request and the sibling-count safeguard on codex/gemma-layout-performance at a50b686ab2727628b10543890c1d7eabc665f608. One developer owns the confirmation and transaction to keep identity checks consistent. Local commit only. Preserve branches. No publication, PR, merge or release. A scoped revert can withdraw the action but cannot recover deleted data. No material intake gaps remain.

# Ticket Wallet for hybrid coupon review

Revision 1, 13 December 2026. Owner is Android presentation.
The user requested the new UI alongside hybrid integration. The orchestrator
accepted the Planner packet after independent hybrid verification on
916d3b603ab7b4ad848ebbadaf8d93fc90693da2. That build still renders the
earlier screens because its navigation and resources predate Ticket Wallet.

## Workflow and scope

A user shares a screenshot or selects one from Gallery, checks its crop and
fields, corrects uncertainties, explicitly saves it and opens it from Vault.
Bring the Ticket Wallet screens, reusable components, typography, licensed
resources and themes from 0a7c7c83915cd0cc9d62b3889fc68b7c8a94ed2b into
the hybrid app. Use only the presentation delta from 0225ca6f7. Preserve
onboarding, manual entry, Edit, Settings, recovery and error handling.
The requested UI is assumed to be this complete schema 23 design.

Preserve field confidence, OCR suggestions, code alternatives, explicit absence,
and the exact expiry instant on an unchanged draft. The viewer may resolve
a readable original for the current session. Saved Details must link that
source to both the coupon ID and crop URI. An ambiguous or missing source
leaves the saved crop in place. The read-only projection changes no entities.
Exclude changes to capture, extraction, save authority, database version,
reminder scheduling, models and app identity.

## Acceptance and containment

Require focused tests, the full unit suite, Android and instrumentation APKs,
candidate invariants and whitespace checks. Verify the isolated Android upgrade,
retained records, light and dark, larger text, source expansion, entry routes,
review, Save, Vault and Details. Repeat only the five accepted hybrid cases with
scripted review, no writes before confirmation, one record after confirmation,
accurate fields and replay preserving edits. Record phone and model limits
separately. Automatic save remains closed. Native phone deployment is excluded.

HIGH risk because the form controls explicit confirmation. Deliver one local
commit in CouponTracker on codex/hybrid-main-app at the parent above. Revert
only this UI commit to restore the earlier presentation with the same schema.
Preserve the branch. Remote policy unknown. No push, publication, PR, CI,
review request, merge, post-merge operation or cleanup is authorized.

## Revision 2, 13 December 2026 — settle completed reviews

Android domain ownership. The acceptance run at b47747d38 preserved all five
saves but left two saved uploads in the attention queue. After acceptance or
rejection, settle the session through its existing transactional comparison
only when a proven committed hybrid sibling leaves solely unselected,
identity-denied hybrid companions with observed-only crop diagnostics. Keep
the diagnostic rows and evidence. Preserve actionable drafts, recovery, lone
denials, uncertain or active work. No UI filtering or automatic saving.

Before observing the queue, apply the same rule to previously reviewed open
sessions with prior saves. Recheck the session, revision, graph, evidence
and leases inside the transaction. Skip stale or mismatched work. Test both
paths, rollback, upgrade and replay. On the same five cases require intact
saves and edits, correct counts, completion and no residual attention entry.
HIGH risk because incorrect completion could hide recovery. Local commit on
the same branch at b47747d38. Reverting the change restores the previous
settlement policy while retaining user saves. No schema or remote changes.

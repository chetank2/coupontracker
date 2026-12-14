# Preserve both histories in PR 185

Revision 1, 2026-12-14. The repository owner requested conflict resolution,
testing and merge without losing code or data. The orchestrator owns delivery,
Developer owns local integration and Room compatibility, and Tester verifies
each phase independently. Risk is CRITICAL because an upgrade can silently
discard saved coupon data.

## Scope and acceptance

People upgrading the Android wallet should retain their coupons and identifiers
through the existing version 23 upgrade. Main and gallery have different
version 8 layouts. Preserve stored confidence verbatim and default missing or
null confidence to `{}`. Archive non-null legacy offer text from versions 7
and 8 by coupon ID. Remove it on coupon deletion. Keep version 13's cashback
conversion and existing UI behavior. No release, real user data access,
extraction changes, new save authority or gate changes.

Use a two-parent integration commit on `codex/gallery-harness-flow` starting at
`a6b1b0e74b41b6ef81e17c12dd4e371ea5b69206` with `main` at
`1ae48ec9bf43a71f18a693537c64839b5c93d221` as second parent. Preserve the
gallery tree including archives and historical schemas. Limit differences to
the migration, test and fixture, README support links, main's landing page
and historical merge note, branch retention, pytest dependency, this spec
and the [migration postmortem](../../knowledge-base/dynamic-memory.md).

Compare first-parent paths and blobs. Run Java 17 unit tests, debug builds,
invariants and CI scripts. On a disposable emulator upgrade synthetic v7
and both v8 layouts, reopen with Room, check fields and delete individual
and all coupons. Future upgrades cannot reconstruct previously lost data.

## Delivery

Target [PR 185](https://github.com/chetank2/coupontracker/pull/185) in
`chetank2/coupontracker` on `origin`, from the gallery branch into `main`.
Retain PR metadata and document migration proof and limits in any authorized
update. Publication is pending pre-publication Tester acceptance and explicit
user authority for the exact commit and actions. Recheck live rules and
reviews on the published head. Intake reported no enforced rules. Require
CI Guardrails and Validator Test Suite from the repository workflows,
applicable owner approvals and resolved objections. After independent PR
acceptance require separate user authorization naming the actor, PR, head,
base and merge commit method. Stop on identity drift.

Tester verifies the resulting main tree, PR state, target CI, Pages and
branch retention. Preserve both branches and disable automatic deletion.
Contain failures by withholding delivery or reverting the Git merge through
review. Never downgrade or erase an upgraded database. Fix it forward.

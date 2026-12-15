# Preserve both histories in PR 185

Revision 4, 2026-12-14. The repository owner requested conflict resolution,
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

## Review follow-up from 5db36b376

PR review threads 4913839908 and 4913839920 add two acceptance criteria.
Risk remains CRITICAL because matching on a shared code can overwrite a
different store's saved coupon.

- Scope the repository's reliable-code fallback to the exact nonblank store
  before picking the newest row. Preserve the global gallery collision veto.
  Verify two stores can share SAVE20 in Room, then change the older store's
  description and code casing. Only that store's row and reminder may change.
- A scheduled reminder must load its specific coupon, honor the current
  saved reminder date and reject expired, disabled, malformed or stale work.
  On a disposable emulator verify three- and seven-day notifications by ID
  and title, negative cases, and the ID-free 48-hour boot sweep. Preserve
  notification settings, permissions and navigation.

Limit this follow-up to the DAO, repository fallback, reminder worker,
their unit and Android tests, this revision and the knowledge base. Hold
delivery on failures. Revert this follow-up separately if needed and keep
the upgrade protection in place.

## UTC CI regression from a30f98af3

Validator Test Suite run 49342643664 exposed a host time zone dependency
in three field-label expiry tests. This test-only correction has MEDIUM
risk because a mistaken assertion could hide a date regression. The full
PR remains CRITICAL.

Use Asia/Kolkata for capture and calendar conversion in the screenshot
harness and the affected field-label merge case. Keep the exact expected
dates, fixtures, legacy merge helpers, app and workflow unchanged. Run both
complete classes in separate UTC and Asia/Kolkata processes. Run the full
debug and release suites and assemble debug in UTC. Retain prior emulator
evidence at its tested revision. Revert this test correction separately
if needed and hold publication pending fresh verification and authority.

## Corpus test memory use from a46ac1bc6

Validator Test Suite run 49346465919 passed debug but exhausted the release
worker heap while writing the corpus manifest. This test fix carries MEDIUM
risk because accidental changes to coverage or report contents could mask
regressions. The integrated PR remains CRITICAL.

Keep only immutable report metadata after checking each image. Stream
file hashes. Preserve transforms, both seed controls, input fixtures,
assertions, manifest ordering, production behavior and CI configuration.
Compare every output hash with a successful pre-change baseline on debug
and release. Repeat the isolated 320 MB release stress test, then run the
full UTC Java 17 suite with the default worker heap and assemble debug.
Keep delivery on hold for independent verification and fresh authority.
Revert this test change separately if output or coverage changes.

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

# Phone Device Closure

Revision: 1

Title: Controlled warm-share and reviewed-save physical-device closure
Owner: CouponTracker orchestrator; Developer owns contained execution and evidence; Tester owns independent acceptance
Date: 2026-08-25
Product Intake provenance: User request to test the connected-phone production pipeline across the coupon corpus and verify extraction through a saved Coupon; accepted remaining-device-closure Planner packet supplied by the orchestrator
User problem: The corpus proved safe failure and repeated layout/model defects, but ordinary warm share and the real review-to-save journey remain unproven.
User-visible outcome: A standard cold share followed by a standard warm share each creates exactly one correlated processing session, and one candidate that reaches user confirmation can be reviewed and saved through the real app UI without duplicate or hidden writes.
Primary user/workflow: A user shares coupon screenshots into CouponTracker, returns or shares another screenshot while the app is warm, then reviews and saves a trustworthy extracted candidate.
Severity or business value: HIGH because intake loss, unsafe persistence, duplicate writes, and reversible handling of existing phone data are in scope.

## Scope

- Use the connected Moto g82 5G and the already-installed signed debug APK/Gemma model.
- Freeze installed APK/model/mode, complete raw `shared_prefs`, private mutable files, logical database state, and `/storage/emulated/0/Coupons` before every mutation phase.
- Phase 1: standard cold D005 `ACTION_SEND`, then standard warm D063 `ACTION_SEND`, both without `CLEAR_TOP` or harness-only routing flags.
- Require one SHA-correlated durable session for each dispatch and no missing or duplicate intake.
- Restore exact private bytes, logical databases, raw preferences/model state, and external media after Phase 1.
- Phase 2: in a separate contained state, share D005 cold and dynamically discover its session and eligible review candidate. Use D063 once only if D005 produces no eligible user-confirmable candidate.
- Navigate and activate the real review/save path using accessibility-derived controls and current persisted state. Do not hard-code screen coordinates, candidate IDs, merchant values, coupon values, or expected extracted text.
- Prove exactly one Coupon write, candidate-to-Coupon linkage, accepted candidate-scoped evidence, idempotency, and visible Home-card state; then restore exact original state.

## Non-goals

- No production Kotlin, resource, prompt, model, fixture, oracle, expected-result, extraction policy, pipeline version, or save-gate changes.
- No database insertion, repository shortcut, test-only Android component, synthetic Coupon, automatic confirmation, or direct state manipulation as a substitute for the real UI.
- No `CLEAR_TOP` share routing.
- No merchant-, filename-, coordinate-, date-, code-, or offer-specific application logic.
- No publication, pull request, merge, release, or gate opening.

## Acceptance criteria

1. Exactly one authorized physical device, exact installed APK SHA, Gemma hash, configured/effective `AUTHORITATIVE_REVIEW_ONLY` mode, and frozen source SHA are recorded.
2. The app is force-stopped before baseline capture. Baseline contains raw preferences, private byte manifests, raw database trees, deterministic logical database dumps, protected/model hashes, and external Coupons hashes.
3. D005 cold share uses ordinary `ACTION_SEND` with only Android new-task/read-grant behavior and creates exactly one SHA-correlated session.
4. Without force-stopping or clearing the task, D063 warm share uses the same standard intent behavior and creates exactly one distinct SHA-correlated session. Neither dispatch may require `CLEAR_TOP`.
5. Phase 1 creates zero Coupon rows in review-only mode and restores all frozen state exactly.
6. Review/save begins from a separate exact baseline. Candidate/session identity is discovered from persisted runtime state, not a hard-coded ID.
7. Review navigation and save activation use controls discovered from the current accessibility hierarchy. Raw tap coordinates may only be derived from a matched accessible node's current bounds.
8. D005 is the primary save case. D063 may be attempted once only if D005 has no user-confirmable candidate.
9. A successful reviewed save adds exactly one Coupon, links the selected candidate to it, retains accepted boundary/crop/field evidence, and repeating or reopening does not create a duplicate.
10. The saved Coupon is visible on Home with values sourced from the selected candidate's accepted evidence. Exact values are observed results, not corpus-coded assertions.
11. On any missing session, containment mismatch, ambiguous control, unexpected write, duplicate, or inability to prove candidate ownership, stop immediately and restore.
12. After each phase, private bytes, deterministic logical database dump, raw preferences/model state, and external Coupons state match the phase baseline exactly.

## Evidence and containment

Evidence root: `/private/tmp/coupon-device-closure-20260825`

Distinct subroots are required for `warm-share` and `review-save`. Each subroot records device/package/APK/model/mode/source identities, pre/post manifests and logical dumps, dispatch outputs, correlated sessions/candidates/evidence, Coupon before/after/delta, logcat, accessibility dumps, screenshots, control matches/actions, and restoration diffs.

The recovery strategy copies every mutable app target into a distinct app-private backup after force-stop and after the baseline snapshot. The model remains in place and is hash-protected. Recovery force-stops the app, restores databases, WorkManager state, all raw shared preferences, processing artifacts, coupon images, and request cache, removes only phase-specific inputs/backups, and then requires exact byte and logical comparison. A trap invokes recovery on failure or interruption.

## Rollback and delivery

Risk class: HIGH
Release target: Diagnostic evidence only
Rollback: Restore the exact phase backup and verify all manifests/logical dumps; do not leave the test Coupon on the phone.
Repository: `/Users/C/Documents/coupontracker-qwen`
Starting branch/HEAD: `feature/qwen-multi-coupon-extraction` at `616b9407be99d71829240a190031d459d08a1fd9`
Publication requested: NO
Merge authorization: NOT GRANTED
Commit: No production commit. Documentation/evidence remains local for Tester.

## MCP and shortcut audit

Codebase-memory-mcp status: unavailable in the Developer session; targeted live evidence and existing accepted corpus artifacts are used. This closure changes no production path.

No hard-coded coupon values, brand route, crop, candidate ID, screen coordinate, debug writer, database insertion, hidden fallback, automatic-save opening, or model-output-as-truth shortcut is permitted.

## Execution outcome

Status: `PARTIAL` — containment passed, both required user journeys exposed production defects, and successful save/link/idempotency/Home rendering were not reached.

- Cold D005 standard `ACTION_SEND` created exactly one correlated session and reached candidate review.
- Warm D063 standard `ACTION_SEND` returned `LaunchState: HOT` but created no correlated intake/session after more than 60 seconds. No `CLEAR_TOP` fallback was used.
- A separately baselined D005 run produced one dynamically discovered `VALIDATED / ACCEPT / AWAITING_USER_CONFIRMATION` candidate.
- Accessibility-derived controls opened the actual review list and Check coupon form. The form displayed extracted store, description, code, and expiry.
- One real `Save coupon` action was rejected with `Expiry can only be saved when it is supported by this coupon crop.` Coupon delta remained zero, so candidate linkage, idempotency, and Home rendering were not reachable.
- D063 review/save fallback was not used because D005 had an eligible candidate; no field was edited or removed to force persistence.
- Both phases restored exact private bytes, deterministic logical databases, complete raw shared preferences/model state, and external Coupons media.
- Stable evidence root: `/private/tmp/coupon-device-closure-20260825`.
- Stable evidence-seal SHA-256: `28680675aacec65063128b2ad1719354082d38360e9de3cdaa340cfa42798e20`.

No production source was changed. The observed warm-intake and reviewed-save authority contradictions require separate Planner packets before implementation.

# Universal extraction and 65-image end-to-end closure

Revision: 1

Title: Universal candidate extraction and reviewed-save completion
Owner: CouponTracker orchestrator; Developer owns accepted implementation; Tester owns independent exact-commit and device acceptance
Date: 2026-08-25
Product Intake provenance: User request plus `docs/testing/2026-08-25-phone-corpus-production-pipeline-report.md`, `docs/superpowers/specs/2026-08-25-phone-device-closure.md`, and the accepted Planner packet

## Product intake

User problem: Valid screenshots often fail to produce an owned crop; Gemma can time out or return malformed output; warm shares can be dropped; and accepted expiry evidence can still fail reviewed saving.

User-visible outcome: Any supported screenshot creates durable visible progress. Every trustworthy complete candidate can be reviewed and saved exactly once, and the saved values render identically on Home and Details. Partial, mixed, ambiguous, and non-coupon inputs remain recoverable or safely rejected with zero Coupon writes.

Primary user/workflow:

```text
share or upload
-> durable session
-> measured candidate or one bounded layout recovery
-> owned crop
-> crop OCR span IDs
-> Gemma roles and visual states
-> bundle validation
-> explicit review/save
-> identical Home and Details fields
```

Severity or business value: HIGH. The task changes extraction trust, user intake durability, and guarded persistence.

User story: As a coupon holder, I can upload or share any supported coupon screenshot, see durable progress, review each trustworthy complete coupon, save it once, and see the same correct details wherever it is displayed.

## Scope

In scope:

- Persist this specification and the execution plan before production edits.
- Freeze and complete a test-only 65-image oracle without using its values in production routing.
- Repair separable root causes in geometry/layout, bounded Gemma completion and span-role semantics, warm intent ownership, expiry/review/commit authority, durable progress, and Home/Details presentation parity.
- Add focused tests, invariants, the 65-image harness evidence, physical-device review/save proof, and dated knowledge-base/postmortem records.

Non-goals:

- No brand, filename, exact value, phrase, grid, or coordinate hardcoding.
- No magic crop percentages or trusted raw Gemma bounds, confidence, or exact values.
- No global OCR field authority, full-image saves, test-only intake path, direct database writer, or synthetic Coupon.
- No automatic-save gate opening.
- No model replacement, corpus-original mutation, Room migration, package refactor, release configuration, publication, merge, or cleanup.

Impacted surfaces: Share/upload intake, processing sessions, layout and crop ownership, crop OCR/Gemma field evidence, review/commit, progress presentation, Home, Details, test harness, and evidence documentation.

UX states: Processing, recoverable crop/review, safely rejected/non-coupon, reviewable candidate, saved Coupon, and bounded terminal failure. No accepted intake may silently disappear.

Data or architecture impact: Existing typed session/candidate/evidence and guarded commit contracts remain authoritative. No schema migration is permitted. OCR remains exact-text authority; Gemma remains visual structure/role/state authority; validators and repository guards retain mutation authority.

Evidence/analytics needed: Per-source SHA, session/candidate/crop/evidence IDs, stage timing and typed terminal reasons, initial and final Coupon rows, review action, candidate linkage, idempotent replay, UI/DB parity, installed artifact/model/mode identity, and exact baseline restoration evidence.

## Acceptance criteria

1. All 65 SHA-distinct inputs create 65 distinct durable sessions.
2. Every oracle complete surface becomes a measured owned candidate or has reachable user-crop recovery.
3. Every eligible complete candidate can be saved through the real review action in `AUTHORITATIVE_REVIEW_ONLY`.
4. Partial, mixed, ambiguous, non-coupon, malformed, unavailable, and unsupported paths produce zero unsafe writes.
5. Every exact field is supported by the same candidate's crop OCR or explicit user evidence.
6. Expiry is only an OCR-supported absolute date or relative days resolved from a reliable screenshot timestamp; otherwise it remains absent/reviewable.
7. Review and commit use the same current-revision candidate authority and cannot disagree after acceptance.
8. Each reviewed candidate links to one Coupon, and replay/reopen is idempotent.
9. Home and Details match the committed database fields and never render raw epoch values.
10. Processing is bounded, recoverable, and visibly terminal; no accepted work remains silently active.
11. Tester verifies the exact task commit, file set, message, full required checks, frozen oracle, device identities, and physical-device evidence.

Acceptance tests: Focused unit tests per root-cause slice; candidate invariants; full Java 17 unit suite and debug assembly; frozen 65-image corpus replay; ordinary cold and warm `ACTION_SEND`; real review/save, linkage, idempotency, Home/Details parity; and negative zero-write cases from the testing contract.

## Risk, release, and containment

Risk class: HIGH

Risk rationale: Extraction ownership, model failure isolation, share durability, and persistence authorization can lose user work or create incorrect Coupons.

Release target: One local exact task commit, debug APK, and physical-device evidence packet. This is not a production release authorization.

Rollout or release plan: Keep automatic save closed and run only through `AUTHORITATIVE_REVIEW_ONLY`. Progress one accepted root-cause slice at a time; Tester must independently verify the final exact commit and device packet.

Rollback or containment: Preserve the full pre-clear phone backup and exact installed model identity. Abort and restore on unsafe or duplicate write, model drift, lost intake, or containment mismatch. A successful final corpus state may remain only for explicit user inspection while the backup is retained.

Persisted spec path and revision: `docs/superpowers/specs/2026-08-25-universal-extraction-and-65-image-e2e.md`, revision 1.

Repository and remote: Local repository `/Users/C/Documents/coupontracker-qwen`; no remote action authorized.

Starting branch and exact base SHA: `feature/qwen-multi-coupon-extraction` at `616b9407be99d71829240a190031d459d08a1fd9`.

Working branch and target base branch: Preserve the current branch; target-base delivery is not authorized.

Publication requested: NO

Publication authorization state/source/exact scope: NOT GRANTED.

PR title/body/draft state/labels/linked issue: Not applicable.

Required CI checks and policy source: Local Tester acceptance follows `docs/agents/testing-acceptance-contract.md`; no remote CI phase is authorized.

Required reviewers/code owners and review policy: Project Tester must independently verify the exact local commit; remote review is outside scope.

Merge method and eligibility: Not applicable; merge not authorized.

Merge authorization state/source/exact scope: NOT GRANTED.

Post-merge verification owner/plan: Not applicable.

Branch cleanup: PRESERVE unless separately authorized.

Open questions: The remaining 24 device-only images require human-authored test oracles. The current dirty foundation must be made into an exact separable base before a task-owned commit can exist.

Bounded assumptions for non-material gaps: The existing candidate-v3 schema and installed Gemma model remain unchanged. Exact extracted coupon values are observations and test-oracle evidence only, never production rules.

Materially missing intake that blocks work: None. Phase 0 implementation readiness is nevertheless blocked by incomplete oracle coverage and inseparable dirty dependencies.

## Knowledge and postmortem decision

Knowledge-base update required: YES. After implementation evidence exists, update dynamic memory, screenshot corpus index, extraction function map, and a dated test report.

Postmortem required: YES. Record the incident, first loss, root cause, why the previous process missed it, prevention added, and remaining prevention gap. Do not write implementation lessons before the implementation is verified.

Canonical commit subject: `Complete candidate extraction and reviewed save flow`

Canonical problem statement: `The physical-device corpus first loses valid coupons at measured candidate generation and bounded Gemma completion, while warm intent ownership, candidate-local field completion, and reviewed expiry authority can still prevent a trustworthy candidate from reaching one consistent saved Coupon and visible Home/detail state.`

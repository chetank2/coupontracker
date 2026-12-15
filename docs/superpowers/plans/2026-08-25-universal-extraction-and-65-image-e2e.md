# Universal extraction and 65-image end-to-end implementation plan

Status: Phase 0 only; implementation blocked
Date: 2026-08-25
Canonical spec: `docs/superpowers/specs/2026-08-25-universal-extraction-and-65-image-e2e.md` revision 1

## Goal

Complete the existing candidate-first production pipeline so a supported upload
or share creates durable progress, trustworthy complete candidates can be
reviewed and saved exactly once, and the saved Coupon renders consistently on
Home and Details. Preserve zero-write behavior for unsafe candidates.

## Locked architecture

```text
share/upload
-> durable session
-> deterministic measured proposals
-> one bounded Gemma rough-layout recovery only when unresolved
-> deterministic boundary refinement and owned crop
-> crop OCR with stable span IDs
-> Gemma semantic roles/states over those IDs
-> versioned bundle validation
-> explicit reviewed commit
-> Home/Details parity
```

- Raw Gemma geometry is a non-owning search seed.
- OCR owns exact text. Gemma may select span IDs but may not invent exact values.
- Validators and guarded repository commit own persistence.
- Automatic save remains closed.
- Expiry has only two supported inputs: an OCR absolute date, or OCR relative
  days resolved from a reliable screenshot timestamp. All other cases remain
  absent/reviewable.

## Phase 0 — freeze and make the work deliverable

1. Persist the HIGH-risk product spec and this plan.
2. Freeze branch, HEAD, complete status, staged and unstaged diffs, tested APK,
   Gemma/mode identity, corpus outcomes, and baseline/evaluation archive hashes.
3. Keep the existing 41 SHA-joined reference cases unchanged.
4. Have a human annotate the remaining 24 device-only images with test-only
   topology, complete/partial/non-coupon surfaces, exact visible field states,
   and expected save/review outcome. Do not derive expected truth from current
   runtime output.
5. Freeze all 65 oracle records and image hashes before production tuning.
6. Establish an exact base commit/worktree containing the pre-existing pipeline
   foundation, or commit that foundation separately. Prove each later task hunk
   can be staged without absorbing unrelated work.

Exit gate: 65/65 frozen human/reference oracle coverage, exact evidence hashes,
and a separately buildable task base. Until then, no Kotlin implementation or
task commit is authorized.

## Accepted implementation slices after Phase 0

The accepted packet owns these root-cause slices. They must remain separate and
must return to Planner if evidence changes the root cause, layer, or risk:

1. Durable ordinary cold/warm share and upload ownership, with one session per
   source and no hidden parallel writer.
2. Generic measured candidate generation and one-shot rough-layout recovery,
   followed by deterministic refinement and contamination/ownership proof.
3. Bounded Gemma request completion and failure isolation, plus candidate-local
   OCR span-role/state classification without exact model text authority.
4. Candidate-local field completion, including disjoint offer/code arbitration
   and the locked expiry contract.
5. Review/commit authority convergence, candidate linkage, transactional
   idempotency, and zero-write unsafe paths.
6. Durable progress/recovery plus Home/Details parity without raw epoch values.

Each slice starts with a failing focused test or device reproduction, changes
only its owning layer, runs focused regression plus applicable invariants, and
records its first-loss lesson. No slice may tune around a single screenshot.

## Final acceptance sequence

1. Run focused tests for every accepted slice.
2. Run candidate invariant checks, full Java 17 unit tests, debug assembly, and
   `git diff --check`.
3. Tester verifies the exact commit subject, canonical `Problem:` text, file
   set, clean tested tree, and rollback identity.
4. Install the exact debug APK on the authorized Moto device without replacing
   the retained Gemma model.
5. Run the frozen 65-image corpus as one controlled evaluation and record every
   source, session, candidate, crop, evidence bundle, review/save decision,
   Coupon delta, terminal reason, and stage latency.
6. Exercise ordinary cold and warm shares, user-crop recovery, and real review
   save. Prove candidate linkage and idempotent replay.
7. Compare saved database fields with Home and Details and prove no raw epoch.
8. Restore or retain final state exactly according to the accepted containment
   decision, then seal all evidence hashes.

## Hard acceptance floors

- 65 distinct inputs create 65 distinct durable sessions.
- Every oracle complete surface is measured or user-crop reachable.
- Every eligible complete candidate is saveable through real review-only UI.
- Cross-candidate field writes, full-image writes, partial saves, unsafe expiry,
  duplicate commits, and silent intake loss are all zero.
- Every committed exact field maps to same-candidate crop OCR or user evidence.
- Home, Details, candidate linkage, and database values agree.
- Work is bounded and visibly recoverable or terminal.

## Current Phase 0 evidence and blockers

Evidence root: `/private/tmp/coupontracker-universal-e2e-phase0-NTO8dV`

- Branch/HEAD: `feature/qwen-multi-coupon-extraction` at
  `616b9407be99d71829240a190031d459d08a1fd9`.
- Frozen status: 266 entries.
- Frozen unstaged/staged patches: 21,030 / 7,448 lines.
- The Gemma, geometry, warm-intake, expiry/review/commit, UI, test, and KB layers
  already contain modified or untracked dependencies.
- Forty-one reference images are SHA-joined to the existing corpus index;
  twenty-four device-only images still lack a human-authored oracle.

Result: `BLOCKED` for production implementation and task commit. Textually
selectable future hunks would not be independently buildable against HEAD, and
whole-file staging would absorb unrelated work. Preserve the frozen evidence,
complete the 24 oracles, and establish an exact foundation base before Phase 1.

## Delivery

- Canonical commit subject: `Complete candidate extraction and reviewed save flow`
- Canonical `Problem:` text: `The physical-device corpus first loses valid coupons at measured candidate generation and bounded Gemma completion, while warm intent ownership, candidate-local field completion, and reviewed expiry authority can still prevent a trustworthy candidate from reaching one consistent saved Coupon and visible Home/detail state.`
- Local commit only after all gates pass.
- No publication, pull request, merge, release, auto-save opening, or cleanup is authorized.
- Preserve the current branch and all unrelated user work.

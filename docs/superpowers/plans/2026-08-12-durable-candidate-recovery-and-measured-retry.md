# Durable Candidate Recovery and Measured Layout Retry

## Problem

Unresolved candidate sessions can become invisible after intake, the fast layout pass has no bounded higher-fidelity pixel retry, and users have no ownership-safe way to create a crop when automatic measurement fails. A successful worker result currently means only that failure handling completed; it does not imply that a coupon was extracted.

This plan supersedes the proposed Gemma-coordinate-hypothesis recovery. Gemma remains a strict proposal-ID classifier and never creates, changes, splits, or corrects coordinates.

## Authority

```text
OCR bounds          -> non-owning search and contamination hints
Pixel measurement   -> automatic boundary authority
Gemma layout        -> role, completeness, foreground and modal classification of measured IDs
User crop           -> explicit positive boundary authority
Crop OCR / user     -> exact field values
Field Gemma         -> crop-scoped visual roles and grounded absence states
Validators          -> trust and commit decision
```

No full-image sentinel, mixed crop, partial card, ambiguous candidate, model-only rectangle, or full-image OCR field may create or mutate a Coupon.

## Target flow

```text
durable session
-> global bounded OCR
-> FAST proposal ensemble and pixel measurement
-> clean owner?
   -> yes: crop OCR and validate
   -> no: one REFINED original-resolution local-window pixel pass
          -> clean owner?
             -> yes: crop OCR and validate
             -> no, measured proposals exist: Gemma classifies fixed proposal IDs
             -> still unresolved: durable review
-> user may retry detection or submit an explicit crop
-> crop OCR -> mixed-bundle guard -> optional crop Gemma -> validation
-> explicit reviewed save, transactionally and idempotently
```

## 1. Durable control state (Room 20 -> 21)

Add to sessions:

- `homeDismissedAt: Long?`
- `layoutRevision: Int = 0`

Add to candidates:

- `layoutRevision: Int = 0`
- `parentCandidateId: String?`
- `supersededByCandidateId: String?`

Add typed `coupon_candidate_boundary_evidence` with deterministic ID, session/candidate IDs, source (`CONTOUR`, `VISUAL_SURFACE`, `USER_CROP`), normalized and pixel bounds, confidence, status, reason and timestamps.

Export schema 21 and test 20->21 plus existing 17/18/19 migration chains.

## 2. Idempotent retry and dismissal

- Retry is a compare-and-set on the expected active revision. It increments once, clears dismissal, sets `AWAITING_LAYOUT`, and enqueues revision-scoped layout work.
- Candidate and work identities include the revision. Stale workers and deadlines no-op.
- Old revisions remain auditable but cannot save or appear as active results.
- Dismiss sets `homeDismissedAt` once for terminal/review sessions. It hides presentation only and never deletes extraction state.

## 3. One refined measured retry

Keep the current FAST pass. When it produces no complete, boundary-validated, non-ambiguous CARD/MODAL:

1. Run exactly one REFINED pass.
2. Reuse individual detector and OCR-bundle seeds before consolidation.
3. Clamp each search window between peers/exclusion zones.
4. Measure the local window at original resolution with the existing pixel boundary detector.
5. Map measured edges back to source coordinates.
6. Fuse FAST and REFINED results and repeat single-bundle composition.

OCR remains a seed only. Refined owners must retain pixel `VISUAL_SURFACE` or contour boundary provenance. Broad mixed parents remain diagnostic/exclusion regions.

If refined measured proposals remain unresolved, Gemma may classify their fixed IDs. The strict parser continues rejecting coordinates and exact fields. If no eligible measured proposal exists, go directly to durable review.

## 4. Durable Home presentation

Observe visible candidate sessions with active/review/failure states and `homeDismissedAt IS NULL`. Show a small Home card containing the durable source thumbnail and typed state:

- Extracting coupon
- Finding coupon region
- Needs crop selection
- Needs review
- Extraction failed

Allowed actions are state-specific: Open, Retry detection, Crop manually, Dismiss. Compose delegates to use cases and never writes DAOs directly. Selecting Open reopens the exact `CandidateSession`.

The processing screen uses one clear `Continue in background` action. Do not show duplicate Back and Home actions with identical results. Failure/review instead exposes Retry, Crop and Dismiss.

## 5. User crop recovery

Add one focused crop route and screen over the persisted original image with a single adjustable rectangle.

`SubmitUserCropUseCase` must:

1. Re-read the active session revision and reject stale/completed work.
2. Clamp and canonicalize bounds; reject degenerate and full-source selections.
3. Persist a deterministic crop artifact from the original.
4. Transactionally insert or return an idempotent child candidate linked to its parent/revision.
5. Persist accepted typed `USER_CROP` boundary evidence.
6. Supersede the previous active user child without deleting history.
7. Enqueue the existing candidate verification worker.

The worker reruns crop OCR, bounded-span persistence, mixed-section validation, same-bundle field ownership, optional crop-only Gemma, and bundle validation. It never reuses parent/global exact fields.

A user crop is never auto-saved. It must pass structural gates and be saved explicitly through the existing reviewed-save transaction.

## 6. Save hardening

Use one pure review-save eligibility policy shared by presentation and `ResolveCandidateReviewUseCase`. Require:

- active session revision;
- CARD/MODAL and COMPLETE;
- durable crop;
- boundary validated and non-ambiguous;
- accepted typed boundary evidence;
- no mixed/repeated sections;
- crop OCR/evidence;
- valid user final store and offer;
- explicit supported code/expiry or explicit review states;
- existing idempotency/selectedCoupon guard.

Remove generic FAILED candidates from save eligibility. Never synthesize `Unknown Store` or `Coupon offer` for a review save.

## 7. Status semantics

Expected topology uncertainty becomes `REVIEW_REQUIRED`, not `FAILED`. Reserve `FAILED` for source, database or crop I/O corruption. Layout review must stay reachable from Home and the session screen across process death.

## 8. KISS implementation order

1. Freeze and accept the current bundle/mixed-crop safety baseline.
2. Add migration 21, revision filtering, retry CAS and dismissal.
3. Add FAST -> one REFINED local-window pixel measurement.
4. Persist typed automatic boundary evidence and correct review states.
5. Add Home session cards and simplify processing actions.
6. Add deterministic user-crop child recovery.
7. Harden explicit review save eligibility.
8. Run intake equivalence, full checks and physical-device corpus.

Do not add another coordinator, repository writer, dashboard/inbox, external crop framework, brand rules, Gemma coordinate schema, or auto-save rollout changes.

## 9. Tests and acceptance

Required tests include:

- FAST clean -> zero REFINED and zero layout Gemma calls.
- FAST unresolved -> exactly one REFINED pass.
- Refined clean -> layout Gemma skipped.
- Refined unresolved measured IDs -> fixed-ID Gemma at most once.
- Empty/mixed-only -> no Gemma and durable review.
- OCR/Gemma never become boundary provenance.
- Retry double tap increments/enqueues once; stale revision workers no-op.
- Dismiss/retry/reopen survive restart.
- Identical user bounds produce one child/evidence/artifact; changed bounds supersede once.
- Mixed user crop skips field Gemma and cannot save.
- User crop never auto-saves; explicit valid save writes once and is idempotent.
- Home lists active/review/failed candidate sessions, excluding legacy/completed/dismissed.
- All authoritative intake sources reopen the same session ID.
- Background code/expiry, partial neighbors and card reordering cannot alter selected fields.

Device acceptance on the Moto G82 must use the real UI and all relevant files under `Coupons /`. Capture APK/installed hash, Gemma health, effective rollout mode, session/revision IDs, FAST/REFINED proposals, fixed-ID Gemma calls, typed boundary evidence, crop OCR/evidence, UI states and Coupon counts.

Hard gates: zero full-image/mixed/partial saves, zero cross-card code/expiry, zero duplicate children/commits, no indefinite spinner, durable unresolved visibility, all Java 17 unit/migration tests, debug APK and Android-test assembly, invariant checker, `git diff --check`, smoke harness and device corpus. Auto-save flags remain closed.

## 10. Home lifecycle buckets

Home separates durable candidate sessions from committed coupons with exactly
three buckets: `IN_QUEUE`, `ACTIVE`, and `EXPIRED`. A pure time-parameterized
policy assigns `USED` coupons to history first; otherwise an expiry at or before
now is history and a null/future expiry is Active. Lifecycle partitioning occurs
before search and refinements. Home exposes only Expiring Soon as an Active
status refinement, while existing filter models remain compatible elsewhere.

Active coupons support Mark used and Delete. Used history coupons support
Restore and Delete; restoring status does not override an elapsed expiry date.
Queue Open/Retry/Crop/Dismiss remains session state and never deletes a Coupon.

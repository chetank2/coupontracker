# Candidate-First, Ownership-Gated Coupon Extraction

## Goal

Replace early image-to-`Coupon` collapse with a durable, candidate-first flow:

```text
source image
→ processing session
→ global OCR evidence
→ independent region proposals
→ fused scene graph
→ persisted candidates
→ crop/boundary validation
→ crop-scoped field evidence
→ bundle validation
→ transactional commit or internal safe failure
```

VLM owns visual structure, foreground state, and ownership. OCR owns exact
visible text. Validators and repository authority gates decide whether any
field may be persisted.

## Locked decisions

- Auto-save every complete candidate that passes strict ownership and bundle
  gates.
- Resolve uncertain layouts asynchronously; upload must not wait for Gemma.
- Roll out through `OFF`, `SHADOW`, `AUTHORITATIVE_SINGLE`, and
  `AUTHORITATIVE_MULTI`. `AUTHORITATIVE_REVIEW_ONLY` is legacy compatibility
  state and must not own a production intake.
- Keep uncertain, partial, failed, and rejected candidates as internal
  diagnostic/exclusion state. They are never user-facing tasks or screens.
- Do not alter or backfill legacy review coupons.
- Do not introduce merchant- or coupon-specific routing.
- A full-image sentinel is never ownership-eligible.

## Durable contracts

`CouponProcessingCoordinator.start()` accepts a source URI/type/mode, creates a
session before extraction, schedules work, and immediately returns the session
identity. `observe()` exposes Room-backed session and candidate state.

Session lifecycle:

```text
ACCEPTED → PROPOSING → AWAITING_LAYOUT → EXTRACTING
         → COMPLETED
         → FAILED
```

Candidate lifecycle:

```text
PROPOSED → BOUNDARY_VALIDATED → READY → SELECTED → EXTRACTING
         → VALIDATED → AUTO_SAVED
         → PARTIAL_ONLY | REJECTED | FAILED
```

Room schema 20 adds typed source identity, timestamp provenance, rollout/stage
state, typed candidate geometry/ownership/crop/idempotency state, and
`coupon_candidate_field_evidence`. Diagnostic JSON is never control state.

## Pipeline

1. Persist the original source, read dimensions/orientation, compute SHA-256,
   and classify timestamp reliability.
2. Run full-image OCR once for bounded global evidence and proposal hints only.
   Global OCR cannot populate final candidate fields.
3. Run contour/two-stage, OCR-anchor, visual-surface, modal, list/grid, and
   optional VLM proposal sources independently. Never short-circuit at the
   first non-empty proposal.
4. Fuse proposals by IoU/containment, OCR membership, surface agreement,
   repetition, foreground dimming, and partial-edge continuity.
5. Persist every visible surface. Partial cards remain exclusion zones and are
   never auto-saved. Ambiguous overlaps and full-image-only results trigger
   bounded internal layout resolution and then fail safely without a Coupon.
6. Crop selected candidates from the original-resolution source. Validate
   unpadded bounds first; clamp padding so it cannot enter another candidate.
   Persist the crop artifact and map crop OCR spans to source coordinates.
7. Extract fields only from that crop. Every proposal references candidate ID
   and evidence. Exact code/date/amount/store/offer text requires crop OCR.
   VLM cannot inject unsupported exact text.
8. Validate the complete bundle. Require complete CARD/MODAL geometry,
   positive non-ambiguous ownership, spatial consistency, crop-supported
   store/offer, trusted code and expiry states, adequate relative-expiry
   timestamp provenance, and no repository downgrade.
9. Commit through `CommitProcessingCandidateUseCase` in one Room transaction,
   using `sourceContentHash + candidateId + pipelineVersion` as the idempotency
   boundary. Link the saved coupon and update session counts atomically.
10. `LayoutResolutionWorker` may resolve topology but never writes Coupon rows.
    `CandidateVerificationWorker` reads only the persisted crop and cannot use
    full-image OCR to mutate Coupon fields.

## Compatibility and rollout

- `OFF`: legacy path only.
- `SHADOW`: candidate processing records comparisons and performs zero Coupon
  writes or duplicate notifications.
- `AUTHORITATIVE_SINGLE`: one isolated trusted candidate may auto-save.
- `AUTHORITATIVE_MULTI`: all trusted complete peers may auto-save.

New candidate-first sessions never create a `MULTI_COUPON_IMPORT_REVIEW`
Coupon. Rollback changes the flag to `OFF`; the additive schema remains.

## Product boundary

Sessions, candidates, confidence dimensions, rejection reasons, partial
regions, and layout retries are internal pipeline state. The product flow is
upload/capture, the existing processing indicator, and saved coupons appearing
in the wallet. No processing-session inbox, candidate review screen, or manual
candidate selection is part of the production app.

## Required evidence

Unit and integration coverage must prove state transitions, proposal fusion,
partial exclusion, modal ranking, crop padding, typed provenance, timestamp
confidence, auto-save eligibility, idempotency, shadow zero-writes, process
restart recovery, and worker retry safety.

Regression and metamorphic tests must prove:

- cross-card code and expiry association remain zero;
- background changes do not affect foreground fields;
- partial neighbors never supply fields;
- full-image input never commits exact fields for multi-card sources;
- detector/Gemma failures retry internally and then fail without a write;
- duplicate work never duplicates a Coupon;
- every committed field has candidate-scoped provenance.

Before authoritative multi-save, run focused tests, full
`:app:testDebugUnitTest`, `:app:assembleDebug`, `git diff --check`, the Android
extraction smoke harness, and device log verification for crop selection,
ownership proof, candidate commit, and absence of full-image mutation.

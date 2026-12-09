# VLM/OCR Contract

This contract is the authority boundary for coupon extraction.

```text
Gemma/VLM owns visual structure and state.
OCR owns exact visible text.
Merge/save policy owns trust and overwrite authority.
```

Capture timestamp is immutable intake evidence for an extraction run. Every
deterministic, progressive, crop, and validation pass must receive the same
reference time. A bitmap object identity is not a source URI; when no durable
URI exists, metadata lookup is skipped rather than silently changing to import
time or the current clock.

OCR fallback is capability-gated. A fallback predicate may request a secondary
engine, but a secondary engine known to be unavailable is not invoked again for
each source or crop. The primary OCR result remains usable, and engine
unavailability is reported once for the coordinator lifecycle.

## Pipeline

```text
durable source/session
-> global OCR proposal evidence (non-authoritative)
-> measured contour/visual-surface/OCR layout proposals
-> optional Gemma adjudication of known proposal IDs
-> at most one rough-seed Gemma recovery when the proposal topology is unresolved
-> deterministic original-resolution surface refinement
-> fused persisted candidates
-> boundary validation and owned crop artifact
-> crop OCR exact text with candidate field evidence
-> optional Gemma crop field-state verification
-> bundle validation and transactional commit
-> trusted coupon(s) or internal safe failure
```

Full-screen OCR may create proposal hints and global evidence. It cannot write
candidate field evidence, populate final fields, or authorize a commit.
`FULL_IMAGE_SENTINEL` is never ownership-eligible. `debugVisionEvidence` and
other diagnostic JSON cannot replace typed candidate/provenance state.

Candidate identity survives process death through
`CouponProcessingSession`/`CouponProcessingCandidate`. Exact-field evidence is
stored in `coupon_candidate_field_evidence`, and only
`CommitProcessingCandidateUseCase` may turn an eligible candidate into a
Coupon.

Crop analysis is side-effect free. The owned candidate-stage transaction
replaces the candidate's prior OCR spans plus extraction-owned `OCR` and
`VLM_VISUAL_STATE` evidence as one current bundle; it never deletes `USER`
evidence. A lost lease, retryable failure, or rolled-back settlement publishes
no partial bundle. Automatic commit compares exact Coupon values and typed
states to that current accepted bundle and its current span IDs; evidence
counts alone never authorize a write.

## Layout Adjudication Contract

Canonical source: `GemmaVisionPrompts.layoutAdjudication(...)`.

The primary authoritative path does not ask Gemma to generate bounds. Fast
geometry sources produce stable regions first. A disposable annotated image
labels those regions, and Gemma may classify only the supplied IDs.

Allowed output:

```json
{
  "proposals": [
    {
      "id": "R12AB34CD",
      "role": "COUPON",
      "completeness": "COMPLETE",
      "foreground": true,
      "modal": true,
      "confidence": 0.81
    }
  ]
}
```

Rules:

- Every supplied ID must appear exactly once; unknown, missing, or duplicate IDs
  reject the entire response.
- Bounds, coordinates, store, offer, code, expiry, `fields`, and extra schema
  keys are forbidden.
- Gemma may downgrade a region, mark it non-coupon, or corroborate a visual role.
  It cannot create, resize, merge, or split geometry.
- A model role is useful only when the same region already has a direct
  geometry-capable origin. Full-image sentinels and OCR-only bands are omitted.
- A partial measured region cannot be upgraded to complete by model output.

### Unresolved-layout recovery contract

When there is no usable measured proposal, only a full-image sentinel, mixed or
ambiguous topology, missing boundary closure, or peer geometry contradiction,
the pipeline may make one separate full-image Gemma request for rough normalized
search seeds. This is a recovery exception, not a second ownership authority.

- The response uses a dedicated strict parser and DTO; it cannot reuse the
  legacy layout-coordinate parser or crop preparer.
- Seeds are normalized hints in the actual inference-bitmap coordinate space.
  The recorded transform maps them to the source image.
- Seeds may flow only to deterministic original-resolution surface refinement.
  Raw seeds cannot create candidates, crops, ownership proof, evidence, or
  Coupon mutations.
- Only pixel-derived closed surfaces that pass single-bundle and peer-overlap
  validation can become candidates.
- Gemma confidence is diagnostic only.
- Proposal-ID classification and rough-seed recovery share one durable request
  reservation per session and layout revision. Recovery is not repeated per
  candidate.
- Failed or contaminated recovery routes to durable review or explicit user
  crop, with zero Coupon writes.

## Field-Label Prompt Contract

Canonical source: `GemmaVisionPrompts.FIELD_LABELS`.

Allowed compact output:

```json
{
  "ls": "MODAL_FOREGROUND",
  "sv": true,
  "dv": true,
  "cs": "NO_CODE_NEEDED",
  "cv": true,
  "es": "NOT_VISIBLE",
  "ev": false,
  "conf": 0.8
}
```

Rules:

- Field-label pass classifies visibility/state only.
- It must not invent final store, offer, code, or expiry text.
- `sv`, `dv`, `cv`, and `ev` are authoritative visibility booleans when
  present.
- `cs=NO_CODE_NEEDED` is valid only when a no-code message is visible.
- Exact code value must be OCR-supported inside the owned crop.
- Expiry attaches only when expiry text is inside the same owned crop.

## Rejected Gemma Output

Reject the candidate without a Coupon write when:

- layout adjudication returns bounds, unknown/missing/duplicate IDs, extra
  keys, malformed states, or low confidence;
- a proposed role has no measured geometry-capable source;
- layout includes final coupon fields;
- field labels include placeholders such as `store`, `offer`, `code`, or
  `expiry` as PRESENT text;
- `cv=false` but a code value is proposed;
- `ev=false` but expiry is proposed;
- response confidence is unusable;
- multiple foreground groups compete without a single ownership proof.

## Save Trust Rules

- `UNKNOWN`: no usable evidence.
- `OCR_GUESS`: OCR text exists, ownership/trust not proven.
- `OCR_VERIFIED`: exact OCR evidence inside a proven owned crop.
- `VISION_STATE_VERIFIED`: Gemma verified an absence/state such as
  `NO_CODE_NEEDED` or `NOT_VISIBLE`.
- `VISION_VALUE_VERIFIED`: vision-supported value, still requiring OCR exact
  support for code.
- `USER_CONFIRMED`: legacy/manual-entry evidence only; candidate-first image
  intake does not depend on a separate candidate inbox. Review-only intake
  returns to the existing Coupon Form, which reads candidate-scoped evidence
  and commits only after explicit user confirmation.

Weak OCR cannot overwrite verified or user-confirmed values. Vision failures
must preserve useful existing Coupon fields in legacy verification, while new
candidate-first intake records an internal failure and performs no write.

Candidate-first commits additionally require a complete CARD/MODAL, validated
boundary, non-ambiguous ownership above threshold, one spatially consistent
crop-owned field bundle, adequate timestamp provenance for relative expiry,
and an unused candidate idempotency key. Shadow mode performs no Coupon writes.

Completeness is geometric: all four coupon sides must be measured inside the
content viewport. OCR role uncertainty cannot demote a complete measured
enclosure into a fragment or partial candidate. Coupon-role support remains a
separate fact and cannot turn a clipped surface into COMPLETE.
For repeated grids, one exact direct `FULL_SURFACE` visual measurement may be
corroborated by a composite structural proof: a consistent nonoverlapping peer
lattice plus candidate-local generic promotion and redemption-specific OCR.
The proof creates no geometry, fields, or additional boundary origin. `Buy`,
`Shop`, and `View` alone are not redemption cues. Pixel-derived content
viewport edges determine partial exclusions; device/app crop constants are
prohibited.
Contained detail panels are diagnostic and non-owning. Gemma receives only the
stable IDs of complete measured outer proposals and cannot return new bounds.

Inside one owned crop, parser and role-resolver results remain separate typed
OCR proposals until arbitration. Blank or unsupported output cannot overwrite
a supported proposal; incompatible supported values make the candidate
review-required. Generic role exclusions prevent expiry/status/code labels,
actions, ratings, and app chrome from becoming OFFER text. Candidate review
renders each crop and its accepted fields independently; it never combines
fields from different candidates. Partial and nested surfaces are view-only
diagnostics and do not count as competing owners. For multiple complete outer
candidates, only an item with accepted crop-OCR STORE and OFFER evidence may
open the existing form; that selection reuses the same session/candidate IDs
and performs no OCR or Gemma rerun.
UI eligibility uses typed candidate columns only: region type, completeness,
boundary validation, ownership ambiguity, and status. Diagnostic ownership JSON
never authorizes form access or saving.

## Versioned Contract and Contradiction Invariants

- Authoritative layout adjudication reports compact, strict
  `layout-adjudication-v2` JSON with root keys `v,p` and ID-only classification
  rows `id,r,c,f,m,q`. A modal or
  foreground state without measured geometry creates no ownership region.
- Visual completeness cannot downgrade an interior complete measurement or
  upgrade a measured viewport partial. Geometry remains authoritative.
- The older `layout-v2` coordinate parser is compatibility/shadow diagnostic
  code only. Its regions cannot enter `CandidateLayoutProposalEngine` or
  authorize candidate ownership.
- The legacy pixel-bounds compatibility parser rejects non-positive or
  out-of-source geometry and any final coupon fields. It cannot turn a model's
  store, offer, code, or expiry text into structural authority.
- Crop field-state diagnostics report `field-state-v2` and stable contradiction
  reasons. Crop OCR exact code or expiry evidence wins as value evidence, but a
  conflicting VLM `NO_CODE_NEEDED` or `NOT_VISIBLE` state makes the whole bundle
  ineligible for commit.
- An exact value emitted by the VLM but unsupported by owned-crop OCR is never
  accepted silently. It is excluded from mutation and recorded as a
  contradiction so verification cannot be marked clean.

## Candidate Crop Visual-State Adapter

`CandidateVerificationWorker` invokes `CandidateCropVisualStateVerifier` only
while the persisted crop bitmap is open and only when visual state supplies a
missing proof. The adapter has no source-image URI and cannot fall back to
full-image pixels or OCR. A validated, non-ambiguous crop with independently
owned required exact fields and no unresolved visual role skips Gemma; expiry
is not a required field.

- Candidate VLM evidence uses source `VLM_VISUAL_STATE` and contract
  `candidate-crop-field-state-v2`.
- Typed rows persist layout state, required-field visibility, code state, and
  diagnostic expiry visibility. Their `proposedValue` is always null; VLM text
  never becomes an exact candidate value.
- For ambiguous field roles, Gemma may return only supplied immutable
  candidate-local OCR span IDs. Unknown, cross-candidate, or multiply assigned
  IDs are rejected. Exact values are projected from the persisted spans, and
  accepted evidence retains the selected IDs, including alternate-pass IDs.
  IDs are content-addressed from normalized OCR text plus crop-relative bounds,
  namespaced by candidate and pass kind, with deterministic collision suffixes.
  Identical retries reuse IDs; OCR drift creates new immutable rows. The exact
  current rows are persisted before Gemma sees them and are never overwritten.
- OCR remains authoritative for an exact code or expiry. `NO_CODE_NEEDED` and
  code `NOT_VISIBLE` require a compatible VLM visual state on the same crop.
  Missing expiry is allowed and remains `UNKNOWN`; VLM expiry absence is
  diagnostic and cannot authorize mutation.
- Redeem-code persistence preserves the owned OCR token's character identity
  and case. Case folding is permitted only through a separate comparison key
  used for validation or deduplication; it must never replace the saved or
  displayed value. Ambiguous OCR characters such as `1`/`I` are not repaired
  without stronger candidate-scoped evidence.
- Absolute crop-OCR expiry is accepted without capture-time evidence. Relative
  days use the session's immutable intake timestamp evidence only when its
  source is `EXIF_HIGH` or `MEDIASTORE_MEDIUM` and confidence is sufficient.
  Weak relative-day metadata routes to review. Relative hours are not converted.
  `EXIF_HIGH` is reserved for EXIF original/digitized capture tags; generic
  EXIF modification time is low-confidence and PNG/no-EXIF imports fall back
  to the persisted session intake time as `IMPORT_TIME_LOW`. Worker retries
  preserve the first persisted timestamp, source, and confidence.
- When visual state is required, disabled, missing, timed-out, failed,
  low-confidence, incomplete, or malformed VLM results persist rejected
  visual-state evidence and fail the candidate without a Coupon write after
  bounded retry policy is exhausted.
- OCR/VLM contradictions use the stable field-state reasons and make bundle
  validation ineligible. Release gates remain independent of model success and
  open only after their screenshot acceptance suites pass.
- A first visual `PRESENT` expiry without owned OCR always completes one bounded
  recovery decision. Blank, empty, failed, or still-unsupported alternate OCR
  ends in typed review; it can never fall back to the first verified result.

## Bounded Layout Adjudication

Real-device corpus runs showed that open-ended Gemma coordinate generation was
both slow and geometrically unreliable. Completed calls often emitted duplicate
near-full-screen boxes. Parser compatibility could explain those responses but
could not turn them into coupon boundaries.

- Gemma receives a disposable annotated image and at most 12 measured proposal
  IDs. IDs are deterministic short labels (`R1` through `R12`) so they remain
  legible after runtime image downscaling. Global OCR is not appended.
- The response contains ID classifications only, preventing model-produced
  coordinates from acquiring authority.
- Gemma runs at most once for an unresolved layout stage, and only when at least
  one non-sentinel measured surface exists. With no measured surface, the
  session routes directly to safe recovery.
- The vision context budget is 1536 tokens. Runtime stage logs include the
  configured budget and whether a complete top-level JSON object was present.
- Incomplete, malformed, extra-field, or low-confidence output is rejected.
  The parser never repairs a response, changes a boundary, or upgrades a
  partial surface.
- `COUPON` means an enclosing whole coupon surface or complete single-coupon
  detail bundle. A nested text band, code/expiry row, image, or button is
  `NON_COUPON`; coupon-related text inside a control does not grant ownership.
- The legacy coordinate prompt/parser remains available only for comparison
  during rollout and is statically forbidden from authoritative routing.

## Durable Worker Execution

WorkManager unique names reduce duplicate delivery but are not the persistence
boundary. Candidate pipeline stages atomically claim their existing typed Room
state before source, layout, or crop extraction work begins.

- Session stages use `status`, `lastCompletedStage`, and `updatedAt` as a
  bounded lease; candidate extraction uses the equivalent candidate status and
  timestamp. No execution-only table or schema migration is required.
- A live claim makes a concurrent delivery retry without doing OCR, Gemma, or
  commit work. Normal transient failures release the candidate claim before
  retry.
- Candidate field verification lanes prepend one durable, session/revision
  `GEMMA_FIELD_PREFLIGHT` lease. Its first acquired delivery is the only sibling
  allowed to call `prepareSessionInference()`. That dedicated call coalesces the
  existing prepare and 32x32 health probe for the current process, then applies
  the passive gate; it persists typed allowed, blocked, or safe-failure outcome
  and then releases the chain.
  `NOT_TESTED`, failed, incompatible, missing, and disabled states remain
  passive typed denials and perform no gateway preparation.
  Candidate crop workers continue to use passive `gate()` and cannot recover.
- A claim becomes recoverable after ten minutes if a process dies. This exceeds
  the bounded model request plus normal runtime-lock wait. Terminal
  session/candidate state remains a no-op, and transactional commit idempotency
  remains the final write guard.
- Layout restart also promotes persisted `READY` candidates with durable crops
  to `SELECTED` before re-enqueueing verification, covering process death
  between candidate insertion and selection.
- Gemma engine admission serializes prepare and inference before artifact,
  endpoint, failure-owner, deadline, or cleanup state is acquired. A queued
  cancellation has no authority over the admitted request. Queue wait and
  native response elapsed are logged independently without changing timeouts.
- Candidate preparation/queue and inference use separate deadlines. Admission
  renews the owned lease and replaces the queue deadline with a bounded
  inference deadline, so queued time cannot cancel an admitted request.
- Recovery endpoint reset and engine prepare form one admitted request; reset
  cannot overtake or terminate the active inference. Explicit health
  invalidation remains an intentional immediate administrative shutdown.
- A verification-sequence watchdog cannot revoke a live current candidate
  attempt. It returns `DEFERRED_ACTIVE_ATTEMPT` with zero Room mutations and
  leaves settlement to the candidate-attempt watchdog; stale and empty
  sequence generations are also typed no-ops.
- User review may explicitly confirm a blank code as `NO_CODE_NEEDED` or
  `NOT_VISIBLE` only through the typed reviewed-candidate save command. Missing
  expiry is already eligible and remains `UNKNOWN`; review does not create
  expiry absence evidence. Ordinary add/edit blanks remain `UNKNOWN`.

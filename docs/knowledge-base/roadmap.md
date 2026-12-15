# Knowledge Base Roadmap

This roadmap tracks what the knowledge base still lacks compared with the
architecture, product, extraction, and testing plans developed during the
CouponTracker refactor.

Use this as the backlog for improving project knowledge. It is not an app
feature roadmap.

## Current Gaps

For codebase migration order and package-level refactor gates, use
[Refactor Roadmap](refactor-roadmap.md).

For the active modularity score and the remaining 90+ gates, use
[Modularity Scorecard](modularity-scorecard.md).

### 1. End-To-End Function Map

Implemented starter map: [Extraction Function Map](extraction-function-map.md).

Remaining work is to keep the map current as feature flags and legacy routes
are removed.

Needed:

```text
scan/import entrypoint
-> crop/layout routing
-> OCR extraction
-> VLM layout/field-label path
-> validation/scoring
-> save/merge
-> post-save verification worker
-> UI rendering
```

The map should name the main classes/functions and distinguish active lanes:

- URI upload flow,
- camera/captured bitmap flow,
- multi-coupon preview flow,
- OCR-first fallback,
- Verify button / WorkManager flow,
- repository save/merge boundary.

### 2. Source-Of-Truth Package Map

The docs now clarify current vs target package shape, but the package map is
still narrative. It should become a table.

Needed columns:

```text
Concern | Current package/files | Target package | Move status | Risks | Tests
```

Include:

- `data/local`, `data/model`,
- `worker`, `work`,
- `llm`, `ml`, `model`, `runtime`, `verification`,
- `ocr`,
- `extraction/model`,
- `ui/viewmodel`, `ui/screen`, `ui/fragment`,
- `di`, `util`.

### 3. VLM/OCR Contract Spec

Implemented starter spec: [VLM/OCR Contract](vlm-ocr-contract.md).

Remaining work is to add more real invalid/valid Gemma examples from device
fixtures as they are captured.

Needed:

- layout JSON schema,
- field-label JSON schema,
- accepted field states,
- rejected states,
- examples of valid/invalid Gemma output,
- merge rules,
- review rules,
- what full screenshot VLM may do,
- what crop VLM may do,
- what VLM must never do.

Important invariant:

```text
Layout pass may select a crop.
Field-label pass may classify visible text.
Neither pass may invent exact coupon codes.
```

### 4. Evidence-First Field Trust Roadmap

The first field-trust slice is implemented, but the knowledge base should make
the remaining evidence-first architecture explicit so future fixes do not drift
back into "pick one OCR string and hope Gemma repairs it."

Already implemented and worth documenting as current behavior:

- `fieldTrustJson` persists field-level trust through Room migration `16 -> 17`.
- `FieldTrustSnapshot` tracks `UNKNOWN`, `OCR_GUESS`, `OCR_VERIFIED`,
  `VISION_STATE_VERIFIED`, `VISION_VALUE_VERIFIED`, and `USER_CONFIRMED`.
- OCR-origin fields initialize as guesses instead of verified truth.
- Repository merge preserves stronger trust so user-confirmed or verified fields
  are not downgraded by later weak OCR.
- Accepted vision merges can upgrade trust; review-required vision merges do
  not.
- UI reads trust so guessed stores/codes are surfaced as review states instead
  of clean truth.
- Gemma field-label attempts now preserve terminal evidence for start, timeout,
  cancellation, model failure, raw response, crop OCR, and crop source.
- `extraction/ownership` now defines the first reusable coupon-ownership layer:
  ownership groups, owned OCR spans, ownership results, group types, ownership
  signals, scores, confidence, ambiguity, and diagnostics.
- `CouponOwnershipResolver` can assign boxed OCR spans to layout card regions,
  giving the repo a concrete path from layout groups to group-owned OCR.
- `CouponOwnershipGrouper` can prove no-code ownership groups from OCR geometry
  as one ownership signal; it is not the final field-extraction architecture.
- `OwnedCouponFieldExtractor` can turn a trusted ownership group into
  group-scoped `VisionFieldExtraction` for the verification worker.
- `VisionFieldLabelReader` skips Gemma field labeling when proven owned OCR
  already supplies the active store, offer, no-code state, and action group.
- `VisionRuntimePolicy` centralizes Gemma layout/field-label budgets, and the
  reusable VLM layout detector now uses the same Gemma layout profile as the
  worker path.
- `OcrTargetedFallbackBoundaryPolicy` owns OCR-targeted fallback ambiguity,
  single-card boundary proof, no-code ownership proof, and fallback debug
  evidence, so workers no longer own that extraction trust policy.
- `DeterministicVerificationCleanupUseCase` owns deterministic OCR cleanup for
  post-save verification, keeping `VerifyCouponWorker` focused on WorkManager
  orchestration, model checks, crop preparation, field-label reading, and
  repository writes.
- `OcrFirstCouponExtractor` now tries owned OCR no-code group extraction before
  broad multi-coupon rejection, so proven foreground groups can be captured from
  OCR-fast without waiting for worker verification.
- `CouponVerificationScheduler` centralizes Gemma verification WorkManager
  queueing, tags, constraints, backoff, automatic duplicate suppression, and
  user-requested replacement semantics.
- `CouponVerificationScheduler.observeCouponVerificationState` exposes typed
  queue truth (`IDLE`, `QUEUED`, `RUNNING`, `BLOCKED`, `SUCCEEDED`, `FAILED`,
  `CANCELLED`) from WorkManager coupon tags for future UI/viewmodel wiring.
- `VisionMergeDecision` separates vision field-decision construction from
  `VisionEvidenceMergePolicy`, leaving the merge policy as the final coupon
  evidence/copy boundary.
- `VisionMergeDecision` is internally split into focused helper decisions for
  OCR fallback safety, store/description, code, expiry, layout/review, run path,
  extraction source, and trust JSON.
- `CouponInputManager.processCouponFromBitmap` delegates multi-coupon screenshot
  routing to a focused helper, reducing the bitmap-import hotspot without
  changing barcode or OCR-first behavior.
- `CouponOwnershipResult` carries ranked `CouponFieldCandidate` metadata for
  store, code, expiry, and description, including source group id, OCR support
  spans, support count, ambiguity, rejection reason, and exact-code evidence.
- `OwnershipProof` is now the shared proof carrier for visual/ownership
  recovery signals. `VisualOwnershipDetector` produces detector-backed modal
  ownership proof from foreground surface geometry plus contained OCR spans, so
  the verification worker no longer owns this visual proof logic directly.
- Gemma layout geometry recovery now uses tolerant parsed `VisionLayoutIntent`
  instead of raw `"MODAL"`/`"FOREGROUND"` string checks before visual ownership
  recovery is attempted.
- Detail UI observes `CouponVerificationScheduler.observeCouponVerificationState`
  so queued/running/blocked verification state can come from WorkManager tags,
  not only persisted cleanup status freshness.

Remaining roadmap items:

- Extend the current ownership-candidate contract to more entry points beyond
  OCR-first capture and verification fallback. The primary single-scan OCR path
  now consumes owned candidates for no-code, exact code, and expiry, but batch
  and some detected-crop paths still need the same candidate metadata.
- Extend `OwnershipProof` beyond Gemma layout recovery into pre-save capture,
  multi-coupon routing, and detected-crop builders. The proof object exists, but
  not every save boundary consumes it yet.
- Broaden visual ownership detectors beyond bright foreground surfaces over
  dimmed backgrounds. Dark modals, colored cards, transparent sheets, and
  non-rectangular offers still need detector variants that emit the same proof
  contract.
- Preserve ranked candidates beyond debug evidence into review UI. Candidates
  are now represented and saved in `debugVisionEvidence`, but reviewers still
  do not get a structured field-by-field candidate picker.
- Add a save/merge policy table for weak OCR, verified OCR, vision state,
  vision value, and user confirmation, including which states may overwrite
  which existing fields.
- Add UI copy/resource rules for guessed, verified, user-confirmed, and
  review-only fields on home cards, detail cards, copy actions, and manual edit
  saves. Home/detail already consume trust/queue state, but copy-action language
  and field-specific review copy still need hardening.
- Add more real-device regression fixtures. Current unit coverage includes weak
  OCR save gating, user-edited trust preservation, review-only fallback crops,
  exact-code/expiry ownership, and cancelled/hung Gemma workers; live screenshot
  replay for Airtel/IKEA/Lenskart remains the proof gap.

### 5. Failure Playbook By Coupon Type

The dynamic memory contains recent failures, but there is no structured
playbook grouped by coupon shape.

Needed groups:

- foreground modal over background cards,
- no-code benefit modal,
- no-expiry visible coupon,
- multi-card wallet screen,
- single card with expiry badge above offer,
- offer with legal boilerplate,
- OCR rupee glyph artifact,
- visible code without explicit "code:" label,
- stale saved coupon after worker failure.

Each entry should include:

```text
Symptom
Likely cause
Files to inspect
Fix pattern
Regression test location
Device/logcat/DB check
```

### 6. UI State Matrix

Implemented starter matrix: [UI State Matrix](ui-state-matrix.md).

Multi-coupon preview now surfaces structured ownership/candidate evidence from
the UI evidence model. Remaining work is to wire direct candidate-accept actions
into manual field edits and expand screenshot tests for the mapped states.

Needed matrix:

```text
codeState + redeemCode -> home card display -> detail display -> copy button
expiryState + expiryDate -> display text -> review badge
cleanupStatus + needsAttention -> verify button state -> status message
layoutState -> review severity
```

Include expected behavior for:

- `NO_CODE_NEEDED`,
- `NOT_VISIBLE`,
- `UNKNOWN`,
- `LOW_CONFIDENCE`,
- `FAILED`,
- `PENDING`,
- `RUNNING`,
- `CLEANED`.
- `OCR_GUESS`,
- `OCR_VERIFIED`,
- `VISION_STATE_VERIFIED`,
- `VISION_VALUE_VERIFIED`,
- `USER_CONFIRMED`.

### 7. Testing Matrix

The docs list test classes, but they need a concrete matrix that maps risk to
tests.

Needed:

```text
Risk | Required unit test | Optional worker/device test | Screenshot corpus case
```

Must cover:

- MakeMyTrip foreground code + background no-code,
- BigBasket previous-card expiry vs current-card expiry,
- IDFC no-code modal,
- Apple/AGEasy legal boilerplate,
- Leaf low-confidence parse/review,
- cropped vision verification with blank crop OCR must route to review and must
  not use full-screen OCR as field proof,
- rupee artifact repair without corrupting 7999*,
- malformed/unterminated Gemma JSON,
- Verify button duplicate tap behavior.
- weak OCR store candidate remains review-only until verified or user-confirmed,
- edited coupon fields become `USER_CONFIRMED`,
- external Gemma worker cancellation is rethrown, not saved as normal failure.

### 8. Device Debugging Runbook

Device checks are spread across conversation history. The repo needs a runbook.

Needed commands:

- install latest debug APK,
- verify package version/time,
- pull latest coupon images,
- pull Room DB/WAL/SHM,
- inspect latest coupon rows,
- inspect logcat tags,
- verify Gemma ran,
- distinguish OCR capture from Gemma verification.
- confirm cropped verification proof came from crop OCR/debug evidence, not
  full-screen OCR, and force review when crop OCR is blank.
- inspect `fieldTrustJson`, `debugVisionEvidence`, crop source, and terminal
  Gemma field-label stage for the latest coupon row.

Include the package name:

```text
com.example.coupontracker
```

### 9. Review Checklist

The knowledge base should include a review checklist for future patches.

Needed checks:

- Does capture remain OCR-first?
- Does final field extraction use crop when available?
- Can no-code override a supported code?
- Can VLM code be saved without OCR evidence?
- Can cropped vision verification use full-screen OCR as proof? It must not.
- Does blank crop OCR route to review?
- Can `PRESENT` expiry save without `expiryDate`?
- Can low-confidence layout save directly?
- Are Room migrations/schema files correct?
- Are UI states consistent with persisted field states?
- Are tests tied to the real failure?
- Does any extractor collapse ranked evidence to saved truth before trust
  policy can inspect it?
- Can weak OCR remain visible but non-actionable until verification or user
  confirmation?
- Does external coroutine cancellation rethrow instead of writing ordinary
  worker failure state?

### 10. Open Technical Debt

The docs mention code hygiene, but should track specific debt.

Current debt to document:

- merge logic is split between `VerifyCouponWorker` and reusable merge policies,
- regex/heuristic growth needs consolidation and tests,
- `worker` and `work` are still split,
- `ai/` package is target-only and not implemented,
- Room entity/domain split is not done,
- multiple scanner/capture lanes still need a unified source map,
- review UI should say which field is uncertain.
- extractors still need ranked candidate/evidence return types instead of only
  selected field values.
- legacy `{}` trust rows need a documented backfill or lazy initialization
  strategy.

## Roadmap

### Phase 1: Make Current Behavior Navigable

Goal: a new agent can trace the app without guessing.

Add:

- end-to-end function map,
- current package/source map table,
- device debugging runbook,
- UI state matrix.

Definition of done:

- Every major behavior points to files/classes.
- Current vs target package ownership is unambiguous.
- A connected-phone issue can be investigated from docs alone.

### Phase 2: Formalize Extraction Contracts

Goal: prevent architecture drift.

Add:

- VLM layout contract spec,
- VLM field-label contract spec,
- OCR exact-text contract,
- evidence-first field trust contract,
- candidate object schema for store/code/expiry/description extraction,
- merge/review rules,
- save/merge overwrite policy by trust level,
- examples of valid and invalid JSON.

Definition of done:

- Full-screen Gemma and crop Gemma responsibilities are separate.
- No-code/no-expiry behavior is explicitly specified.
- Exact code trust rules are impossible to miss.
- Cropped vision verification cannot borrow full-screen OCR proof; blank crop
  OCR remains reviewable.
- Weak OCR can create reviewable values but cannot become clean truth without
  stronger evidence or user confirmation.
- Ranked candidates and rejection reasons survive long enough to be reviewed,
  debugged, and tested.

### Phase 3: Build Failure And Testing Playbooks

Goal: every real bug becomes reproducible.

Add:

- coupon-type failure playbook,
- testing matrix,
- screenshot corpus index,
- regression-test naming conventions.

Definition of done:

- A failure report maps to the test file to update.
- Known failures have expected behavior and regression coverage.
- P1 crop-proof failures have both automated and device/debugging coverage.

### Phase 4: Add Product And Design Operating Rules

Goal: UI and product behavior stay consistent with extraction states.

Add:

- field-state UI matrix,
- review/verification UX rules,
- detail/home display rules,
- live verification queue-state display on detail and home wallet surfaces,
- copy-button behavior,
- status/error message rules.
- guessed/verified/user-confirmed field labels,
- manual edit trust promotion behavior,
- legacy empty-trust display/backfill behavior.

Definition of done:

- UI never hides uncertainty.
- UI never shows no-code when a supported code exists.
- Raw parser/model errors do not leak to users.
- OCR-guess codes are not directly copyable while the coupon remains failed or
  review-required.
- User-confirmed fields become actionable after save.
- Home/detail surfaces prefer live WorkManager verification state over stale
  persisted cleanup status when queued/running/blocked work exists.

### Phase 5: Track Refactor Debt And Migration Plans

Goal: future cleanup is deliberate instead of accidental.

Add:

- `worker`/`work` consolidation plan,
- `ai/` target migration plan,
- Room entity/domain split plan,
- merge-policy consolidation plan,
- regex heuristic retirement/consolidation plan.

Definition of done:

- Target package moves have prerequisites and tests.
- No one moves Room/model/worker code without a scoped migration plan.

## Maintenance Rules

Update static memory when a lesson becomes durable.

Update dynamic memory when a lesson is dated, branch-specific, or device
observed.

Update the failure playbook when:

- a device screenshot exposes a new failure,
- a logcat/DB check explains a bug,
- a regression test is added.

Update the source map when:

- a major function moves,
- a new extraction lane is added,
- Room/worker/model ownership changes.

Update testing docs when:

- a new required test class is introduced,
- a device command changes,
- a flaky or blocked check needs a known workaround.

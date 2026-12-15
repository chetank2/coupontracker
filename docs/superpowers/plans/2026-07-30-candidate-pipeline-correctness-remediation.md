# Candidate Pipeline Correctness Remediation Plan

> Superseded product/rollout details: the 2026-08-08 implementation removed all
> candidate review UI and disabled `AUTHORITATIVE_REVIEW_ONLY`. Use
> `2026-07-27-candidate-first-coupon-extraction.md` plus the current knowledge
> base for the active contract. This file remains historical design evidence.

## Purpose

This plan corrects the gaps found while reviewing the implementation of
`2026-07-27-candidate-first-coupon-extraction.md`.

The architecture remains:

```text
source image
→ durable session
→ global evidence
→ independent region proposals
→ owned candidates
→ validated crops
→ crop-scoped fields
→ bundle validation
→ transactional save or review
```

The current implementation has the right control-plane shape, but it must not
enable authoritative auto-save yet. Boundary agreement can currently be
inferred from duplicated labels derived from one fused detector result, crop
validation is incomplete, candidate identity is positional, crop visual-state
verification is missing, and the real screenshot harness does not execute the
candidate workers.

## Locked safety decisions

- Keep `OFF`, `SHADOW`, and `AUTHORITATIVE_REVIEW_ONLY` available.
- Downgrade configured `AUTHORITATIVE_SINGLE` and `AUTHORITATIVE_MULTI` to
  `AUTHORITATIVE_REVIEW_ONLY` until their release gates are explicitly enabled
  in code.
- Do not remove the repository authority and sanitation gates.
- Do not add merchant- or coupon-specific routing.
- Do not use full-image OCR to populate or authorize final candidate fields.
- Do not treat source labels as independent evidence unless they come from
  independently executed detector producers.
- Do not auto-save partial, occluded, unresolved, or full-image candidates.
- Preserve existing Coupon rows and legacy review rows.
- Implement this remediation as small, independently safe changes. Do not land
  it as one large behavioral commit.

## Required implementation order

```text
release interlock
→ genuine proposal provenance
→ scene graph and stable identity
→ boundary validation
→ crop-scoped visual states and exact fields
→ spatial bundle validation
→ transactional selection/commit hardening
→ shadow comparison
→ real screenshot and device proof
→ single auto-save
→ multi auto-save
```

## Slice 0: Add an authoritative auto-save interlock

### Goal

Make the current incomplete proof system incapable of writing an automatically
accepted Coupon even if a preference is manually changed to
`AUTHORITATIVE_SINGLE` or `AUTHORITATIVE_MULTI`.

### Changes

- Add a `CandidatePipelineReleaseGate` under `domain/processing`.
- Give it two independently controlled capabilities:
  `singleAutoSaveEnabled` and `multiAutoSaveEnabled`.
- In the mode provider or coordinator, calculate an effective mode:
  - configured `AUTHORITATIVE_SINGLE` becomes
    `AUTHORITATIVE_REVIEW_ONLY` while the single gate is false;
  - configured `AUTHORITATIVE_MULTI` becomes
    `AUTHORITATIVE_REVIEW_ONLY` while the multi gate is false.
- Persist both configured mode and effective mode as typed session state. If
  schema 20 has not shipped, add the effective mode to migration 19 → 20. If
  schema 20 has shipped anywhere, add an additive 20 → 21 migration instead.
- Log the downgrade reason without placing control state in `metadataJson`.
- Keep user-reviewed saves available.

### Primary files

- `domain/processing/CouponProcessingModels.kt`
- `domain/processing/CandidatePipelineModeProvider.kt`
- `data/processing/RoomCouponProcessingCoordinator.kt`
- `data/local/CouponProcessingSession.kt`
- `data/local/CouponDatabase.kt`

### Tests

- A configured single/multi mode is downgraded while the release gate is off.
- Review-only mode creates no automatic Coupon writes.
- User-reviewed commit still works.
- Shadow and off modes remain unchanged.
- Direct construction of a validation input cannot bypass the commit-time
  release gate.

### Exit condition

No automatic candidate commit is possible from the current implementation.

## Slice 1: Make proposal provenance genuinely independent

### Problem

`HybridCouponDetector.DetectionSource.FUSED` is currently expanded into two
identical proposals labelled contour and OCR. The fuser then counts the labels
as independent boundary agreement.

### Contract

Every `RegionProposal` must identify:

- producer ID, such as `contour-v1`, `ocr-anchor-v1`, `surface-v1`,
  `modal-v1`, `list-grid-v1`, or `gemma-layout-v1`;
- producer run ID;
- primitive evidence type;
- raw bounds before fusion;
- confidence;
- supporting OCR span IDs;
- boundary, foreground, dimming, and surface evidence flags.

Two proposals are independent only when:

- their producer IDs differ;
- neither was derived from the other;
- neither is a relabelled fused result;
- both provide positive boundary evidence.

### Changes

- Stop expanding a hybrid `FUSED` result into two proposals.
- Prefer exposing raw contour and OCR-anchor detections from
  `HybridCouponDetector`.
- Until raw outputs are available, represent the current result as one
  `HYBRID_FUSED` proposal that cannot by itself validate a boundary.
- Add independent visual-surface and modal-foreground proposal adapters only
  when they provide real evidence.
- Attach global OCR span IDs to proposals by geometric intersection and text
  anchor membership.
- Persist proposal evidence in a typed
  `coupon_candidate_region_evidence` table. Do not authorize ownership from
  `ownershipProofJson`.
- Make the fuser require distinct producer families, not distinct enum labels.

### Primary files

- `extraction/candidate/CandidateLayoutProposalEngine.kt`
- `extraction/candidate/CandidateGeometry.kt`
- `ml/HybridCouponDetector.kt`
- `data/local/CouponProcessingSession.kt`
- `data/local/CouponDatabase.kt`

### Tests

- One `HYBRID_FUSED` result never validates a boundary.
- Relabelling identical bounds does not create independent agreement.
- Two genuinely independent producers may validate a compatible boundary.
- Conflicting independent producers cause review.
- Full-image fallback never contributes ownership proof.
- OCR spans are associated only with intersecting proposals.
- Modal proof requires both a bounded foreground surface and positive z-order
  or dimming evidence.

### Exit condition

`boundaryValidated=true` can be traced to at least two persisted independent
producer records, or to a separately specified and tested modal-proof rule.

## Slice 2: Complete scene-graph fusion and stable candidate identity

### Goal

Represent all visible coupon surfaces consistently and make candidate identity
stable across retries and duplicate WorkManager executions.

### Changes

- Extend fusion with:
  - IoU and containment;
  - shared OCR membership;
  - border and visual-surface agreement;
  - row/column repetition;
  - modal foreground and background dimming;
  - viewport-edge partial continuity;
  - app chrome, status bar, CTA-only, and ad exclusion.
- Keep partial regions as exclusion zones even when they are not selected.
- Treat any unresolved overlap between complete candidates as ambiguous.
- Replace positional IDs such as `candidate-1` with a stable surface key based
  on:
  - quantized normalized geometry;
  - region type and completeness;
  - stable owned OCR-anchor hashes;
  - pipeline version.
- Sort candidates only for presentation; never use list order as identity.
- Use
  `sourceContentHash + stableCandidateKey + pipelineVersion` for idempotency.
- Detect stable-key collisions and route the affected candidates to review.

### Primary files

- `extraction/candidate/CandidateGeometry.kt`
- `extraction/candidate/CandidateLayoutProposalEngine.kt`
- `extraction/candidate/CandidateSelectionPolicy.kt`
- `worker/LayoutResolutionWorker.kt`
- `data/local/CouponProcessingSession.kt`

### Tests

- Detector output order does not change candidate IDs.
- WorkManager retry produces the same candidate IDs.
- Reordering visible cards changes surface geometry/identity but never maps one
  coupon to another prior commit.
- Partial top and bottom cards remain exclusion zones when they do not touch
  pixel zero exactly.
- Strongly overlapping complete candidates route to review.
- A modal outranks background candidates only with positive modal proof.
- Candidate-key collision routes to review and performs zero writes.

### Exit condition

Repeated processing of the same image produces the same candidate identity and
cannot return a Coupon linked to a different visible surface.

## Slice 3: Add a real boundary-validation stage

### Goal

Validate the unpadded candidate before creating or trusting its padded crop.

### New component

Add `CandidateBoundaryValidator` under `extraction/candidate`.

Input:

- session and candidate IDs;
- source dimensions;
- unpadded candidate bounds;
- all peer candidate/exclusion bounds;
- global bounded OCR spans;
- proposal provenance;
- source topology classification.

Output:

- `validated`;
- ownership confidence;
- ambiguity flag;
- repeated-section count;
- competing-cluster count;
- typed rejection reasons;
- accepted and rejected region-evidence IDs.

### Mandatory rejection rules

- Candidate is full-image or nearly full-image while another coupon surface or
  repeated coupon cluster exists.
- Crop contains more than one code or expiry cluster associated with different
  coupon sections.
- A selected field cluster is closer to another candidate.
- Crop intersects an unresolved complete candidate.
- Candidate and neighboring OCR memberships cannot be separated.
- Candidate boundary is supported only by a full-image fallback.
- Ownership confidence is below the configured threshold.
- Boundary padding would cross an exclusion zone.

### Changes

- Run the validator before `persistCrop`.
- Persist its typed result on the candidate and region-evidence rows.
- Populate `repeatedSectionCount`; do not leave it at the default.
- Apply padding only after unpadded validation.
- Revalidate the final padded crop and reject if padding introduced a competing
  cluster.
- Make `CandidateVerificationWorker` require the boundary-validation result,
  not merely `cropUri != sourceUri`.

### Primary files

- New `extraction/candidate/CandidateBoundaryValidator.kt`
- `worker/LayoutResolutionWorker.kt`
- `worker/CandidateVerificationWorker.kt`
- `extraction/candidate/CandidateGeometry.kt`
- `data/local/CouponProcessingSession.kt`

### Tests

- Near-full-image crop with multiple cards is rejected.
- Single isolated full-detail surface may be accepted only when no competing
  coupon section exists.
- Padding never crosses partial or complete candidate boundaries.
- Neighbor code and expiry clusters are excluded.
- Unresolved overlap routes to review.
- Repeated coupon sections populate a typed count and block auto-save.

### Exit condition

Every selected crop has a persisted, reproducible boundary decision that
explicitly considers all neighboring surfaces.

## Slice 4: Restore the intended VLM/OCR authority contract on the crop

### Goal

Use crop OCR for exact text and crop visual analysis for layout, role, and
grounded field states.

### Changes

- Introduce a mandatory `CandidateExtractionContext` containing:
  - session and candidate IDs;
  - stable candidate key;
  - boundary decision;
  - crop URI and source-relative bounds;
  - crop OCR spans;
  - source dimensions;
  - timestamp evidence.
- Reject authoritative extraction calls without this context.
- Run crop OCR once and persist all bounded spans.
- Run a crop-only visual-state pass for:
  - store/offer visual roles;
  - code label/state;
  - expiry label/state;
  - `NO_CODE_NEEDED`;
  - `NOT_VISIBLE`;
  - foreground/modal role.
- Exact store, offer, code, date, and amount values must be supported by crop
  OCR spans.
- VLM output may identify a visual role or absence state but may not inject an
  unsupported exact code or date.
- Never give the crop field extractor full-image OCR text.
- Treat model absence, timeout, cancellation, or malformed JSON as review when
  a required visual state cannot be proven.

### Primary files

- `worker/CandidateVerificationWorker.kt`
- `universal/UniversalExtractionService.kt`
- `universal/UniversalCandidatePassRunner.kt`
- `extraction/vision/VisionFieldModels.kt`
- `extraction/layout/VlmCouponLayoutDetector.kt`

### Tests

- Crop OCR supplies the exact code while VLM supplies only its visual role.
- Unsupported VLM exact codes are rejected.
- `NO_CODE_NEEDED` requires visible crop evidence.
- `NOT_VISIBLE` requires grounded crop visual evidence.
- Blank or failed crop OCR never falls back to full-image exact fields.
- Low-confidence relative expiry remains review-required.
- A changed background code does not change foreground crop fields.

### Exit condition

Every accepted exact field points to candidate crop OCR spans, and every
accepted absence state points to candidate-scoped visual evidence.

## Slice 5: Replace count-based checks with spatial bundle validation

### Goal

Prove that store, offer, code, and expiry evidence belong to one candidate
bundle rather than merely occurring once in the crop text.

### New component

Add `CandidateSpatialBundleValidator`.

It must:

- assign crop OCR spans to visual roles;
- calculate distances to labels, boundaries, and competing clusters;
- verify store/offer/code/expiry consistency;
- reject mixed sections even when only one code and one expiry are present;
- verify that absence states do not conflict with visible exact evidence;
- classify relative expiry and verify timestamp provenance;
- return typed accepted/rejected evidence IDs.

### Changes

- Replace `labeledCodeCandidates.size <= 1` and
  `expirySignalCount <= 1` as the definition of spatial consistency.
- Keep those counts only as diagnostic features.
- Make `CandidateAutoSavePolicy` consume the typed spatial decision.
- Dry-run repository sanitation before commit and reject any field that would
  be removed or downgraded.

### Primary files

- New `extraction/candidate/CandidateSpatialBundleValidator.kt`
- `worker/CandidateVerificationWorker.kt`
- `extraction/candidate/CandidateAutoSavePolicy.kt`
- `data/repository/CouponRepositoryImpl.kt`

### Tests

- One code and one expiry from different sections are rejected.
- Foreground store/offer cannot be bundled with a background code.
- Partial-neighbor expiry cannot enter the complete candidate bundle.
- Relative expiry requires medium/high timestamp evidence.
- Repository sanitation mismatch routes to review before insertion.

### Exit condition

The auto-save policy receives a positive candidate-scoped bundle decision, not
text-count approximations.

## Slice 6: Make selection and commit fully transactional

### Changes

- Wrap candidate read, status validation, transition, affected-row validation,
  and final read in one Room transaction.
- Require the transitioned row count to equal the number of distinct requested
  candidate IDs.
- Keep selection idempotent for candidates already in `SELECTED`.
- In commit:
  - re-read session, candidate, release gate, boundary result, bundle result,
    and evidence in one transaction;
  - reject stale validation input passed by a worker;
  - verify required accepted evidence by field and state, not only a count;
  - insert/merge Coupon;
  - verify repository-preserved fields;
  - link candidate and update session counts atomically.
- Make duplicate worker execution return the already linked Coupon only when
  the stable candidate key matches.

### Primary files

- `domain/usecase/SelectProcessingCandidateUseCase.kt`
- `domain/usecase/CommitProcessingCandidateUseCase.kt`
- `data/local/CouponProcessingSession.kt`
- `data/local/CouponDatabase.kt`

### Tests

- Concurrent selection cannot leave a partially selected set.
- Status changes between read and update fail safely.
- Duplicate commit returns the same Coupon ID.
- Different stable candidates never share an idempotency result.
- Transaction interruption leaves no unlinked Coupon.
- Stale worker validation cannot override newer review state.

### Exit condition

Selection and commit meet the plan's atomicity and idempotency contracts under
retry and race injection.

## Slice 7: Implement typed shadow comparisons

### Goal

Make shadow mode useful for rollout decisions without creating user-visible
side effects.

### Changes

- Add `coupon_pipeline_shadow_comparisons` with:
  - session/source hash;
  - legacy and candidate counts;
  - candidate stable keys and bounds;
  - selected region;
  - normalized fields and states;
  - save/review decision;
  - stage latencies;
  - disagreement reason;
  - model/runtime policy decision.
- Ensure candidate shadow work writes zero Coupon rows.
- Ensure it schedules no duplicate notifications.
- Respect device/runtime policy; do not invoke an extra expensive model when
  disallowed.
- Add aggregate queries for:
  - candidate-count agreement;
  - boundary agreement;
  - per-field agreement;
  - review rate;
  - auto-save eligibility rate;
  - cross-card disagreement;
  - latency.

### Tests

- Shadow produces zero Coupon writes.
- Shadow emits one comparison per source.
- Duplicate work updates/idempotently reuses the same comparison.
- Expensive model policy is respected.
- No duplicate user-visible notification is scheduled.

### Exit condition

Shadow data can support a quantified go/no-go decision for single auto-save.

## Slice 8: Build a candidate-first screenshot harness

### Problem

The current JVM screenshot regression tests use hard-coded OCR/vision evidence,
and the Android smoke harness calls `MultiCouponExtractionService`. Neither
executes:

```text
CouponProcessingCoordinator
→ CandidatePipelineWorker
→ LayoutResolutionWorker
→ CandidateVerificationWorker
→ CommitProcessingCandidateUseCase
```

### Fixture work

- Add the six structural screenshots as committed assets:
  - foreground no-code modal over background cards;
  - clean single detail page;
  - foreground coded modal over unrelated content;
  - vertical list with partial top/bottom cards;
  - detail page with absolute expired date;
  - multi-card list with neighboring codes and expiries.
- Add annotations containing:
  - source hash and dimensions;
  - candidate bounds;
  - region type and completeness;
  - foreground rank;
  - expected selected candidates;
  - expected crop-owned fields and absence states;
  - explicitly excluded neighboring fields;
  - expected final save/review decision.
- Do not encode merchant routing in expectations.
- Promote relevant shared screenshots from `Coupons ` from inventory-only to
  labelled fixtures after manual annotation.

### Harness work

- Add a Hilt instrumented candidate-pipeline test that:
  - copies an asset to a durable source URI;
  - starts `CouponProcessingCoordinator`;
  - executes or waits for the actual WorkManager chain;
  - queries session, candidate, crop, evidence, and Coupon rows;
  - records a machine-readable report.
- Keep a deterministic fake-VLM lane for structural CI.
- Add an opt-in real-model/device lane for Gemma and OCR runtime evidence.
- Update `run_android_extraction_smoke.sh` so candidate-first and legacy smoke
  are separate explicit targets.

### Metamorphic tests

- Adding a coupon above or below does not change another candidate's fields.
- Reordering detector outputs does not change candidate identity.
- Replacing a background code does not change the foreground code.
- Adding status bar/app chrome does not change store or offer.
- Full screenshot plus selected crop matches direct crop input.
- A partial neighbor cannot supply code or expiry.
- A modal takes ownership only with modal boundary proof.
- Detector or Gemma failure routes to review with zero unsafe writes.

### Failure injection

- Detector unavailable and full-image-only fallback.
- OCR empty or bounded spans unavailable.
- Gemma disabled, missing, timeout, cancellation, and malformed JSON.
- Source or crop URI unavailable.
- Process death after every persisted state transition.
- Duplicate WorkManager execution.
- Room transaction interruption.
- Missing or weak timestamp for relative expiry.

### Exit condition

The shared screenshots exercise the real candidate coordinator/workers and
verify database mutations, not merely JSON policies.

## Slice 9: Migration and restart proof

### Changes

- Determine whether schema 20 has been installed outside development.
- If not installed, amend migration 19 → 20 and regenerate `20.json`.
- If installed, create additive migration 20 → 21 and preserve `20.json`.
- Cover upgrades from 17, 18, 19, and, when applicable, 20.
- Move migration validation to an Android device/emulator lane because the
  current arm64 JVM suite skips all Room migration tests.
- Test process death and reopening for each non-terminal session/candidate
  state.
- Verify existing Coupon and legacy review rows are byte-for-byte
  behaviorally preserved.

### Exit condition

Migration tests execute rather than skip, and candidate/session state survives
database reopen and process restart.

## Rollout gates

### Gate A: `AUTHORITATIVE_REVIEW_ONLY`

May be enabled after:

- release interlock is tested;
- migration tests execute on device/emulator;
- all intake sources create durable sessions;
- review accept/edit/reject/retry works after process restart;
- candidate pipeline creates no automatic Coupon writes.

### Gate B: `AUTHORITATIVE_SINGLE`

May be enabled only when all are true:

- genuine independent proposal provenance is persisted;
- stable candidate identity and commit idempotency pass;
- unpadded and padded boundary validation pass;
- crop visual-state and crop OCR authority tests pass;
- single-detail candidate fixture suite passes;
- cross-card exact-field commits are zero;
- full-image commits on multi-card screenshots are zero;
- repository downgrade commits are zero;
- real device logs show candidate crop selection, ownership proof, evidence,
  and transactional commit;
- the code-controlled single auto-save release gate is explicitly enabled.

### Gate C: `AUTHORITATIVE_MULTI`

May be enabled only after Gate B plus:

- all multi-card and partial-card fixtures pass;
- background mutations have zero effect on foreground fields;
- partial candidates auto-saved equals zero;
- duplicate Coupon commits per candidate equals zero;
- candidate/session loss after restart equals zero;
- every committed field has candidate-scoped accepted provenance;
- shadow comparison shows no unexplained cross-card disagreements;
- the code-controlled multi auto-save release gate is explicitly enabled.

## Required checks for every slice

Use Java 17:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:testDebugUnitTest

JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:assembleDebug

git diff --check
```

Also run:

```bash
python3 scripts/check_candidate_pipeline_invariants.py
python3 scripts/check_ai_invariants.py
```

For slices changing Room or Android runtime behavior:

```text
connected migration tests
candidate-first screenshot instrumentation
APK install
package metadata verification
device log verification
```

## Invariants to encode

- One fused detector result cannot masquerade as independent evidence.
- Full-image exact-field mutation is forbidden for multi-card sessions.
- Candidate collections cannot exist only in diagnostic JSON.
- Crop verification cannot access full-image OCR as field evidence.
- Coupon persistence requires session ID, stable candidate key, validated
  boundary, accepted bundle, and candidate-scoped evidence.
- Candidate identity cannot depend on detector output order.
- Partial and full-image sentinel candidates cannot auto-save.
- New brand-specific extraction branches fail static review checks.
- Shadow mode performs zero Coupon writes and zero duplicate notifications.
- Release-gate downgrade cannot be bypassed by preferences or stale worker
  input.

## Recommended PR sequence

1. Safety interlock and tests.
2. Proposal provenance and false-agreement removal.
3. Stable candidate identity and fusion completion.
4. Boundary validator and crop creation changes.
5. Crop visual-state extraction and typed evidence.
6. Spatial bundle validator.
7. Transactional selection and commit hardening.
8. Typed shadow comparisons.
9. Candidate-first screenshot harness and structural fixtures.
10. Migration/device/restart proof.
11. Enable single auto-save.
12. Enable multi auto-save only after measured acceptance.

## Definition of done

This remediation is complete only when the running Android candidate pipeline,
using the shared screenshots, proves:

```text
cross-card code saves                         0
cross-card expiry associations                0
full-image exact-field commits on multi-card  0
background changes affecting foreground       0
partial candidates auto-saved                 0
duplicate commits per stable candidate        0
candidate/session loss after restart           0
committed fields without candidate evidence    0
```

Passing policy unit tests or assembling the APK alone is not sufficient.

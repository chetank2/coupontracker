# Proposal-First Gemma Layout Recovery

**Date:** 2026-08-09

**Status:** Implemented; device acceptance gate pending

**Scope:** Candidate geometry, Gemma layout participation, rollout verification
**Primary constraint:** Preserve candidate-first ownership and crop-scoped field authority

## 1. Outcome

Make candidate-first extraction useful and production-safe without asking a
generative vision model to invent pixel geometry.

The target flow is:

```text
source image
-> durable session and global bounded OCR
-> generic visual surface proposals
-> proposal fusion and exclusion zones
-> optional Gemma adjudication over known proposal IDs
-> persisted candidates
-> validated crop OCR and field ownership
-> bundle validation
-> commit or durable user recovery
```

Gemma remains a visual structure and ownership signal. OCR remains the authority
for exact text. Validators and repository gates remain the authority for trust
and persistence.

## 2. Current Evidence and Root Cause

The final six-image Moto G82 shadow corpus proved that the pipeline wiring,
crop-scoped field extraction, and save guards operate correctly:

- Six fresh sessions completed in 489 seconds with zero Coupon writes.
- Kapiva and Lenskart reached `VALIDATED` with exact crop-owned fields.
- The IKEA candidate rejected an expiry belonging to the following surface.
- Partial and full-image candidates remained non-saveable.
- Recovery dismissal was made race-safe and idempotent.

Gemma inference itself runs, but open-ended region generation is not reliable:

- Some calls did not terminate within 150 seconds.
- Completed calls used multiple coordinate representations: arrays, normalized
  objects, and the common 0..1000 vision scale.
- After those formats were parsed, the model still returned duplicate
  near-full-screen boxes rather than coupon-card boundaries.
- Existing safety policy correctly rejected those boxes, producing zero trusted
  Gemma proposals.

The first loss is therefore not merely JSON parsing. The architectural mistake
is asking a general generative model to be a precise, latency-bounded object
detector. More prompt changes, larger timeouts, or merchant examples would be
patches and would not create reliable geometry.

## 3. Decisions

1. **Gemma will not create authoritative bounds.** In the new path it may only
   classify, rank, or relate regions already proposed by a geometry-capable
   detector.
2. **Proposal IDs are the model boundary.** Gemma output may reference only IDs
   supplied in the request. Unknown IDs are ignored and make the result
   review-required.
3. **Fast geometry remains primary.** Contour, visual-surface, modal, repeated
   layout, and OCR-anchor grouping run independently and are fused without
   short-circuiting.
4. **OCR bands never own complete geometry.** They remain text evidence and
   partial-card exclusion signals.
5. **A full-image proposal remains a sentinel.** No model confidence, active
   flag, or foreground claim may promote it into ownership proof.
6. **Gemma is optional and asynchronous.** Timeout, missing model, malformed
   output, or runtime policy denial routes unresolved topology to recovery; it
   never falls back to full-image field extraction.
7. **No new database migration is planned.** Existing session, candidate, crop,
   OCR-span, and field-evidence tables are sufficient. Add a migration only if
   implementation proves a control-state value cannot be represented by an
   existing typed column.
8. **No new review application is planned.** Reuse the compact Home attention
   card and existing manual-entry recovery screen.
9. **No merchant, coupon-provider, or screenshot-app rules are permitted.**

## 4. Modular Contracts

### 4.1 Proposal generation

```kotlin
interface RegionProposalGenerator {
    val source: RegionProposalSource

    suspend fun propose(context: ProposalContext): List<RegionProposal>
}

data class ProposalContext(
    val sessionId: String,
    val bitmap: Bitmap,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val globalOcrSpans: List<OcrTextSpan>,
    val screenshotFeatures: ScreenshotFeatures
)
```

Adapters wrap existing detectors instead of duplicating their algorithms:

- `ContourProposalGenerator`
- `VisualSurfaceProposalGenerator`
- `ModalSurfaceProposalGenerator`
- `RepeatedLayoutProposalGenerator`
- `OcrAnchorProposalGenerator`

Each generator returns geometry and provenance only. It cannot return Coupon
fields or save decisions.

### 4.2 Proposal fusion

Keep `CandidateSceneGraphFuser` as the single fusion policy. Extend it only where
the structural corpus proves a missing generic relation.

Fusion responsibilities:

- IoU and containment clustering.
- Same-source duplicate removal.
- Independent detector agreement.
- Repeated row/column structure.
- Foreground/modal ordering.
- Partial edge exclusion zones.
- Chrome, ad, and full-image sentinel exclusion.

Fusion must produce stable proposal IDs before Gemma runs. Stable identity is
derived from normalized bounds, region type, and direct detector provenance;
model output does not participate in identity.

### 4.3 Gemma adjudication

```kotlin
interface LayoutAdjudicator {
    suspend fun adjudicate(request: LayoutAdjudicationRequest): LayoutAdjudication
}

data class LayoutAdjudicationRequest(
    val sessionId: String,
    val annotatedImage: Bitmap,
    val proposals: List<AdjudicationProposal>
)

data class AdjudicationProposal(
    val proposalId: String,
    val normalizedBounds: NormalizedBounds,
    val directSources: Set<RegionProposalSource>,
    val edgeCompleteness: CandidateCompleteness
)

data class ProposalAdjudication(
    val proposalId: String,
    val visualRole: VisualRole,
    val completeness: CandidateCompleteness,
    val foreground: Boolean,
    val modal: Boolean,
    val confidence: Double
)
```

Gemma receives an annotated image or compact proposal montage and the exact list
of proposal IDs. Its response contains IDs and visual states only—no bounds and
no visible text.

Authority rules:

- Unknown or duplicate returned IDs are rejected.
- A response cannot create, resize, merge, or split a proposal.
- Gemma can downgrade a proposal or confirm foreground/modal structure.
- Gemma alone cannot validate a boundary. Positive boundary proof still needs a
  geometry-capable source and the configured ownership threshold.
- A full-image sentinel is omitted from adjudication or forced to non-owning.

### 4.4 Adjudication rendering

Add one small renderer, not another detector:

```kotlin
interface ProposalAnnotationRenderer {
    fun render(source: Bitmap, proposals: List<RegionProposal>): Bitmap
}
```

It overlays high-contrast proposal IDs and borders without modifying the
persisted original. For dense layouts, render a bounded montage of proposal
crops plus a low-resolution context image. The model sees enough structure to
choose among known surfaces without generating coordinates.

### 4.5 Runtime budget

Create one layout-adjudication runtime policy:

- At most one Gemma adjudication per unresolved session stage.
- No retry inside the detector/adjudicator.
- A bounded response contract small enough to avoid the current long-form
  generation behavior.
- Device/runtime policy may skip Gemma.
- Timeout and circuit-breaker state are persisted through existing typed session
  failure/stage fields and diagnostic metadata.
- Worker leasing remains the outer execution guard.

Do not keep increasing timeouts. The acceptance target is lower work per call,
not a larger blocking window.

## 5. Generic Surface Proposal Improvements

Proposal-ID adjudication is useful only when real surfaces are proposed. Improve
the existing fast ensemble before considering another model.

### 5.1 Visual surface detector

Extract a focused `VisualSurfaceProposalGenerator` from current rectangle and
surface logic. It should use generic visual features:

- sustained border/contrast changes;
- connected background regions;
- rounded or rectangular surface edges;
- whitespace gutters;
- aligned repeated rows and columns;
- dimmed-background and elevated foreground surfaces;
- viewport-edge continuity for partial cards.

It must not inspect merchant names or expected coupon text.

### 5.2 Repeated-layout grouping

Use row/column repetition to corroborate surfaces, not to manufacture detector
independence. Repeated sections with consistent width, gutters, and vertical
spacing can raise grouping confidence. Derived repetitions retain their original
direct detector provenance.

### 5.3 OCR anchor role

OCR anchors may:

- associate text spans with an existing surface;
- identify likely repeated coupon sections;
- retain partial-card exclusion zones;
- help rank proposals for adjudication.

OCR anchors may not create a complete ownership-eligible rectangle by
themselves.

### 5.4 Dedicated detector decision gate

Do not immediately add or train another model. First measure the improved visual
surface ensemble on the structural corpus. Introduce a dedicated lightweight
surface detector behind `RegionProposalGenerator` only if the ensemble misses
the acceptance target. Its training labels are bounds/completeness/foreground
only, with merchant identity excluded.

## 6. Pipeline Integration

Refactor `CandidateLayoutProposalEngine` into orchestration, not another policy
container:

```text
decode source
-> run proposal generators
-> fuse fast proposals
-> if topology trusted: persist candidates
-> otherwise render known proposals
-> optional Gemma adjudication by proposal ID
-> apply adjudication to the same proposals
-> fuse once more
-> persist candidates or recovery-safe sentinel
```

`LayoutResolutionWorker` remains the only asynchronous layout worker. It reads
the durable source/session, invokes the engine, persists candidates and
selection state, and never writes a Coupon.

`CandidateVerificationWorker` remains crop-only and unchanged except for any
typed visual role passed from the adjudicated candidate. It cannot access
full-image OCR for exact fields.

`CommitProcessingCandidateUseCase` remains the only new-pipeline automatic
writer. User-confirmed recovery continues through `ResolveCandidateReviewUseCase`.

## 7. Removal and Compatibility

- Keep the current open-ended Gemma coordinate parser only as a shadow diagnostic
  adapter during comparison. It cannot authorize candidates.
- Remove the coordinate-generation prompt from authoritative routing once
  proposal-ID adjudication passes device tests.
- Do not add another parallel extraction coordinator.
- Do not restore deleted multi-coupon preview/inbox screens.
- Do not change legacy Coupon rows or downgrade the database.
- Do not enable candidate auto-save merely because Gemma returned valid JSON.

## 8. Implementation Slices

### Slice 1: Freeze executable invariants

- Add invariant checks forbidding authoritative Gemma-created bounds.
- Add tests proving only known proposal IDs can be adjudicated.
- Preserve full-image sentinel, crop-only exact fields, and commit gates.

No runtime behavior changes in this slice.

### Slice 2: Extract proposal-generator adapters

- Wrap existing contour, visual surface, modal, repeated layout, and OCR anchor
  sources behind `RegionProposalGenerator`.
- Keep algorithms behavior-preserving.
- Make `CandidateLayoutProposalEngine` consume the interface list.

### Slice 3: Proposal annotation and adjudication contract

- Implement the bounded renderer.
- Add the proposal-ID JSON contract and parser.
- Implement `GemmaLayoutAdjudicator` over the existing runtime/model adapter.
- Reject unknown IDs, text fields, bounds, duplicates, malformed states, and
  low-confidence output.

### Slice 4: Authoritative routing switch

- Use Gemma adjudication only when fast fusion is unresolved and has at least one
  non-sentinel surface proposal.
- If no real surface exists, skip Gemma and route to recovery. Do not ask Gemma
  to invent geometry.
- Keep the old coordinate request in shadow diagnostics temporarily.

### Slice 5: Improve generic surface proposals

- Add only corpus-proven surface/row/grid improvements.
- Retain partial edge regions as exclusion zones.
- Add metamorphic tests after each structural rule.

### Slice 6: Rollout and cleanup

- Compare old coordinate Gemma, proposal-ID Gemma, and fast-only outcomes in
  shadow records.
- Remove old coordinate authority code after acceptance.
- Open `AUTHORITATIVE_REVIEW_ONLY`, then single auto-save, then multi auto-save
  only at their separate gates.

## 9. Tests

### Unit tests

- Every proposal generator reports direct provenance.
- Derived row/grid evidence does not count as an independent detector.
- Stable proposal IDs survive ordering changes.
- Adjudicator accepts only supplied IDs.
- Unknown, repeated, or missing IDs fail closed.
- Adjudicator output containing bounds or exact fields is rejected.
- Full-image sentinel is never adjudication- or ownership-eligible.
- Partial cards remain exclusion zones.
- Modal foreground changes ownership only with surface and z-order evidence.
- Timeout/cancellation/malformed JSON performs zero Coupon writes.
- Recovery accept/reject remains transactional and idempotent.

### Structural and metamorphic tests

- Adding a card above or below does not change another candidate's fields.
- Reordering peer cards changes ordering only.
- Replacing background code/expiry does not affect foreground fields.
- Adding status bar, navigation, ads, or empty gutters does not change fields.
- A partial neighbor cannot supply code or expiry.
- Duplicate proposals collapse without increasing boundary confidence.
- Proposal-ID adjudication cannot move a boundary.
- Direct crop and screenshot-selected crop produce identical final fields.

### Device corpus

Use fresh run IDs and the six supplied screenshots. Record per image:

- fast proposal count and bounds;
- adjudicated proposal IDs and states;
- selected candidate bounds and crop URI;
- crop OCR and accepted/rejected field evidence;
- model latency, timeout, and rejection reason;
- Coupon writes.

Run the same corpus with Gemma enabled and disabled. A background visual change
must not alter a trusted foreground field.

### Input adapters

Verify scanner, gallery, Smart Capture, batch, share, and PDF page adapters all
create equivalent `CouponProcessingRequest` sessions. Device tests must include
real content-URI permission handling for share/PDF, not only `file://` fixtures.

## 10. Acceptance Gates

### Review-only gate

- No crash or lost session after process death/retry.
- Every unresolved candidate is recoverable or explicitly rejected.
- Zero Coupon writes from shadow/review-only processing.
- No full-image exact-field mutation.

### Single auto-save gate

- Isolated complete-candidate precision meets the agreed corpus threshold.
- Cross-card code association: zero.
- Cross-card expiry association: zero.
- Partial candidate commits: zero.
- Duplicate commits: zero.
- Every committed field has crop-scoped provenance.
- Repository sanitation does not downgrade accepted fields.

Gemma success is not required when fast geometry is independently trusted.

### Multi auto-save gate

- Multiple peer surfaces are independently bounded.
- Adding/removing/reordering neighbors does not change another candidate's
  fields.
- Foreground modal ownership changes only with positive modal boundary proof.
- Detector/adjudicator failure always routes to recovery.
- All hard acceptance checks pass on device and the structural corpus.

### Performance gate

- Upload remains non-blocking.
- At most one asynchronous Gemma adjudication call per unresolved stage.
- Adjudication latency and timeout rate are measured separately from fast
  proposal latency.
- Model policy may skip expensive work without changing safety behavior.

## 11. Required Verification

Use Java 17 and run serially:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:testDebugUnitTest

JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:assembleDebug

JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:assembleDebugAndroidTest

JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:assembleRelease

python3 scripts/check_candidate_pipeline_invariants.py
git diff --check
```

Then install the certificate-compatible debug build on the current phone,
preserving its Gemma model and data, and run the fresh six-image shadow corpus.
Do not install the differently signed production release over the debug build.

## 12. Documentation and Handoff

In the same implementation work item:

- Update `docs/knowledge-base/vlm-ocr-contract.md` with proposal-ID authority.
- Update `docs/knowledge-base/dynamic-memory.md` with device evidence and
  remaining model risk.
- Update the extraction function map for proposal generation, adjudication,
  crop verification, and commit.
- Record configured/effective rollout mode and gate decisions.
- Keep the worktree changes separated into reviewable implementation slices.

## 13. Explicit Non-Goals

- No merchant-specific detection or prompt branches.
- No prompt examples containing expected fields for supplied coupons.
- No second processing coordinator.
- No full-image OCR save fallback.
- No model-produced exact code, expiry, store, or offer.
- No automatic acceptance of near-full or duplicate model geometry.
- No larger timeout as the primary solution.
- No new schema or screen unless an existing typed state/UI cannot represent a
  required production behavior.

## 14. Completion Definition

This remediation is complete when Gemma is no longer an open-ended geometry
authority, unresolved topology is recoverable, trusted fast geometry can proceed
without Gemma, proposal-ID adjudication is bounded and fail-closed, the full
verification suite passes, and auto-save gates reflect measured evidence rather
than configured optimism.

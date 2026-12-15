# Extraction Function Map

This is the current high-level routing map. Authoritative image intake uses the
candidate-first coordinator; the older direct-Coupon paths below remain only
for `OFF`/`SHADOW` compatibility.

## Authoritative Candidate-First Intake

All media enters through `CouponMediaIntakeOrchestrator`: it resolves MIME per
URI, copies image bytes or renders every bounded PDF page into app-owned files,
and transactionally publishes a durable batch plus ordered items. Navigation
passes only the batch ID; scanner/batch adapters claim it once, so recreation
or intent redelivery cannot replay transient URI handoffs. `MainActivity`
delegates Android intent interpretation exclusively to
`CouponExternalIntentOwner`.

```text
CouponInputManager.processImageIntake / direct source adapter
-> RoomCouponProcessingCoordinator.start
-> CandidatePipelineWorker normalizes and persists source evidence
-> LayoutResolutionWorker
-> CandidateLayoutProposalEngine
   -> one `recognizeBoxed` attempt supplies both global text and bounded spans
   -> CouponBundleSeedGenerator (bounded OCR partition only)
   -> HybridDetectorProposalGenerator
   -> VisualSurfaceProposalGenerator
      -> one measured-boundary refinement pass around bundle seeds
      -> FullSurfaceClosurePolicy rejects internal horizontal dividers whose
         outer side rails continue; only enclosing closure owns a full surface
   -> RepeatedLayoutProposalGenerator
   -> CouponSurfaceCompositionPolicy (geometric enclosure plus separate role support)
   -> RepeatedGridCouponRolePolicy (direct closure + peer lattice + local role only)
   -> CandidateSceneGraphFuser
      -> positive-area overlap between complete same-plane peers invalidates
         both ownership claims; edge contact and a proven foreground modal are
         the only overlap exceptions
   -> LayoutGemmaRoutePolicy (one immutable route per layout revision)
      -> complete measured outer surfaces: proposal-ID classification
      -> missing/mixed/fragment geometry: rough normalized search seeds
   -> CandidateStageLeaseCoordinator.LAYOUT_FULL_IMAGE_GEMMA
      (one durable request shared by both routes; process death consumes it)
   -> rough seeds -> exact inference transform -> RoughSeedSurfaceRefiner
      -> original-resolution pixel closure or safe review
   -> proposal classifications -> ProposalAdjudicationPolicy (same bounds)
-> isolate selected bounds from every compatible candidate exclusion
-> clamp padding without crossing an exclusion; impossible isolation persists
   review state only and creates no crop
-> persisted candidate crop
-> CandidateVerificationWorker / CandidateCropExtractionService
-> one crop `recognizeBoxed` attempt -> CandidateCropBoundaryValidator
   -> multiple bundles: typed MIXED_CANDIDATE_CROP review, no crop Gemma
-> parser/role proposals -> CandidateFieldProposalArbitrator
-> when roles remain ambiguous, Gemma selects only immutable candidate-local
   OCR span IDs; exact STORE/OFFER/CODE/EXPIRY values are projected from those
   persisted spans, never from model text
   -> visual expiry PRESENT with no OCR expiry permits exactly one alternate
      crop OCR pass and one role re-adjudication; continued absence is review
-> CandidateFieldOwnershipPolicy (store/offer/code/expiry must share one bundle)
-> candidate-scoped typed field evidence with crop span ownership
-> bundle validation
-> CommitProcessingCandidateUseCase
```

After an owned layout claim, a stage-attempt watchdog is keyed by session,
revision, stage and attempt. Once the layout snapshot is committed,
`CandidateVerificationWorkScheduler` creates one deterministic `KEEP` chain
for the remaining candidates in that revision. Each member keeps its
candidate-specific lease and idempotency boundary; a same-session lease permit
prevents recovered duplicate execution. Candidate-attempt and whole-sequence
watchdogs use typed generations. A sequence generation is keyed by layout
revision plus the ordered remaining candidate IDs in the existing durable
stage-event ledger. An unchanged set reuses its generation and `KEEP` deadline;
a changed same-count set receives a new generation, making older work a no-op.
Deadline expiry reconciles the affected session in the same Room
transaction as lease, event, and candidate failure. A terminal member returns
WorkManager success and the chain continues. Diagnostic rows are inserted only
inside the owned stage CAS transaction.

Durable recovery uses `layoutRevision` as the active topology boundary. FAST
measurement may be followed by exactly one original-resolution REFINED local
window pass. Retry is compare-and-set and all layout/candidate work identities
carry the revision, so historical candidates remain auditable but inactive.
`SubmitUserCropUseCase` creates a deterministic review-only child with typed
`USER_CROP` boundary evidence and sends it through the same crop OCR, mixed
bundle, ownership and validation path.

Gemma does not generate authoritative candidate bounds. OCR-only bands,
raw Gemma coordinates, isolated OCR clusters, and full-image sentinels cannot
own complete geometry. A four-sided, viewport-complete measured outer surface
may be classified by stable proposal ID. When deterministic topology cannot
represent the surface, one separate Gemma contract may return rough normalized
search seeds. The recorded inference transform maps them back to the source,
and only a new original-resolution pixel measurement with full closure can
enter fusion. Model confidence is diagnostic. Mixed parents, fragments,
near-full-image results, failed refinement, and consumed reservations remain
review/user-crop cases with zero writes. `LayoutResolutionWorker` never writes
a Coupon, and only `CommitProcessingCandidateUseCase` may automatically commit
a candidate.

`PixelContentViewportPolicy` derives removable top/bottom edge chrome from
source pixels and supplies that viewport to visual proposals and surface
composition. Before role/fusion, `RepeatedGridTopologyPolicy` normalizes only
high-IoU same-cell measurements, isolates a dominant nonoverlapping peer
component, downgrades peer-proven viewport-clipped bottom rows, retains
`INVALID_MEASURED_BOUNDS` left rails only when a directly measured right
partial, local OCR occupancy, grid columns, and viewport prove the inferred row,
and suppresses broad partial parents
only when they contain multiple measured core children. It creates no owning
geometry or fields. `RepeatedGridCouponRolePolicy` may then corroborate an unchanged direct
`FULL_SURFACE` crop from a consistent nonoverlapping lattice plus local
promotion/redemption OCR. Its composite flag is persisted in existing
ownership evidence; actual `boundaryOrigins` remain unchanged.

Before the candidate verification chain, one session/revision-scoped
`CandidateGemmaPreflightWorker` owns the durable `GEMMA_FIELD_PREFLIGHT` lease
and calls `GemmaVisionControl.prepareSessionInference()`. For enabled persisted
`READY` or `RECOVERY_REQUIRED` state, that dedicated path coalesces one
current-process engine prepare plus the existing 32x32 health probe before
evaluating the passive gate. `NOT_TESTED`, failed, incompatible, missing, and
disabled states perform no preparation. It records a
typed terminal lease/event outcome and releases the chain safely.
Crop-verification siblings observe only the passive Gemma gate and cannot
prepare or recover independently.

The layout and crop-field Gemma calls emit separate typed diagnostic stage
events (`DISABLED`, `UNAVAILABLE`, `POLICY_SKIPPED`, `NOT_NEEDED`, `TIMEOUT`,
`MALFORMED`, `FAILED`, `SUCCESS_EMPTY`, or `SUCCESS_WITH_RESULT`) with model,
artifact identity, and latency. These events are observability only and cannot
authorize geometry, fields, or Coupon writes. Boundary ownership requires a
matching direct pixel measurement; provenance labels alone never count as a
detector vote.

Crop-field Gemma calls only observe the shared runtime gate. The first timeout
returns review with typed `RECOVERY_REQUIRED`; later siblings skip inference
and also remain review-only. Recovery is owned by an explicit later layout
retry or a new session, not repeated independently by each sibling.
Queue admission refreshes the owned candidate lease and replaces its
preparation/queue deadline with one inference deadline. Time spent waiting for
the single native engine therefore cannot expire or revoke an admitted
inference.

Candidate expiry is optional. Absolute crop-OCR dates are accepted without
capture metadata. Relative day counts are resolved only from `EXIF_HIGH` or
`MEDIASTORE_MEDIUM` timestamps at the configured confidence threshold; weak
metadata routes to review. Relative hours are not converted. No review command
or VLM absence state invents an expiry value.

## Durable Candidate Presentation

```text
CouponProcessingCoordinator.observe(sessionId)
-> IntakePresentationAdapter
   -> Processing | SinglePreview | MultiPreview | ReviewRequired | Failed
-> CouponForm / persisted multi-candidate preview
-> ResolveCandidateReviewUseCase.accept or reject
```

The adapter is the only candidate-to-product presentation mapper. It reads
typed candidate rows and accepted candidate-scoped evidence; it neither runs
OCR/Gemma nor writes a Coupon. Scanner, gallery, Smart Capture, PDF/share, and
batch navigation retain the original session ID. Partial surfaces and the
full-image sentinel are diagnostic only.

Intake transactionally reuses an unresolved session with the same source
content hash, pipeline version, and effective rollout mode. The newly staged
duplicate artifact is released and no duplicate work is scheduled. Home keeps
all durable history but presents only the newest row per source hash within
live and action-required buckets.
The `In queue` tab count and default list contain only unique LIVE sessions.
The existing processing-attention banner opens the same list surface in a
typed `Needs attention` mode for unique REVIEW_REQUIRED/FAILED sessions; this
does not change the three tabs or the live queue count.

## Single URI Upload

```text
ScannerViewModel.scanCouponFromUri
-> ScannerScanCoordinator / CouponInputManager.processCouponFromUri
-> CouponUriInputProcessor reads bitmap/input
-> CouponBitmapPreflightProcessor runs OCR/classification/crop preflight
-> OcrFirstCouponExtractor attempts owned OCR foreground extraction
-> ExtractCouponUseCase routes single-scan fallback
-> SaveScannedCouponUseCase persists and schedules verification
```

This is the legacy `OFF`/`SHADOW` path. `AUTHORITATIVE_REVIEW_ONLY` owns intake
without creating a Coupon-shaped artifact: it persists candidates and evidence,
then Coupon Form observes the session and waits for explicit user Save. A
single complete outer candidate opens directly even when partial exclusion
zones are present. Multiple complete outer candidates remain separate review
items; choosing one maps its persisted crop and evidence into the same form
without starting extraction or creating another session.

## Camera/Captured Bitmap

```text
CouponInputManager.processCouponFromBitmap
-> barcode/url/preflight processors
-> multi-coupon routing or OCR-first extraction
-> PreSaveVisualOwnershipUseCase when Gemma/visual ownership can prove crop
-> SaveScannedCouponUseCase
```

## Multi-Coupon Screenshot

```text
MultiCouponExtractionService.extractMultipleCoupons
-> CouponLayoutDetectionPipeline
-> CouponRegionCropper
-> MultiCouponProgressiveFallbackExtractor
-> MultiCouponDeduper
-> review/verification candidate save
```

Heuristic layout regions are candidates. They are not final truth until
ownership and crop OCR evidence support the fields.

## Detected Crop Builder

```text
DetectedCropCouponBuilder.buildCoupon/buildProvisionalCoupon
-> create coupon from crop-scoped fields
-> validate detected field bundle
-> emit ownershipProof in debugVisionEvidence
-> mark OCR-only crop as pending verification when provisional
```

## Gemma Verification Worker

```text
VerifyCouponWorker.doWork
-> deterministic cleanup
-> VisionCropPreparer
-> GemmaVisionPrompts.LAYOUT
-> VisionForegroundRecovery / OcrTargetedFallbackBoundaryPolicy
-> VisionCropOcrReader
-> VisionFieldLabelReader / GemmaVisionPrompts.FIELD_LABELS
-> VisionEvidenceMergePolicy
-> CouponRepositoryImpl merge/save
```

Gemma verifies layout/state. OCR supplies exact crop text. Merge decides trust.

Gemma remote execution is serialized at request admission, not at public API
entry. `GemmaVisionRemoteGateway.execute` owns artifact creation, endpoint and
failure ownership, response timing, and cleanup after admission. Runtime logs
`QUEUED` before admission and `ADMITTED` only from the gateway callback; native
`STARTED` and response elapsed come from the admitted lifecycle.
Recovery uses the same admission boundary: endpoint reset and prepare are one
queued operation and cannot terminate the current inference. Explicit runtime
invalidation remains an immediate administrative shutdown.

## Review/UI

```text
CouponRepository streams Coupon
-> CouponUiMapper.toCouponCardModel
-> CouponEvidenceUiParser parses structured debug evidence
-> Home/detail/review UI decides display and actions from state + trust
```

Review UI should consume structured candidates from `CouponEvidenceUiModel`
instead of parsing raw debug strings directly.

For an ownership-safe reviewed candidate only, Coupon Form may send a typed
`CandidateReviewSaveCommand` confirming blank code as `NO_CODE_NEEDED` or
`NOT_VISIBLE`. `ResolveCandidateReviewUseCase` applies the code state before
the final eligibility gate and persists the same explicit absence in `USER`
field evidence inside the reviewed commit. Missing expiry remains `UNKNOWN`,
is eligible without fabricated absence evidence, and normal create/edit never
interprets blank as absence.

## Candidate Verification Scheduling

```text
CandidateVerificationWorkScheduler.enqueueChain
-> serialize active-tag query and enqueue under one process-local mutex
-> filter candidates with active stable verification identities
-> append fresh CandidateGemmaPreflightWorker
-> append only missing CandidateVerificationWorker requests
-> await WorkManager enqueue completion
-> schedule one sequence deadline over every remaining candidate
```

The unique lane remains keyed by session, pipeline version, and layout revision
and uses `APPEND_OR_REPLACE`. Every newly appended batch begins with a fresh
preflight; a candidate with active tagged work is not appended again. The
deadline covers the full remaining sequence, not merely the missing batch.
Its preflight allowance is exactly engine-prepare timeout plus health-probe
response timeout plus the existing handoff/persistence grace.

## Final Candidate Geometry and Field-Role Guards

`CouponEnclosureCompletenessPolicy` receives both the inset content viewport
and true source bounds. Contact with inset chrome is not clipping, but a true
source-edge contact remains partial. Only a direct pixel measurement with
`FULL_SURFACE` closure can become complete; `RECTANGLE_ONLY` and `UNSUPPORTED`
remain non-owning.

Before final composition, `RepeatedRowBoundaryRemeasurer` may remeasure a row
target only when its required evidence crosses its bounds or its top/bottom is
materially inset from a fully measured horizontal peer. Peer geometry creates
only a bounded original-resolution search window. Corrected bounds are accepted
only from a fresh four-side `FULL_SURFACE` measurement that contains the
candidate's required evidence; aligned peers are untouched and peer bounds are
never copied. When peer inconsistency triggered the retry, the new measurement
must also remove that material top/bottom inset. Missing, invalid, or still
peer-inconsistent measurement invalidates boundary ownership and routes review
instead of retaining a truncated rectangle as complete.

During crop extraction, `CandidateOfferCodeDisjointnessPolicy` requires Gemma
span-role adjudication when an accepted offer consumes the exact resolved code
token. Gemma selects candidate-local OCR span IDs; OCR still supplies all exact
text. Disjoint accepted offer/code spans proceed, while an inseparable result
is typed `OFFER_CODE_ROLE_INSEPARABLE` review with no arbitrary text stripping.

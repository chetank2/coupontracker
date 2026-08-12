# Extraction Function Map

This is the current high-level routing map. Authoritative image intake uses the
candidate-first coordinator; the older direct-Coupon paths below remain only
for `OFF`/`SHADOW` compatibility.

## Authoritative Candidate-First Intake

```text
CouponInputManager.processImageIntake / direct source adapter
-> RoomCouponProcessingCoordinator.start
-> CandidatePipelineWorker normalizes and persists source evidence
-> LayoutResolutionWorker
-> CandidateLayoutProposalEngine
   -> HybridDetectorProposalGenerator
   -> VisualSurfaceProposalGenerator
   -> RepeatedLayoutProposalGenerator
   -> CouponSurfaceCompositionPolicy (measured outer, nested panel, fragment)
   -> CandidateSceneGraphFuser
   -> DefaultProposalAnnotationRenderer (unresolved measured regions only)
   -> GemmaLayoutAdjudicator (known IDs and visual roles only)
   -> ProposalAdjudicationPolicy (same bounds, fail closed)
-> persisted candidate crop
-> CandidateVerificationWorker / CandidateCropExtractionService
-> crop OCR -> parser/role proposals -> CandidateFieldProposalArbitrator
-> candidate-scoped typed field evidence with crop span ownership
-> bundle validation
-> CommitProcessingCandidateUseCase
```

Gemma does not generate authoritative candidate bounds. OCR-only bands,
Gemma-coordinate output, isolated OCR clusters, and full-image sentinels cannot
own complete geometry. Only a four-sided, viewport-complete measured outer
surface can reach Gemma adjudication; contained panels and clipped fragments
remain non-owning diagnostic candidates. `LayoutResolutionWorker` never writes a Coupon, and only
`CommitProcessingCandidateUseCase` may automatically commit a candidate.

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

## Review/UI

```text
CouponRepository streams Coupon
-> CouponUiMapper.toCouponCardModel
-> CouponEvidenceUiParser parses structured debug evidence
-> Home/detail/review UI decides display and actions from state + trust
```

Review UI should consume structured candidates from `CouponEvidenceUiModel`
instead of parsing raw debug strings directly.

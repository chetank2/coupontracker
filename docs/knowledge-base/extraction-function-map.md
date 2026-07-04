# Extraction Function Map

This is the current high-level routing map for the Compose scanner flow.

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

Clean save requires an owned crop/proof. Otherwise the path must save a
review-gated candidate.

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

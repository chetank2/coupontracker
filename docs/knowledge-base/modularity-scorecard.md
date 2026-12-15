# Modularity Scorecard

Last updated: 2026-07-02

This scorecard tracks modularity progress for the active CouponTracker Android
codebase. It is intentionally stricter than "does it compile"; the target is a
codebase where ownership, extraction, verification, persistence, and UI state
each have clear authority boundaries.

## Current Score

```text
Overall codebase modularity:              90 / 100
Extraction and ownership pipeline:        92 / 100
Target for 90+ overall:                   Reached
```

## What Improved In The Latest AI Orch Pass

- `CouponInputManager` delegated bitmap preflight, barcode handling, URL/PDF
  handling, URI input handling, and share-intent reading; it is now roughly 466
  lines.
- `ScannerViewModel` delegated scan routing, preview persistence, feedback, and
  selected/multi-coupon actions into focused coordinators; it is now roughly
  494 lines.
- `VisionCropPreparer` delegated foreground recovery and OCR-targeted fallback
  crop preparation; it is now roughly 194 lines.
- `OcrFirstCouponExtractor` delegated owned OCR foreground/group extraction; it
  is now roughly 325 lines.
- `MultiCouponExtractionService` delegated region cropping, dedupe, and
  progressive fallback; it is now roughly 498 lines.
- `CouponSaveEligibilityPolicy` centralized capture ownership proof checks so
  UI orchestration no longer owns run-path/debug-string save authority.
- `OwnershipProof` and `VisualOwnershipDetector` made visual ownership proof a
  reusable extraction contract instead of worker-private logic.
- Pre-save Gemma ownership now records structured ownership proof when visual
  recovery supplies the active foreground surface.
- No-code verification now keeps `redeemCode = null` and verifies the state via
  `codeState = NO_CODE_NEEDED`, instead of storing the literal phrase as a
  coupon code.

## Current Breakdown

```text
Package separation:              9.0 / 10
Extraction ownership contract:   9.2 / 10
Gemma/OCR authority split:       9.3 / 10
Worker modularity:               9.1 / 10
UI/ViewModel thinness:           8.8 / 10
Save/merge trust policy:         9.1 / 10
Test coverage for architecture:  8.8 / 10
Legacy/util cleanup:             8.0 / 10
```

## Remaining Risk After 90+

1. `UniversalExtractionService` is still borderline at roughly 501 lines and
   should eventually delegate candidate blending/factory/text heuristics.
2. Review UI should consume structured field candidates/proofs instead of only
   raw debug evidence.
3. Live-device regression fixtures must cover BE10X, UNI, IXIGO, Airtel/IKEA,
   and Lenskart modal/background cases.
4. The score is architecture-level; existing bad DB rows still need user review
   or cleanup migration if they were saved before these gates existed.

## 90+ Definition

The codebase earns 90+ only when the largest orchestration files are small
enough to audit quickly, save authority is fully typed, and every extraction
lane follows the same pipeline:

```text
input -> visual ownership -> owned crop -> crop OCR -> state verification
-> typed merge/save policy -> review UI or clean coupon
```

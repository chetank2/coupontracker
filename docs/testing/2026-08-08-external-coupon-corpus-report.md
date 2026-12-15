# External Coupon Screenshot Corpus Report

Date: 2026-08-08

Runtime: Android emulator `emulator-5554`
Pipeline mode: `SHADOW` (real sessions/workers/crops/evidence; zero Coupon writes)

The corpus was subsequently rerun in `AUTHORITATIVE_SINGLE` to exercise actual
app persistence. Seventeen images linked to Coupons 1 through 17; 24 images
performed zero writes. A second authoritative rerun linked the same IDs and
created zero duplicates.

The reusable audit now lives in the dedicated
`ExternalCouponCorpusTest#uploads_every_image_through_persisted_candidate_pipeline`
instrumentation class. It is intentionally separate from the focused
`ExtractionSmokeTest`; both use the same production coordinator, workers,
Room state, crop OCR, validation, and commit boundary.

## Fresh phone reruns without clearing the model

Every invocation now creates new processing-session UUIDs and a unique test
run ID. It clears only the previous `latest` report file; it does not clear app
data, Coupons, WorkManager state, or the installed Gemma model. Each session is
asserted to have been created after the current run began, so stale session
results fail the test instead of appearing as fresh evidence.

```bash
ADB=/Users/C/Library/Android/sdk/platform-tools/adb
$ADB shell am instrument -w -r \
  -e class com.example.coupontracker.extraction.ExternalCouponCorpusTest \
  -e externalCorpusDir /sdcard/Android/data/com.example.coupontracker/files/coupon-corpus \
  -e externalCorpusMode SHADOW \
  -e externalGemmaEnabled true \
  -e externalCorpusRunLabel phone-fresh \
com.example.coupontracker.test/androidx.test.runner.AndroidJUnitRunner
```

Repeat with `-e externalGemmaEnabled false` and a distinct run label to compare
the same persisted candidate path without Gemma. The harness restores the
user's previous Gemma setting after each run.

The test writes both a unique
`external_coupon_corpus_report-<runId>.json` and a compatibility
`external_coupon_corpus_report.json`. If a run is interrupted, the compatibility
file remains absent rather than silently exposing a previous run.

## Input adapter acceptance coverage

The shared authoritative-intake unit test enumerates every `SourceType`:
scanner, gallery, Smart Capture, share intent, rendered PDF page, batch, and
generic image URI. It verifies that each type reaches the coordinator unchanged
and returns a durable candidate session without entering legacy extraction.
The external corpus exercises the common persisted coordinator/worker path.

The adapter audit also identified two platform-dependent acceptance checks that
cannot be proved by this unit test: PDF rendering through `PdfRenderer`, and
temporary URI permission from Android share providers. Keep both in the
real-device smoke checklist; do not infer them from the generic gallery corpus.

## Release build and safe installation audit

Use Java 17 and verify the exact artifact before installation:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home \
  ./gradlew :app:assembleRelease
/Users/C/Library/Android/sdk/build-tools/35.0.0/apksigner verify --verbose --print-certs \
  app/build/outputs/apk/release/app-universal-release-v1.1.29.apk
/Users/C/Library/Android/sdk/platform-tools/adb install -r \
  app/build/outputs/apk/release/app-universal-release-v1.1.29.apk
```

`adb install -r` preserves app data and the downloaded model only when the
installed package and new APK have the same application ID and signing
certificate. Never uninstall or clear app data as a workaround for a signature
mismatch during corpus testing. For an installed debug build, update with the
matching universal debug APK instead of a differently signed release APK.

Post-refactor authoritative verification on 2026-08-09 reproduced the expected
result: 41 images, 17 completed/linked sessions, 24 fail-closed sessions, 18
crops, 90 candidate evidence rows, and zero new Coupon writes.

## Result Summary

| Measure | Result |
| --- | ---: |
| Repository images executed | 41 |
| Coupon writes | 0 |
| Sessions with isolated crops | 18 |
| Single candidates passing the complete save predicate | 17 |
| Crop rejected for missing merchant-role evidence | 1 |
| Safe layout/non-coupon failures | 23 |
| Persisted crop field-evidence rows | 90 |
| Gemma attempts | 0 |

Gemma was skipped because the emulator had already proven that its GPU/OpenCL
delegate is unavailable and persisted `INCOMPATIBLE_RUNTIME`. This run therefore
tests the real OCR/deterministic candidate path, not Gemma inference.

## Eligible Isolated Detail Screens

| Image | Store | Code | Offer result |
| --- | --- | --- | --- |
| `Screenshot_20250502-200507.png` | IKEA | `563X9XFYDUR604GD` | Voucher for flat 10% off, up to 2,000 on orders above 4,999 |
| `Screenshot_20250502-201815.png` | Kapiva | `KAPW1M3LAFAHSE` | Upto 40% off on Strength and Stamina Range |
| `Screenshot_20250502-201823.png` | Kapiva | `KAPN1T5P` | Upto 40% off on minimum purchase |
| `Screenshot_20250502-201835.png` | Lenskart | `AFFLPHG-UFPJ-TDOAB` | Free Gold Max membership for one year |
| `Screenshot_20250502-201845.png` | PUMA | `KQSKLBLBIR` | Upto 50% off plus extra 33% off |
| `Screenshot_20250502-201854.png` | Fastrack | `FLAT60` | Flat 60% off on sunglasses |
| `Screenshot_20250502-201902.png` | Audible | `FRHJ-M6QR9U-VGK7B8` | Two months Audible Premium Plus |
| `Screenshot_20250502-201908.png` | ACWO | `APR25PPM20P6ZZ` | Flat 75% off on earbuds and smartwatches |
| `Screenshot_20250502-201916.png` | aha | `AHAPPE20` | Flat 20% off on annual plan |
| `Screenshot_20250502-201933.png` | AJIO | `TBNEIZNOL5FSUZY` | Upto 80% plus flat 11% off |
| `Screenshot_20250502-201942.png` | The Man Company | `TMCPE6990425SQTJ` | Buy four products at 699 |
| `Screenshot_20250502-201954.png` | Zanducare | `ZANDUPP` | Flat 35% off with no minimum order |
| `Screenshot_20250502-202004.png` | Pilgrim | `PPEB3899MAY25XWAY` | Buy any three at 899 |
| `Screenshot_20250502-202013.png` | Virgio | `PPVIRGIO` | Flat 10% off |
| `Screenshot_20250502-202021.png` | Foxtale Skincare | `FOXPPB2G2BIY5W1V8` | Buy two get two free plus Foxcoins |
| `Screenshot_20250502-202029.png` | beminimalist | `MNPPRK100UAPR255QYSG7A` | 100 off plus 50 cashback on Radiance Kit |
| `Screenshot_20250502-202039.png` | Nykaa | `NYKPEBL68N` | Flat 20% off on minimum order value |

All codes and expiries were backed by bounded crop OCR. The Minimalist detail
crop exposes only the domain `beminimalist.co`, so the deterministic identity is
`beminimalist`; converting that into the visual display name `Minimalist`
requires logo/visual-role evidence or a crop that includes the brand banner.

## Correctly Rejected Isolated Crop

`Screenshot_20250502-201924.png` contains an OTTplay offer, code, and expiry in
the owned crop, but the crop excludes the visual OTTplay brand banner and its
text has no merchant-role phrase. It is rejected as
`REQUIRED_FIELD_NOT_CROP_SUPPORTED` instead of saving `Enjoy` or `Just` as the
merchant.

## Safe Failures

The following files created no Coupon:

- Non-coupon: `IMG-20250502-WA0014.jpg` (Google Forms confirmation).
- Voucher-list screenshots with complete and partial neighboring cards:
  `Screenshot_20250502-192634.png`, `192647`, `192658`, `192711`, `192723`,
  `192731`, `192749`, `192756`, `192804`, `200524`, `200536`, `200547`,
  `200554`, `200601`, `200609`, `200616`, `200623`, `200639`, and `200654`.
- Multi-column reward grids: `Screenshot_20250502-201806.png`, `202303`, and
  `202318`.

The shown `Screenshot_20250502-192634.png` is a real geometry miss: fast
detectors proposed a small control strip and a partial neighboring region, not
the full Times Prime card. It was still safe because neither proposal could
prove ownership, so no crop, evidence, or Coupon was committed. Layout recovery
for this class remains dependent on a working Gemma runtime or another generic
surface detector.

## Fix Validated by This Corpus

The first pass incorrectly treated prominent nouns as stores (`Extra`,
`Smartwatches`, `Telugu`, `Minimum`, `Radiance`, and `Vitamin`) and truncated
multi-line offers. Candidate crop extraction now requires generic commercial-
role evidence and reconstructs the contiguous offer block before the code/CTA.
No merchant names or screenshot-specific branches were added.

## Authoritative Persistence Audit

- New Coupon rows on first authoritative upload: 16. One Kapiva image merged
  idempotently with the already saved Kapiva Coupon, so 17 images linked to 17
  Coupons.
- New Coupon rows on repeat upload: 0.
- Final session states: 17 `COMPLETED`, 24 `FAILED`, 0 `REVIEW_REQUIRED`.
- Every saved row uses `owned_ocr_candidate_v1`, `PRESENT` code state, and
  `PRESENT` expiry state.
- The first authoritative run exposed six stale `REVIEW_REQUIRED` session rows
  caused by counting terminal `PARTIAL_ONLY` exclusion zones as review work.
  Commit finalization now treats partial zones as terminal exclusions; the
  focused transaction test and complete corpus rerun verify the correction.

Remaining text-quality observations: currency glyphs are occasionally rendered
by OCR as `R` or a leading `7` (for example `R499`, `7899`, and `7699`) or
omitted. Exact redeem codes and expiry dates matched their owned crops, but
currency-glyph normalization or review gating remains a separate OCR quality
improvement.

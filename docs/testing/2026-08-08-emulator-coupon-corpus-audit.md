# Emulator Coupon Corpus Audit — 2026-08-08

## Executive verdict

The candidate-first safety boundary is working, but the pipeline is not operational on the current emulator and is not release-ready.

- Safety result: **0 incorrect Coupon writes** across the corpus.
- Utility result: **0 successful candidate extractions** across 41 unique screenshots.
- Every candidate-first session ended as `FAILED / LAYOUT_UNRESOLVED / NO_TRUSTED_CANDIDATE`.
- No candidate reached boundary validation, crop persistence, field evidence, or commit eligibility.
- The primary runtime blocker is Gemma vision inference failing on the emulator's OpenCL delegate path.
- The primary detector blocker is that the packaged two-stage detector artifact is a 792-byte placeholder, leaving OCR anchors to masquerade as coupon-card proposals.

The single- and multi-candidate auto-save gates must remain closed. A zero-write result is safe, but it is not evidence that extraction works.

## Test environment

| Item | Observed value |
|---|---|
| Host | macOS, Apple Silicon |
| Emulator | `CouponTracker_Gemma` / `emulator-5554` |
| Android | API 37, ARM64, 16 KB page-size environment |
| App | CouponTracker `1.1.29` (`versionCode 10129`, `targetSdk 36`) |
| Pipeline mode | `SHADOW` |
| Model | `gemma-3n-E2B-it-int4` |
| Model file | `files/gemma/gemma-3-vision.task` |
| Model size | 3,136,226,711 bytes |
| Model SHA-256 | `a7f544cfee68f579fabadb22aa9284faa4020a0f5358d0e15b49fdd4cefe4200` |
| Corpus path on emulator | `/sdcard/Download/CouponTrackerFixtures` |
| Unique coupon screenshots | 41 |
| Manifest-annotated screenshots | 35 |
| Unannotated screenshots | 6 |

All 41 screenshots were submitted through the real `ACTION_SEND`/`MainActivity` intake. The files remain uploaded to the running emulator for manual inspection.

## Aggregate results

### Processing sessions

Each unique input produced three processing records in shadow mode instead of one coordinated lifecycle:

| Mode / source / result | Sessions | Candidates | Partial candidates | Coupon writes |
|---|---:|---:|---:|---:|
| SHADOW / SHARE_INTENT / candidate failure | 41 | 191 | 19 | 0 |
| SHADOW / GALLERY / duplicate candidate failure | 41 | 191 | 19 | 0 |
| SHADOW / GALLERY / legacy extracted | 36 | — | — | 0 |
| SHADOW / GALLERY / legacy failed | 5 | — | — | 0 |

One initial pre-configuration trial ran in `OFF`; its screenshot was rerun in `SHADOW`, so all 41 inputs also have a shadow share-intent result.

### Candidate states

There were 382 persisted candidate rows across the duplicate candidate sessions:

| State / type / proposal source | Count |
|---|---:|
| FAILED / COMPLETE CARD / OCR_ANCHOR | 172 |
| FAILED / COMPLETE CARD / OCR_ANCHOR + LIST_GRID | 168 |
| PARTIAL_ONLY / PARTIAL_TOP CARD | 38 |
| FAILED / COMPLETE CARD / LIST_GRID | 2 |
| FAILED / FULL_IMAGE_SENTINEL | 2 |

Critical downstream counts were all zero:

- Boundary-validated candidates: 0
- Crop artifacts: 0
- Auto-save-eligible candidates: 0
- Candidate-linked Coupon rows: 0
- Candidate-scoped OCR spans: 0
- Candidate field-evidence rows: 0
- Coupon rows written by this run: 0

Global OCR did run and persisted 4,598 spans. The failure is after global OCR and before trustworthy crop-scoped extraction.

### Geometry evidence

For 342 proposals labeled as complete cards:

- Average normalized area: 0.0444
- Minimum normalized area: 0.0115
- Maximum normalized area: 0.72
- 318 of 342 proposals, or 93%, occupied less than 10% of the source image

The visible coupon cards in the list fixtures are substantially larger surfaces. These persisted regions are usually text bands or OCR groups, not card boundaries. Candidate count averaged 4.66 per unique share-intent input, with a range of 2–10.

## Per-screenshot outcome

Every row below ended `FAILED / LAYOUT_UNRESOLVED / NO_TRUSTED_CANDIDATE`. The candidate count is useful diagnostic evidence, not successful coupon detection.

| # | Manifest case | Candidate count |
|---:|---|---:|
| 1 | Kapiva strength | 5 |
| 2 | Kapiva minimum 899 | 6 |
| 3 | Lenskart free | 5 |
| 4 | Puma | 6 |
| 5 | Fastrack | 5 |
| 6 | Audible | 5 |
| 7 | ACwO | 6 |
| 8 | aha | 4 |
| 9 | OTTplay | 4 |
| 10 | AJIO | 5 |
| 11 | The Man Company 4 at 699 | 5 |
| 12 | Zanducare | 5 |
| 13 | Pilgrim | 5 |
| 14 | Virgio | 6 |
| 15 | Foxtale | 5 |
| 16 | Minimalist | 4 |
| 17 | Nykaa | 6 |
| 18 | PokerBaazi 75k | 5 |
| 19 | Portronics clamp | 4 |
| 20 | Portronics neck fan | 3 |
| 21 | Skullcandy | 5 |
| 22 | Mamaearth | 6 |
| 23 | My11Circle | 4 |
| 24 | MPL | 5 |
| 25 | IKEA | 4 |
| 26 | Uber | 2 |
| 27 | The Man Company 3 at 399 | 4 |
| 28 | Toothsi | 3 |
| 29 | Axis | 3 |
| 30 | Lenskart 49 | 4 |
| 31 | PokerBaazi 110k | 4 |
| 32 | BigBasket | 3 |
| 33 | Beardo | 3 |
| 34 | Swiggy Puma | 10 |
| 35 | Swiggy TimesPrime | 8 |

Unannotated inputs:

| File | Candidate count |
|---|---:|
| `Screenshot_20250502-192634.png` | 2 |
| `Screenshot_20250502-192658.png` | 6 |
| `Screenshot_20250502-200524.png` | 4 |
| `Screenshot_20250502-200609.png` | 4 |
| `Screenshot_20250502-201806.png` | 6 |
| `IMG-WA0014.jpg` | 2 |

Clean detail pages failed as well as complex lists. For example, the Kapiva detail page produced five small OCR-anchor regions, and the Lenskart detail page produced one partial plus four failed complete regions. This is not limited to foreground modals or multi-card screenshots.

## Observed issues

### P0 — Pipeline blockers

#### 1. Gemma is installed but cannot execute vision inference on this emulator

Settings reports Gemma as ready because the model file exists. The actual layout request starts and then fails in the native OpenCL delegate path:

```text
GEMMA_VISION_STAGE_STARTED stage=layout ... maxImageEdge=384
Failed to open OpenCL library ... library "libvndksupport.so" not found
tflite: Null delegate
llm_vision_inference_runner_cl.cc: interpreter_->ModifyGraphWithDelegate(...) (2 vs 0)
InvocationTargetException message=null
```

No `GEMMA_VISION_STAGE_COMPLETED` event was observed. File presence is therefore being presented as runtime readiness, although the model cannot process an image.

Scalable correction:

- Separate `INSTALLED` from `RUNTIME_VERIFIED` model state.
- Run a small real session/add-image capability probe after installation and after backend changes.
- Persist a typed capability result with backend, ABI, page size, and failure code.
- Select an explicitly supported CPU/GPU backend; do not assume OpenCL availability.
- Show `Installed but unavailable on this device` instead of `Ready` when the probe fails.
- Treat runtime capability as a scheduling prerequisite so repeated uploads do not repeatedly invoke a known-broken backend.

#### 2. The production detector artifact is a placeholder

Runtime logging reports:

```text
Model 'stage1' too small (792 B). Ship the real artifact.
```

The hybrid detector disables that source, so the proposal ensemble effectively loses its main visual-boundary detector.

Scalable correction:

- Ship and checksum a real, supported detector artifact, or replace it with a deterministic general surface detector.
- Add a build-time and startup integrity check for minimum size, checksum, tensor contract, and one inference canary.
- Expose detector availability as typed pipeline capability, not a log-only warning.
- Do not count an unavailable detector as independent proposal agreement.

#### 3. OCR anchors are being promoted into coupon-card regions

When visual detection and Gemma are unavailable, OCR grouping yields numerous thin regions. The system labels most as complete `CARD` candidates even though 93% occupy less than 10% of the source.

Scalable correction:

- Keep OCR anchors as evidence and grouping hints only.
- Require surface/container evidence before assigning `CARD` or `MODAL` ownership.
- Model proposal confidence by independent dimensions: text membership, enclosing boundary, repeated layout, z-order, and competing regions.
- A text group without an enclosing surface should remain an unresolved proposal, never a complete card.
- Do not resolve this with merchant names, coupon strings, or screenshot-specific thresholds.

#### 4. No candidate reaches the crop/evidence stages

All candidate sessions stop before boundary validation. Consequently, the run provides no evidence that crop OCR, field authority, bundle validation, or transactional commit works end-to-end.

Scalable correction:

- Add explicit stage invariants and counters for proposal, fused candidate, boundary proof, crop artifact, crop OCR, field evidence, validation, and commit.
- For clean isolated fixtures, require at least one boundary-validated crop before considering the pipeline operational.
- Make stage loss visible as a typed failure rather than collapsing everything into `NO_TRUSTED_CANDIDATE`.

### P1 — Architecture and correctness issues

#### 5. One upload creates duplicate candidate lifecycles

Each share input created a `SHARE_INTENT` candidate session and a duplicate `GALLERY` candidate session, followed by a separate legacy extraction record. Gemma was therefore attempted at least twice for many uploads and sometimes a third time through crop preparation.

Scalable correction:

- Normalize every entry point to one coordinator request.
- Use the source content hash plus pipeline version as the durable intake idempotency key.
- Persist one source session; attach share/gallery/PDF metadata as provenance rather than starting another session.
- In shadow mode, legacy comparison should be a child result of the same session, not a second source lifecycle.
- Expensive layout work must have one session-scoped lease and one retry budget.

#### 6. Failure classification hides the real runtime cause

Gemma's delegate failure becomes `InvocationTargetException: null`, then the session becomes `LAYOUT_UNRESOLVED / NO_TRUSTED_CANDIDATE`. That incorrectly describes a missing candidate rather than an unavailable inference backend.

Scalable correction:

- Unwrap reflective invocation exceptions to their root cause.
- Persist typed codes such as `MODEL_RUNTIME_UNAVAILABLE`, `MODEL_TIMEOUT`, `MODEL_MALFORMED_OUTPUT`, `DETECTOR_UNAVAILABLE`, and `NO_SURFACE_PROPOSAL`.
- Preserve stage, backend, retryability, and a sanitized root-cause message.
- Reserve `NO_TRUSTED_CANDIDATE` for a successfully executed proposal/fusion process that genuinely found none.

#### 7. Unresolved work becomes a silent terminal failure

All candidate sessions are `FAILED`, while review counts remain zero. Because the previous interactive candidate-review UI was removed, users receive no durable recovery path for otherwise valid screenshots.

Scalable correction:

- Distinguish operational failure from extraction uncertainty.
- Persist unresolved visible regions as internal `REVIEW_REQUIRED` candidates when evidence exists but ownership is incomplete.
- Provide a durable, non-blocking recovery surface or retry affordance; it need not interrupt upload.
- If product direction intentionally forbids review UI, retain an inspectable internal session history and make the no-save outcome explicit to the user.

#### 8. Screenshot topology classification is incorrect

A list/multi-card screenshot was logged as `SINGLE_SCREENSHOT` even with `codeCount=2` and `uniqueCodeCount=2`. This can suppress the stricter geometry path exactly where it is needed.

Scalable correction:

- Treat screenshot classification as a feature, not a routing authority.
- Base topology on fused visual surfaces, repeated section structure, and spatially separated code/expiry clusters.
- Multiple disjoint exact-code clusters should raise ambiguity even when the screenshot classifier predicts single.
- Add metamorphic tests where adding a neighboring coupon changes topology but not the selected crop's fields.

#### 9. Partial-card modeling is asymmetric

The run produced 38 `PARTIAL_TOP` rows and zero `PARTIAL_BOTTOM` rows, despite fixtures visibly containing bottom and sometimes both edge neighbors. Missing exclusion zones allow neighboring fields to leak into complete cards.

Scalable correction:

- Detect clipping independently at all four viewport edges.
- Preserve top and bottom partial candidates as exclusion regions even when they are not extractable.
- Test top-only, bottom-only, both-edge, and occluded partial layouts.

#### 10. Shadow comparison lacks field-level observability

The candidate path produced no crop or evidence, while the legacy path did not persist a durable comparison bundle. Thirty-six legacy runs are labeled extracted, but their field values cannot be scored later against the manifest.

Scalable correction:

- Persist a non-writing shadow result containing candidate bounds, crop hash, proposed fields, evidence references, stage latencies, and disagreement reasons.
- Store manifest case IDs in test-only import provenance.
- Build an offline scorer for region IoU, field accuracy, ownership contamination, review rate, and latency.
- Ensure shadow storage can never authorize a Coupon write.

#### 11. Legacy full-image extraction still shows cross-card competition

In the Beardo list screenshot, OCR observed both `EXPIRES IN 13 DAYS` and `EXPIRES IN 06 DAYS`; an early transient store value was `ERIO`, while later extraction found Beardo. This demonstrates why the legacy full-image path cannot be treated as trustworthy truth for multi-card layouts.

Scalable correction:

- Keep legacy as the only writer only while authoritative gates are closed, but apply repository ownership gates to it.
- Never let a full-image field mutate a candidate-owned coupon without positive crop ownership.
- Measure legacy contamination in shadow comparisons so rollout decisions are evidence-based.

#### 12. Date parsing has competing interpretations

Relative expiry correctly used the capture timestamp, for example `2025-05-02 + 13 days = 2025-05-15`. A later parser then treated the ISO value as a substring resembling `25-05-15`, extracted `25`, and rejected it against the current 2026 date before another parser recovered it.

Scalable correction:

- Use one canonical typed expiry value after parsing.
- Do not feed an already normalized ISO date back into free-text parsers.
- Validate relative dates against their recorded source timestamp, not wall-clock time.
- Preserve parser strategy and timestamp provenance in field evidence.
- Add tests for historical screenshots, locale ambiguity, relative days, and absolute expired dates.

#### 13. Tesseract is packaged/configured but unavailable

`Tesseract init() returned false`; the circuit breaker correctly falls back to ML Kit, which continued working. The fallback is good, but the advertised OCR ensemble is not actually present.

Scalable correction:

- Verify language assets and native compatibility at startup.
- Persist OCR-engine capability and avoid repeated initialization after a known failure.
- Decide whether Tesseract materially improves exact-field accuracy; remove it if it does not justify maintenance cost.

#### 14. Native dependencies are not 16 KB clean

Android reports native-library page-size compatibility warnings and runs the app in compatibility mode.

Scalable correction:

- Audit all packaged native libraries, including Gemma/MediaPipe and OCR dependencies, for 16 KB alignment and supported builds.
- Add a packaging check and an API 35+ 16 KB emulator lane to CI.
- Do not rely on compatibility mode for release readiness.

#### 15. Initial share URI failure did not terminate cleanly

The first automation attempt used a synthetic ExternalStorageProvider URI without a usable grant. Intake logged a copy failure but continued far enough to create noisy diagnostics. The corpus was rerun successfully through MediaStore, so this did not affect the final counts.

Scalable correction:

- Treat source persistence as the atomic first gate.
- Do not create downstream OCR/layout work when the durable source copy fails.
- Persist `SOURCE_URI_UNREADABLE` with the URI authority and recoverability, then stop.

## Positive evidence and preserved invariants

- No candidate-first Coupon write occurred without ownership proof.
- Full-image sentinel candidates did not become ownership-eligible.
- Partial candidates were not auto-saved.
- No candidate was linked to a Coupon.
- Timestamp provenance worked: 40 sources used `EXIF_HIGH` at confidence 1.0; one used `FILESYSTEM_LOW` at 0.35.
- Tesseract failure used its circuit breaker and ML Kit fallback rather than crashing the app.
- The rollout gates prevented unsafe single- or multi-candidate writes.

These are meaningful safety properties. They must be retained while restoring useful extraction.

## Recommended implementation order

1. **Make capability truthful.** Add runtime probes and typed capability state for Gemma, the visual detector, OCR engines, ABI, and 16 KB support.
2. **Restore a real general boundary source.** Ship a valid detector or implement a general visual-surface detector; demote OCR anchors to evidence-only.
3. **Unify intake and execution leasing.** One content hash creates one session, one candidate lifecycle, and one expensive-model attempt budget.
4. **Fix failure semantics.** Persist root causes and separate operational failures from reviewable ambiguity.
5. **Complete scene-graph geometry.** Enclosing surfaces, repetitions, foreground/z-order, ads/chrome, and top/bottom partial exclusions must be fused generically.
6. **Prove the crop path.** Boundary validation, stable crop artifact, crop OCR, source-coordinate mapping, candidate field evidence, and bundle validation must execute on clean fixtures.
7. **Make shadow results scoreable.** Persist non-writing candidate and legacy comparison bundles and automate corpus metrics.
8. **Retire legacy contamination paths.** Keep repository ownership gates active and remove full-image field authority before authoritative rollout.
9. **Unify date semantics.** One typed date pipeline with source-timestamp-aware validation.
10. **Resolve native runtime gaps.** Gemma backend support, Tesseract assets, and 16 KB-compatible libraries.

These fixes are generic. None should branch on merchant, coupon text, brand, or the supplied screenshots.

## Acceptance criteria for the next corpus run

- 41 unique sources create exactly 41 candidate-processing sessions.
- Each expensive layout stage runs at most once per session attempt under a durable lease.
- Gemma either completes a real image probe/inference or is recorded as explicitly unavailable before scheduling.
- The detector artifact passes integrity and inference-canary checks.
- Every clean isolated detail fixture yields at least one boundary-validated crop.
- Candidate crop artifacts and crop-scoped OCR spans are persisted.
- Every proposed exact field has candidate-scoped evidence.
- Partial top and bottom neighbors are retained as exclusion zones.
- Cross-card code association: 0.
- Cross-card expiry association: 0.
- Full-image field commits for multi-card screenshots: 0.
- Partial candidate auto-saves: 0.
- Duplicate Coupon commits per candidate: 0.
- Operational failures expose their true typed cause.
- Shadow results can be scored against all 35 annotated fixtures after process restart.
- Single-candidate auto-save remains closed until the clean-isolated acceptance subset passes.
- Multi-candidate auto-save remains closed until the complete corpus and metamorphic gates pass.

## Run artifacts

- Emulator database snapshot: `/private/tmp/candidate-regression.db`
- Emulator WAL snapshot: `/private/tmp/candidate-regression.db-wal`
- Emulator model/install log: `/private/tmp/coupontracker-gemma-emulator.log`
- Uploaded fixtures: `/sdcard/Download/CouponTrackerFixtures`

The database and logs under `/private/tmp` are transient local evidence. This report is the durable repository record of all issues observed in this run.

## Scope note

This was an emulator end-to-end corpus audit, not a code-change work item. No production code was modified. The findings cover every issue observed in this run; they do not claim that unexecuted authoritative commit paths or unsupported physical-device configurations are defect-free.

## Remediation follow-up: clean isolated coupon

After the zero-write audit, the model-optional isolated-coupon path was repaired
and rerun against `Screenshot_20250502-201815.png` (Kapiva). Session
`e572e46e-5d34-4646-a26f-190ca98b0207` produced a boundary-validated candidate,
crop-scoped OCR and typed field evidence, an accepted bundle, and Coupon 1.
The candidate reached `AUTO_SAVED`; the visible details screen showed Kapiva,
the expected offer, code `KAPW1M3LAFAHSE`, and expiry 31 May 2025.

This changes the original result from “no useful extraction” to “one clean
isolated fixture proven end to end.” It does not supersede the unresolved
findings for lists, grids, foreground modals, partial cards, or ambiguous
screenshots. MediaPipe Gemma vision still fails on this emulator's unavailable
OpenCL path, and the multi-candidate release gate remains closed. A complete
corpus rerun is still required before claiming general layout acceptance.

Additional local evidence:

- Authoritative database snapshot: `/private/tmp/authoritative-pass.db`
- Visible saved-coupon screenshot: `/private/tmp/coupontracker-saved-kapiva.png`

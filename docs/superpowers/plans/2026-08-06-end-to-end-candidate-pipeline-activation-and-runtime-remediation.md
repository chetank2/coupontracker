# End-to-End Candidate Pipeline Activation and Runtime Remediation Plan

> Superseded product/rollout details: the 2026-08-08 implementation removed all
> candidate review UI and disabled `AUTHORITATIVE_REVIEW_ONLY`. Use
> `2026-07-27-candidate-first-coupon-extraction.md` plus the current knowledge
> base for the active contract. This file remains historical design evidence.

## Purpose

This plan closes the issues exposed by `logcat.md` and the current code audit.
It is an execution supplement to:

- `2026-07-27-candidate-first-coupon-extraction.md`
- `2026-07-30-candidate-pipeline-correctness-remediation.md`

The July plans define the target architecture and candidate-proof corrections.
This plan addresses the remaining first-loss, activation, save-authority,
timestamp, OCR lifecycle, VLM contract, worker-deduplication, and runtime gaps
that prevented that architecture from protecting the observed upload.

## Executive finding

The observed failure was not primarily a Gemma accuracy failure. The installed
app routed the screenshot through the legacy full-image pipeline because the
effective candidate mode was `OFF`. The screenshot classifier called a
repeated-section screenshot `SINGLE_SCREENSHOT`, full-image extraction produced
conflicting relative expiries, and the UI was still able to persist a Coupon
before ownership and bundle validation. Crop-scoped Gemma verification ran only
after Coupon 37 existed and correctly rejected mutation because the fallback
crop boundary was unproven.

The repair must therefore move trust before persistence:

```text
durable source and timestamp
→ topology proposals for every screenshot
→ persisted candidate and exclusion zones
→ owned crop
→ crop-scoped exact evidence and visual states
→ typed bundle decision
→ one transactional commit boundary
→ optional post-commit verification
```

Post-save verification remains defense in depth. It cannot be the mechanism
that makes an unproven initial save safe.

## Evidence-backed issue inventory

| Severity | Issue | Evidence / current boundary | Required outcome |
|---|---|---|---|
| Critical | Candidate pipeline was inactive | Mode provider defaults to `OFF`; `CouponInputManager` consequently used the legacy route; no candidate-session stages appear in the log | Every intake records configured and effective mode, route, pipeline version, and downgrade reason; staged rollout must be observable |
| Critical | Screenshot topology can be bypassed | `ScreenshotClassifier` returned `SINGLE_SCREENSHOT` at `logcat.md:40` although repeated expiry sections appear at lines 81 and 88 | Classification becomes a proposal feature only and can never authorize skipping geometry |
| Critical | Save occurs before ownership/bundle acceptance | Image-originated UI paths call `saveOrMergeCoupon`/`insertCoupon` directly; `SaveScannedCouponUseCase` sanitizes fields but does not consume a typed validation decision | All image-originated writes go through one candidate commit or explicit reviewed-commit use case |
| Critical | Full-image fields can reach the form | Legacy universal extraction is allowed after a weak single-coupon heuristic | In authoritative modes, no final field exists without `sessionId`, `candidateId`, crop evidence, and ownership proof |
| High | Relative-expiry context is lost between passes | Deterministic pass used capture time and produced `2025-10-07` (`logcat.md:232`); progressive pass fell back to current time and produced `2026-08-19` (`logcat.md:270`) | One immutable typed extraction context is passed through every stage; no stage reconstructs it from a Bitmap string |
| High | Validation decisions are advisory | The extraction validator logs review but its typed decision is not carried to the save boundary | `BundleValidationDecision` is persisted and re-evaluated transactionally at commit |
| High | Review and auto-save paths are fragmented | Several ViewModels and scanner flows write repositories directly | ViewModels render state and invoke domain use cases only; manual entry remains a separate user-authored write path |
| High | Verification work can be duplicated | Automatic and user-requested schedulers share a global append queue; liveness checking and cancel/requeue are not a persisted stage lock | Candidate/stage idempotency is stored in Room and WorkManager unique names are per candidate and verification version |
| High | Gemma layout output is not schema-reliable | Layout response was rejected for missing normalized bounds (`logcat.md:594`) | Versioned schema validation; missing bounds may trigger deterministic recovery or review, never fabricated ownership |
| High | OCR and visual-state evidence can contradict | Crop OCR contained `CREDJP70`, while compact VLM output said `NO_CODE_NEEDED` (`logcat.md:680`) | A deterministic contradiction matrix routes the bundle to review; VLM cannot erase OCR exact evidence |
| Medium | Failed Tesseract is repeatedly invoked | Initialization failure and stack traces recur throughout the same run (`logcat.md:64`, 100, 135, 178, 209, 611, 635) | OCR engines expose typed health/capability state and an open circuit is not called again until an explicit re-probe condition |
| Medium | Canonical dates are repeatedly reparsed | ISO dates are fed through generic date-pattern discovery repeatedly (`logcat.md:323-529`) | Preserve typed temporal evidence; parse raw text once and format only at presentation/persistence edges |
| Medium | OCR-normalized values can disagree with text | OCR artifact `16099 off` was normalized to an amount while raw description retained the conflicting token | Store raw and normalized proposals separately; cross-field consistency failure requires review |
| Medium | Model work causes unacceptable latency/jank | Layout and field-label passes took roughly 65 seconds each; skipped-frame warnings occur at `logcat.md:579`, 667-670 | Async stage budgets, global model concurrency, adaptive resolution, cancellation, and jank/latency release gates |
| Medium | Legacy candidate collections still live in debug JSON | Legacy multi-coupon routing embeds operational candidate state in diagnostic evidence | Persist operational candidates and evidence in typed tables only |
| Low | Logs expose too much raw extraction material and lack correlation | Stage logs mix coupon IDs, raw OCR, and model JSON without a consistent session/candidate/stage attempt key | Structured, redacted telemetry with durable correlation IDs and bounded diagnostics |

## Non-negotiable invariants

1. No image-originated Coupon write without either:
   - an accepted candidate-scoped bundle, or
   - an explicit user-reviewed candidate commit.
2. A full-image sentinel is never an ownership proof.
3. Screenshot classification never suppresses proposal generation.
4. Full-image OCR supplies topology evidence only; final exact fields come from
   the owned crop.
5. Relative time is resolved only from persisted timestamp evidence with an
   allowed confidence tier.
6. VLM supplies structure, visual role, and grounded state; OCR supplies exact
   text; deterministic validators decide trust.
7. Verification cannot upgrade or mutate fields across candidate boundaries.
8. Work retries and duplicate enqueues cannot duplicate commits or expensive
   model inference.
9. No merchant, brand, screen, or example-specific production branch is added.
10. Legacy Coupon rows and legacy review rows remain readable and unchanged.

## Slice 0 — Safety interlock and route observability

### Changes

- Finish the release interlock from the July 30 plan. Configured
  `AUTHORITATIVE_SINGLE`/`MULTI` must resolve to
  `AUTHORITATIVE_REVIEW_ONLY` until their independent gates pass.
- Persist `configuredMode`, `effectiveMode`, `pipelineVersion`, `routeOwner`,
  and `modeDowngradeReason` as typed session fields.
- Emit one intake event containing session ID, source type, configured/effective
  mode, selected route, and release-gate version.
- Add a debug/settings surface that shows the effective mode. Do not silently
  change production defaults as a substitute for rollout control.
- Keep `OFF` as rollback and `SHADOW` as zero-write comparison mode.

### Acceptance

- A log/device test can prove which pipeline owned an upload.
- Review-only and shadow modes perform zero automatic Coupon writes.
- An invalid preference value cannot enable authoritative writing.

## Slice 1 — One durable intake and extraction context

### Contract

Introduce an immutable `SourceProcessingContext` containing:

- session/source IDs, durable original URI, normalized URI, hash, dimensions,
  orientation, and source type;
- all timestamp candidates and the selected `TimestampEvidence` with source and
  confidence;
- configured/effective pipeline mode and version;
- global OCR evidence reference, not copied field strings.

Create `CandidateExtractionContext` only after candidate persistence. It adds
candidate ID, crop artifact, source/crop coordinate transform, ownership proof,
neighbor exclusion zones, and crop OCR span IDs.

### Changes

- Remove `Bitmap.toString()` as an image identity/URI anywhere in extraction.
- Pass the same selected `TimestampEvidence` into deterministic, progressive,
  model-assisted, validation, and commit stages.
- In authoritative modes, reject APIs that accept a Bitmap/text without a
  candidate context.
- Add compile-time deprecations to legacy image-to-`Coupon` entry points and a
  lint/invariant check forbidding new callers.

### Acceptance

- The relative-expiry result is identical in every pass.
- Low/import-time timestamp confidence routes relative expiry to review.
- Process death and worker retry reconstruct the same context from Room.

## Slice 2 — Topology always precedes field extraction

### Changes

- Run the proposal ensemble for every screenshot-like source. Keep
  `ScreenshotClassifier` only as one feature supplied to the ensemble.
- Extend topology evidence beyond unique redeem-code count:
  repeated expiry clusters, repeated offer/CTA groups, whitespace/surface
  boundaries, row/column repetition, modal foreground evidence, viewport-edge
  partials, chrome, and ads.
- Never let `isLikelySingleCoupon` bypass geometry. A fast single-region result
  is valid only when independent producers and isolation checks agree.
- Implement the genuine proposal provenance, scene graph, stable candidate
  identity, and boundary validation specified in the July 30 plan.
- Persist partial regions as exclusion zones even when extraction-ineligible.
- Remove operational candidate collections from `debugVisionEvidence` and stop
  creating synthetic review Coupons for new sessions.

### Acceptance

- A screenshot with one code but two repeated coupon sections is not treated as
  an isolated single coupon.
- Adding/reordering background or partial cards changes topology only, never the
  foreground candidate fields.
- Empty, full-image-only, overlapping, or conflicting proposals produce
  `AWAITING_LAYOUT`/review, not full-image extraction.

## Slice 3 — Candidate-scoped evidence and bundle decision

### Changes

- Crop from the durable original, validate unpadded bounds, then apply padding
  clamped against every exclusion zone.
- Run crop OCR once and persist span text, confidence, crop bounds, source bounds,
  engine, and normalization lineage.
- Represent each proposed field as typed evidence with source, span IDs,
  confidence, acceptance state, rejection reason, and temporal provenance.
- Replace log-only validation with persisted `BundleValidationDecision`:
  `ACCEPT`, `REVIEW`, or `REJECT`, plus machine-readable reasons.
- Add cross-field consistency checks: amount vs description, merchant vs offer,
  code state vs code-like OCR, expiry state vs date evidence, and all fields vs
  candidate bounds.
- Preserve raw text and normalized values; no one-off OCR substitution rules.

### Acceptance

- Every committed field is traceable to accepted candidate-scoped evidence.
- Conflicting exact values, normalization disagreement, or ambiguous ownership
  cannot produce `ACCEPT`.
- A rejected sanitation result forces a new bundle decision before commit.

## Slice 4 — One transactional write authority

### Changes

- Make `CommitProcessingCandidateUseCase` the only automatic image-originated
  writer and `CommitReviewedProcessingCandidateUseCase` the only reviewed writer.
- Move image-save orchestration out of `CouponFormViewModel`,
  `ScannerViewModel`, `QRScannerViewModel`, multi-selection screens, batch flows,
  share/gallery/PDF adapters, and any other direct repository call.
- Keep manual entry/editing explicitly separate as user-authored data; do not
  require candidate evidence for a coupon typed by the user.
- In one Room transaction, re-read session, candidate, selected evidence,
  release gates, sanitation result, and idempotency record before insert/merge.
- Use `sourceContentHash + stableCandidateId + pipelineVersion` as the commit
  idempotency key. Persist the linked Coupon ID before reporting completion.
- Legacy compatibility previews may be user-saved, but must be labeled
  user-confirmed and must never be counted as trusted candidate auto-save.

### Acceptance

- Static invariant test finds no image-originated direct repository write.
- `REVIEW`/`REJECT` cannot reach automatic commit, including after process death.
- Concurrent taps, worker retries, and duplicate imports create at most one
  Coupon per idempotency key.

## Slice 5 — OCR capability and temporal/value normalization

### Changes

- Add `OcrEngineCapability` (`AVAILABLE`, `TEMPORARILY_UNAVAILABLE`,
  `DISABLED`) and a process-scoped health registry.
- `OcrCoordinator` consults capability before invoking a fallback. Open the
  Tesseract circuit after the configured failure threshold and emit one
  diagnostic per session. Re-probe only after app restart, trained-data/version
  change, or an explicit health action.
- Reuse global OCR and crop OCR artifacts; do not rerun OCR merely because a
  validation pass needs the same evidence.
- Parse raw temporal spans once into `TemporalEvidence`; pass canonical dates as
  typed values instead of strings through generic parsers.
- Resolve relative dates at one service using selected timestamp evidence.
- Track raw amount/percentage tokens and normalized values with transformation
  reasons. Conflicts are review reasons, not silent repairs.

### Acceptance

- A failed Tesseract engine is invoked at most once per health epoch.
- ML Kit success is not obscured by repeated fallback stack traces.
- ISO dates are not rediscovered by generic text extractors.
- All relative-date passes produce the same value and provenance.

## Slice 6 — Versioned VLM contracts and contradiction handling

### Changes

- Use `RawVisionExtractionModel.extractRawFromImage(...)` for layout/state JSON;
  do not pass layout through coupon-schema cleanup that can strip geometry.
- Define versioned `layout-v2` and `field-state-v2` schemas with explicit unknown
  and absence states.
- Strictly validate bounds. A response missing bounds may provide layout intent
  only. It can trigger deterministic surface recovery; it cannot become
  ownership evidence or synthesized geometry.
- Add a deterministic evidence contradiction matrix before merge:
  - OCR exact code + VLM `NO_CODE_NEEDED` → review unless the code span is
    proven outside the candidate;
  - visible expiry OCR + VLM `NOT_VISIBLE` → review;
  - multiple owned exact codes/dates → review;
  - VLM exact text unsupported by OCR → reject that value.
- Keep prompts generic. Validators, not prompt wording, enforce authority.
- Persist model/schema/runtime versions and parse failure codes for shadow
  analysis.

### Acceptance

- Missing layout bounds never authorize a crop.
- The observed `CREDJP70`/`NO_CODE_NEEDED` contradiction cannot mutate a Coupon.
- Malformed, timed-out, cancelled, or unavailable Gemma returns review without
  unsafe OCR fallback.

## Slice 7 — Idempotent worker orchestration and runtime budget

### Changes

- Replace the global append-only verification identity with per-stage unique
  identities: `sessionId + candidateId + stage + pipelineVersion`.
- Persist a stage attempt/lease record with status, input artifact hash,
  started/completed time, worker ID, and result. Claim it transactionally before
  OCR/model execution.
- Automatic verification uses `KEEP` for the same version and artifact. A user
  retry creates an explicit new attempt/version after cancelling and awaiting
  the prior lease; it cannot overlap it.
- Add a device-wide model execution semaphore and runtime policy for battery,
  thermal state, memory, and foreground interaction.
- Set stage deadlines and an end-to-end budget. Run fast proposal sources first;
  call Gemma only for unresolved topology or required visual-state proof.
- Reuse loaded model/runtime state and cached artifacts where safe. Choose image
  resolution from the smallest size that preserves relevant OCR/boundary detail.
- Expose durable progress so upload remains non-blocking and process death is
  recoverable.
- Measure inference wall time, queue time, cancellation, memory pressure, and UI
  frame jank separately.

### Acceptance

- Two simultaneous enqueue sources execute one model attempt for the same
  candidate/stage/version.
- No Coupon is committed twice after WorkManager retry or process death.
- Gemma never runs on the main thread, and release builds meet defined p95 stage
  latency and frame-jank budgets on the supported device tier.
- Budget expiry routes to review and preserves resumable session state.

## Slice 8 — Durable review and compatibility cleanup

### Changes

- Route every unresolved candidate to the processing-session inbox with crop,
  typed fields, provenance, contradiction/failure reasons, and retry state.
- Make user edits produce `USER` field evidence and re-run bundle validation
  before reviewed commit.
- Show auto-saved, review, partial, rejected, failed, and interrupted candidates.
- Keep old verification workers only for legacy Coupon rows. They must not be
  scheduled for authoritative candidate commits unless a versioned crop-scoped
  verification policy explicitly requests it.
- Deprecate and then remove legacy image routing only after all intake adapters
  and acceptance gates pass.

### Acceptance

- Review state survives restart and contains no operational data solely in JSON.
- A reviewed edit cannot accidentally retain a rejected neighboring field.
- Existing legacy coupons are neither backfilled nor silently changed.

## Slice 9 — Telemetry, invariant enforcement, and knowledge base

### Changes

- Standardize events on `sessionId`, `candidateId`, stage, attempt, pipeline
  version, configured/effective mode, artifact hash prefix, duration, and result.
- Redact exact codes and raw OCR/model payloads from normal production logs;
  retain bounded opt-in diagnostics.
- Add build checks forbidding:
  - full-image exact-field mutation in authoritative flows;
  - image-originated direct repository writes outside commit use cases;
  - candidate operational state stored only in debug JSON;
  - brand-specific extraction branches;
  - `Bitmap.toString()` used as a URI;
  - automatic commit without candidate evidence and a persisted decision.
- Update the function map, VLM/OCR contract, dynamic memory, rollout status,
  failure evidence, residual risk, and device-test results in the same work item.

## Test program

### Focused regression fixture from this log

Add the supplied Leaf Halo screenshot and annotations without merchant-specific
production behavior. Assert:

- repeated top/bottom expiry groups influence topology despite one exact code;
- candidate pipeline route/mode is visible;
- crop-owned `CREDJP70` remains exact OCR evidence;
- relative expiry uses the persisted capture timestamp in every pass;
- a VLM `NO_CODE_NEEDED` contradiction routes to review;
- missing VLM bounds never prove ownership;
- no Coupon exists before accepted/reviewed commit;
- Tesseract failure does not repeat within the session;
- duplicate verification requests execute once.

### Unit and property tests

- Mode/release-gate resolution and route telemetry.
- Immutable timestamp propagation through all extraction passes.
- Screenshot topology with one code and repeated non-code sections.
- Proposal independence, stable identity, partial exclusion, modal ranking, and
  crop padding.
- Field-provenance authority and contradiction matrix.
- Typed temporal/value normalization and cross-field consistency.
- Commit-time revalidation, sanitation downgrade, and idempotency.
- OCR health circuit breaker.
- Worker lease acquisition, retry, cancellation, and duplicate enqueue races.
- Shadow mode performs zero Coupon writes and zero duplicate notifications.

### Metamorphic tests

- Add/reorder/replace background cards without changing foreground fields.
- Add status bar, app chrome, ads, or a partial neighbor without changing the
  complete candidate bundle.
- Full screenshot plus selected crop equals direct crop input.
- Replace a background code/expiry without changing foreground evidence.
- Add a modal: ownership transfers only with positive modal boundary proof.
- Change import time while holding EXIF evidence constant: relative expiry stays
  constant.
- Disable detector/OCR/Gemma: result becomes review, never unsafe save.

### Migration and process-death tests

- Migrations from every supported pre-candidate schema to the final additive
  schema.
- Process death after each session/candidate/stage/commit transition.
- Room transaction interruption and WorkManager redelivery.
- Existing Coupon and legacy review rows remain byte-for-byte semantically
  unchanged.

### Performance tests

- Cold/warm OCR and Gemma latency by supported device tier.
- One model inference at a time under concurrent uploads.
- Cancellation responsiveness and retry reuse of persisted artifacts.
- Frame-time/jank measurement during layout and field-state inference.
- Memory/thermal/battery policy behavior.

## Rollout sequence

1. `OFF`: land schema, contracts, interlocks, telemetry, and tests.
2. `SHADOW`: all image entry points run comparable candidate processing with
   zero candidate Coupon writes and no duplicate expensive work.
3. `AUTHORITATIVE_REVIEW_ONLY`: candidate pipeline owns routing and review;
   legacy pipeline cannot write image-derived coupons.
4. `AUTHORITATIVE_SINGLE`: enable only one isolated complete candidate after
   single-candidate gates pass.
5. `AUTHORITATIVE_MULTI`: enable only after the full structural/metamorphic
   corpus and device performance gates pass.
6. Retire legacy business routing; keep read/verification compatibility for old
   rows.

Rollback changes the effective flag to `OFF`; the additive schema remains.

## Recommended implementation PRs

1. Route observability, effective-mode interlock, and invariant checker.
2. Immutable source/timestamp context and progressive-pass propagation fix.
3. Always-on proposal topology and repeated-section evidence.
4. Candidate evidence, contradiction matrix, and typed bundle decision.
5. Single transactional image-write boundary and ViewModel cleanup.
6. OCR capability circuit breaker and typed temporal/value normalization.
7. Versioned VLM schemas and deterministic missing-bounds recovery contract.
8. Persisted worker leases, per-stage unique work, and runtime budget.
9. Durable review integration and legacy compatibility isolation.
10. Corpus, metamorphic, process-death, migration, performance, and device proof.

Each PR must leave auto-save no less safe than before and must include its
knowledge-base update.

## Hard release gates

Before single auto-save:

- zero image-originated repository writes outside the candidate commit boundary;
- zero commits from `REVIEW`/`REJECT` bundles;
- zero timestamp disagreement between passes;
- zero full-image field commits when topology is unresolved;
- zero duplicate model attempts/commits for the same stage/idempotency key;
- every committed field has candidate-scoped accepted provenance.

Before multi auto-save, additionally:

- cross-card code saves: `0`;
- cross-card expiry associations: `0`;
- partial candidate auto-saves: `0`;
- background changes affecting foreground fields: `0`;
- candidate/session loss after restart: `0`;
- missing/malformed VLM geometry authorizing ownership: `0`;
- supported-device latency, memory, thermal, and jank budgets pass.

Required verification for implementation work uses Java 17:

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:testDebugUnitTest
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
git diff --check
```

Also run the Android extraction smoke harness and verify real device logs for
effective route, source timestamp, candidate topology, crop ownership, field
provenance, bundle decision, transactional commit, worker deduplication, and
absence of full-image mutation.

## Definition of done

This plan is complete only when the installed app demonstrably routes the
supplied screenshot through a durable candidate session; identifies unresolved
or repeated topology before field extraction; carries one timestamp through all
passes; extracts exact values only from an owned crop; persists a typed bundle
decision; writes through one idempotent transaction; performs at most one
versioned verification attempt; and either commits a proven coupon or presents
a durable, explainable review item without prior Coupon contamination.
